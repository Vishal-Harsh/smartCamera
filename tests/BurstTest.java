import in.smartcamera.photo.Burst;
import java.util.*;
public class BurstTest {
    static int w=320,h=240;
    static int gray(int v){return 0xff000000|0x10101*Math.min(255,Math.max(0,v));}
    static int[] scene(int dx,int dy,int noise,int seed){
        int[] a=new int[w*h];
        Random r=new Random(seed);
        for(int i=0;i<a.length;i++){
            int x=i%w-dx,y=i/w-dy;
            int v=112+(int)(27*Math.cos(.13*x)+23*Math.sin(.23*y)+19*Math.cos(.07*(x+y)));
            if((x/17+y/21)%2==0)v+=52;
            a[i]=gray(v+r.nextInt(2*noise+1)-noise);
        }
        return a;
    }
    static double error(int[] a,int[] b){
        double e=0;
        for(int i=0;i<a.length;i++)e+=Math.pow((a[i]&255)-(b[i]&255),2);
        return Math.sqrt(e/a.length);
    }
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);}
    public static void main(String[] args){
        int[] dark=new int[100],lit=new int[100];
        Arrays.fill(dark,gray(50));Arrays.fill(lit,gray(160));
        check(Burst.suggest(lit,dark)==2,"stationary low light");
        check(Burst.suggest(dark,lit)==0,"exposure shift");
        Arrays.fill(lit,0,15,gray(10));
        check(Burst.suggest(dark,lit)==1,"moving subject");
        check(Burst.suggest(null,dark)==0,"unavailable preview");
        int[] ref=scene(0,0,0,0),a=scene(0,0,10,1),b=scene(7,-5,10,2),c=scene(-4,3,10,3);
        int[] under=Arrays.stream(ref).map(v->gray((v&255)-30)).toArray();
        int[] over=Arrays.stream(ref).map(v->gray((v&255)+30)).toArray();
        int[] hdr=ref.clone();
        check(Burst.exposure(ref,hdr,under,w,h,true)>w*h*.9,"underexposure");
        check(Burst.exposure(ref,hdr,over,w,h,false)>w*h*.9,"overexposure");
        check(!Arrays.equals(hdr,ref),"HDR result");
        check(Burst.exposure(ref,hdr,ref,w,h,true)==0,"reject duplicate exposure");
        double before=error(a,ref);
        byte[] counts=new byte[a.length];
        for(int[] frame:new int[][]{b,c}){
            int[] d=Burst.align(a,frame,w,h);
            System.out.println("Alignment "+Arrays.toString(d));
            check(d!=null&&d[0]==(frame==b?7:-4)&&d[1]==(frame==b?-5:3),"shift");
            check(Burst.combine(a,frame,w,h,counts)>a.length*.9,"coverage");
        }
        double after=error(a,ref);
        System.out.printf("Synthetic RMS %.3f -> %.3f%n",before,after);
        check(after<before*.7,"denoising");
        int[] subject=ref.clone();
        Arrays.fill(subject,32000,32100,gray(5));
        int[] copy=ref.clone();
        Burst.combine(copy,subject,w,h,new byte[ref.length]);
        check(Arrays.equals(copy,ref),"motion");
        int[] black=new int[w*h];
        check(Burst.align(ref,black,w,h)==null,"reject");
        int[] blur=ref.clone();
        for(int i=2*w+2;i<ref.length-2*w-2;i++){
            int sum=0;
            for(int u=-2;u<=2;u++)for(int v=-2;v<=2;v++)sum+=ref[i+u*w+v]&255;
            blur[i]=gray(sum/25);
        }
        check(Burst.score(ref,w,h)>Burst.score(blur,w,h),"sharpness");
        check(Burst.score(blur,w,h)>Burst.score(black,w,h),"clipping");
        System.out.println("Burst tests passed");
    }
}
