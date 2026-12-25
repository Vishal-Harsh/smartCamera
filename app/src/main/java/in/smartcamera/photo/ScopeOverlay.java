package in.smartcamera.photo;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.view.View;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** Opt-in, under 2 Hz. The worker downsamples to at most 160 x 240. */
final class ScopeOverlay extends View {
    static final int OFF=0,HIST=1,ZEBRA=2,PEAK=3,ALL=4;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Supplier<Bitmap> source;
    private final Runnable poll=this::sample;
    private boolean running,inFlight,closed;
    private int mode;
    private int[] hist;
    private Bitmap marks;
    private final Rect dest=new Rect();
    private long generation;
    ScopeOverlay(Context ctx,Supplier<Bitmap> source){
        super(ctx);this.source=source;setClickable(false);setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    int mode(){return mode;}
    static String name(int mode){return switch(mode){case HIST->"Histogram";case ZEBRA->"Zebras";case PEAK->"Peaking";case ALL->"All scopes";default->"Scopes off";};}
    void setMode(int mode){
        generation++;this.mode=mode;hist=null;marks=null;invalidate();
        if(mode==OFF)pause();else resume();
    }
    void resume(){
        if(closed||mode==OFF||running)return;running=true;main.post(poll);
    }
    void pause(){generation++;running=false;main.removeCallbacks(poll);hist=null;marks=null;invalidate();}
    void close(){pause();closed=true;io.shutdown();}
    private void sample(){
        if(!running)return;
        main.postDelayed(poll,mode==HIST?900:600);
        if(inFlight||!isShown()||mode==OFF)return;
        Bitmap b;
        try{b=source.get();}catch(RuntimeException|OutOfMemoryError e){return;}
        if(b==null)return;
        inFlight=true;final int selected=mode;long token=generation;
        io.execute(()->{
            int[] pixels=null,histogram=null,overlay=null;int w=0,h=0;
            try{
                w=Math.min(160,b.getWidth());h=Math.max(1,Math.round((float)w*b.getHeight()/b.getWidth()));
                h=Math.min(h,240);
                Bitmap small=Bitmap.createScaledBitmap(b,w,h,true);
                try{pixels=Stack.pixels(small);}finally{if(small!=b)small.recycle();}
                if(selected==HIST||selected==ALL)histogram=Detail.histogram(pixels);
                if(selected!=HIST)overlay=new int[pixels.length];
                if(selected!=HIST)for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){
                    int i=y*w+x;
                    if((selected==ZEBRA||selected==ALL)&&Detail.zebra(pixels[i])&&(x+y)%5<2)
                        overlay[i]=Burst.y(pixels[i])<=8?0xce6aa9ff:0xd0ffba60;
                    if(overlay[i]==0&&(selected==PEAK||selected==ALL)&&Detail.peak(pixels,w,h,x,y))
                        overlay[i]=0xd06dffd4;
                }
            }catch(RuntimeException|OutOfMemoryError ignored){}finally{b.recycle();}
            final int[] hs=histogram;
            Bitmap next=null;
            if(overlay!=null)try{next=Bitmap.createBitmap(overlay,w,h,Bitmap.Config.ARGB_8888);}catch(OutOfMemoryError ignored){}
            final Bitmap os=next;
            main.post(()->{inFlight=false;if(running&&mode==selected&&token==generation){hist=hs;marks=os;invalidate();}});
        });
    }
    @Override protected void onDraw(Canvas canvas){
        if(mode==OFF)return;
        if(marks!=null&&mode!=HIST){
            dest.set(0,0,getWidth(),getHeight());
            canvas.drawBitmap(marks,null,dest,null);
        }
        if(hist!=null&&(mode==HIST||mode==ALL)){
            float x=12,y=12,w=Math.min(getWidth()*.43f,250),h=Math.min(getHeight()*.16f,115);
            pen.setColor(0xb0081926);canvas.drawRect(x,y,x+w,y+h,pen);
            int max=1;for(int n:hist)max=Math.max(max,n);
            pen.setColor(RetroUi.AMBER);
            for(int i=0;i<hist.length;i++){float bar=h*(float)Math.sqrt((double)hist[i]/max);canvas.drawRect(x+i*w/64,y+h-bar,x+(i+1)*w/64,y+h,pen);}
        }
    }
}
