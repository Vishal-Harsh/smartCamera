package in.smartcamera.photo;

import android.graphics.*;
import android.net.Uri;
import android.content.ContentResolver;
import java.io.*;
import java.util.List;

final class Stack {
    static Bitmap load(File f,int limit)throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(d,info,s)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(), h=info.getSize().getHeight();
            double factor=Math.min(1,(double)limit/Math.max(w,h));
            d.setTargetSize(Math.max(1,(int)(w*factor)),Math.max(1,(int)(h*factor)));
        });
    }
    static int[] pixels(Bitmap b) {
        int w=b.getWidth(),h=b.getHeight();
        int[] a=new int[w*h];
        b.getPixels(a,0,w,0,0,w,h);
        return a;
    }
    static int pick(List<File> files){
        int index=0;
        double best=-Double.MAX_VALUE;
        for(int i=0;i<files.size();i++){
            try {
                Bitmap b=load(files.get(i),768);
                try {
                    double score=Burst.score(pixels(b),b.getWidth(),b.getHeight());
                    if(score>best){index=i;best=score;}
                }finally{b.recycle();}
            }catch(IOException|RuntimeException ignored){}
        }
        return index;
    }
    static Uri merge(ContentResolver resolver,List<File> files,File winner,String name,float[] matrix,boolean hdr)throws IOException{
        return merge(resolver,files,winner,name,matrix,hdr,false);
    }
    static Uri merge(ContentResolver resolver,List<File> files,File winner,String name,float[] matrix,boolean hdr,boolean night)throws IOException{
        int limit=night?1600:2048;
        Bitmap b=load(winner,limit);
        int w=b.getWidth(),h=b.getHeight();
        int[] a;
        try {a=pixels(b);}finally{b.recycle();}
        int[] reference=hdr?a.clone():a;
        byte[] counts=hdr?null:new byte[a.length];
        int used=0;
        for(File f:files)if(!f.equals(winner)){
            Bitmap next=load(f,limit);
            try{
                if(next.getWidth()!=w||next.getHeight()!=h){if(hdr)return null;continue;}
                if(hdr){
                    int accepted=Burst.exposure(reference,a,pixels(next),w,h,f.equals(files.get(1)));
                    if(accepted<w*h/3)return null;
                    used+=accepted;
                }else used+=Burst.combine(a,pixels(next),w,h,counts);
            }finally{next.recycle();}
        }
        if(used<a.length/3)return null;
        if(night){
            int reliable=0;
            for(byte count:counts)if(count>=2)reliable++;
            if(reliable<a.length/3)return null;
            Burst.liftNight(a,counts);
        }
        Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        File tmp=new File(winner.getParentFile(),name+"_clean.jpg");
        try{
            out.setPixels(a,0,w,0,0,w,h);
            if(matrix!=null){
                Paint paint=new Paint();
                paint.setColorFilter(new ColorMatrixColorFilter(matrix));
                new Canvas(out).drawBitmap(a,0,w,0f,0f,w,h,false,paint);
            }
            try(FileOutputStream stream=new FileOutputStream(tmp)){
                if(!out.compress(Bitmap.CompressFormat.JPEG,95,stream))throw new IOException();
            }
            return Photos.publish(resolver,tmp,name+(hdr?"_HDR":night?"_Night":"_Clean"),null);
        }finally{tmp.delete();out.recycle();}
    }
}