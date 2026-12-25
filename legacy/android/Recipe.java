package in.smartcamera.photo;

import java.nio.ByteBuffer;
import java.util.Base64;

/** A compact affine grade. Only matrix coefficients are shared. */
public final class Recipe {
    static float clamp(double v,double lo,double hi){return (float)Math.max(lo,Math.min(hi,v));}
    // Estimate a colour cast separately for dark and bright pixels.
    static double[] stats(int[] pixels){
        double[] out=new double[10];
        double square=0;
        if(pixels.length==0)throw new IllegalArgumentException();
        for(int p:pixels){
            double l=Burst.y(p),v=l/255;
            out[0]+=l;
            square+=l*l;
            out[2]+=1-v;
            out[3]+=v;
            for(int i=0;i<3;i++){
                double chroma=((p>>(16-i*8))&255)-l;
                out[4+i]+=(1-v)*chroma;
                out[7+i]+=v*chroma;
            }
        }
        out[0]/=pixels.length;
        out[1]=Math.sqrt(Math.max(0,square/pixels.length-out[0]*out[0]));
        for(int i=4;i<10;i++)out[i]/=Math.max(1,out[i<7?2:3]);
        return out;
    }
    public static float[] match(int[] source,int[] reference){
        double[] a=stats(source), b=stats(reference);
        float contrast=clamp((b[1]+14)/(a[1]+14),.78,1.25);
        float lift=clamp(b[0]-a[0],-30,30);
        float[] m=Looks.matrix(0,0);
        float[] y={.2126f,.7152f,.0722f};
        for(int i=0;i<3;i++){
            float lo=clamp(b[i+4]-a[i+4],-36,36),hi=clamp(b[i+7]-a[i+7],-36,36);
            for(int j=0;j<3;j++)m[i*5+j]+=(contrast-1+(hi-lo)/255)*y[j];
            m[i*5+4]=lo+lift+(float)(a[0]*(1-contrast));
        }
        return m;
    }
    public static float[] mix(float[] grade,int strength){
        float[] m=Looks.matrix(0,0);
        for(int i=0;i<15;i++)m[i]+=(grade[i]-m[i])*clamp(strength/100f,0,1);
        return m;
    }
    public static String encode(float[] m){
        ByteBuffer data=ByteBuffer.allocate(48);
        for(int i=0;i<15;i++)if(i%5!=3)data.putFloat(m[i]);
        return "SC1-"+Base64.getUrlEncoder().encodeToString(data.array());
    }
    public static float[] decode(String text){
        if(text==null||text.length()!=68||!text.startsWith("SC1-"))throw new IllegalArgumentException();
        ByteBuffer data=ByteBuffer.wrap(Base64.getUrlDecoder().decode(text.substring(4)));
        float[] m=Looks.matrix(0,0);
        for(int i=0;i<15;i++)if(i%5!=3){
            float v=data.getFloat();
            if(!Float.isFinite(v)||Math.abs(v)>(i%5==4?150:3))throw new IllegalArgumentException();
            m[i]=v;
        }
        return m;
    }
}