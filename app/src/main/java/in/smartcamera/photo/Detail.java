package in.smartcamera.photo;

import java.util.*;

/** Bounded, deterministic, sensor-independent reconstruction primitives. */
final class Detail {
    static final class Shift{final float x;final float y;final float error;Shift(float x, float y, float error){this.x=x;this.y=y;this.error=error;}float x(){return x;}float y(){return y;}float error(){return error;} public String toString(){return "Shift("+x+", "+y+", "+error+")";}}
    static final class Frame{final int[] pixels;final int w;final int h;final Shift shift;Frame(int[] pixels, int w, int h, Shift shift){this.pixels=pixels;this.w=w;this.h=h;this.shift=shift;}int[] pixels(){return pixels;}int w(){return w;}int h(){return h;}Shift shift(){return shift;}}
    static int clamp(int v,int lo,int hi){return Math.max(lo,Math.min(hi,v));}
    static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    static int channel(int p,int s){return p>>>s&255;}
    static int blend(int a,int b,float t){
        int p=0xff000000;
        for(int s=0;s<24;s+=8)p|=clamp(Math.round(channel(a,s)+(channel(b,s)-channel(a,s))*t),0,255)<<s;
        return p;
    }
    static int sample(int[] a,int w,int h,float x,float y){
        x=clamp(x,0,w-1);y=clamp(y,0,h-1);
        int ix=(int)x,iy=(int)y,nx=Math.min(w-1,ix+1),ny=Math.min(h-1,iy+1);
        float fx=x-ix,fy=y-iy;
        int wx=(int)(fx*256+.5f),wy=(int)(fy*256+.5f);
        int w0=(256-wx)*(256-wy),w1=wx*(256-wy),w2=(256-wx)*wy,w3=wx*wy;
        int p=a[iy*w+ix],q=a[iy*w+nx],r=a[ny*w+ix],t=a[ny*w+nx],rgb=0xff000000;
        for(int c=0;c<24;c+=8)rgb|=((channel(p,c)*w0+channel(q,c)*w1+channel(r,c)*w2+channel(t,c)*w3+32768)>>16)<<c;
        return rgb;
    }
    static float luminance(int[] a,int w,int h,float x,float y){
        int ix=(int)x,iy=(int)y;float fx=x-ix,fy=y-iy;
        return (Burst.y(a[iy*w+ix])*(1-fx)+Burst.y(a[iy*w+ix+1])*fx)*(1-fy)
             +(Burst.y(a[(iy+1)*w+ix])*(1-fx)+Burst.y(a[(iy+1)*w+ix+1])*fx)*fy;
    }
    // Refine translation after low-resolution integer registration. Positive offsets map anchor to candidate.
    static Shift refine(int[] a,int[] b,int w,int h,float seedX,float seedY){
        if(a.length!=w*h||b.length!=a.length||w<32||h<32)return null;
        int margin=(int)Math.ceil(Math.max(Math.abs(seedX),Math.abs(seedY)))+10;
        if(margin*2>=Math.min(w,h))return null;
        int stride=Math.max(1,Math.min(w,h)/95);
        int columns=(w-2*margin+stride-1)/stride,rows=(h-2*margin+stride-1)/stride;
        int[] points=new int[columns*rows];int size=0;
        for(int y=margin;y<h-margin;y+=stride)for(int x=margin;x<w-margin;x+=stride){
            int i=y*w+x,v=Burst.y(a[i]);
            int gradient=Math.abs(Burst.y(a[i+1])-Burst.y(a[i-1]))+Math.abs(Burst.y(a[i+w])-Burst.y(a[i-w]));
            if(gradient>=10&&v>=8&&v<=247)points[size++]=i;
        }
        if(size<25)return null;
        float bx=seedX,by=seedY,best=Float.MAX_VALUE;
        for(float step:new float[]{2,1,.5f,.25f}){
            float ox=bx,oy=by;
            best=Float.MAX_VALUE;
            for(int dy=-2;dy<=2;dy++)for(int dx=-2;dx<=2;dx++){
                float sx=ox+dx*step,sy=oy+dy*step;
                if(Math.abs(sx)>margin-2||Math.abs(sy)>margin-2)continue;
                double e=0;int n=0;
                int ix=(int)Math.floor(sx),iy=(int)Math.floor(sy),offset=iy*w+ix;
                float fx=sx-ix,fy=sy-iy;
                for(int k=0;k<size;k++){
                    int i=points[k],j=i+offset;
                    float sample=Burst.y(b[j]);
                    if(fx!=0)sample+=(Burst.y(b[j+1])-sample)*fx;
                    if(fy!=0)sample+=((1-fx)*Burst.y(b[j+w])+fx*Burst.y(b[j+w+1])-sample)*fy;
                    e+=Math.min(35,Math.abs(Burst.y(a[i])-sample));n++;
                    if(e>=best*size)break;
                }
                if(n<size)continue;
                if(n<25)continue;
                float loss=(float)(e/n)+.003f*(Math.abs(sx)+Math.abs(sy));
                if(loss<best){best=loss;bx=sx;by=sy;}
            }
            if(best==Float.MAX_VALUE)return null;
        }
        if(best>16)return null;
        // A good average can hide a moving foreground or a defocused alternate.
        int eligible=0,matched=0,tiles=0;
        for(int y=margin;y<h-margin;y+=stride)for(int x=margin;x<w-margin;x+=stride){
            int i=y*w+x;
            int gx=Burst.y(a[i+1])-Burst.y(a[i-1]),gy=Burst.y(a[i+w])-Burst.y(a[i-w]);
            int energy=Math.abs(gx)+Math.abs(gy);
            if(energy<12)continue;
            eligible++;
            float u=x+bx,v=y+by;
            float dx=luminance(b,w,h,u+1,v)-luminance(b,w,h,u-1,v);
            float dy=luminance(b,w,h,u,v+1)-luminance(b,w,h,u,v-1);
            if(gx*dx+gy*dy>.30f*(gx*gx+gy*gy)&&Math.abs(Burst.y(a[i])-luminance(b,w,h,u,v))<21){
                matched++;tiles|=1<<((y*3/h)*3+x*3/w);
            }
        }
        return matched<Math.max(15,eligible*.48)||Integer.bitCount(tiles)<3?null:new Shift(bx,by,best);
    }
    static boolean independent(Shift s){return s!=null&&(Math.abs(s.x-Math.round(s.x))>=.18f||Math.abs(s.y-Math.round(s.y))>=.18f);}
    static final class Motion{final int x;final int y;final float amount;Motion(int x, int y, float amount){this.x=x;this.y=y;this.amount=amount;}int x(){return x;}int y(){return y;}float amount(){return amount;}}
    static Motion estimateMotion(Frame base,List<Frame> others){
        if(others.isEmpty())return null;
        Shift shift=others.get(0).shift;double distance=Math.hypot(shift.x,shift.y);
        if(distance<1.3||distance>25)return null;
        int w=base.w,h=base.h;int[] a=base.pixels;
        int dx=Math.round((float)(shift.x/distance*2)),dy=Math.round((float)(shift.y/distance*2));
        long parallel=0,normal=0;int count=0,step=Math.max(2,Math.min(w,h)/100);
        for(int y=3;y<h-3;y+=step)for(int x=3;x<w-3;x+=step){
            int i=y*w+x;
            int p=Math.abs(Burst.y(a[i+dx+dy*w])-Burst.y(a[i-dx-dy*w]));
            int n=Math.abs(Burst.y(a[i-dy+dx*w])-Burst.y(a[i+dy-dx*w]));
            if(p+n<12)continue;
            parallel+=p;normal+=n;count++;
        }
        if(count<30||parallel*1.3>=normal)return null;
        return new Motion(dx,dy,.26f);
    }
    static int restoreMotion(int p,int[] a,int w,int h,int x,int y,Motion motion){
        if(motion==null||x<3||y<3||x>=w-3||y>=h-3)return p;
        int i=y*w+x,delta=motion.x+motion.y*w;
        int mean=(Burst.y(a[i-delta])+Burst.y(a[i+delta]))/2;
        int correction=clamp(Math.round((Burst.y(a[i])-mean)*motion.amount),-12,12),rgb=0xff000000;
        for(int c=0;c<24;c+=8)rgb|=clamp(channel(p,c)+correction,0,255)<<c;
        return rgb;
    }
    static int sharpen(int p,int left,int right,int up,int down,float strength){
        int y=Burst.y(p),mean=(Burst.y(left)+Burst.y(right)+Burst.y(up)+Burst.y(down))/4;
        int delta=y-mean;
        // Avoid amplifying flat-field noise or creating conspicuous halos.
        if(Math.abs(delta)<4)return p;
        int boost=clamp(Math.round(delta*strength),-5,5);
        int lo=Math.min(Math.min(Burst.y(left),Burst.y(right)),Math.min(Burst.y(up),Burst.y(down)));
        int hi=Math.max(Math.max(Burst.y(left),Burst.y(right)),Math.max(Burst.y(up),Burst.y(down)));
        boost=clamp(boost,Math.min(0,lo-y),Math.max(0,hi-y));
        int rgb=0xff000000;
        for(int s=0;s<24;s+=8)rgb|=clamp(channel(p,s)+boost,0,255)<<s;
        return rgb;
    }
    static int tone(int p,float shadow,float contrast,float saturation){
        float l=Burst.y(p),v=l/255f;
        float gain=shadow*(1-v)*(1-v)*Math.min(1,v*12);
        int out=0xff000000;
        for(int s=0;s<24;s+=8){
            float color=l+(channel(p,s)-l)*saturation;
            color=128+(color-128)*contrast+gain;
            out|=clamp(Math.round(color),0,255)<<s;
        }
        return out;
    }
    static int colorMatrix(int p,float[] matrix){
        if(matrix==null)return p;
        int r=channel(p,16),g=channel(p,8),b=channel(p,0),out=0xff000000;
        for(int c=0;c<3;c++)out|=clamp(Math.round(matrix[c*5]*r+matrix[c*5+1]*g+matrix[c*5+2]*b+matrix[c*5+4]),0,255)<<(16-c*8);
        return out;
    }
    // Reconstruct from distinct subpixel samples. Locally reject moving objects, occlusions and clipping.
    static int reconstruct(Frame base,List<Frame> others,float x,float y){
        int w=base.w,h=base.h;int[] a=base.pixels;
        int prior=sample(a,w,h,x,y);
        if(others.isEmpty())return prior;
        // Back-project the residual between actual offset sensor samples and the
        // reference interpolator. This retains the base interpolation in regions
        // where the other frames add no consistent new measurements.
        float dr=0,dg=0,db=0,sum=0,accepted=0;
        for(Frame f:others){
            float cx=x+f.shift.x,cy=y+f.shift.y;
            int ix=Math.round(cx),iy=Math.round(cy);
            if(ix<1||iy<1||ix>=w-1||iy>=h-1)continue;
            float rx=ix-f.shift.x,ry=iy-f.shift.y;
            if(rx<0||ry<0||rx>=w-1||ry>=h-1)continue;
            int q=f.pixels[iy*w+ix],estimate=sample(a,w,h,rx,ry);
            int err=Math.abs(Burst.y(q)-Burst.y(estimate));
            int chroma=Math.abs((channel(q,16)-channel(q,0))-(channel(estimate,16)-channel(estimate,0)));
            if(err>24||chroma>34)continue;
            float distX=cx-ix,distY=cy-iy;
            float weight=(1-err/25f)*Math.max(.2f,1-f.shift.error/20f)/( .25f+distX*distX+distY*distY);
            dr+=(channel(q,16)-channel(estimate,16))*weight;
            dg+=(channel(q,8)-channel(estimate,8))*weight;
            db+=(channel(q,0)-channel(estimate,0))*weight;
            sum+=weight;accepted+=1;
        }
        if(accepted==0||sum<.5f)return prior;
        int ax=clamp(Math.round(x),0,w-1),ay=clamp(Math.round(y),0,h-1);
        float dx=x-ax,dy=y-ay;
        float reference=1f/(.3f+dx*dx+dy*dy);
        float gain=.75f/(sum+reference);
        return 0xff000000|(clamp(Math.round(channel(prior,16)+dr*gain),0,255)<<16)
            |(clamp(Math.round(channel(prior,8)+dg*gain),0,255)<<8)
            |clamp(Math.round(channel(prior,0)+db*gain),0,255);
    }
    /** Plan output in pixels, retaining native if budget permits and upscaling by up to 1.5x per axis. */
    static long targetPixels(long nativePixels,long available){
        if(nativePixels<=0||available<=0)return 0;
        // Decoder/encoder scratch and output bitmap together; reserve is deducted by caller.
        long cap=Math.min(48000000L,available/6);
        return Math.min(cap,Math.max(nativePixels,Math.round(nativePixels*2.25)));
    }
    /** Local edge-aware detail restoration. Smooth low-contrast noise; boost structured edges.
     * Near pixels are one output pixel away, wide pixels are two native-scale taps away. */
    static int restoreDetail(int p,int left,int right,int up,int down,int farLeft,int farRight,int farUp,int farDown,boolean enabled){
        if(!enabled)return p;
        int y=Burst.y(p),l=Burst.y(left),r=Burst.y(right),u=Burst.y(up),d=Burst.y(down);
        int fl=Burst.y(farLeft),fr=Burst.y(farRight),fu=Burst.y(farUp),fd=Burst.y(farDown);
        int gradient=Math.max(Math.abs(l-r),Math.abs(u-d));
        int low=Math.min(Math.min(l,r),Math.min(u,d)),high=Math.max(Math.max(l,r),Math.max(u,d));
        int fine=4*y-l-r-u-d,wide=4*y-fl-fr-fu-fd;
        int correction;
        if(gradient<7&&high-low<10)correction=clamp(-fine/9,-5,5);
        else{
            // Luminance-only, stronger across soft edges; limit halos near black/white.
            correction=clamp(Math.round(fine*.12f+wide*.055f),-8,8);
            correction=clamp(correction,Math.min(0,low-y),Math.max(0,high-y));
        }
        int out=0xff000000;
        for(int c=0;c<24;c+=8)out|=clamp(channel(p,c)+correction,0,255)<<c;
        return out;
    }
    /** Apply small aligned low-frequency correction to high-resolution source without replacing texture. */
    static int fusionCorrection(int p,int base,int fused){
        int delta=clamp(Burst.y(fused)-128,-12,12);
        int difference=Math.abs(Burst.y(p)-Burst.y(base));
        if(difference>=24)return p;
        float mix=Math.min(1,(24-difference)/14f);
        int out=0xff000000;
        for(int c=0;c<24;c+=8){
            int chroma=clamp(channel(fused,c)-128-delta,-5,5);
            out|=clamp(channel(p,c)+Math.round(mix*(delta+chroma)),0,255)<<c;
        }
        return out;
    }
    static int[] histogram(int[] a){
        int[] hist=new int[64];for(int p:a)if((p>>>24)!=0)hist[Burst.y(p)>>2]++;return hist;
    }
    static boolean peak(int[] a,int w,int h,int x,int y){
        if(x<1||y<1||x>=w-1||y>=h-1)return false;
        int i=y*w+x;
        if((a[i-w-1]>>>24)==0||(a[i+w+1]>>>24)==0)return false;
        int dx=2*(Burst.y(a[i+1])-Burst.y(a[i-1]))+Burst.y(a[i+1-w])-Burst.y(a[i-1-w])+Burst.y(a[i+w+1])-Burst.y(a[i+w-1]);
        int dy=2*(Burst.y(a[i+w])-Burst.y(a[i-w]))+Burst.y(a[i+w+1])-Burst.y(a[i-w+1])+Burst.y(a[i+w-1])-Burst.y(a[i-w-1]);
        return dx*dx+dy*dy>44000;
    }
    static boolean zebra(int p){
        return (p>>>24)!=0&&(Burst.y(p)>=246||Burst.y(p)<=8||channel(p,16)>=253||channel(p,8)>=253||channel(p,0)>=253);
    }
    static float focusEnergy(int[] a,int w,int h,int x,int y){
        if(x<2||y<2||x>=w-2||y>=h-2)return 0;
        float score=0;
        for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
            int i=(y+dy)*w+x+dx;
            score+=Math.abs(Burst.y(a[i+1])-Burst.y(a[i-1]))+Math.abs(Burst.y(a[i+w])-Burst.y(a[i-w]));
        }
        return score;
    }
    static int focusPixel(Frame base,Frame next,int x,int y){
        int i=y*base.w+x,nx=Math.round(x+next.shift.x),ny=Math.round(y+next.shift.y);
        if(nx<2||ny<2||nx>=base.w-2||ny>=base.h-2)return base.pixels[i];
        int b=sample(next.pixels,next.w,next.h,x+next.shift.x,y+next.shift.y),a=base.pixels[i];
        if(Math.abs(Burst.y(a)-Burst.y(b))>35||Math.abs(channel(a,16)-channel(a,0)-channel(b,16)+channel(b,0))>25)return a;
        float ea=focusEnergy(base.pixels,base.w,base.h,x,y),eb=focusEnergy(next.pixels,next.w,next.h,nx,ny);
        return blend(a,b,clamp((eb-ea-20)/(ea+100),0,.92f));
    }
    static int reflectionPixel(int anchor,int[] candidates){
        // A moving bright reflection is reduced only when two other aligned samples agree.
        if(candidates.length<2)return anchor;
        int a=candidates[0],b=candidates[1];
        if(Math.abs(Burst.y(a)-Burst.y(b))>14||Math.abs(channel(a,16)-channel(b,16))>22||Math.abs(channel(a,0)-channel(b,0))>22)return anchor;
        int median=blend(a,b,.5f);
        int delta=Burst.y(anchor)-Burst.y(median);
        if(delta<=28)return anchor;
        for(int c=0;c<24;c+=8)if(Math.abs(channel(anchor,c)-channel(median,c)-delta)>22)return anchor;
        // Only subtract a neutral component, preserving the anchor's chroma and edges.
        int amount=Math.round(.82f*delta),result=0xff000000;
        for(int c=0;c<24;c+=8)result|=Math.max(0,channel(anchor,c)-amount)<<c;
        return result;
    }
    // Sparse star registration: compare bright local maxima on a dark field.
    static Shift stars(int[] a,int[] b,int w,int h){
        List<int[]> left=starPoints(a,w,h),right=starPoints(b,w,h);
        if(left.size()<4||right.size()<4)return null;
        int best=0,bx=0,by=0;double bestErr=Double.MAX_VALUE;
        for(int[] p:left)for(int[] q:right){
            int dx=q[0]-p[0],dy=q[1]-p[1];
            if(Math.abs(dx)>w/8||Math.abs(dy)>h/8)continue;
            int n=0;double err=0;
            for(int[] u:left){double min=10;for(int[] v:right){double e=(u[0]+dx-v[0])*(u[0]+dx-v[0])+(u[1]+dy-v[1])*(u[1]+dy-v[1]);if(e<min)min=e;}
                if(min<=4){n++;err+=min;}}
            if(n>best||(n==best&&err<bestErr)){best=n;bestErr=err;bx=dx;by=dy;}
        }
        return best>=Math.max(4,left.size()/3)?new Shift(bx,by,(float)(bestErr/best)):null;
    }
    private static List<int[]> starPoints(int[] a,int w,int h){
        List<int[]> pts=new ArrayList<>();
        for(int y=3;y<h-3;y++)for(int x=3;x<w-3;x++){
            int i=y*w+x,v=Burst.y(a[i]);
            if(v<50)continue;
            int bg=(Burst.y(a[i-3])+Burst.y(a[i+3])+Burst.y(a[i-w*3])+Burst.y(a[i+w*3]))/4;
            if(v-bg<25)continue;
            boolean max=true;
            for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)if((dx!=0||dy!=0)&&Burst.y(a[i+dy*w+dx])>=v)max=false;
            if(max)pts.add(new int[]{x,y,v-bg});
        }
        pts.sort((u,v)->Integer.compare(v[2],u[2]));
        if(pts.size()>32)return new ArrayList<>(pts.subList(0,32));return pts;
    }
}
