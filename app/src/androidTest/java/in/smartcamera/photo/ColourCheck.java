package in.smartcamera.photo;
import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import java.io.*;
import java.util.*;

/** Same synthetic original for every grade and strength. Includes the real saved JPEG pipeline. */
@androidx.annotation.RequiresApi(33)
final class ColourCheck {
    static Bitmap preview(Bitmap source, PhotoLooks.Selection look) {
        int w=source.getWidth(),h=source.getHeight();
        RenderNode scene=new RenderNode("chart"),layer=new RenderNode("live grade");
        scene.setPosition(0,0,w,h);layer.setPosition(0,0,w,h);
        layer.setRenderEffect(new GpuLook().effect(look,w,h));
        layer.beginRecording().drawBitmap(source,0,0,null);layer.endRecording();
        scene.beginRecording().drawRenderNode(layer);scene.endRecording();
        try(var reader=android.media.ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2,
                android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE|android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)){
            HardwareRenderer renderer=new HardwareRenderer();
            try{
                renderer.setSurface(reader.getSurface());renderer.setContentRoot(scene);
                renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                try(var frame=reader.acquireNextImage();var buf=frame.getHardwareBuffer()){
                    Bitmap gpu=Bitmap.wrapHardwareBuffer(buf,ColorSpace.get(ColorSpace.Named.SRGB));
                    try{return gpu.copy(Bitmap.Config.ARGB_8888,false);}finally{gpu.recycle();}
                }
            }finally{renderer.destroy();}
        }
    }
    static final int[] patches={0x3e251b,0x59382d,0x785341,0x9c6653,0xb58060,0xd69476,0xe8b898,0xf3cdb4,
        0x132332,0x276b79,0x4696ee,0x307c48,0xb04324,0xbdaa39,0xacc9ca,0x866492,
        0x030303,0x111111,0x222222,0x333333,0x444444,0x777777,0xaaaaaa,0xcccccc,
        0xcccccc,0xdddddd,0xe6e6e6,0xeeeeee,0xf4f4f4,0xf9f9f9,0xfdfdfd,0xffffff};
    static File fixture(Context c,int light)throws IOException{
        Bitmap b=Bitmap.createBitmap(256,128,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(b);Paint paint=new Paint();
        for(int i=0;i<patches.length;i++){
            int p=patches[i],x=i%8*32,y=i/8*32;
            float l=light==1?(i<8?.56f:1):light==2?.78f:light==3?(i<8?1.14f:i<24?.5f:1):1;
            paint.setColor(PhotoLooks.pack(Color.red(p)*l*(light==2?1.14f:1),Color.green(p)*l,Color.blue(p)*l*(light==2?.83f:1)));
            canvas.drawRect(x,y,x+32,y+32,paint);
        }
        File f=File.createTempFile("patches-",".jpg",c.getCacheDir());
        try(var out=new FileOutputStream(f)){if(!b.compress(Bitmap.CompressFormat.JPEG,99,out))throw new IOException();}
        finally{b.recycle();}
        return f;
    }
    static void run(Context c,PhotoLooks.Store store,Bundle result)throws Exception{
        long stamp=System.currentTimeMillis();
        int[] ids={5,14,12,7,1},mid={65,70,55,70,75};
        for(int k=0;k<ids.length;k++){
            double diff=0,chrom=0,clipped=0,range=0;int n=0,skin=0,hi=0;
            long ms=0;
            for(int light=0;light<4;light++){
                File f=fixture(c,light);
                try{
                    byte[] bytes=java.nio.file.Files.readAllBytes(f.toPath());
                    for(int strength:new int[]{35,mid[k],100}){
                        var grade=store.load(ids[k],strength);
                        long start=android.os.SystemClock.elapsedRealtime();
                        var photo=HighResPhoto.run(c,List.of(f),f,"Chart_"+stamp+"_"+k+"_"+light+"_"+strength,grade,false,true,()->false);
                        ms+=android.os.SystemClock.elapsedRealtime()-start;
                        Bitmap saved;
                        try(var input=c.getContentResolver().openInputStream(photo.uri())){saved=BitmapFactory.decodeStream(input);}
                        int w=saved.getWidth(),h=saved.getHeight();
                        Bitmap src=ImageDecoder.decodeBitmap(ImageDecoder.createSource(f),(d,i,s)->{
                            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);d.setTargetSize(w,h);
                        });
                        Bitmap live=preview(src,grade);
                        if(w!=384||h!=192||live.getWidth()!=w||live.getHeight()!=h)throw new AssertionError("unequal magnification");
                        int[] a=Stack.pixels(src),b=Stack.pixels(saved),p=Stack.pixels(live);
                        src.recycle();saved.recycle();live.recycle();
                        if(Arrays.equals(a,p)||Arrays.equals(a,b)||Burst.y(p[24*w+168])<20)throw new AssertionError("Blank or inactive grade");
                        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                            int i=y*w+x;
                            diff+=(Burst.delta(p[i],b[i],16)+Burst.delta(p[i],b[i],8)+Burst.delta(p[i],b[i],0))/3.;n++;
                            if(x%48<12||x%48>=36||y%48<12||y%48>=36)continue;
                            if(y<48){
                                chrom+=(Math.abs((Color.red(b[i])-Color.green(b[i]))-(Color.red(a[i])-Color.green(a[i])))+
                                    Math.abs((Color.blue(b[i])-Color.green(b[i]))-(Color.blue(a[i])-Color.green(a[i]))))/2.;
                                skin++;
                            }
                            if(y>=144&&light!=2){
                                if(Math.max(Color.red(b[i]),Math.max(Color.blue(b[i]),Color.green(b[i])))>=254)clipped++;
                                hi++;
                                if(x/48==6)range+=PhotoLooks.lum(b[i]);
                                if(x/48==2)range-=PhotoLooks.lum(b[i]);
                            }
                        }
                    }
                    if(!Arrays.equals(bytes,java.nio.file.Files.readAllBytes(f.toPath())))throw new AssertionError("Source changed");
                }finally{f.delete();}
            }
            result.putString(PhotoLooks.NAMES[ids[k]],String.format(Locale.US,"12 JPEGs, preview MAE %.2f, skin chroma drift %.2f, near-clip %.2f%%, white steps span %.2f, %d ms",diff/n,chrom/skin,100*clipped/hi,range*8/hi,ms));
        }
    }
}
