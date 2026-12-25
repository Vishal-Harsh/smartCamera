package in.smartcamera.photo;

/** Pure Java, opaque sRGB pixels. All shifts map anchor coordinates into the candidate. */
public final class Burst {
    /** 0 single, 1 rank, 2 merge. Ignore global brightness shifts from auto exposure. */
    public static int suggest(int[] first,int[] second){
        if(first==null||second==null||first.length!=second.length||second.length==0)return 0;
        long luminance=0,change=0;
        for(int i=0;i<second.length;i++){
            int l=y(second[i]);
            luminance+=l;
            change+=l-y(first[i]);
        }
        long offset=change/second.length;
        int changed=0;
        for(int i=0;i<second.length;i++)
            if(Math.abs(y(second[i])-y(first[i])-offset)>25)changed++;
        if(changed>second.length/12)return 1;
        return luminance<82L*second.length?2:0;
    }
    static int y(int p) {
        return (54*((p>>16)&255)+183*((p>>8)&255)+19*(p&255))>>8;
    }
    // Normalized gradient energy, with a noise floor and extra weight near the centre.
    public static double score(int[] a,int w,int h) {
        if(w<5||h<5||w*h!=a.length)return 0;
        double detail=0,weight=0,clip=0;
        for(int j=2;j<h-2;j++)for(int i=2;i<w-2;i++){
            int k=j*w+i;
            int m=(Math.abs(2*(y(a[k+1])-y(a[k-1]))+y(a[k+w+1])-y(a[k+w-1])+y(a[k-w+1])-y(a[k-w-1]))
                  +Math.abs(2*(y(a[k+w])-y(a[k-w]))+y(a[k+w+1])-y(a[k-w+1])+y(a[k+w-1])-y(a[k-w-1])))/4;
            int f=i>w/4&&i<3*w/4&&j>h/4&&j<3*h/4?3:1;
            int v=y(a[k]);
            if(v<7||v>248)clip+=f;
            double edge=Math.min(160,Math.max(0,m-14));
            detail+=edge*edge*f;
            weight+=f;
        }
        return Math.sqrt(detail/weight)*(1-.65*clip/weight)-5*clip/weight;
    }

    static int[] small(int[] a,int w,int h){
        int[] b=new int[(w/4)*(h/4)];
        for(int j=0;j<h/4;j++)for(int i=0;i<w/4;i++){
            int sum=0;
            for(int u=0;u<4;u++)for(int v=0;v<4;v++)sum+=y(a[(4*j+v)*w+4*i+u]);
            b[j*(w/4)+i]=(sum/16)*0x010101;
        }
        return b;
    }
    static int[] search(int[] a,int[] b,int w,int h,int x,int z,int radius,int margin){
        double best=Double.MAX_VALUE;
        int[] out={0,0,255};
        int step=Math.max(1,Math.min(w,h)/80);
        for(int dy=z-radius;dy<=z+radius;dy++)for(int dx=x-radius;dx<=x+radius;dx++){
            int err=0,n=0;
            for(int j=margin;j<h-margin;j+=step)for(int i=margin;i<w-margin;i+=step){
                int k=j*w+i;
                err+=Math.min(48,Math.abs(y(a[k])-y(b[k+dy*w+dx])));
                n++;
            }
            if(n==0)continue;
            double loss=(double)err/n+.005*(Math.abs(dx)+Math.abs(dy));
            if(loss<best){best=loss;out=new int[]{dx,dy,err/n};}
        }
        return out;
    }
    public static int[] align(int[] a,int[] b,int w,int h){
        if(w<64||h<64||a.length!=w*h||b.length!=a.length)return null;
        int r=Math.min(10,Math.min(w,h)/20);
        int[] d=search(small(a,w,h),small(b,w,h),w/4,h/4,0,0,r,r);
        int[] fine=search(a,b,w,h,d[0]*4,d[1]*4,4,4*r+4);
        return fine[2]>16?null:fine;
    }
    private static double mean(int[] pixels){
        long sum=0;
        for(int v:pixels)sum+=y(v);
        return sum/(double)pixels.length;
    }
    private static int[] normalized(int[] pixels,double mean){
        double variance=0;
        for(int v:pixels){double d=y(v)-mean;variance+=d*d;}
        double scale=38/Math.max(10,Math.sqrt(variance/pixels.length));
        int[] out=new int[pixels.length];
        for(int i=0;i<out.length;i++)out[i]=(int)Math.max(0,Math.min(255,128+scale*(y(pixels[i])-mean)))*0x010101;
        return out;
    }
    /** Map a darker exposure into highlights or a brighter one into shadows. */
    public static int exposure(int[] ref,int[] out,int[] next,int w,int h,boolean darker){
        double m=mean(ref),n=mean(next);
        if(darker?m-n<3:n-m<3)return 0;
        int[] a=normalized(ref,m),b=normalized(next,n);
        int[] d=align(a,b,w,h);
        if(d==null)return 0;
        int count=0;
        for(int row=Math.max(0,-d[1]);row<Math.min(h,h-d[1]);row++)
            for(int x=Math.max(0,-d[0]);x<Math.min(w,w-d[0]);x++){
                int i=row*w+x,k=i+d[0]+d[1]*w;
                int light=y(ref[i]),other=y(next[k]);
                if(darker?other>=light:other<=light)continue;
                int diff=Math.abs(y(a[i])-y(b[k]));
                // Normalized intensity alone can match a different colour.
                if(diff>29)continue;
                int red=((ref[i]>>16)&255)-(ref[i]&255),nextRed=((next[k]>>16)&255)-(next[k]&255);
                int green=((ref[i]>>8)&255)-light,nextGreen=((next[k]>>8)&255)-other;
                if(Math.abs(red-nextRed)>42||Math.abs(green-nextGreen)>19)continue;
                count++;
                double t=Math.max(0,Math.min(1,(darker?light-128:128-light)/127.0));
                if(t==0)continue;
                double blend=.50*t*t*(3-2*t)*Math.min(1,(30-diff)/15.);
                int pixel=0xff000000;
                for(int s=0;s<24;s+=8){
                    int v=(ref[i]>>s)&255,u=(next[k]>>s)&255;
                    pixel|=Math.round((float)(v+blend*(u-v)))<<s;
                }
                out[i]=pixel;
            }
        return count;
    }
    static boolean stationary(int p,int q){
        return Math.abs(y(p)-y(q))<=19&&Math.max(delta(p,q,0),Math.max(delta(p,q,8),delta(p,q,16)))<=26;
    }
    static int recoverTone(int p,boolean night){
        int v=y(p);
        float shadow=Math.min(1,v/30f)*Math.max(0,1-v/155f);
        float bright=Math.max(0,(v-180)/75f);
        int change=Math.round(shadow*shadow*(night?23:15)-bright*bright*(night?6:11));
        int rgb=0xff000000;
        for(int c=0;c<24;c+=8)rgb|=Math.max(0,Math.min(255,((p>>c)&255)+change))<<c;
        return rgb;
    }
    /** Lift shadow detail where the burst has at least two agreeing neighbours. */
    static void liftNight(int[] pixels,byte[] counts){
        for(int i=0;i<pixels.length;i++){
            if(counts[i]<2)continue;
            int p=pixels[i],light=y(p);
            float shadows=Math.max(0,1-light/170f);
            float signal=Math.min(1,Math.max(0,(light-5)/24f));
            float gain=1+.8f*shadows*shadows*signal;
            int rgb=0xff000000;
            for(int shift=0;shift<24;shift+=8)
                rgb|=Math.min(255,Math.round((p>>shift&255)*gain))<<shift;
            pixels[i]=rgb;
        }
    }
    static int delta(int a,int b,int s){return Math.abs(((a>>s)&255)-((b>>s)&255));}
    // Reject large channel differences locally to retain subjects that move.
    public static int combine(int[] anchor,int[] next,int w,int h,byte[] counts){
        int[] d=align(anchor,next,w,h);
        if(d==null)return 0;
        int accepted=0;
        for(int j=Math.max(0,-d[1]);j<Math.min(h,h-d[1]);j++){
            for(int i=Math.max(0,-d[0]);i<Math.min(w,w-d[0]);i++){
                int k=j*w+i;
                int a=anchor[k],b=next[k+w*d[1]+d[0]];
                if(Math.max(delta(a,b,0),Math.max(delta(a,b,8),delta(a,b,16)))>24)continue;
                int n=counts[k]+1;
                int p=0xff000000;
                for(int s=0;s<24;s+=8)
                    p|=((((a>>s)&255)*n+((b>>s)&255)+(n+1)/2)/(n+1))<<s;
                anchor[k]=p;
                counts[k]++;
                accepted++;
            }
        }
        return accepted;
    }
}
