package in.smartcamera.photo;

import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import androidx.camera.view.PreviewView;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** No camera snapshots or CPU per-frame rendering. One pending selection at a time. */
final class LookPreview {
    private final PreviewView camera;
    private final PhotoLooks.Store store;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Runnable draw=this::render;
    private final Runnable failure;
    private final ColorDrawable zoomTint=new ColorDrawable(android.graphics.Color.BLACK);
    private int tintLook=-1;
    private PhotoLooks.Selection selected;
    private GpuLook gpu;
    private boolean warm;
    private boolean paused=true,closed,loading,posted,shaderFailed;
    private int index,amount;
    LookPreview(PreviewView camera,PhotoLooks.Store store,Runnable failure){
        this.camera=camera;this.store=store;this.failure=failure;
        camera.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(selected!=null&&((r-l)!=(or-ol)||(b-t)!=(ob-ot)))schedule();
        });
    }
    private int generation;
    void reload(){generation++;selected=null;gpu=null;refresh();}
    void lighter(boolean enabled){if(warm!=enabled){warm=enabled;refresh();}}
    void select(int next,int percent){
        if(closed)return;
        amount=percent;
        if(index!=next){
            index=next;
            selected=null;
            camera.setRenderEffect(null);
        }
        refresh();
    }
    private void refresh(){
        if(paused||closed)return;
        if(ZoomFilters.contains(index)&&amount>0){
            if(tintLook!=index){
                zoomTint.setColorFilter(new ColorMatrixColorFilter(ZoomFilters.matrix(index,100)));
                tintLook=index;
            }
            zoomTint.setAlpha(Math.round(ZoomFilters.PREVIEW_ALPHA*amount/100f));
            if(camera.getForeground()!=zoomTint)camera.setForeground(zoomTint);
            return;
        }
        if(camera.getForeground()==zoomTint)camera.setForeground(null);
        if(index==0||amount<=0){
            camera.setRenderEffect(null);
            if(index==0){gpu=null;selected=null;}
            return;
        }
        if(selected!=null){schedule();return;}
        if(loading)return;
        loading=true;
        int requested=index,token=generation;
        worker.execute(()->{
            PhotoLooks.Selection loaded=null;
            try{loaded=store.load(requested,100);}
            catch(IOException|RuntimeException|OutOfMemoryError e){android.util.Log.w("smartCamera","Look load failed",e);}
            final PhotoLooks.Selection ready=loaded;
            main.post(()->{
                loading=false;
                if(closed||paused)return;
                if(index!=requested||token!=generation){refresh();return;}
                if(ready==null){failure.run();return;}
                selected=ready;
                refresh();
            });
        });
    }
    private void schedule(){
        if(!posted&&!paused&&!closed){posted=true;camera.postOnAnimation(draw);}
    }
    private void render(){
        posted=false;
        if(paused||closed||selected==null||amount<=0||camera.getWidth()==0||camera.getHeight()==0)return;
        PhotoLooks.Selection s=amount==100?selected:new PhotoLooks.Selection(index,amount,selected.profile,selected.lut!=selected.profile.table);
        if(Build.VERSION.SDK_INT>=33&&!shaderFailed&&!warm){
            try{
                if(gpu==null)gpu=new GpuLook();
                camera.setRenderEffect(gpu.effect(s,camera.getWidth(),camera.getHeight()));
                return;
            }catch(RuntimeException|LinkageError|OutOfMemoryError e){
                shaderFailed=true;gpu=null;
                android.util.Log.w("smartCamera","Using colour preview",e);
            }
        }
        // Android 12: a fitted hardware colour transform keeps the live feed fluid.
        // Optical and illustration effects are rendered in full when the shutter fires.
        camera.setRenderEffect(RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(s.previewMatrix())));
    }
    boolean readyForTest(){return !loading&&!posted&&(index==0||amount==0||selected!=null||camera.getForeground()==zoomTint);}
    void pause(){
        paused=true;camera.removeCallbacks(draw);posted=false;
        camera.setRenderEffect(null);gpu=null;selected=null;
        if(camera.getForeground()==zoomTint)camera.setForeground(null);
    }
    void resume(){paused=false;refresh();}
    void close(){closed=true;pause();worker.shutdown();}
}
