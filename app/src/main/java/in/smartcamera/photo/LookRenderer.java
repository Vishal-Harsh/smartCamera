package in.smartcamera.photo;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.util.function.BooleanSupplier;

/** Full-resolution grading with at most a small context image for optical effects. */
final class LookRenderer {
    private static final class ContextImage {
        final int w,h;final int[] image,soft;final int[] glow;
        ContextImage(Bitmap source,int type){
            double scale=Math.min(1,720.0/Math.max(source.getWidth(),source.getHeight()));
            w=Math.max(1,(int)(source.getWidth()*scale));h=Math.max(1,(int)(source.getHeight()*scale));
            Bitmap small=Bitmap.createScaledBitmap(source,w,h,true);
            image=new int[w*h];
            try{small.getPixels(image,0,w,0,0,w,h);}finally{if(small!=source)small.recycle();}
            soft=blur(image,w,h,Math.max(1,Math.min(w,h)/135));
            if(type==PhotoLooks.DIFFUSE||type==PhotoLooks.STREAK){
                int[] bright=new int[w*h];
                for(int i=0;i<bright.length;i++){
                    int p=image[i];float strength=PhotoLooks.clamp((PhotoLooks.lum(p)-130)/125,0,1);
                    bright[i]=PhotoLooks.pack(PhotoLooks.r(p)*strength,PhotoLooks.g(p)*strength,PhotoLooks.b(p)*strength);
                }
                glow=blur(blur(bright,w,h,Math.max(2,Math.min(w,h)/32)),w,h,Math.max(2,Math.min(w,h)/42));
            }else glow=null;
        }
        int sample(int[] pixels,float x,float y){return Detail.sample(pixels,w,h,x,y);}
    }
    private static int[] blur(int[] src,int w,int h,int radius){
        int[] a=new int[src.length],b=new int[src.length];
        for(int pass=0;pass<2;pass++){
            int[] input=pass==0?src:a,output=pass==0?a:b;
            int outer=pass==0?h:w,inner=pass==0?w:h,step=pass==0?1:w;
            for(int j=0;j<outer;j++){
                int base=pass==0?j*w:j,r=0,g=0,bl=0;
                for(int k=-radius;k<=radius;k++){int p=input[base+Detail.clamp(k,0,inner-1)*step];r+=PhotoLooks.r(p);g+=PhotoLooks.g(p);bl+=PhotoLooks.b(p);}
                int n=radius*2+1;
                for(int i=0;i<inner;i++){
                    output[base+i*step]=PhotoLooks.pack(r/(float)n,g/(float)n,bl/(float)n);
                    int low=input[base+Detail.clamp(i-radius,0,inner-1)*step],high=input[base+Detail.clamp(i+radius+1,0,inner-1)*step];
                    r+=PhotoLooks.r(high)-PhotoLooks.r(low);g+=PhotoLooks.g(high)-PhotoLooks.g(low);bl+=PhotoLooks.b(high)-PhotoLooks.b(low);
                }
            }
        }
        return b;
    }
    private static int stylize(int p,int x,int y,int w,int h,PhotoLooks.Selection s,ContextImage ctx){
        int type=s.profile.spatial;
        float sx=(x+.5f)*ctx.w/w-.5f,sy=(y+.5f)*ctx.h/h-.5f;
        float dx=(x+.5f)/w-.5f,dy=(y+.5f)/h-.5f;
        int smooth=ctx.sample(ctx.soft,sx,sy),q=p;
        if(type==PhotoLooks.DIFFUSE){
            // The source remains sharp under a gentle optical wash; highlights spread spatially.
            q=PhotoLooks.blend(p,smooth,s.profile.softness);
            int halo=ctx.sample(ctx.glow,sx,sy);
            float headroom=1-Math.max(PhotoLooks.r(q),Math.max(PhotoLooks.g(q),PhotoLooks.b(q)))/255f;
            float amount=s.profile.glow*(PhotoLooks.priority(s.index)?headroom*headroom:1);
            q=PhotoLooks.pack(PhotoLooks.r(q)+PhotoLooks.r(halo)*amount,
                PhotoLooks.g(q)+PhotoLooks.g(halo)*amount*.90f,PhotoLooks.b(q)+PhotoLooks.b(halo)*amount*.79f);
        }else if(type==PhotoLooks.STREAK||type==PhotoLooks.MONITOR){
            float radial=PhotoLooks.clamp((dx*dx+dy*dy)*3.8f,0,1);
            float strength=s.profile.softness*radial;
            float distance=Math.max(1,Math.min(ctx.w,ctx.h)*.045f)*radial;
            int a=ctx.sample(ctx.image,sx-distance,sy-distance*.65f);
            int b=ctx.sample(ctx.image,sx+distance*.7f,sy+distance*.45f);
            q=PhotoLooks.blend(p,PhotoLooks.blend(a,b,.5f),strength);
            if(ctx.glow!=null){
                int halo=ctx.sample(ctx.glow,sx,sy);
                q=PhotoLooks.pack(PhotoLooks.r(q)+PhotoLooks.r(halo)*s.profile.glow,PhotoLooks.g(q)+PhotoLooks.g(halo)*s.profile.glow,PhotoLooks.b(q)+PhotoLooks.b(halo)*s.profile.glow*.6f);
            }
        }else if(type==PhotoLooks.INK||type==PhotoLooks.SKETCH){
            float edge=Math.abs(PhotoLooks.lum(ctx.sample(ctx.image,sx+1.4f,sy))-PhotoLooks.lum(ctx.sample(ctx.image,sx-1.4f,sy)))+
                Math.abs(PhotoLooks.lum(ctx.sample(ctx.image,sx,sy+1.4f))-PhotoLooks.lum(ctx.sample(ctx.image,sx,sy-1.4f)));
            q=PhotoLooks.color(PhotoLooks.blend(p,smooth,s.profile.softness),s);
            if(type==PhotoLooks.INK){
                float contour=PhotoLooks.clamp((edge-13)/50,0,.80f);
                int flat=PhotoLooks.pack(Math.round(PhotoLooks.r(q)/42f)*42,Math.round(PhotoLooks.g(q)/42f)*42,Math.round(PhotoLooks.b(q)/42f)*42);
                q=PhotoLooks.blend(flat,0xff131923,contour);
            }else{
                int paper=0xffeee4cf;
                float contour=PhotoLooks.clamp((edge-7)/52,0,.72f);
                q=PhotoLooks.blend(PhotoLooks.blend(q,paper,.26f),0xff40372d,contour);
                float border=Math.max(Math.abs(dx),Math.abs(dy));
                float rag=PhotoLooks.noise(x/Math.max(1,w/160),y/Math.max(1,h/160))*.035f;
                q=PhotoLooks.blend(q,paper,PhotoLooks.clamp((border-.43f-rag)*20,0,1));
            }
            return PhotoLooks.finish(p,q,x,y,w,h,s);
        }
        return PhotoLooks.finish(p,PhotoLooks.color(q,s),x,y,w,h,s);
    }
    static boolean apply(Bitmap bitmap,PhotoLooks.Selection grade,BooleanSupplier cancelled){
        if(grade==null)return true;
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        ContextImage ctx=grade.profile.spatial==PhotoLooks.NONE?null:new ContextImage(bitmap,grade.profile.spatial);
        int[] row=new int[w];
        for(int y=0;y<h;y++){
            if(y%32==0&&cancelled.getAsBoolean())return false;
            bitmap.getPixels(row,0,w,0,y,w,1);
            for(int x=0;x<w;x++)row[x]=ctx==null?PhotoLooks.tone(row[x],x,y,w,h,grade):stylize(row[x],x,y,w,h,grade,ctx);
            bitmap.setPixels(row,0,w,0,y,w,1);
        }
        if(grade.profile.spatial==PhotoLooks.MONITOR)monitor(bitmap,grade.strength);
        return true;
    }
    // Decorative original editorial frame; does not detect or identify people.
    private static void monitor(Bitmap bitmap,float strength){
        Canvas c=new Canvas(bitmap);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);int w=bitmap.getWidth(),h=bitmap.getHeight();
        float unit=Math.min(w,h),m=unit*.055f,len=unit*.085f;p.setColor(Color.WHITE);p.setAlpha(Math.round(215*strength));p.setStrokeWidth(Math.max(1,unit*.002f));
        for(int i=0;i<4;i++){float x=(i&1)==0?m:w-m,y=(i&2)==0?m:h-m;
            c.drawLine(x,y,x+((i&1)==0?len:-len),y,p);c.drawLine(x,y,x,y+((i&2)==0?len:-len),p);}
        p.setTypeface(Typeface.MONOSPACE);p.setTextSize(unit*.025f);
        c.drawText("STREET / FRAME",m+len*.2f,m+len*.55f,p);
        p.setTextAlign(Paint.Align.RIGHT);c.drawText("REC  •  STILL",w-m-len*.2f,h-m-len*.2f,p);
    }
    static Uri publish(Context c,File original,String name,PhotoLooks.Selection grade)throws IOException{
        long available=Math.max(0,Enhancer.freeHeap()-24L*1024*1024);
        int pixels=(int)Math.min(36000000,available/6);
        if(pixels<200000)throw new IOException("Insufficient memory for look");
        Bitmap bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(original),(d,info,s)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);d.setMutableRequired(true);
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double scale=Math.min(1,Math.sqrt((double)pixels/w/h));
            d.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
        });
        File tmp=null;
        try{
            apply(bitmap,grade,()->false);
            tmp=File.createTempFile("look-",".jpg",original.getParentFile());
            try(OutputStream out=new FileOutputStream(tmp)){
                if(!bitmap.compress(Bitmap.CompressFormat.JPEG,98,out))throw new IOException("Look encode failed");
            }
            return Photos.publish(c.getContentResolver(),tmp,name,null);
        }finally{bitmap.recycle();if(tmp!=null)tmp.delete();}
    }
}
