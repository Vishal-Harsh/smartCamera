package in.smartcamera.photo;
import java.util.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;

public final class DetailTest {
    static int rgb(int v){return 0xff000000|v*0x010101;}
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    static float signal(float x,float y){return (float)(120+36*Math.sin(x*.36+y*.14)+24*Math.cos(y*.42-x*.18)+17*Math.sin(x*.76-y*.52));}
    static int val(float x,float y){return rgb(Detail.clamp(Math.round(signal(x,y)),0,255));}
    public static void main(String[] args)throws Exception{
        check(Detail.targetPixels(12000000,192000000)>=24000000,"12 MP native upscale budget");
        check(Detail.targetPixels(12000000,78000000)>=12000000,"native detail retained");
        int noisy=Detail.restoreDetail(rgb(103),rgb(100),rgb(100),rgb(100),rgb(100),rgb(100),rgb(100),rgb(100),rgb(100),true);
        check(Burst.y(noisy)<103&&Burst.y(noisy)>=100,"flat noise suppressed");
        int edge=Detail.restoreDetail(rgb(150),rgb(100),rgb(175),rgb(150),rgb(150),rgb(75),rgb(200),rgb(150),rgb(150),true);
        check(Burst.y(edge)>150&&Burst.y(edge)<=174,"structured edge enhanced, bounded");
        int w=144,h=112;int[] a=new int[w*h],b=new int[w*h];
        float dx=2.5f,dy=-1.75f;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){a[y*w+x]=val(x,y);b[y*w+x]=val(x-dx,y-dy);}
        Detail.Shift shift=Detail.refine(a,b,w,h,2,-2);
        check(shift!=null&&Math.abs(shift.x()-dx)<=.5&&Math.abs(shift.y()-dy)<=.5,"fractional registration "+shift);
        check(Detail.independent(shift),"subpixel diversity");
        Detail.Frame anchor=new Detail.Frame(a,w,h,new Detail.Shift(0,0,0));
        Detail.Frame candidate=new Detail.Frame(b,w,h,shift);
        long plain=0,fused=0;int n=0;
        for(float y=12.5f;y<h-12;y+=1)for(float x=12.5f;x<w-12;x+=1){
            int target=Burst.y(val(x,y)),reference=Burst.y(Detail.sample(a,w,h,x,y)),out=Burst.y(Detail.reconstruct(anchor,List.of(candidate),x,y));
            plain+=(reference-target)*(reference-target);fused+=(out-target)*(out-target);n++;
        }
        System.out.printf(Locale.US,"Subpixel registration %s; synthetic MSE %.4f to %.4f%n",shift,(double)plain/n,(double)fused/n);
        check(fused<plain,"subpixel reconstruction improves controlled MSE");
        int[] moving=b.clone(); for(int y=40;y<70;y++)for(int x=40;x<70;x++)moving[y*w+x]=rgb(250);
        int prior=Detail.sample(a,w,h,53.5f,52.5f),restored=Detail.reconstruct(anchor,List.of(new Detail.Frame(moving,w,h,shift)),53.5f,52.5f);
        check(prior==restored,"moving patch rejection");
        int reflection=Detail.reflectionPixel(rgb(200),new int[]{rgb(80),rgb(84)});
        check(Burst.y(reflection)<115,"moving glare suppressed");
        check(Detail.reflectionPixel(rgb(200),new int[]{rgb(80),rgb(150)})==rgb(200),"ambiguous glare retained");
        int[] stars=new int[w*h],translated=new int[w*h];Arrays.fill(stars,rgb(8));Arrays.fill(translated,rgb(8));
        int[][] points={{20,25},{39,72},{85,22},{105,65},{61,48},{123,80},{72,93}};
        for(int[] p:points){stars[p[1]*w+p[0]]=rgb(210);translated[(p[1]-3)*w+p[0]+5]=rgb(210);}
        Detail.Shift star=Detail.stars(stars,translated,w,h);
        check(star!=null&&star.x()==5&&star.y()==-3,"star registration "+star);
        int[] sharp=a.clone(),soft=new int[w*h];Arrays.fill(soft,rgb(120));
        check(Detail.focusEnergy(sharp,w,h,37,41)>Detail.focusEnergy(soft,w,h,37,41),"focus contrast");
        int[] hist=Detail.histogram(a);int sum=0;for(int v:hist)sum+=v;
        check(sum==a.length&&Detail.zebra(rgb(255))&&!Detail.zebra(rgb(120)),"histogram/zebras");
        check(Detail.colorMatrix(rgb(100),null)==rgb(100),"colour identity");
        Path tmp=Files.createTempDirectory("raw-test");
        try{
            int[] black={64,65,66,67};int rw=96,rh=80;int white=4095;
            File f=tmp.resolve("a.raw").toFile(),g=tmp.resolve("b.raw").toFile(),output=tmp.resolve("out.raw").toFile();
            ByteBuffer first=ByteBuffer.allocate(rw*rh*2).order(ByteOrder.LITTLE_ENDIAN),
                second=ByteBuffer.allocate(rw*rh*2).order(ByteOrder.LITTLE_ENDIAN);
            for(int y=0;y<rh;y++)for(int x=0;x<rw;x++){
                int bl=black[(y&1)*2+(x&1)];
                int aa=bl+Math.round(signal(x,y)*9);
                int bb=bl+Math.round(signal(x-2,y+2)*18);
                first.putShort((short)aa);second.putShort((short)bb);
            }
            Files.write(f.toPath(),first.array());Files.write(g.toPath(),second.array());
            RawFusion.Frame r0=new RawFusion.Frame(f,rw,rh,1,white,black),r1=new RawFusion.Frame(g,rw,rh,2,white,black);
            first.rewind();second.rewind();
            RawFusion.Offset align=RawFusion.align(r0,first,r1,second);
            check(align!=null&&align.x()==2&&align.y()==-2,"RAW even-phase registration "+align);
            check(RawFusion.merge(List.of(r0,r1),output)==1&&output.length()==f.length(),"RAW fusion");
            check(Arrays.equals(Files.readAllBytes(f.toPath()),first.array()),"RAW anchor preserved");
            int clipped=RawFusion.blendSample(900,white,r0,r1,0,0,2,2);
            check(clipped==900,"RAW saturation rejection");
        }finally{try(var files=Files.list(tmp)){for(Path f:files.toList())Files.deleteIfExists(f);}Files.deleteIfExists(tmp);}
        System.out.println("Detail, star alignment, glare, focus, scope and RAW tests passed");
    }
}
