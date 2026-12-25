package in.smartcamera.photo;

import java.io.*;

/** Original profiles calibrated by visual analysis of the 16 supplied references.
 * Tone response, split colour, hue-selective grading, spatial diffusion and grain are separate. */
final class PhotoLooks {
    static final String[] NAMES={"Original","Cold Cinema","Grunge 150","Amber Afterdark","Street Monitor","Soft Flash","Emerald Analog","Sunlit Gold","Party Flash","Retro Olive","Dreamy Film","Amber Dinner","Night Halo","Meadow Film","Travel 35mm","Crimson Ink","Travel Sketch"};
    static final String[] GROUPS={"Film","Cinema","Film","Cinema","Art","Film","Film","Film","Film","Film","Film","Cinema","Film","Film","Film","Art","Art"};
    static final int SIZE=33;
    static final int NONE=0,DIFFUSE=1,STREAK=2,MONITOR=3,INK=4,SKETCH=5;
    static final int FORMAT=0x53434c31; // SCL1
    static String asset(int index){return "looks/"+index+".rgb";}
    interface Source { InputStream open(String file)throws IOException; }

    static final class Profile {
        final float grain,vignette,softness,glow;
        final int spatial;
        final float[] matrix=new float[20];
        final int[] table=new int[SIZE*SIZE*SIZE];
        Profile(int index,Source source)throws IOException{
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(source.open(asset(index))))){
                if(in.readInt()!=FORMAT||in.readUnsignedByte()!=SIZE||in.readUnsignedByte()!=index||!NAMES[index].equals(in.readUTF()))
                    throw new IOException("Unexpected look asset "+index);
                spatial=in.readInt();grain=in.readFloat();vignette=in.readFloat();
                softness=in.readFloat();glow=in.readFloat();
                for(int i=0;i<matrix.length;i++)matrix[i]=in.readFloat();
                byte[] strip=new byte[3*SIZE*SIZE];
                int offset=0;
                for(int g=0;g<SIZE;g++){
                    in.readFully(strip);
                    for(int k=0;k<strip.length;k+=3)
                        table[offset++]=0xff000000|((strip[k]&255)<<16)|((strip[k+1]&255)<<8)|(strip[k+2]&255);
                }
                if(in.read()!=-1)throw new IOException("Trailing look data");
            }
        }
    }
    static final class Selection {
        final int index;final float strength;final Profile profile;final int[] lut;
        Selection(int i,int amount,Profile p){
            index=i;strength=Math.min(100,amount)/100f;profile=p;lut=p.table;
        }
        float[] previewMatrix(){
            float[] m=profile.matrix.clone();
            for(int i=0;i<m.length;i++){
                float base=i%6==0?1:0;
                m[i]=base+(m[i]-base)*strength;
            }
            return m;
        }
    }
    /** Two most recent tables, shared by capture and preview. Only workers call load. */
    static final class Store {
        private final Source source;
        private Selection current,previous;
        Store(Source source){this.source=source;}
        synchronized Selection load(int i,int amount)throws IOException{
            if(i<=0||i>=NAMES.length||amount<=0)return null;
            if(current==null||current.index!=i){
                Selection next=previous!=null&&previous.index==i?previous:new Selection(i,100,new Profile(i,source));
                previous=current;current=next;
            }
            return amount>=100?current:new Selection(i,amount,current.profile);
        }
        synchronized void clear(){current=previous=null;}
    }
    static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    static float limit(float v){return clamp(v,0,255);}
    static int pack(float r,float g,float b){return 0xff000000|((int)(limit(r)+.5f)<<16)|((int)(limit(g)+.5f)<<8)|(int)(limit(b)+.5f);}
    static int r(int p){return p>>>16&255;}static int g(int p){return p>>>8&255;}static int b(int p){return p&255;}
    static float lum(int p){return (54*r(p)+183*g(p)+19*b(p))/256f;}
    static int blend(int p,int q,float t){return pack(r(p)+(r(q)-r(p))*t,g(p)+(g(q)-g(p))*t,b(p)+(b(q)-b(p))*t);}
    static float noise(int x,int y){int n=x*374761393+y*668265263;n=(n^(n>>>13))*1274126177;return ((n^(n>>>16))&65535)/65535f;}
    // 33^3 tetrahedral table; four neighboring samples and integer weights.
    // GPU preview uses trilinear sampling of the same table.
    static int color(int p,Selection s){
        if(s==null)return p;
        int R=r(p)*32,G=g(p)*32,B=b(p)*32;
        int x=Math.min(31,R/255),y=Math.min(31,G/255),z=Math.min(31,B/255);
        int fx=R-x*255,fy=G-y*255,fz=B-z*255;
        int n=(y*SIZE+z)*SIZE+x;int[] a=s.lut;
        int dx=1,dy=SIZE*SIZE,dz=SIZE,first,second,hi,mid,lo;
        if(fx>=fy){
            if(fy>=fz){first=dx;second=dy;hi=fx;mid=fy;lo=fz;}
            else if(fx>=fz){first=dx;second=dz;hi=fx;mid=fz;lo=fy;}
            else{first=dz;second=dx;hi=fz;mid=fx;lo=fy;}
        }else{
            if(fx>=fz){first=dy;second=dx;hi=fy;mid=fx;lo=fz;}
            else if(fy>=fz){first=dy;second=dz;hi=fy;mid=fz;lo=fx;}
            else{first=dz;second=dy;hi=fz;mid=fy;lo=fx;}
        }
        int p0=a[n],p1=a[n+first],p2=a[n+first+second],p3=a[n+dx+dy+dz];
        int w0=255-hi,w1=hi-mid,w2=mid-lo,w3=lo;
        int rr=(r(p0)*w0+r(p1)*w1+r(p2)*w2+r(p3)*w3+127)/255;
        int gg=(g(p0)*w0+g(p1)*w1+g(p2)*w2+g(p3)*w3+127)/255;
        int bb=(b(p0)*w0+b(p1)*w1+b(p2)*w2+b(p3)*w3+127)/255;
        return 0xff000000|rr<<16|gg<<8|bb;
    }
    static int finish(int p,int q,int x,int y,int w,int h,Selection s){
        float m=lum(q)/255f;
        float dx=(x+.5f)/w-.5f,dy=(y+.5f)/h-.5f;
        float shade=s.profile.vignette*3.0f*(dx*dx+dy*dy);
        int cell=Math.max(1,Math.min(w,h)/900);
        float grain=(noise(x/cell,y/cell)-.5f)*s.profile.grain*(.45f+.55f*4*m*(1-m));
        q=pack(r(q)-shade+grain,g(q)-shade+grain,b(q)-shade+grain);
        return blend(p,q,s.strength);
    }
    static int tone(int p,int x,int y,int w,int h,Selection s){return s==null?p:finish(p,color(p,s),x,y,w,h,s);}
    static int pixel(int[] src,int w,int h,int x,int y,Selection s){return tone(src[y*w+x],x,y,w,h,s);}
}
