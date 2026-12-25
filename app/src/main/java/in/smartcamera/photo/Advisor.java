package in.smartcamera.photo;

/** Thumbnail only. These describe evidence in a picture, never the identity of a person. */
final class Advisor {
    final String scene,tip;
    final int look,amount;
    Advisor(String scene,int look,int amount,String tip){
        this.scene=scene;this.look=look;this.amount=amount;this.tip=tip;
    }
    static Advisor study(int[] pixels,boolean flash){
        int dark=0,white=0,warm=0,cool=0,n=0;long sum=0;
        int step=Math.max(1,pixels.length/20000);
        for(int i=0;i<pixels.length;i+=step){
            int p=pixels[i],y=Burst.y(p);if((p>>>24)==0)continue;
            n++;sum+=y;
            if(y<58)dark++;
            if(y>=232)white++;
            if(y>45&&y<225){
                if(PhotoLooks.r(p)-PhotoLooks.b(p)>36)warm++;
                if(PhotoLooks.b(p)-PhotoLooks.r(p)>28)cool++;
            }
        }
        if(n==0)return new Advisor("Waiting for preview",0,0,"Wait for the viewfinder to open.");
        if(flash)return dark>n*.4?new Advisor("Flash at night",12,55,"Keep a little distance from your subject."):
            new Advisor("Direct flash",5,65,"Angle away from mirrors and shiny walls.");
        if(dark>n*.19&&white>n*.07)return new Advisor("High contrast",5,45,"Place your subject closer to the light.");
        if(sum<n*74L)return new Advisor("Low light",12,55,"Brace the phone against a steady surface.");
        if(white>n*.14)return new Advisor("Bright light",14,55,"Keep bright light just outside the frame.");
        if(warm>n*.29)return new Advisor("Warm light",7,50,"Keep a single light source on the face.");
        if(cool>n*.23)return new Advisor("Cool light",1,65,"Place the main subject against a plain background.");
        return new Advisor("Daylight",14,70,"Leave space in the direction your subject faces.");
    }

    // Strong wide gradients with little single-pixel contrast suggest softness.
    // A blank wall, noisy shadows or a dark frame are insufficient evidence.
    static boolean soft(int[] a,int w,int h){
        long narrow=0,wide=0;
        int stride=Math.max(1,Math.min(w,h)/200),n=0;
        for(int y=3;y<h-3;y+=stride)for(int x=3;x<w-3;x+=stride){
            int i=y*w+x;
            int dx=Math.abs(Burst.y(a[i+3])-Burst.y(a[i-3]));
            int dy=Math.abs(Burst.y(a[i+3*w])-Burst.y(a[i-3*w]));
            if(Math.max(dx,dy)<38)continue;
            int step=dx>dy?1:w;
            int peak=0;
            for(int j=-2;j<=2;j++)peak=Math.max(peak,Math.abs(Burst.y(a[i+(j+1)*step])-Burst.y(a[i+(j-1)*step])));
            narrow+=peak;wide+=Math.max(dx,dy);n++;
        }
        return n>=45&&narrow<wide*.54;
    }
}
