package in.smartcamera.photo;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.view.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.extensions.ExtensionsManager;
import androidx.camera.extensions.ExtensionMode;
import java.io.File;
import java.util.concurrent.*;

public class MainActivity extends ComponentActivity {
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Handler main=new Handler(Looper.getMainLooper());
    LifecycleCameraController camera;
    PreviewView preview;
    TextView status,shutter,flip,flash,timer;
    View grid;
    int mode;
    int delay,remaining;
    volatile boolean paused;
    boolean busy,front,ready;
    private final Runnable tick=this::count;

    private TextView photoMode,nightMode,hdrMode,looksButton;
    private LinearLayout lookPanel;
    private LookPreview lookPreview;
    private PhotoLooks.Store lookStore;
    private int highlightedLook=0;
    private HorizontalScrollView lookScroll;
    private final TextView[] groupButtons=new TextView[3];
    private static final String[] LOOK_GROUPS={"Film","Cinema","Art"};
    private int lookGroup;
    private final TextView[] lookButtons=new TextView[PhotoLooks.NAMES.length];
    private int look,strength=100;
    private boolean renderingLook;
    private ScopeOverlay scopes;
    private TextView toolsButton;
    // 0: adaptive two-frame enhancement; 1: detail burst; 2: hardware ZSL; 3: single-frame economy.
    private int quality;
    private boolean sceneModel=false,detailRestore=true;
    private void tools(){
        if(busy)return;
        String[] entries={"Photo · "+(quality==0?"Adaptive SR":quality==1?"Detail burst":quality==2?"Action ZSL":"Fast SR"),
            "Portrait · subject mask","Glass · reflection burst","Scene recognition · "+(sceneModel?"On":"Off"),
            "Detail restoration · "+(detailRestore?"On":"Off"),"Viewfinder · "+ScopeOverlay.name(scopes.mode())};
        new android.app.AlertDialog.Builder(this).setTitle("PHOTO TOOLS").setItems(entries,(dialog,item)->{
            if(item==0)new android.app.AlertDialog.Builder(this).setTitle("Capture quality")
                .setSingleChoiceItems(new String[]{"Adaptive SR · 2 frames","Detail SR · 3 frames","Action · ZSL where supported","Fast SR · one frame"},quality,(d,i)->{
                    d.dismiss();quality=i;selectMode(PHOTO);refreshCaptureMode();
                }).setNegativeButton("Cancel",null).show();
            else if(item==1)selectMode(PORTRAIT);
            else if(item==2)selectMode(GLASS);
            else if(item==3){sceneModel=!sceneModel;getPreferences(MODE_PRIVATE).edit().putBoolean("sceneModel",sceneModel).apply();toast("Scene model "+(sceneModel?"on":"off"));}
            else if(item==4){detailRestore=!detailRestore;getPreferences(MODE_PRIVATE).edit().putBoolean("detailRestore",detailRestore).apply();}
            else if(item==5)new android.app.AlertDialog.Builder(this).setTitle("Viewfinder")
                .setSingleChoiceItems(new String[]{"Off","Histogram","Zebras","Focus peaking","All"},scopes.mode(),(d,i)->{scopes.setMode(i);d.dismiss();}).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Close",null).show();
    }
    @androidx.annotation.OptIn(markerClass=androidx.camera.core.ExperimentalZeroShutterLag.class)
    private void refreshCaptureMode(){
        if(camera==null)return;
        // Only enable the ring buffer by explicit request; hardware/flash restrictions are checked by CameraX.
        boolean action=quality==2&&mode==PHOTO&&!constrained();
        try{camera.setImageCaptureMode(action?ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG:quality==3?ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY:ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY);}
        catch(RuntimeException e){camera.setImageCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY);}
        if(ready&&mode==PHOTO){
            boolean zsl=action&&camera.getCameraInfo()!=null&&camera.getCameraInfo().isZslSupported()&&camera.getImageCaptureFlashMode()==ImageCapture.FLASH_MODE_OFF;
            message(zsl?"Action · ZSL available":quality==1?"Detail burst ready":"Photo ready");
        }
        getPreferences(MODE_PRIVATE).edit().putInt("quality",quality).apply();
    }

    boolean lookReadyForTest(){return lookPreview.readyForTest();}

    void setLook(int index,int percent){
        if(busy||index<0||index>=PhotoLooks.NAMES.length)return;
        look=index;strength=Math.max(0,Math.min(100,percent));
        for(int g=0;g<LOOK_GROUPS.length;g++)if(LOOK_GROUPS[g].equals(PhotoLooks.GROUPS[look]))showLookGroup(g);
        updateLook();
    }

    private void updateLook(){
        boolean filtered=mode==PHOTO&&look>0;
        if(filtered!=renderingLook){
            renderingLook=filtered;
            if(preview.getController()==camera)preview.setController(null);
            preview.setImplementationMode(filtered?PreviewView.ImplementationMode.COMPATIBLE:PreviewView.ImplementationMode.PERFORMANCE);
            if(mode==PHOTO)preview.setController(camera);
        }
        if(lookPreview!=null)lookPreview.select(filtered?look:0,strength);
        looksButton.setText(look==0||mode!=PHOTO?"Looks":PhotoLooks.NAMES[look]);
        if(highlightedLook!=look){
            highlight(lookButtons[highlightedLook],false);
            highlight(lookButtons[look],true);
            highlightedLook=look;
        }
    }

    private void createLooks(LinearLayout root){
        lookPanel=new LinearLayout(this);
        lookPanel.setOrientation(LinearLayout.VERTICAL);
        lookPanel.setBackground(RetroUi.plate(this,RetroUi.PANEL,RetroUi.INK,2));
        lookPanel.setVisibility(View.GONE);
        root.addView(lookPanel,-1,-2);

        LinearLayout groups=RetroUi.row(lookPanel,38);
        for(int i=0;i<LOOK_GROUPS.length;i++){final int g=i;groupButtons[i]=RetroUi.control(groups,LOOK_GROUPS[i],()->showLookGroup(g));}
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        lookScroll=scroll;
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout choices=new LinearLayout(this);
        scroll.addView(choices,new HorizontalScrollView.LayoutParams(-2,-1));
        lookPanel.addView(scroll,-1,dp(52));
        for(int i=0;i<lookButtons.length;i++){
            int selected=i;
            TextView button=RetroUi.control(choices,PhotoLooks.NAMES[i],()->{
                if(busy)return;
                look=selected;
                updateLook();
            });
            var size=(LinearLayout.LayoutParams)button.getLayoutParams();
            size.width=dp(112);
            size.weight=0;
            button.setLayoutParams(size);
            lookButtons[i]=button;
        }
        LinearLayout levels=RetroUi.row(lookPanel,44);
        TextView value=RetroUi.label(this,"Strength 100%");
        levels.addView(value,new LinearLayout.LayoutParams(dp(130),-1));
        SeekBar slider=new SeekBar(this);
        slider.setMax(100);
        slider.setProgress(100);
        slider.setContentDescription("Look strength");
        levels.addView(slider,new LinearLayout.LayoutParams(0,-1,1));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onStartTrackingTouch(SeekBar b){}
            @Override public void onStopTrackingTouch(SeekBar b){}
            @Override public void onProgressChanged(SeekBar b,int progress,boolean fromUser){
                if(!fromUser)return;
                if(busy){b.setProgress(strength);return;}
                strength=progress;
                value.setText("Strength "+strength+"%");
                lookPreview.select(mode==PHOTO?look:0,strength);
            }
        });
        highlight(lookButtons[0],true);
        showLookGroup(0);
    }
    private void showLookGroup(int group){
        lookGroup=group;
        for(int i=0;i<groupButtons.length;i++)highlight(groupButtons[i],i==group);
        for(int i=0;i<lookButtons.length;i++)
            lookButtons[i].setVisibility((i==0||PhotoLooks.GROUPS[i].equals(LOOK_GROUPS[group]))?View.VISIBLE:View.GONE);
        lookScroll.scrollTo(0,0);
    }
    private ProcessCameraProvider provider;
    private ImageCapture extensionCapture;
    private Preview extensionPreview;
    private int cameraGeneration;
    private androidx.camera.core.Camera extensionCamera;
    private long previewStartedAt;
    private boolean awaitingPreview,forceFallback;
    static final int PHOTO=0, PORTRAIT=1, GLASS=2, HDR=4, NIGHT=5;

    void selectMode(int next){
        if(busy||mode==next)return;
        boolean rebind=mode>=HDR||next>=HDR;
        if(next>=HDR||next==GLASS){
            camera.setImageCaptureFlashMode(ImageCapture.FLASH_MODE_OFF);
            flash.setText("Flash off");
        }
        if(rebind)stopCamera();
        forceFallback=false;
        mode=next;
        lookPanel.setVisibility(View.GONE);
        looksButton.setEnabled(mode==PHOTO);
        updateLook();
        highlight(photoMode,mode==PHOTO);
        highlight(nightMode,mode==NIGHT);
        highlight(hdrMode,mode==HDR);
        toolsButton.setText(mode==PORTRAIT?"Portrait":mode==GLASS?"Glass":"Tools");
        refreshCaptureMode();
        if(rebind)startCamera();
        else if(ready&&mode!=PHOTO)message(mode==PORTRAIT?"Portrait · person mask":"Glass · shift slightly between frames");
    }

    void stopCamera(){
        cameraGeneration++;
        ready=false;
        if(provider!=null&&extensionCapture!=null)provider.unbind(extensionCapture,extensionPreview);
        extensionCamera=null;
        extensionCapture=null;
        extensionPreview=null;
        camera.unbind();
    }

    private void openExtension(int generation){
        preview.setController(null);
        main.postDelayed(()->{
            if(currentCamera(generation)&&extensionCapture==null&&!ready)startStandard(++cameraGeneration);
        },2500);
        var future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            if(!currentCamera(generation))return;
            try{
                provider=future.get();
                var extensions=ExtensionsManager.getInstanceAsync(this,provider);
                extensions.addListener(()->{
                    if(!currentCamera(generation))return;
                    try{
                        var manager=extensions.get();
                        var lens=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
                        int feature=mode==NIGHT?ExtensionMode.NIGHT:ExtensionMode.HDR;
                        if(manager.isExtensionAvailable(lens,feature)){
                            var selector=manager.getExtensionEnabledCameraSelector(lens,feature);
                            var capture=new ImageCapture.Builder().build();
                            var finder=new Preview.Builder().build();
                            finder.setSurfaceProvider(preview.getSurfaceProvider());
                            extensionCamera=provider.bindToLifecycle(this,selector,finder,capture);
                            extensionCapture=capture;
                            extensionPreview=finder;
                            ready=true;
                            message(mode==NIGHT?"Night ready · Device processing":"HDR ready · Device processing");
                            return;
                        }
                    }catch(Exception e){android.util.Log.w("smartCamera","Camera extension unavailable",e);}
                    startStandard(generation);
                },getMainExecutor());
            }catch(Exception e){startStandard(generation);}
        },getMainExecutor());
    }

    private boolean currentCamera(int generation){
        return generation==cameraGeneration&&!paused&&!isDestroyed()&&!isFinishing();
    }
    private android.content.SharedPreferences prefs;
    private void highlight(TextView control,boolean selected){RetroUi.selected(control,selected);}
    private int dp(int value){return RetroUi.dp(this,value);}
    void message(String text){status.setText(text);}
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=RetroUi.screen(this);
        LinearLayout masthead=RetroUi.row(root,40);
        TextView title=RetroUi.label(this,"SMARTCAMERA");
        masthead.addView(title,new LinearLayout.LayoutParams(0,-1,2));
        TextView cameraTag=RetroUi.label(this,"STILLS");
        cameraTag.setTextColor(RetroUi.TEAL);
        masthead.addView(cameraTag,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout top=RetroUi.row(root,49);
        flash=RetroUi.control(top,"Flash off",this::flashMode);
        timer=RetroUi.control(top,"Timer off",()->{
            if(busy)return;
            delay=delay==0?3:delay==3?10:0;
            timer.setText(delay==0?"Timer off":delay+" s");
            highlight(timer,delay!=0);
        });
        TextView gridButton=RetroUi.control(top,"Grid",()->grid.setVisibility(grid.isShown()?View.GONE:View.VISIBLE));
        gridButton.setOnClickListener(v->{
            boolean on=grid.getVisibility()!=View.VISIBLE;
            grid.setVisibility(on?View.VISIBLE:View.GONE);
            highlight(gridButton,on);
            getPreferences(MODE_PRIVATE).edit().putBoolean("grid",on).apply();
        });
        status=RetroUi.control(RetroUi.row(root,43),"Starting camera…",()->{
            if(ready||busy)return;
            if(allowed()) startCamera();
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
        });
        RetroUi.display(status);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout frame=new FrameLayout(this);
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        preview=new PreviewView(this);
        frame.setBackground(RetroUi.plate(this,RetroUi.INK,RetroUi.TEAL,3));
        frame.setPadding(dp(5),dp(5),dp(5),dp(5));
        preview.setImplementationMode(PreviewView.ImplementationMode.PERFORMANCE);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        frame.addView(preview);
        lookStore=new PhotoLooks.Store(getAssets()::open);
        lookPreview=new LookPreview(preview,lookStore,()->message("Look unavailable - select Original"));
        var focusGesture=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(android.view.MotionEvent event){return true;}
            @Override public boolean onSingleTapUp(android.view.MotionEvent event){
                if(extensionCamera==null||busy)return false;
                var point=preview.getMeteringPointFactory().createPoint(event.getX(),event.getY());
                extensionCamera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(point).build());
                preview.performClick();
                return true;
            }
        });
        preview.setOnTouchListener((view,event)->extensionCamera!=null&&focusGesture.onTouchEvent(event));
        preview.getPreviewStreamState().observe(this,stream->{
            if(awaitingPreview&&stream==PreviewView.StreamState.STREAMING){
                awaitingPreview=false;
                android.util.Log.i("smartCamera","Preview streaming after "+(SystemClock.elapsedRealtime()-previewStartedAt)+" ms");
            }
        });
        grid=new View(this){
            final Paint pen=new Paint();
            protected void onDraw(Canvas c){
                pen.setColor(0x88ffffff);
                float w=getWidth(),h=getHeight();
                for(int k=1;k<3;k++){
                    c.drawLine(w*k/3,0,w*k/3,h,pen);
                    c.drawLine(0,h*k/3,w,h*k/3,pen);
                }
            }
        };
        frame.addView(grid);
        scopes=new ScopeOverlay(this,()->preview.getBitmap());frame.addView(scopes,-1,-1);
        boolean showGrid=getPreferences(MODE_PRIVATE).getBoolean("grid",false);
        grid.setVisibility(showGrid?View.VISIBLE:View.GONE);
        highlight(gridButton,showGrid);
        LinearLayout modes=RetroUi.row(root,52);
        photoMode=RetroUi.control(modes,"Photo",()->selectMode(PHOTO));
        nightMode=RetroUi.control(modes,"Night",()->selectMode(NIGHT));
        hdrMode=RetroUi.control(modes,"HDR",()->selectMode(HDR));
        RetroUi.control(modes,"Pro",()->{
            if(!allowed()||busy)return;
            stopCamera();
            startActivity(new Intent(this,ProActivity.class));
        });
        highlight(photoMode,true);
        LinearLayout edit=RetroUi.row(root,48);
        looksButton=RetroUi.control(edit,"Looks",()->{
            if(!busy&&mode==PHOTO)
                lookPanel.setVisibility(lookPanel.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);
        });
        toolsButton=RetroUi.control(edit,"Tools",this::tools);
        createLooks(root);
        quality=getPreferences(MODE_PRIVATE).getInt("quality",0);
        sceneModel=getPreferences(MODE_PRIVATE).getBoolean("sceneModel",false);
        detailRestore=getPreferences(MODE_PRIVATE).getBoolean("detailRestore",true);
        LinearLayout base=RetroUi.row(root,90);
        RetroUi.control(base,"Gallery",()->{
            if(busy)return;
            stopCamera();
            startActivity(new Intent(this,GalleryActivity.class));
        });
        shutter=RetroUi.control(base,"",this::shoot);
        shutter.setLayoutParams(new LinearLayout.LayoutParams(dp(72),dp(72)));
        shutter.setContentDescription("Take photo");
        GradientDrawable circle=new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(RetroUi.AMBER);
        circle.setStroke(dp(5),RetroUi.INK);
        shutter.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x66ffffff),circle,null));
        flip=RetroUi.control(base,"Flip",this::switchLens);
        camera=new LifecycleCameraController(this);
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE);
        camera.setImageCaptureResolutionSelector(new androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
            .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(androidx.camera.core.resolutionselector.ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build());
        refreshCaptureMode();
        preview.setController(camera);
        var request=registerForActivityResult(new ActivityResultContracts.RequestPermission(),ok->{
            if(ok)startCamera();else message("Allow camera access · Tap for settings");
        });
        if(!allowed())request.launch(Manifest.permission.CAMERA);
    }
    boolean allowed(){return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;}
    @Override protected void onResume(){super.onResume();paused=false;if(scopes!=null)scopes.resume();if(lookPreview!=null)lookPreview.resume();if(allowed()&&!ready)startCamera();}
    void startCamera(){
        if(!allowed()||paused)return;
        int generation=++cameraGeneration;
        previewStartedAt=SystemClock.elapsedRealtime();
        awaitingPreview=true;
        ready=false;
        if(mode>=HDR&&!constrained()&&!forceFallback){
            message("Checking camera support…");
            openExtension(generation);
        }else startStandard(generation);
    }
    private void startStandard(int generation){
        if(!currentCamera(generation))return;
        preview.setController(camera);
        try{
            camera.bindToLifecycle(this);
            var init=camera.getInitializationFuture();
            init.addListener(()->{
                if(!currentCamera(generation))return;
                try{
                    init.get();
                    if(camera.getCameraInfo()==null)throw new IllegalStateException();
                    ready=true;
                    message(mode==PORTRAIT?"Portrait ready":mode==GLASS?"Glass ready":mode==NIGHT?"Night ready · Burst fallback":mode==HDR?"HDR ready · Bracket fallback":"Photo ready");
                }catch(Exception e){message("Camera unavailable · Tap to retry");}
            },getMainExecutor());
        }catch(RuntimeException e){message("Camera unavailable · Tap to retry");}
    }
    void flashMode(){
        if(!ready||busy)return;
        if(mode>=HDR||mode==GLASS){toast("Flash is off in this mode");return;}
        if(camera.getCameraInfo()==null||!camera.getCameraInfo().hasFlashUnit()){toast("Flash unavailable");return;}
        boolean on=camera.getImageCaptureFlashMode()==ImageCapture.FLASH_MODE_OFF;
        camera.setImageCaptureFlashMode(on?ImageCapture.FLASH_MODE_ON:ImageCapture.FLASH_MODE_OFF);
        flash.setText(on?"Flash on":"Flash off");
    }
    void switchLens(){
        if(!ready||busy)return;
        try{
            CameraSelector lens=front?CameraSelector.DEFAULT_BACK_CAMERA:CameraSelector.DEFAULT_FRONT_CAMERA;
            boolean available=extensionCapture!=null?provider.hasCamera(lens):camera.hasCamera(lens);
            if(!available){toast("Other camera unavailable");return;}
            boolean advanced=mode>=HDR;
            if(advanced)stopCamera();
            forceFallback=false;
            camera.setImageCaptureFlashMode(ImageCapture.FLASH_MODE_OFF);
            flash.setText("Flash off");
            camera.setCameraSelector(lens);
            front=!front;
            if(advanced)startCamera();
        }catch(Exception e){toast("Cannot switch lens");if(!ready)startCamera();}
    }
    void shoot(){
        if(!ready||busy)return;
        busy=true;
        shutter.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        shutter.setAlpha(.45f);
        remaining=delay;
        count();
    }
    void count(){
        if(remaining>0){
            message("Photo in "+remaining--+" s");
            main.postDelayed(tick,1000);
            return;
        }
        remaining=-1;
        new Session(mode).capture();
    }
    boolean constrained(){
        PowerManager pm=getSystemService(PowerManager.class);
        return pm.isPowerSaveMode()||pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE
            ||getCacheDir().getUsableSpace()<160L*1024*1024;
    }
    final class Session {
        final String name="SC_"+System.currentTimeMillis();
        final File folder=Library.begin(MainActivity.this,name);
        final java.util.List<File> files=new java.util.ArrayList<>();
        final int target;
        final int shotLook=mode==PHOTO?look:0,shotStrength=strength;
        final boolean hdr,night;
        final int chosen;
        final boolean scene=sceneModel,restore=detailRestore;
        final ImageCapture deviceCapture=extensionCapture;
        int originalEV,stepEV;
        boolean bracket;
        private void setExposure(int value){
            try{
                var future=camera.getCameraControl().setExposureCompensationIndex(value);
                worker.execute(()->{
                    boolean ok=false;
                    try{ok=future.get(4,TimeUnit.SECONDS)==value;}catch(Exception ignored){}
                    if(ok)main.postDelayed(this::take,180);
                    else save();
                });
            }catch(RuntimeException e){worker.execute(this::save);}
        }
        private void take(){
            if(paused||isDestroyed()||(!files.isEmpty()&&constrained())){worker.execute(this::save);return;}
            File file=new File(folder,files.size()+".jpg");
            try{
                var output=new ImageCapture.OutputFileOptions.Builder(file).build();
                ImageCapture.OnImageSavedCallback callback=
                    new ImageCapture.OnImageSavedCallback(){
                        public void onError(ImageCaptureException e){
                            file.delete();
                            if(deviceCapture!=null&&files.isEmpty()){
                                Library.finish(folder,true);
                                main.post(()->{
                                    busy=false;shutter.setAlpha(1);
                                    if(!paused&&!isDestroyed()){
                                        forceFallback=true;stopCamera();startCamera();
                                        toast("Device capture failed. Fallback ready after reopening; retry the shot.");
                                    }
                                });
                            }else save();
                        }
                        public void onImageSaved(ImageCapture.OutputFileResults result){
                            files.add(file);
                            if(files.size()<target)main.post(Session.this::capture);
                            else save();
                        }
                    };
                if(deviceCapture!=null)deviceCapture.takePicture(output,worker,callback);
                else camera.takePicture(output,worker,callback);
            }catch(RuntimeException e){file.delete();worker.execute(this::save);}
        }
        Session(int choice){
            chosen=choice;
            hdr=choice==HDR;
            night=choice==NIGHT;
            if(deviceCapture==null&&hdr&&camera.getCameraInfo()!=null){
                var exp=camera.getCameraInfo().getExposureState();
                var bounds=exp.getExposureCompensationRange();
                originalEV=exp.getExposureCompensationIndex();
                float unit=exp.getExposureCompensationStep().floatValue();
                if(exp.isExposureCompensationSupported()&&unit>0){
                    stepEV=Math.min(Math.max(1,Math.round(1.5f/unit)),
                        Math.min(bounds.getUpper()-originalEV,originalEV-bounds.getLower()));
                }
            }
            boolean single=deviceCapture!=null||(choice==PHOTO&&quality>=2)||choice==PORTRAIT||(hdr&&stepEV<=0)||constrained()
                ||camera.getImageCaptureFlashMode()!=ImageCapture.FLASH_MODE_OFF;
            target=single?1:night?5:choice==PHOTO&&quality==0?2:3;
        }
        void capture(){
            if(paused||isDestroyed()||(!files.isEmpty()&&constrained())){
                worker.execute(this::save);
                return;
            }
            message(chosen==GLASS?"Glass · shift slightly "+(files.size()+1)+"/"+target:deviceCapture!=null?"Hold steady · Device processing":target==1?"Saving…":"Hold steady · "+(files.size()+1)+" / "+target);
            if(hdr&&!files.isEmpty()){
                bracket=true;
                setExposure(originalEV+(files.size()==1?-stepEV:stepEV));
            }else take();
        }
        void save(){
            if(bracket)main.post(()->{
                try{if(camera.getCameraControl()!=null)camera.getCameraControl().setExposureCompensationIndex(originalEV);}
                catch(RuntimeException ignored){}
            });
            Uri saved=null;
            String label="Capture interrupted";
            try{
                if(files.isEmpty())return;
                main.post(()->message("Processing…"));
                int pick=0;
                if(!hdr&&files.size()>1)try{pick=Stack.pick(files);}catch(OutOfMemoryError ignored){}
                File winner=files.get(pick);
                label="Save failed · Check storage";
                saved=Photos.publish(getContentResolver(),winner,name,null);
                label="Original saved";
                // Preserve the shutter-time choice even if its preview has not loaded yet.
                PhotoLooks.Selection grade;
                try{grade=lookStore.load(shotLook,shotStrength);}
                catch(java.io.IOException e){label="Original saved - look unavailable";return;}
                int processing=chosen==HDR?Enhancer.HDR:chosen==NIGHT?Enhancer.NIGHT:
                    chosen==PORTRAIT?Enhancer.PORTRAIT:chosen==GLASS?Enhancer.GLASS:Enhancer.PHOTO;
                if(!constrained()){
                    try{
                        Enhancer.Result enhanced=Enhancer.run(MainActivity.this,files,winner,name,processing,grade,scene,restore,MainActivity.this::constrained);
                        if(enhanced!=null){saved=enhanced.uri();label="Original + "+(deviceCapture!=null?"Device "+(night?"Night ":"HDR "):"")+enhanced.label();return;}
                    }catch(RuntimeException|java.io.IOException|LinkageError|OutOfMemoryError e){android.util.Log.w("smartCamera","Enhancement skipped",e);}
                }
                // Preserve the user-selected look even when the computational job has to fall back.
                if(grade!=null){
                    saved=LookRenderer.publish(MainActivity.this,winner,name+"_Look",grade);
                    label="Original + Look · SR skipped";
                }else label="Original saved · Enhancement skipped";
            }catch(Exception | OutOfMemoryError e){android.util.Log.e("smartCamera","Photo save",e);}
            finally{
                Library.finish(folder,saved!=null||files.isEmpty());
                finishShot(saved,label);
            }
        }
    }
    void finishShot(Uri uri,String label){
        main.post(()->{
            if(uri==null&&label.startsWith("Save failed"))toast("Open Gallery to retry saving");
            busy=false;
            shutter.setAlpha(1);
            message(label);
            if(isDestroyed())worker.shutdown();
        });
    }
    @Override protected void onPause(){
        paused=true;
        if(scopes!=null)scopes.pause();if(lookPreview!=null)lookPreview.pause();
        if(!busy&&mode>=HDR)stopCamera();
        if(busy&&remaining>=0){main.removeCallbacks(tick);busy=false;shutter.setAlpha(1);message("Timer cancelled");}
        super.onPause();
    }
    @Override protected void onDestroy(){if(scopes!=null)scopes.close();if(lookPreview!=null)lookPreview.close();super.onDestroy();if(!busy)worker.shutdown();}
    @Override public boolean onKeyDown(int code,KeyEvent event){
        if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN){
            if(event.getRepeatCount()==0)shoot();
            return true;
        }
        return super.onKeyDown(code,event);
    }
}
