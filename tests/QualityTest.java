package in.smartcamera.photo;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import static in.smartcamera.photo.DetailTest.*;

public class QualityTest {
    public static void main(String[] args)throws Exception{
        check(Burst.y(Detail.restoreDetail(rgb(196),rgb(30),rgb(196),rgb(196),rgb(196),rgb(30),rgb(196),rgb(196),rgb(196),true))==196,"edge overshoot");
        check(Detail.zebra(0xffff7045)&&!Detail.zebra(0)&&Detail.zebra(rgb(6)),"channel clipping or transparent border");
        check(Arrays.stream(Detail.histogram(new int[]{0,rgb(3),rgb(252)})).sum()==2,"transparent histogram");
        check(Detail.reflectionPixel(0xffff6060,new int[]{rgb(80),rgb(82)})==0xffff6060,"coloured object mistaken for glass");
        check(!Burst.stationary(0xffa87048,0xff5090a0),"moving colours");
        check(Burst.y(Burst.recoverTone(rgb(45),true))>45&&Burst.y(Burst.recoverTone(rgb(240),false))<240,"fallback shadow and shoulder");
        check(Burst.recoverTone(rgb(0),true)==rgb(0),"black floor");
        int w=256,h=192;
        int[] ref=new int[w*h],darker=ref.clone(),sharp=ref.clone(),soft=ref.clone(),blank=ref.clone();
        Arrays.fill(blank,rgb(65));
        for(int i=0;i<ref.length;i++){
            int x=i%w,y=i/w;
            ref[i]=rgb(Bench.value(x,y));darker[i]=rgb(Bench.value(x,y)-22);
            sharp[i]=rgb((x/24%2==0)?180:20);
            soft[i]=rgb((int)(100+80*Math.sin(x*.14)));
            if(y>=80&&y<100&&x>=120&&x<140){ref[i]=rgb(251);darker[i]=rgb(48);}
        }
        int[] hdr=ref.clone();
        check(Burst.exposure(ref,hdr,darker,w,h,true)>w*h*.9&&hdr[90*w+130]==ref[90*w+130],"clipped moving subject");
        check(Detail.refine(sharp,blank,w,h,0,0)==null,"bad frame accepted");
        check(Advisor.soft(soft,w,h)&&!Advisor.soft(sharp,w,h)&&!Advisor.soft(blank,w,h),"blur warning");
        check(Advisor.study(blank,false).look==12&&Advisor.study(blank,true).look==5,"low light or flash");
        check(Advisor.study(new int[]{rgb(25),rgb(250),rgb(20)},false).scene.equals("High contrast"),"backlighting");
        check(Advisor.study(new int[]{0xffbd5231},false).look==7&&Advisor.study(new int[]{0xff3566bf},false).look==1,"warm and cool");
        check(Advisor.study(new int[]{0},false).look==0,"no data");
        var store=new PhotoLooks.Store(n->java.nio.file.Files.newInputStream(java.nio.file.Path.of("app/src/main/filters",n)));
        for(int id:new int[]{5,14,12,7,1}){
            store.guard(false);var standard=store.load(id,100);store.guard(true);var protectedLook=store.load(id,100);
            int drift=0,baseline=0;
            for(int v:new int[]{0xff412419,0xff6c432f,0xff89573a,0xffb47755,0xffcf9671,0xffe8b897}){
                int a=PhotoLooks.color(v,standard),b=PhotoLooks.color(v,protectedLook);
                baseline+=chroma(a,v);drift+=chroma(b,v);
            }
            check(drift<baseline,"skin hue protection "+id);
            check(PhotoLooks.color(0xff136f9b,standard)==PhotoLooks.color(0xff136f9b,protectedLook),"altered blue");
        }
        var flat=ByteBuffer.allocate(w*h*2).order(ByteOrder.LITTLE_ENDIAN);
        while(flat.hasRemaining())flat.putShort((short)512);
        var raw=new RawFusion.Frame(null,w,h,1,4095,new int[]{64,64,64,64});
        check(RawFusion.align(raw,flat,raw,flat)==null,"ambiguous RAW registration");
        check(!RawFusion.valid(new RawFusion.Frame(null,w,h,Double.NaN,4095,new int[4])),"RAW NaN");
        check(RawFusion.align(raw,flat,raw,ByteBuffer.allocate(2))==null,"truncated Bayer buffer");
        verifyStagedDng();
        verifyZoomFilters();
        System.out.println("Quality regressions passed including skin, motion, glare, clipping, advice, blur, RAW ambiguity and interrupted DNG writes");
    }
    private static void verifyZoomFilters(){
        int first=ZoomFilters.FIRST;
        check(ZoomFilters.END-first==42&&ZoomFilters.name(ZoomFilters.END-1).equals("Retro 12"),"Zoom preset inventory");
        float[] popular=ZoomFilters.matrix(first,100);
        check(Math.abs(popular[0]-1.79256f)<.00001f&&popular[4]==10&&popular[9]==10&&popular[14]==10,"Popular 1 matrix");
        float[] adventure=ZoomFilters.matrix(first+10,100);
        check(Math.abs(adventure[4]-40)<.00001f&&adventure[9]==16&&adventure[14]==-44,"Adventure 1 matrix composition");
        float[] identity=ZoomFilters.matrix(first,0);
        for(int i=0;i<identity.length;i++){
            check(identity[i]==(i%6==0&&i<19?1:0),"Zoom strength zero");
        }
        var names=new HashSet<String>();
        for(int i=first;i<ZoomFilters.END;i++){
            float[] matrix=ZoomFilters.matrix(i,100);
            check(matrix[18]==1&&names.add(ZoomFilters.name(i)),"Zoom alpha or preset name");
        }
    }
    private static void verifyStagedDng() throws Exception {
        var file=java.nio.file.Files.createTempFile("staged-dng",".part");
        try {
            for (var order : new ByteOrder[]{ByteOrder.LITTLE_ENDIAN,ByteOrder.BIG_ENDIAN}) {
                var dng=ByteBuffer.allocate(74).order(order);
                dng.putShort((short)(order==ByteOrder.LITTLE_ENDIAN?0x4949:0x4d4d));
                dng.putShort((short)42).putInt(8).putShort((short)3);
                dng.putShort((short)273).putShort((short)4).putInt(2).putInt(50);
                dng.putShort((short)279).putShort((short)4).putInt(2).putInt(58);
                dng.putShort((short)50706).putShort((short)1).putInt(4).put(new byte[]{1,4,0,0});
                dng.putInt(0).putInt(66).putInt(70).putInt(4).putInt(4);
                java.nio.file.Files.write(file,dng.array());
                check(StagedDng.complete(file.toFile()),"complete DNG left pending");
                java.nio.file.Files.write(file,Arrays.copyOf(dng.array(),73));
                check(!StagedDng.complete(file.toFile()),"truncated DNG accepted");
            }
        } finally {
            java.nio.file.Files.delete(file);
        }
    }
    static int chroma(int a,int p){
        return Math.abs(PhotoLooks.r(a)-PhotoLooks.g(a)-PhotoLooks.r(p)+PhotoLooks.g(p))+
            Math.abs(PhotoLooks.b(a)-PhotoLooks.g(a)-PhotoLooks.b(p)+PhotoLooks.g(p));
    }
}
