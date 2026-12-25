package in.smartcamera.photo;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import static in.smartcamera.photo.PhotoLooks.*;

/** Offline-only compiler for the sixteen local colour profiles. */
public final class BakeLooks {
    static final class Profile {
        final int[] curve,shadow,mid,high,hueSat,hueShift,hueLight;
        final float saturation,grain,vignette,softness,glow;
        final int spatial;
        
        Profile(int[] curve,int[] shadow,int[] mid,int[] high,float sat,int[] hs,int[] hh,int[] hl,
            float grain,float vignette,int spatial,float softness,float glow){
            this.curve=curve;this.shadow=shadow;this.mid=mid;this.high=high;this.saturation=sat;
            hueSat=hs;hueShift=hh;hueLight=hl;this.grain=grain;this.vignette=vignette;this.spatial=spatial;this.softness=softness;this.glow=glow;
        }
        int[] lut(){
                int[] table=new int[SIZE*SIZE*SIZE];
                for(int b=0;b<SIZE;b++)for(int g=0;g<SIZE;g++)for(int r=0;r<SIZE;r++)
                    table[(g*SIZE+b)*SIZE+r]=grade(this,r*255f/(SIZE-1),g*255f/(SIZE-1),b*255f/(SIZE-1));
                return table;
        }
    }
    static int[] a(int... x){return x;}
    // Curves are nine luma knots. Six hue bands: red, yellow, green, cyan, blue, magenta.
    private static final Profile[] PROFILES={
        null,
        // Cold, deep teal-blue cinematic shadows, restrained skin and silver highlights.
        new Profile(a(3,20,42,67,99,135,175,213,249),a(-9,6,13),a(-18,5,12),a(-13,0,7),.56f,a(10,-25,-8,35,20,-25),a(0,-13,15,-12,-15,0),a(5,-4,-8,-5,-6,0),3,10,NONE,0,0),
        // Underexposed dirty green/cyan direct-flash, coarse grain.
        new Profile(a(3,19,42,68,95,128,163,200,239),a(-6,5,-4),a(-6,8,-12),a(10,9,-10),.79f,a(15,-5,0,10,20,-20),a(0,-8,15,-10,-12,0),a(5,0,-8,-3,-7,0),22,17,NONE,0,0),
        // Sodium light gold, green neon and peripheral directional light smear.
        new Profile(a(1,11,29,52,87,130,178,224,255),a(8,0,-12),a(27,12,-25),a(25,9,-20),1.12f,a(20,36,55,0,-40,-20),a(0,-8,0,-15,-20,0),a(6,6,5,0,-6,0),7,22,STREAK,.48f,.23f),
        // Muted brown-grey newsprint, warm whites, editorial viewfinder design.
        new Profile(a(6,22,45,71,103,135,166,201,236),a(3,1,-4),a(8,4,-10),a(10,7,-12),.40f,a(15,-8,-30,-35,-35,-20),a(0,-5,-8,0,0,0),a(2,1,-5,0,0,0),13,12,MONITOR,.38f,0),
        // Warm, soft point-and-shoot portrait; black hair, peach skin, gently rolled whites.
        new Profile(a(5,24,53,88,129,168,201,229,249),a(3,-1,1),a(12,3,-6),a(9,3,-4),.81f,a(18,-12,-30,-20,-15,0),a(3,-9,0,0,0,0),a(7,4,0,0,0,0),6,6,DIFFUSE,.068f,.18f),
        // Deep green analog night, warm subject and emerald/cyan surroundings.
        new Profile(a(0,12,26,48,76,114,164,211,248),a(-10,9,-7),a(-12,11,-10),a(8,8,-11),.83f,a(20,-12,30,22,-5,-25),a(0,6,-12,-22,-25,0),a(9,4,-10,-7,-5,0),15,12,NONE,0,0),
        // Golden sun and warm skin against saturated turquoise-blue sky.
        new Profile(a(6,29,61,94,130,166,201,228,248),a(6,3,-6),a(23,12,-18),a(17,13,-17),1.10f,a(25,15,-18,20,25,-10),a(-5,-10,12,-9,-25,0),a(6,7,-4,0,3,0),8,5,DIFFUSE,.055f,.17f),
        // Hard compact-camera flash: solid deep shadows, punchy orange/teal, bright faces.
        new Profile(a(0,14,39,69,108,157,210,246,255),a(-2,3,0),a(13,6,-9),a(12,8,-6),1.13f,a(12,8,-14,23,13,0),a(0,-8,8,-12,-15,0),a(5,7,-4,4,0,0),12,13,NONE,0,0),
        // Reference split tone: blue/teal shadows, straw highlights and subdued green.
        new Profile(a(11,25,48,73,104,138,174,207,235),a(-12,3,8),a(0,7,-12),a(17,12,-18),.79f,a(16,-20,-38,-31,-44,-15),a(6,8,7,35,38,0),a(8,12,-5,-6,-3,0),11,10,NONE,0,0),
        // Dreamy olive film: soft shadow lift and real light diffusion.
        new Profile(a(20,40,64,90,120,151,181,212,244),a(-7,5,-9),a(2,6,-9),a(13,10,-8),.60f,a(0,-12,-20,-20,-25,-15),a(0,5,-8,-12,-18,0),a(4,4,-6,0,0,0),9,8,DIFFUSE,.30f,.52f),
        // Dark restaurant portrait, red-orange lamps and warm luminous skin.
        new Profile(a(0,11,29,52,86,125,166,210,249),a(-3,6,-7),a(17,6,-13),a(25,10,-19),.90f,a(28,12,-25,-20,-30,-12),a(-5,-7,8,0,-10,0),a(8,4,-8,0,0,0),8,15,DIFFUSE,.12f,.20f),
        // Black night with pink-white diffusion and luminous point-source halo.
        new Profile(a(3,17,41,72,111,156,198,229,249),a(1,-1,5),a(8,-3,4),a(6,3,7),.64f,a(9,-19,-25,-15,-5,10),a(0,-8,0,0,0,0),a(8,4,0,0,0,0),5,13,DIFFUSE,.07f,.53f),
        // Soft warm daylight, dark forest greens and cream sky.
        new Profile(a(3,19,45,74,110,150,190,230,252),a(-7,5,-6),a(6,7,-9),a(8,7,-7),.82f,a(6,14,20,-20,-24,-15),a(0,5,-8,0,-7,0),a(2,6,-10,0,5,0),5,10,NONE,0,0),
        // Travel negative: cool blue-grey ground, dusty terracotta, textured grain.
        new Profile(a(12,36,63,92,123,156,189,217,248),a(-5,3,8),a(5,2,-3),a(6,4,0),.83f,a(28,8,-20,-9,-9,-10),a(4,-9,-9,-4,-10,0),a(5,3,-6,0,3,0),14,5,NONE,0,0),
        // Graphic ink colour separation, simplified palette, strong contours.
        new Profile(a(0,9,31,60,100,147,198,235,252),a(-4,1,8),a(10,-3,1),a(8,4,-6),1.28f,a(45,6,-35,-15,22,-10),a(-6,-11,0,-14,-12,0),a(0,0,-8,0,-2,0),0,0,INK,.65f,0),
        // Travel illustration: cream paper, reduced chroma, watercolor and pencil contours.
        new Profile(a(14,37,65,100,135,170,207,236,250),a(3,1,-3),a(8,5,-4),a(10,7,-5),.76f,a(6,6,-17,6,10,-20),a(0,-9,-12,0,-6,0),a(2,4,3,5,5,0),9,0,SKETCH,.70f,0)
    };
    private static int grade(Profile p,float R,float G,float B){
        float l=(54*R+183*G+19*B)/256f,m=l/255f;
        float max=Math.max(R,Math.max(G,B)),min=Math.min(R,Math.min(G,B)),d=max-min;
        float hue=0;
        if(d>0){if(max==R)hue=(G-B)/d;else if(max==G)hue=2+(B-R)/d;else hue=4+(R-G)/d;if(hue<0)hue+=6;}
        int i=(int)hue%6,j=(i+1)%6;float t=hue-(int)hue;
        float sat=p.saturation*(1+(p.hueSat[i]*(1-t)+p.hueSat[j]*t)/100f*Math.min(1,d/40));
        float shift=(p.hueShift[i]*(1-t)+p.hueShift[j]*t)/60f*Math.min(1,d/45);
        float light=(p.hueLight[i]*(1-t)+p.hueLight[j]*t)*Math.min(1,d/65);
        float h=(hue+shift+6)%6f;
        float chroma=d*sat;
        float X=chroma*(1-Math.abs(h%2-1));float rr=0,gg=0,bb=0;
        switch((int)h){case 0:rr=chroma;gg=X;break;case 1:rr=X;gg=chroma;break;case 2:gg=chroma;bb=X;break;case 3:gg=X;bb=chroma;break;case 4:rr=X;bb=chroma;break;case 5:rr=chroma;bb=X;break;}
        float cl=(54*rr+183*gg+19*bb)/256;
        float ci=m*8,ct=ci-(int)ci;int c=Math.min(7,(int)ci);if(m>=1)ct=1;
        float base=p.curve[c]*(1-ct)+p.curve[c+1]*ct+light;
        float sw=(1-m)*(1-m),hw=m*m,mw=2*m*(1-m);
        // Suppress tints on absolute black and protect delicate near-white values.
        float dark=Math.min(1,.22f+m*4);
        if(p==PROFILES[1]||p==PROFILES[5]||p==PROFILES[7]||p==PROFILES[12]||p==PROFILES[14]){
            // Ease split toning out of speculars, then compress chroma as a unit at the gamut boundary.
            float shoulder=clamp((m-.7f)/.30f,0,1);
            dark*=1-.94f*shoulder*shoulder*(3-2*shoulder);
            float red=rr-cl+dark*(p.shadow[0]*sw+p.mid[0]*mw+p.high[0]*hw);
            float green=gg-cl+dark*(p.shadow[1]*sw+p.mid[1]*mw+p.high[1]*hw);
            float blue=bb-cl+dark*(p.shadow[2]*sw+p.mid[2]*mw+p.high[2]*hw);
            float warm=clamp((R-B-4)/25,0,1)*clamp((R-G+2)/16,0,1)*clamp((G-B+9)/14,0,1);
            float portrait=.38f*warm;
            red+=(R-l-red)*portrait;green+=(G-l-green)*portrait;blue+=(B-l-blue)*portrait;
            base+=(l-base)*portrait*.45f;
            float scale=Math.min(1,Math.min((253-base)/Math.max(1,Math.max(red,Math.max(green,blue))),
                base/Math.max(1,-Math.min(red,Math.min(green,blue)))));
            return pack(base+red*scale,base+green*scale,base+blue*scale);
        }
        return pack(base+rr-cl+dark*(p.shadow[0]*sw+p.mid[0]*mw+p.high[0]*hw),
            base+gg-cl+dark*(p.shadow[1]*sw+p.mid[1]*mw+p.high[1]*hw),
            base+bb-cl+dark*(p.shadow[2]*sw+p.mid[2]*mw+p.high[2]*hw));
    }

    // Best-fit affine preview on Android 12. Fitting a uniform grid makes the
    // RGB axes orthogonal around their means, so each slope is independent.
    static float[] matrix(int[] lut){
        float[] matrix=new float[20];
        matrix[18]=1;
        for(int channel=0;channel<3;channel++){
            double sum=0, dr=0,dg=0,db=0,den=0;
            for(int g=0;g<SIZE;g++)for(int b=0;b<SIZE;b++)for(int r=0;r<SIZE;r++){
                int rgb=lut[(g*SIZE+b)*SIZE+r], val=rgb>>>(16-channel*8)&255;
                double R=r*255.0/(SIZE-1)-127.5,G=g*255.0/(SIZE-1)-127.5,B=b*255.0/(SIZE-1)-127.5;
                sum+=val;dr+=R*val;dg+=G*val;db+=B*val;den+=R*R;
            }
            int i=channel*5;
            matrix[i]=(float)(dr/den);
            matrix[i+1]=(float)(dg/den);
            matrix[i+2]=(float)(db/den);
            matrix[i+4]=(float)(sum/lut.length-127.5*(dr+dg+db)/den);
        }
        return matrix;
    }
    static byte[] encode(int i)throws IOException{
        Profile p=PROFILES[i];
        int[] pixels=p.lut();
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(pixels.length*3+160);
        try(DataOutputStream output=new DataOutputStream(bytes)){
            output.writeInt(FORMAT);
            output.writeByte(SIZE);
            output.writeByte(i);
            output.writeUTF(NAMES[i]);
            output.writeInt(p.spatial);
            output.writeFloat(p.grain);output.writeFloat(p.vignette);
            output.writeFloat(p.softness);output.writeFloat(p.glow);
            for(float value:matrix(pixels))output.writeFloat(value);
            for(int rgb:pixels){output.writeByte(rgb>>>16);output.writeByte(rgb>>>8);output.writeByte(rgb);}
        }
        return bytes.toByteArray();
    }
    public static void main(String[] args)throws IOException{
        boolean verify=args.length==1&&args[0].equals("--verify");
        if(!verify&&(args.length!=1||!args[0].equals("--write")))throw new IllegalArgumentException("--write or --verify");
        Path root=Path.of("app/src/main/filters");
        if(!verify)Files.createDirectories(root.resolve("looks"));
        long bytes=0;
        if(PROFILES.length!=NAMES.length)throw new AssertionError("Profile count");
        for(int i=1;i<PROFILES.length;i++){
            byte[] expected=encode(i);bytes+=expected.length;
            Path path=root.resolve(asset(i));
            if(verify){
                if(!Arrays.equals(expected,Files.readAllBytes(path)))throw new AssertionError("Rebuild LUT "+i);
            }else Files.write(path,expected);
        }
        System.out.println((verify?"Verified ":"Baked ")+(NAMES.length-1)+" LUTs, "+bytes+" bytes");
    }
}
