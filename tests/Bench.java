package in.smartcamera.photo;
import java.util.*;
/** Identical inputs on both source snapshots. Counts are deterministic, timings host only. */
public class Bench {
    static int gray(int n){return 0xff000000|n*0x010101;}
    static int value(int x,int y){return (int)(120+Math.sin(x*.12+y*.04)*60+Math.cos(y*.27)*33);}
    public static void main(String[] args){
        int w=256,h=192;
        int[] a=new int[w*h],b=a.clone(),low=a.clone(),high=a.clone();
        for(int i=0;i<a.length;i++){
            int v=value(i%w,i/w);a[i]=gray(v);
            low[i]=gray(v-22);high[i]=gray(v+22);
            b[i]=gray(120);
        }
        int over=Burst.y(Detail.restoreDetail(gray(196),gray(30),gray(196),gray(196),gray(196),gray(30),gray(196),gray(196),gray(196),true))-196;
        System.out.println("Step overshoot "+over);
        System.out.println("Blank detail candidate rejected "+(Detail.refine(a,b,w,h,0,0)==null));
        int[] lamp=a.clone(),moved=low.clone();
        for(int y=80;y<100;y++)for(int x=120;x<140;x++){lamp[y*w+x]=gray(251);moved[y*w+x]=gray(48);}
        int[] hdr=lamp.clone();int support=Burst.exposure(lamp,hdr,moved,w,h,true);
        System.out.println("HDR moved lamp retained "+Burst.y(hdr[90*w+130])+" of 251, support "+support);
        int edge=Detail.focusPixel(new Detail.Frame(a,w,h,new Detail.Shift(0,0,0)),new Detail.Frame(b,w,h,new Detail.Shift(0,0,0)),80,42);
        System.out.println("Focus base kept on flat alternate "+(edge==a[42*w+80]));
        System.out.println("Glass saturated red retained "+(Detail.reflectionPixel(0xffff6060,new int[]{gray(80),gray(82)})==0xffff6060));
        System.out.println("Red channel clipping detected "+Detail.zebra(0xffff7045));
        for(int i=0;i<6;i++)Detail.refine(a,a,w,h,0,0);
        long start=System.nanoTime();
        for(int i=0;i<20;i++)Detail.refine(a,a,w,h,0,0);
        System.out.println("20 refine calls ms "+((System.nanoTime()-start)/1000000));
    }
}
