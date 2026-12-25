package in.smartcamera.photo;

import android.content.*;
import android.net.Uri;
import android.provider.MediaStore.Images.Media;
import android.util.Log;
import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Completed CameraX frames stay private until an original reaches MediaStore. */
final class Library {
    private static final Set<String> active = ConcurrentHashMap.newKeySet();
    private static File directory(Context c) {
        return new File(c.getNoBackupFilesDir(), "captures");
    }
    static File begin(Context c, String name) {
        active.add(name);
        File dir = new File(directory(c), name);
        dir.mkdirs();
        return dir;
    }
    static void finish(File dir, boolean published) {
        if (published) clear(dir);
        active.remove(dir.getName());
    }
    private static void clear(File dir) {
        File[] frames = dir.listFiles();
        if (frames != null) for (File f : frames) f.delete();
        dir.delete();
    }
    static List<Uri> photos(Context c, String exact) {
        List<Uri> out = new ArrayList<>();
        String where = "relative_path=? AND owner_package_name=? AND is_pending=0 AND (mime_type=? OR mime_type=? OR mime_type=?) AND is_trashed=0";
        List<String> args = new ArrayList<>(Arrays.asList("DCIM/smartCamera/", c.getPackageName(), "image/jpeg","image/x-adobe-dng","image/dng"));
        if (exact != null) {
            where += " AND _display_name=?";
            args.add(exact + ".jpg");
        }
        try (var rows = c.getContentResolver().query(Media.EXTERNAL_CONTENT_URI,
                new String[]{Media._ID}, where, args.toArray(new String[0]), "_id DESC")) {
            if (rows == null) throw new IllegalStateException("Cannot read library");
            while (rows.moveToNext() && out.size() < 60)
                out.add(ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, rows.getLong(0)));
        }
        return out;
    }
    /** Only delete the exact app-owned MediaStore row, never a related original or edit. */
    static boolean deleteOwned(Context c,Uri uri) {
        if(uri==null||!Media.EXTERNAL_CONTENT_URI.equals(ContentUris.removeId(uri)))return false;
        String where="relative_path=? AND owner_package_name=? AND is_pending=0 AND is_trashed=0";
        String[] args={"DCIM/smartCamera/",c.getPackageName()};
        try(var rows=c.getContentResolver().query(uri,new String[]{Media._ID},where,args,null)){
            if(rows==null||!rows.moveToFirst()||rows.getCount()!=1)return false;
        }
        return c.getContentResolver().delete(uri,where,args)==1;
    }
    static synchronized String recover(Context c) {
        File[] dirs = directory(c).listFiles();
        if (dirs == null) return "";
        int saved = 0, pending = 0;
        for (File dir : dirs) {
            String name = dir.getName();
            if(active.contains(name))continue;
            if(name.matches("Pro_[0-9]+")){
                File raw=new File(dir,"photo.dng"),jpg=new File(dir,"photo.jpg");
                File frame=raw.exists()?raw:jpg;
                if(!frame.exists()){clear(dir);continue;}
                try{
                    String[] args={"DCIM/smartCamera/",c.getPackageName(),name+(frame==raw?".dng":".jpg")};
                    boolean exists;
                    try(var rows=c.getContentResolver().query(Media.EXTERNAL_CONTENT_URI,new String[]{Media._ID},
                            "relative_path=? AND owner_package_name=? AND _display_name=? AND is_pending=0",args,null)){
                        if(rows==null)throw new IllegalStateException();
                        exists=rows.moveToFirst();
                    }
                    if(!exists){Photos.publish(c.getContentResolver(),frame,name,null);saved++;}
                    clear(dir);
                }catch(Exception e){pending++;Log.w("smartCamera","Pro recovery deferred",e);}
                continue;
            }
            if(!name.matches("SC_[0-9]+"))continue;
            try {
                if (!photos(c, name).isEmpty()) { clear(dir); continue; }
                File[] frames = dir.listFiles((d,n) -> n.endsWith(".jpg"));
                if (frames == null) continue;
                if (frames.length == 0) { clear(dir); continue; }
                List<File> valid = new ArrayList<>();
                for (File frame : frames) {
                    try { Stack.load(frame, 128).recycle(); valid.add(frame); }
                    catch (java.io.IOException ignored) { }
                }
                if (valid.isEmpty()) { pending++; continue; }
                Photos.publish(c.getContentResolver(), valid.get(Stack.pick(valid)), name, null);
                saved++;
                clear(dir);
            } catch (Exception | OutOfMemoryError e) {
                Log.w("smartCamera", "Recovery deferred", e);
                pending++;
            }
        }
        return pending > 0 ? pending + " pending · Check storage and reopen Gallery"
                : saved > 0 ? "Recovered " + saved + " photos" : "";
    }
}
