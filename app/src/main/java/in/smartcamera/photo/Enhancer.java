package in.smartcamera.photo;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Still-only processing. One bounded job, one full output bitmap, reusable scanline. */
final class Enhancer {
    static final int PHOTO=0,NIGHT=1,HDR=2,PORTRAIT=3,GLASS=4,FOCUS=5,ASTRO=6;
    static final class Result{final Uri uri;final String label;final int w;final int h;final int aligned;Result(Uri uri, String label, int w, int h, int aligned){this.uri=uri;this.label=label;this.w=w;this.h=h;this.aligned=aligned;}Uri uri(){return uri;}String label(){return label;}int w(){return w;}int h(){return h;}int aligned(){return aligned;}}
    static long freeHeap(){Runtime r=Runtime.getRuntime();return r.maxMemory()-r.totalMemory()+r.freeMemory();}
    static Bitmap load(File f,int maxPixels)throws IOException{
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(d,info,s)->{
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double ratio=Math.min(1,Math.sqrt((double)maxPixels/w/h));
            d.setTargetSize(Math.max(1,(int)(w*ratio)),Math.max(1,(int)(h*ratio)));
        });
    }
    static int[] thumbnail(int[] pixels,int w,int h,int dw,int dh){
        int[] out=new int[dw*dh];
        for(int y=0;y<dh;y++)for(int x=0;x<dw;x++)out[y*dw+x]=Detail.sample(pixels,w,h,(x+.5f)*w/dw-.5f,(y+.5f)*h/dh-.5f);
        return out;
    }
    static int[] background(int[] pixels,int w,int h,int bw,int bh,SceneVision.Mask mask){
        // Average the background only to avoid dragging face colours into the blur.
        int[] grid=new int[bw*bh];
        for(int j=0;j<bh;j++)for(int i=0;i<bw;i++){
            int r=0,g=0,b=0,n=0;
            for(int y=j*h/bh;y<(j+1)*h/bh;y+=2)for(int x=i*w/bw;x<(i+1)*w/bw;x+=2){
                if(mask.at(x,y,w,h)>.32f)continue;
                int p=pixels[y*w+x];r+=PhotoLooks.r(p);g+=PhotoLooks.g(p);b+=PhotoLooks.b(p);n++;
            }
            if(n>0)grid[j*bw+i]=PhotoLooks.pack(r/n,g/n,b/n);
        }
        int[] out=new int[grid.length];
        for(int j=0;j<bh;j++)for(int i=0;i<bw;i++){
            int r=0,g=0,b=0,n=0;
            for(int y=Math.max(0,j-1);y<=Math.min(bh-1,j+1);y++)for(int x=Math.max(0,i-1);x<=Math.min(bw-1,i+1);x++){
                int p=grid[y*bw+x];if(p==0)continue;
                r+=PhotoLooks.r(p);g+=PhotoLooks.g(p);b+=PhotoLooks.b(p);n++;
            }
            out[j*bw+i]=n>0?PhotoLooks.pack(r/n,g/n,b/n):pixels[j*h/bh*w+i*w/bw];
        }
        return out;
    }
    static Detail.Shift align(int[] base,int[] other,int w,int h,boolean astro){
        double ratio=Math.min(1,640.0/Math.max(w,h));int sw=Math.max(1,(int)(w*ratio)),sh=Math.max(1,(int)(h*ratio));
        int[] a=thumbnail(base,w,h,sw,sh),b=thumbnail(other,w,h,sw,sh);
        Detail.Shift seed=astro?Detail.stars(a,b,sw,sh):null;
        if(seed==null){
            int[] xy=Burst.align(a,b,sw,sh);
            if(xy!=null)seed=new Detail.Shift(xy[0],xy[1],xy[2]);
        }
        if(seed==null)return null;
        Detail.Shift refined=Detail.refine(base,other,w,h,seed.x()*w/sw,seed.y()*h/sh);
        if(astro&&refined==null){
            // Only trust a genuine star constellation. A fallback texture seed is insufficient.
            var verified=Detail.stars(a,b,sw,sh);
            if(verified!=null&&verified.error()<1.5f)return new Detail.Shift(verified.x()*w/sw,verified.y()*h/sh,verified.error());
        }
        return refined;
    }
    static Result run(Context ctx,List<File> files,File winner,String name,int mode,PhotoLooks.Selection grade,
                      boolean sceneModel,boolean deblur,BooleanSupplier constrained)throws IOException{
        return run(ctx,files,winner,name,mode,grade,sceneModel,deblur,constrained,2);
    }
    static Result run(Context ctx,List<File> files,File winner,String name,int mode,PhotoLooks.Selection grade,
                      boolean sceneModel,boolean deblur,BooleanSupplier constrained,int blurLevel)throws IOException{
        if(mode==PHOTO)return HighResPhoto.run(ctx,files,winner,name,grade,sceneModel,deblur,constrained);
        if(constrained.getAsBoolean())return null;
        long budget=Math.min(196L*1024*1024,Math.max(0,freeHeap()-28L*1024*1024));
        if(budget<18L*1024*1024)return null;
        // Work cap reflects the peak of input arrays, alignment and output bitmap together.
        boolean series=files.size()>1;
        int work=(int)Math.min(mode==HDR?3000000:16000000,budget/(series?(mode==HDR?32:mode==NIGHT?29:24):13));
        work=Math.max(300000,work);
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(winner.getPath(),bounds);
        long original=(long)bounds.outWidth*bounds.outHeight;
        Bitmap b=load(winner,work);int w=b.getWidth(),h=b.getHeight();
        int[] anchor;try{anchor=Stack.pixels(b);}finally{b.recycle();}
        Detail.Frame base=new Detail.Frame(anchor,w,h,new Detail.Shift(0,0,0));
        List<Detail.Frame> registered=new ArrayList<>();
        int aligned=0;String effect="";int[] hdrReference=null;
        if(mode==HDR&&files.size()>=2){
            int[] ref=anchor.clone();hdrReference=ref;
            for(int i=1;i<Math.min(3,files.size());i++){
                Bitmap other=load(files.get(i),work);
                try{
                    if(other.getWidth()!=w||other.getHeight()!=h)continue;
                    int[] trial=anchor.clone();
                    if(Burst.exposure(ref,trial,Stack.pixels(other),w,h,i==1)>anchor.length/3){
                        System.arraycopy(trial,0,anchor,0,anchor.length);aligned++;
                    }
                }finally{other.recycle();}
            }
            if(aligned==0){System.arraycopy(ref,0,anchor,0,anchor.length);effect="HDR tone fallback";}
            else effect=aligned==1?"HDR partial":"HDR";
        }else if(series){
            for(File file:files){
                if(file.equals(winner)||registered.size()>=(mode==NIGHT?4:mode==ASTRO?3:2)||constrained.getAsBoolean())continue;
                Bitmap other=load(file,work);
                try{
                    if(other.getWidth()!=w||other.getHeight()!=h)continue;
                    int[] candidate=Stack.pixels(other);
                    Detail.Shift shift=align(anchor,candidate,w,h,mode==ASTRO);
                    if(shift==null)continue;
                    if((mode==FOCUS||mode==ASTRO)&&Math.hypot(shift.x(),shift.y())>Math.min(w,h)*.035)continue;
                    registered.add(new Detail.Frame(candidate,w,h,shift));aligned++;
                }finally{other.recycle();}
                if(freeHeap()<32L*1024*1024)break;
            }
        }
        if((mode==FOCUS||mode==ASTRO)&&aligned==0)return null;
        Detail.Motion motion=deblur?Detail.estimateMotion(base,registered):null;
        if(mode==NIGHT||mode==ASTRO){
            byte[] count=new byte[anchor.length];
            for(Detail.Frame f:registered){
                int dx=Math.round(f.shift().x()),dy=Math.round(f.shift().y());
                for(int y=Math.max(0,-dy);y<Math.min(h,h-dy);y++)for(int x=Math.max(0,-dx);x<Math.min(w,w-dx);x++){
                    int i=y*w+x,p=anchor[i],q=Detail.sample(f.pixels(),w,h,x+f.shift().x(),y+f.shift().y());
                    if(!Burst.stationary(p,q))continue;
                    int k=count[i]+1;anchor[i]=Detail.blend(p,q,1f/(k+1));count[i]++;
                }
            }
            if(aligned>0){if(mode==NIGHT)Burst.liftNight(anchor,count);effect=mode==ASTRO?"Astro stack":"Night stack";}
            else effect=mode==ASTRO?"Astro single":"Night single";
            registered.clear();
        }
        if(aligned==0&&(mode==NIGHT||mode==HDR)){
            if(mode==HDR)effect="HDR tone fallback";
            for(int i=0;i<anchor.length;i++)anchor[i]=Burst.recoverTone(anchor[i],mode==NIGHT);
        }
        if(mode==FOCUS){
            int[] fused=anchor.clone();
            for(int y=2;y<h-2;y++)for(int x=2;x<w-2;x++){
                int i=y*w+x;float best=Detail.focusEnergy(anchor,w,h,x,y);
                for(Detail.Frame f:registered){
                    int nx=Math.round(x+f.shift().x()),ny=Math.round(y+f.shift().y());
                    float score=Detail.focusEnergy(f.pixels(),w,h,nx,ny);
                    if(score>best+20){int q=Detail.focusPixel(base,f,x,y);if(q!=anchor[i]){fused[i]=q;best=score;}}
                }
            }
            System.arraycopy(fused,0,anchor,0,anchor.length);registered.clear();effect=aligned>0?"Focus stack":"Focus single";
        }
        if(mode==GLASS){
            if(registered.size()>=2){
                Detail.Frame f=registered.get(0),g=registered.get(1);int[] samples=new int[2];
                for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){
                    float fx=x+f.shift().x(),fy=y+f.shift().y(),gx=x+g.shift().x(),gy=y+g.shift().y();
                    if(fx<0||fy<0||gx<0||gy<0||fx>=w-1||fy>=h-1||gx>=w-1||gy>=h-1)continue;
                    samples[0]=Detail.sample(f.pixels(),w,h,fx,fy);samples[1]=Detail.sample(g.pixels(),w,h,gx,gy);
                    anchor[y*w+x]=Detail.reflectionPixel(anchor[y*w+x],samples);
                }
                effect="Glass recovery";
            }else effect="Glass single";
            registered.clear();
        }
        registered.removeIf(f->!Detail.independent(f.shift()));
        if(registered.size()>2)registered.subList(2,registered.size()).clear();
        SceneVision.Scene scene=SceneVision.OFF;SceneVision.Mask mask=null;List<SceneVision.Face> faces=List.of();
        if(sceneModel||mode==PORTRAIT||mode==HDR){
            Bitmap thumb=SceneVision.thumbnail(anchor,w,h,480);
            try{
                scene=SceneVision.classify(thumb,anchor,sceneModel&&!constrained.getAsBoolean());
                if(mode==PORTRAIT&&!constrained.getAsBoolean())mask=SceneVision.person(thumb);
                if(mode==HDR&&aligned>0)faces=SceneVision.faces(thumb,w,h);
            }finally{thumb.recycle();}
        }
        int[] blur=null;int bw=0,bh=0;
        if(mode==PORTRAIT&&mask!=null){
            int cell=Math.max(3,Math.min(w,h)*(blurLevel*4+3)/1000);
            bw=Math.max(8,w/cell);bh=Math.max(8,h/cell);
            blur=background(anchor,w,h,bw,bh,mask);
            effect="Portrait";
        }else if(mode==PORTRAIT)return null;
        if(constrained.getAsBoolean())return null;
        // Leave a safety reserve for the JPEG encoder and avoid a second full-sized bitmap.
        boolean fast=registered.isEmpty()&&mask==null&&faces.isEmpty();
        long temporary=fast?(long)w*h*4:0;
        long remaining=Math.max(0,freeHeap()-24L*1024*1024-temporary);
        long maxOut=Math.min(24000000L,Math.min(budget/6,remaining/5));
        if(maxOut<(long)w*h)return null;
        double scale=Math.min(2,Math.sqrt((double)maxOut/w/h));
        // Favor 1.5x or higher when memory permits; no claim of extra sensor detail for single frames.
        int ow=Math.max(w,(int)Math.floor(w*scale)),oh=Math.max(h,(int)Math.floor(h*scale));
        Bitmap out=Bitmap.createBitmap(ow,oh,Bitmap.Config.ARGB_8888);
        int[] row=new int[fast?w:ow];
        File tmp=File.createTempFile("enhanced-",".jpg",winner.getParentFile());
        try{
            if(fast){
                // Native Canvas resampling is cheaper than evaluating every output pixel in Java.
                // Apply adaptive tone and restoration at input resolution, then upsample once.
                Bitmap prepared=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                try{
                    for(int y=0;y<h;y++){
                        if(y%64==0&&constrained.getAsBoolean())return null;
                        for(int x=0;x<w;x++){
                            int i=y*w+x,p=anchor[i];
                            if(deblur&&x>0&&x<w-1&&y>0&&y<h-1)p=motion!=null?Detail.restoreMotion(p,anchor,w,h,x,y,motion):Detail.sharpen(p,anchor[i-1],anchor[i+1],anchor[i-w],anchor[i+w],.24f);
                            row[x]=Detail.tone(p,scene.shadows(),scene.contrast(),scene.saturation());
                        }
                        prepared.setPixels(row,0,w,0,y,w,1);
                    }
                    Paint filter=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.DITHER_FLAG);
                    new Canvas(out).drawBitmap(prepared,null,new Rect(0,0,ow,oh),filter);
                }finally{prepared.recycle();}
            }else for(int y=0;y<oh;y++){
                if(y%64==0&&constrained.getAsBoolean())return null;
                float sy=(y+.5f)*h/oh-.5f;
                for(int x=0;x<ow;x++){
                    float sx=(x+.5f)*w/ow-.5f;
                    int p=Detail.reconstruct(base,registered,sx,sy);
                    int ix=Detail.clamp(Math.round(sx),0,w-1),iy=Detail.clamp(Math.round(sy),0,h-1),i=iy*w+ix;
                    if(deblur&&ix>0&&ix<w-1&&iy>0&&iy<h-1)p=motion!=null?Detail.restoreMotion(p,anchor,w,h,ix,iy,motion):Detail.sharpen(p,anchor[i-1],anchor[i+1],anchor[i-w],anchor[i+w],.24f);
                    float face=faces.isEmpty()?0:SceneVision.faceWeight(faces,sx,sy);
                    if(hdrReference!=null&&face>0)p=Detail.blend(p,Detail.sample(hdrReference,w,h,sx,sy),.42f*face);
                    p=Detail.tone(p,scene.shadows(),scene.contrast()*(1-.025f*face),scene.saturation());
                    if(blur!=null){
                        float confidence=mask.at(sx,sy,w,h);
                        float amount=Detail.clamp((.63f-confidence)/.49f,0,1);
                        int background=Detail.sample(blur,bw,bh,(sx+.5f)*bw/w-.5f,(sy+.5f)*bh/h-.5f);
                        // Preserve fine, uncertain edges such as strands and eyeglass rims.
                        float protection=confidence>.10f?Math.min(.94f,Math.abs(Burst.y(p)-Burst.y(background))/42f):0;
                        p=Detail.blend(p,background,amount*amount*(3-2*amount)*(1-protection)*(.54f+.15f*blurLevel));
                    }
                    row[x]=p;
                }
                out.setPixels(row,0,ow,0,y,ow,1);
            }
            if(!LookRenderer.apply(out,grade,constrained))return null;
            try(OutputStream dst=new FileOutputStream(tmp)){if(!out.compress(Bitmap.CompressFormat.JPEG,98,dst))throw new IOException("JPEG encode");}
            String suffix=grade!=null?"_Look":switch(mode){case NIGHT->"_Night";case HDR->"_HDR";case PORTRAIT->"_Portrait";case GLASS->"_Glass";case FOCUS->"_Focus";case ASTRO->"_Astro";default->"_SR";};
            Uri uri=Photos.publish(ctx.getContentResolver(),tmp,name+suffix,null);
            String detail=effect.isEmpty()?"Enhanced":effect;
            if(series)detail+=" "+(aligned+1)+"/"+files.size();
            detail+=" · "+String.format(Locale.US,"%.1f MP",ow*oh/1e6);
            if((long)ow*oh<original*.99)detail+=" limited";
            if(sceneModel)detail+=" · "+scene.name();
            return new Result(uri,detail,ow,oh,aligned);
        }finally{out.recycle();tmp.delete();}
    }
}
