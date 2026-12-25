package in.smartcamera.photo;

import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.util.*;

/** CFA-aware, disk-backed RAW16 fusion. Even shifts preserve the sensor's Bayer phase. */
final class RawFusion {
    static final class Frame{final File file;final int w;final int h;final double exposure;final int white;final int[] black;Frame(File file, int w, int h, double exposure, int white, int[] black){this.file=file;this.w=w;this.h=h;this.exposure=exposure;this.white=white;this.black=black;}File file(){return file;}int w(){return w;}int h(){return h;}double exposure(){return exposure;}int white(){return white;}int[] black(){return black;}}
    static final class Offset{final int x;final int y;final double error;Offset(int x, int y, double error){this.x=x;this.y=y;this.error=error;}int x(){return x;}int y(){return y;}double error(){return error;}}
    private static int get(ByteBuffer data,int w,int x,int y){return data.getShort((y*w+x)*2)&65535;}
    static int black(Frame f,int x,int y){return f.black[(y&1)*2+(x&1)];}
    static double signal(int value,Frame f,int x,int y){
        int black=black(f,x,y);return Math.max(0,(value-black)/(double)Math.max(1,f.white-black));
    }
    static int blendSample(int anchor,int other,Frame a,Frame b,int x,int y,int u,int v){
        double av=signal(anchor,a,x,y),bv=signal(other,b,u,v);
        if(bv>.94||bv<.002||a.exposure<=0||b.exposure<=0)return anchor;
        double scaled=bv*a.exposure/b.exposure;
        if(scaled>1||Math.abs(scaled-av)>.025+av*.17)return anchor;
        // Longer exposures have higher shadow SNR. Reject clipped or badly mismatched samples.
        double weight=Math.max(.15,Math.min(.75,.5*b.exposure/a.exposure));
        int base=black(a,x,y);
        return Math.min(a.white,Math.max(base,(int)Math.round(base+(a.white-base)*(av+(scaled-av)*weight))));
    }
    private static double loss(Frame a,ByteBuffer ap,Frame b,ByteBuffer bp,int dx,int dy,int stride){
        int margin=Math.max(Math.abs(dx),Math.abs(dy))+4,n=0;double sum=0;
        for(int y=margin+(margin&1);y<a.h-margin;y+=stride)for(int x=margin+(margin&1);x<a.w-margin;x+=stride){
            double va=0,vb=0;
            for(int j=0;j<2;j++)for(int i=0;i<2;i++){
                va+=signal(get(ap,a.w,x+i,y+j),a,x+i,y+j);
                vb+=signal(get(bp,b.w,x+dx+i,y+dy+j),b,x+dx+i,y+dy+j)*a.exposure/b.exposure;
            }
            if(va<.04||va>3.4||vb>3.5)continue;
            sum+=Math.min(.25,Math.abs(va-vb)/4);n++;
        }
        return n<20?Double.POSITIVE_INFINITY:sum/n+.000001*(Math.abs(dx)+Math.abs(dy));
    }
    static boolean valid(Frame f){
        if(f.w<8||f.h<8||!Double.isFinite(f.exposure)||f.exposure<=0||f.white>65535||
            f.black==null||f.black.length!=4)return false;
        for(int v:f.black)if(v<0||v>=f.white)return false;
        return true;
    }
    static Offset align(Frame a,ByteBuffer ap,Frame b,ByteBuffer bp){
        if(!valid(a)||!valid(b)||a.w!=b.w||a.h!=b.h||a.exposure/b.exposure>8||b.exposure/a.exposure>8)return null;
        long plane=(long)a.w*a.h*2;
        if(plane>ap.limit()||plane>bp.limit())return null;
        int stride=Math.max(2,((Math.min(a.w,a.h)/60)+1)&~1),x=0,y=0;
        double best=Double.POSITIVE_INFINITY;
        int range=Math.min(32,Math.min(a.w,a.h)/12);
        for(int dy=-range/4*4;dy<=range;dy+=4)for(int dx=-range/4*4;dx<=range;dx+=4){
            double e=loss(a,ap,b,bp,dx,dy,stride);
            if(e<best){best=e;x=dx;y=dy;}
        }
        int ox=x,oy=y;
        for(int dy=oy-4;dy<=oy+4;dy+=2)for(int dx=ox-4;dx<=ox+4;dx+=2){
            double e=loss(a,ap,b,bp,dx,dy,stride);
            if(e<best){best=e;x=dx;y=dy;}
        }
        if(best>=.021||Math.hypot(x,y)>Math.min(a.w,a.h)*.06)return null;
        // A flat field or a repeating pattern cannot uniquely constrain the offset.
        for(int dy=-2;dy<=2;dy+=2)for(int dx=-2;dx<=2;dx+=2){
            if(dx==0&&dy==0)continue;
            if(loss(a,ap,b,bp,x+dx,y+dy,stride)<best+.00012)return null;
        }
        return new Offset(x,y,best);
    }
    private static ByteBuffer input(FileChannel channel,long bytes)throws IOException{
        if(bytes<=4L*1024*1024){
            ByteBuffer data=ByteBuffer.allocate((int)bytes).order(ByteOrder.LITTLE_ENDIAN);
            while(data.hasRemaining())if(channel.read(data)<0)throw new EOFException("RAW plane truncated");
            data.flip();return data;
        }
        return channel.map(FileChannel.MapMode.READ_ONLY,0,bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
    static int merge(List<Frame> frames,File output)throws IOException{
        if(frames.size()<2)return 0;
        Frame a=frames.get(0);
        long bytes=(long)a.w*a.h*2;
        if(bytes<=0||bytes>Integer.MAX_VALUE||a.file.length()!=bytes)return 0;
        List<FileChannel> channels=new ArrayList<>();List<ByteBuffer> buffers=new ArrayList<>();List<Frame> accepted=new ArrayList<>();List<Offset> offsets=new ArrayList<>();
        try{
            FileChannel ca=new FileInputStream(a.file).getChannel();channels.add(ca);
            ByteBuffer ap=input(ca,bytes);
            for(Frame b:frames.subList(1,frames.size())){
                if(b.file.length()!=bytes||b.w!=a.w||b.h!=a.h)continue;
                FileChannel cb=new FileInputStream(b.file).getChannel();channels.add(cb);
                ByteBuffer bp=input(cb,bytes);
                Offset offset=align(a,ap,b,bp);
                if(offset!=null){buffers.add(bp);accepted.add(b);offsets.add(offset);}
            }
            if(accepted.isEmpty())return 0;
            try(OutputStream dst=new BufferedOutputStream(new FileOutputStream(output),65536)){
                byte[] line=new byte[a.w*2];
                for(int y=0;y<a.h;y++){
                    for(int x=0;x<a.w;x++){
                        int original=get(ap,a.w,x,y),sum=0,n=0;
                        for(int i=0;i<accepted.size();i++){
                            Offset d=offsets.get(i);int u=x+d.x,k=y+d.y;
                            if(u<0||u>=a.w||k<0||k>=a.h)continue;
                            int next=blendSample(original,get(buffers.get(i),a.w,u,k),a,accepted.get(i),x,y,u,k);
                            if(next!=original){sum+=next;n++;}
                        }
                        int v=n==0?original:(sum+n/2)/n;
                        line[x*2]=(byte)v;line[x*2+1]=(byte)(v>>>8);
                    }
                    dst.write(line);
                }
            }
            return accepted.size();
        }finally{for(FileChannel ch:channels)ch.close();}
    }
}
