package in.smartcamera.photo;

import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;
import java.nio.file.Files;

final class Photos {
    static Uri publish(ContentResolver resolver, File file, String name, float[] matrix) throws IOException {
        return publish(resolver,file,name,matrix,95);
    }
    static Uri publish(ContentResolver resolver, File file, String name, float[] matrix, int quality) throws IOException {
        if(!file.isFile()||file.length()==0)throw new IOException("Missing image data");
        boolean dng=file.getName().endsWith(".dng");
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, name+(dng?".dng":".jpg"));
        v.put(MediaStore.Images.Media.MIME_TYPE,dng?"image/x-adobe-dng":"image/jpeg");
        v.put(MediaStore.Images.Media.RELATIVE_PATH,"DCIM/smartCamera");
        v.put(MediaStore.Images.Media.IS_PENDING,1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,v);
        if (uri==null) throw new IOException("MediaStore unavailable");
        boolean done=false;
        try {
            var fd=resolver.openFileDescriptor(uri,"w");
            if(fd==null)throw new IOException("No destination");
            try(var out=new android.os.ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                if(matrix==null){
                    long copied=Files.copy(file.toPath(),out);
                    if(copied!=file.length())throw new IOException("Incomplete image");
                }else render(file,out,matrix,quality);
                out.flush();out.getFD().sync();
            }
            if(matrix==null)try(var check=resolver.openFileDescriptor(uri,"r")){
                if(check==null||check.getStatSize()!=file.length())throw new IOException("Incomplete stored image");
            }
            v.clear();
            v.put(MediaStore.Images.Media.IS_PENDING,0);
            if (resolver.update(uri,v,null,null)!=1) throw new IOException("Publish failed");
            done=true;
            return uri;
        } finally {
            if (!done) resolver.delete(uri,null,null);
        }
    }

    private static void render(File f, OutputStream out, float[] matrix, int quality) throws IOException {
        Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(decoder,info,src)->{
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setMutableRequired(true);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(), h=info.getSize().getHeight();
            double scale=Math.min(1,Math.sqrt(12000000.0/w/h));
            decoder.setTargetSize((int)(w*scale),(int)(h*scale));
        });
        try {
            Canvas canvas = new Canvas(b);
            Paint p = new Paint();
            p.setColorFilter(new ColorMatrixColorFilter(matrix));
            // Use a strip instead of allocating a second full-size bitmap.
            Bitmap strip=Bitmap.createBitmap(b.getWidth(),128,Bitmap.Config.ARGB_8888);
            try {
                Canvas temp=new Canvas(strip);
                for(int y=0;y<b.getHeight();y+=128) {
                    temp.drawBitmap(b,0,-y,null);
                    canvas.drawBitmap(strip,0,y,p);
                }
            } finally { strip.recycle(); }
            if (!b.compress(Bitmap.CompressFormat.JPEG,quality,out)) throw new IOException("Encode failed");
        } finally { b.recycle(); }
    }
}
