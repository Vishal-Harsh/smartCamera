package in.smartcamera.photo;

import android.content.Context;
import android.graphics.*;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** The anchor JPEG is decoded directly at export resolution, never through the alignment thumbnail. */
final class HighResPhoto {
    static Enhancer.Result run(Context ctx,List<File> files,File winner,String name,PhotoLooks.Selection grade,
            boolean model,boolean restore,BooleanSupplier constrained)throws IOException{
        if(constrained.getAsBoolean())return null;
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(winner.getPath(),bounds);
        long nativePixels=(long)bounds.outWidth*bounds.outHeight;
        if(nativePixels<=0)throw new IOException("Invalid JPEG");
        // Keep full-resolution input arrays for small sensors. For larger captures,
        // align at a bounded resolution and decode the original separately for export.
        long allowance=Math.max(0,Enhancer.freeHeap()-44L*1024*1024);
        boolean nativeFusion=files.size()>1&&nativePixels<=4000000&&nativePixels*(files.size()==2?23:27)<allowance;
        int work=nativeFusion?(int)nativePixels:(int)Math.min(Math.min(nativePixels,files.size()>1?1800000:640000),Math.max(160000,allowance/40));
        Bitmap thumb=Enhancer.load(winner,work);
        int w=thumb.getWidth(),h=thumb.getHeight();
        int[] anchor;
        SceneVision.Scene scene;
        try{
            anchor=Stack.pixels(thumb);
            if(model&&!constrained.getAsBoolean()){
                Bitmap small=SceneVision.thumbnail(anchor,w,h,480);
                try{scene=SceneVision.classify(small,anchor,true);}finally{small.recycle();}
            }else scene=SceneVision.OFF;
        }finally{thumb.recycle();}
        boolean soft=Advisor.soft(anchor,w,h);
        Detail.Frame base=new Detail.Frame(anchor,w,h,new Detail.Shift(0,0,0));
        List<Detail.Frame> frames=new ArrayList<>();
        for(File file:files){
            if(file.equals(winner)||frames.size()>=2||constrained.getAsBoolean())continue;
            Bitmap other=Enhancer.load(file,work);
            try{
                if(other.getWidth()!=w||other.getHeight()!=h)continue;
                int[] pixels=Stack.pixels(other);
                Detail.Shift shift=Enhancer.align(anchor,pixels,w,h,false);
                if(shift!=null)frames.add(new Detail.Frame(pixels,w,h,shift));
            }finally{other.recycle();}
        }
        // Match quiet patches without replacing the full-resolution anchor texture.
        int[] fused=null;
        int aligned=frames.size();
        List<Detail.Frame> samples=new ArrayList<>();
        if(nativeFusion)for(var frame:frames)if(Detail.independent(frame.shift()))samples.add(frame);
        if(aligned>0&&samples.isEmpty()){
            fused=new int[anchor.length];

            for(int y=0;y<h;y++){
                if(y%64==0&&constrained.getAsBoolean())return null;
                for(int x=0;x<w;x++){
                    int i=y*w+x,p=anchor[i],count=1;
                    int q=p;
                    for(Detail.Frame frame:frames){
                        float xx=x+frame.shift().x(),yy=y+frame.shift().y();
                        if(xx<0||yy<0||xx>=w-1||yy>=h-1)continue;
                        int candidate=Detail.sample(frame.pixels(),w,h,xx,yy);
                        if(Math.abs(Burst.y(candidate)-Burst.y(p))<=14&&Math.abs(Detail.channel(candidate,16)-Detail.channel(p,16))<23&&Math.abs(Detail.channel(candidate,0)-Detail.channel(p,0))<23)
                            q=Detail.blend(q,candidate,1f/(++count));
                    }
                    fused[i]=PhotoLooks.pack(128+Detail.channel(q,16)-Detail.channel(p,16),128+Detail.channel(q,8)-Detail.channel(p,8),128+Detail.channel(q,0)-Detail.channel(p,0));
                }
            }
        }
        frames.clear();
        if(constrained.getAsBoolean())return null;
        long available=Math.max(0,Enhancer.freeHeap()-36L*1024*1024);
        long target=Math.min(24000000L,Detail.targetPixels(nativePixels,available));
        if(target<Math.min(nativePixels,200000))return null;
        // Never use a small decoded alignment image for a high-resolution output.
        Bitmap out=ImageDecoder.decodeBitmap(ImageDecoder.createSource(winner),(d,info,src)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);d.setMutableRequired(true);
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int sw=info.getSize().getWidth(),sh=info.getSize().getHeight();
            double scale=Math.sqrt((double)target/sw/sh);
            d.setTargetSize(Math.max(1,(int)(sw*scale)),Math.max(1,(int)(sh*scale)));
        });
        File tmp=null;
        try{
            int ow=out.getWidth(),oh=out.getHeight();
            boolean spatial=grade!=null&&grade.profile.spatial!=PhotoLooks.NONE;
            int radius=Math.max(2,(int)Math.round(Math.sqrt((double)ow*oh/nativePixels)*2));
            int[][] rows=new int[2*radius+1][ow];int[] result=new int[ow];
            for(int j=-radius;j<=radius;j++)out.getPixels(rows[j+radius],0,ow,0,Math.max(0,Math.min(oh-1,j)),ow,1);
            for(int y=0;y<oh;y++){
                if(y%64==0&&constrained.getAsBoolean())return null;
                int[] center=rows[radius];
                float sy=(y+.5f)*h/oh-.5f;int fy=Detail.clamp(Math.round(sy),0,h-1);
                for(int x=0;x<ow;x++){
                    int p=center[x];
                    if(!samples.isEmpty()){
                        float sx=(x+.5f)*w/ow-.5f;
                        int prior=Detail.sample(anchor,w,h,sx,sy);
                        int backProjected=Detail.reconstruct(base,samples,sx,sy);
                        p=Detail.blend(p,backProjected,Math.abs(Burst.y(prior)-Burst.y(p))<=10?.85f:0);
                    }
                    p=Detail.restoreDetail(p,center[Math.max(0,x-1)],center[Math.min(ow-1,x+1)],rows[radius-1][x],rows[radius+1][x],
                        center[Math.max(0,x-radius)],center[Math.min(ow-1,x+radius)],rows[0][x],rows[2*radius][x],restore);
                    if(fused!=null){
                        float sx=(x+.5f)*w/ow-.5f;
                        int i=fy*w+Detail.clamp(Math.round(sx),0,w-1);
                        p=Detail.fusionCorrection(p,anchor[i],Detail.sample(fused,w,h,sx,sy));
                    }
                    // Distinct clarity without harsh saturation or blown highlights.
                    // A selected look owns colour. A second contrast curve here made the saved file diverge.
                    if(grade==null&&model)p=Detail.tone(p,scene.shadows(),scene.contrast(),scene.saturation());
                    result[x]=spatial||grade==null?p:PhotoLooks.tone(p,x,y,ow,oh,grade);
                }
                out.setPixels(result,0,ow,0,y,ow,1);
                int[] reuse=rows[0];System.arraycopy(rows,1,rows,0,rows.length-1);rows[rows.length-1]=reuse;
                // At bottom duplicate the untouched last scanline, not an already processed row.
                int next=y+radius+1;
                if(next<oh)out.getPixels(reuse,0,ow,0,next,ow,1);
                else System.arraycopy(rows[rows.length-2],0,reuse,0,ow);
            }
            if(spatial&&!LookRenderer.apply(out,grade,constrained))return null;
            tmp=File.createTempFile("hires-",".jpg",winner.getParentFile());
            try(OutputStream stream=new FileOutputStream(tmp)){if(!out.compress(Bitmap.CompressFormat.JPEG,98,stream))throw new IOException("JPEG encode");}
            var uri=Photos.publish(ctx.getContentResolver(),tmp,name+(grade!=null?"_Look":"_SR"),null);
            String method=!samples.isEmpty()?"Subpixel":aligned>0?"Denoise":"Single";
            String label=String.format(Locale.US,"%s %d/%d · %.1f → %.1f MP",method,aligned+1,files.size(),nativePixels/1e6,ow*oh/1e6);
            if(target<Math.round(nativePixels*2.25))label+=" · size limited";
            if(soft)label+=" · Possible blur";
            if(model)label+=" · "+scene.name();
            return new Enhancer.Result(uri,label,ow,oh,aligned);
        }finally{out.recycle();if(tmp!=null)tmp.delete();}
    }
}
