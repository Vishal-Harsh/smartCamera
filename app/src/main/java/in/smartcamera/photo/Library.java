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
        File dir = new File(directory(c), name);
        String prefix=name.substring(0,name.indexOf('_')+1);
        // Reserve a fresh path before any writer starts, even when the clock goes backwards.
        while(dir.exists()||!active.add(dir.getName())){
            if(dir.exists()&&!dir.isDirectory())throw new IllegalStateException("Invalid capture directory");
            dir=new File(directory(c),prefix+System.currentTimeMillis()+Integer.toUnsignedString(java.util.concurrent.ThreadLocalRandom.current().nextInt()));
        }
        if(!dir.mkdirs()){
            active.remove(dir.getName());throw new IllegalStateException("Capture storage unavailable");
        }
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
    static boolean identical(Context c,File file,Uri item)throws java.io.IOException{
        try(var a=new java.io.BufferedInputStream(new java.io.FileInputStream(file));
            var b=c.getContentResolver().openInputStream(item)){
            if(b==null)throw new java.io.IOException("No original stream");
            byte[] x=new byte[32768],y=new byte[x.length];
            int n;
            while((n=a.read(x))>0){
                int total=0;
                while(total<n){
                    int k=b.read(y,total,n-total);if(k<=0)return false;
                    total+=k;
                }
                for(int j=0;j<n;j++)if(x[j]!=y[j])return false;
            }
            return b.read()==-1;
        }
    }
    private static boolean recoverOne(Context c,File file,String base)throws java.io.IOException{
        String filename=base+(file.getName().endsWith(".dng")?".dng":".jpg");
        String[] args={"DCIM/smartCamera/",c.getPackageName(),filename};
        try(var rows=c.getContentResolver().query(Media.EXTERNAL_CONTENT_URI,new String[]{Media._ID},
                "relative_path=? AND owner_package_name=? AND _display_name=? AND is_pending=0 AND is_trashed=0",args,null)){
            if(rows==null)throw new java.io.IOException("Gallery unavailable");
            while(rows.moveToNext()){
                Uri uri=ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI,rows.getLong(0));
                if(identical(c,file,uri))return false;
            }
        }
        Photos.publish(c.getContentResolver(),file,base,null);
        return true;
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
                try{
                    File rawPart=new File(dir,"writing.part");
                    if(!raw.isFile()&&rawPart.isFile()&&StagedDng.complete(rawPart)&&!rawPart.renameTo(raw))
                        throw new java.io.IOException("Cannot commit recovered DNG");
                    File frame=raw.exists()?raw:jpg;
                    if(!frame.exists()){
                        File part=new File(dir,"photo.jpg.part");
                        if(part.length()==0){
                            if(rawPart.length()>0)pending++;else clear(dir);
                            continue;
                        }
                        // Only commit a JPEG that finished before the private rename was interrupted.
                        try(var source=new java.io.RandomAccessFile(part,"r")){
                            if(source.length()<4||source.readUnsignedShort()!=0xffd8){pending++;continue;}
                            source.seek(source.length()-2);
                            if(source.readUnsignedShort()!=0xffd9){pending++;continue;}
                        }
                        Stack.load(part,128).recycle();
                        if(!part.renameTo(jpg)){pending++;continue;}
                    }
                    if(recoverOne(c,frame,name))saved++;
                    clear(dir);
                }catch(Exception e){pending++;Log.w("smartCamera","Pro recovery deferred",e);}
                continue;
            }
            boolean burst=name.matches("Best_[0-9]+");
            if(!burst&&!name.matches("SC_[0-9]+"))continue;
            try {
                // Never mistake a temporary rendered edit for an original.
                File[] frames=dir.listFiles((d,n)->n.matches("[0-9]+[.]jpg"));
                if(frames==null){pending++;continue;}
                if(frames.length==0){
                    String[] contents=dir.list();
                    if(contents!=null&&contents.length==0)clear(dir);
                    else pending++;
                    continue;
                }
                Arrays.sort(frames,Comparator.comparing(File::getName));
                List<File> valid=new ArrayList<>();
                for(File frame:frames){
                    try{Stack.load(frame,128).recycle();valid.add(frame);}
                    catch(java.io.IOException ignored){}
                }
                if(valid.isEmpty()){pending++;continue;}
                File winner=valid.get(Stack.pick(valid));
                for(File frame:valid)if(new File(dir,"winner-"+frame.getName()).exists())winner=frame;
                if(recoverOne(c,winner,name))saved++;
                if(burst)for(File frame:valid)if(!frame.equals(winner)){
                    int slot=Integer.parseInt(frame.getName().split("[.]")[0])+1;
                    if(recoverOne(c,frame,name+"_Frame"+slot))saved++;
                }
                if(valid.size()!=frames.length){pending++;continue;}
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
