package in.smartcamera.photo;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore.Images.Media;
import java.io.*;

/** Fail just this test's private insert, without filling or changing device storage. */
public final class StorageCheck extends ContentProvider {
    private final Uri pending=ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI,1234);
    private boolean reserved,rolledBack;
    public boolean onCreate(){return true;}
    public String getType(Uri uri){return "image/jpeg";}
    public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    public Uri insert(Uri uri,ContentValues values){
        if(!uri.equals(Media.EXTERNAL_CONTENT_URI)||values.getAsInteger(Media.IS_PENDING)!=1)throw new AssertionError("Non-pending file");
        reserved=true;return pending;
    }
    public int update(Uri uri,ContentValues values,String s,String[] a){throw new AssertionError("Published a failed write");}
    public int delete(Uri uri,String s,String[] a){
        if(!reserved||!pending.equals(uri))throw new AssertionError("Attempted cleanup of wrong row");
        rolledBack=true;return 1;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        throw new FileNotFoundException("Simulated ENOSPC");
    }
    static void verify(Context c,File frame)throws IOException{
        byte[] original=java.nio.file.Files.readAllBytes(frame.toPath());
        StorageCheck failed=new StorageCheck();
        failed.attachInfo(c,null);
        try{
            Photos.publish(ContentResolver.wrap(failed),frame,"StorageTest",null);
            throw new AssertionError("Write unexpectedly succeeded");
        }catch(FileNotFoundException expected){
            if(!failed.rolledBack||!java.util.Arrays.equals(original,java.nio.file.Files.readAllBytes(frame.toPath())))
                throw new AssertionError("Lost staged original");
        }
    }
}
