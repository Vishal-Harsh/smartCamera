package in.smartcamera.photo;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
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

    private TextView cameraTag,photoMode,nightMode,hdrMode,looksButton;
    private LinearLayout lookPanel,modeStrip;
    private LookPreview lookPreview;
    private PhotoLooks.Store lookStore;
    private int highlightedLook=0;
    private HorizontalScrollView lookScroll;
    private LinearLayout lookChoices;
    private static final String[] LOOK_GROUPS={"Film","Cinema","Art",ZoomFilters.GROUP};
    private final TextView[] groupButtons=new TextView[LOOK_GROUPS.length];
    private final TextView[] lookButtons=new TextView[ZoomFilters.END];
    private int look,strength=100;
    private boolean renderingLook,skinGuard=true;
    private SeekBar strengthSlider;
    private TextView strengthValue;
    private void syncStrength(){
        if(strengthSlider!=null){strengthSlider.setProgress(strength);strengthValue.setText(getString(R.string.look_percent,strength));}
    }
    void saveRecipe(){
        if(look==0||strength==0||busy){toast("Choose a look first");return;}
        getPreferences(MODE_PRIVATE).edit().putInt("recipe."+look,strength).apply();
        toast(lookName(look)+" saved at "+strength+"%");
    }
    void recipes(){
        if(busy)return;
        java.util.List<Integer> ids=new java.util.ArrayList<>();
        java.util.List<String> names=new java.util.ArrayList<>();
        for(int id=1;id<lookButtons.length;id++){
            int amount=getPreferences(MODE_PRIVATE).getInt("recipe."+id,0);
            if(amount>0){ids.add(id);names.add(lookName(id)+"   "+amount+"%");}
        }
        if(ids.isEmpty()){toast("Choose a look and tap Save first");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Saved recipes").setItems(names.toArray(new String[0]),(d,i)->{
            recall(ids.get(i));
        }).show();
    }
    int recipeStrength(){return strength;}
    void recall(int id){setLook(id,getPreferences(MODE_PRIVATE).getInt("recipe."+id,suggestedStrength(id)));}
    void guard(boolean enabled){
        skinGuard=enabled;getPreferences(MODE_PRIVATE).edit().putBoolean("guard",enabled).apply();
        lookStore.guard(enabled);lookPreview.reload();
    }
    ScopeOverlay scopes;
    private TextView toolsButton;
    // 0: adaptive two-frame enhancement; 1: detail burst; 2: hardware ZSL; 3: single-frame economy.
    private int quality;
    private boolean analyzing;
    void advice(boolean coach){
        if(analyzing||busy||!ready||warm){toast("Wait for a cool, live viewfinder");return;}
        Bitmap capture;
        try{capture=preview.getBitmap();}catch(RuntimeException|OutOfMemoryError e){capture=null;}
        if(capture==null){toast("Preview not ready");return;}
        final Bitmap input=capture;
        boolean strobe=camera.getImageCaptureFlashMode()==ImageCapture.FLASH_MODE_ON;
        analyzing=true;
        worker.execute(()->{
            Advisor answer=null;
            try{
                int w=Math.min(input.getWidth(),180),h=Math.max(1,w*input.getHeight()/input.getWidth());
                Bitmap small=Bitmap.createScaledBitmap(input,w,h,true);
                try{answer=Advisor.study(Stack.pixels(small),strobe);}finally{if(input!=small)small.recycle();}
            }catch(RuntimeException|OutOfMemoryError ignored){}finally{input.recycle();}
            Advisor suggestion=answer;
            main.post(()->{
                analyzing=false;
                if(paused||isDestroyed()||isFinishing()||busy)return;
                if(suggestion==null){toast("Preview unavailable");return;}
                if(coach||suggestion.look==0){toast(suggestion.tip);return;}
                new android.app.AlertDialog.Builder(this).setTitle(suggestion.scene)
                    .setMessage(PhotoLooks.NAMES[suggestion.look]+"  /  "+suggestion.amount+"%")
                    .setPositiveButton("Use look",(d,i)->{selectMode(PHOTO);setLook(suggestion.look,suggestion.amount);})
                    .setNegativeButton("Keep current",null).show();
            });
        });
    }
    private int blurLevel=2;
    private boolean sceneModel=false,detailRestore=true;
    private void tools(){
        if(busy)return;
        String[] entries={"Photo · "+(quality==0?"Adaptive SR":quality==1?"Detail burst":quality==2?"Action":quality==4?"Best Shot":"Fast SR"),
            "Portrait · subject mask","Glass · reflection burst","Scene recognition · "+(sceneModel?"On":"Off"),
            "Detail restoration · "+(detailRestore?"On":"Off"),"Viewfinder · "+ScopeOverlay.name(scopes.mode()),"Skin Guard · "+(skinGuard?"On":"Off"),"Scene Advisor","Photo Coach"};
        new android.app.AlertDialog.Builder(this).setTitle("PHOTO TOOLS").setItems(entries,(dialog,item)->{
            if(item==0)new android.app.AlertDialog.Builder(this).setTitle("Capture quality")
                .setSingleChoiceItems(new String[]{"Adaptive SR · 2 frames","Detail SR · 3 frames","Action · ZSL where supported","Fast SR · one frame","Best Shot · keep 3 originals"},quality,(d,i)->{
                    d.dismiss();chooseQuality(i);
                }).setNegativeButton("Cancel",null).show();
            else if(item==1)new android.app.AlertDialog.Builder(this).setTitle("Portrait blur")
                .setSingleChoiceItems(new String[]{"Subtle","Natural","Strong"},blurLevel-1,(d,i)->{
                    blurLevel=i+1;d.dismiss();selectMode(PORTRAIT);message("Portrait · "+new String[]{"Subtle","Natural","Strong"}[i]);
                }).show();
            else if(item==2)selectMode(GLASS);
            else if(item==3){sceneModel=!sceneModel;getPreferences(MODE_PRIVATE).edit().putBoolean("sceneModel",sceneModel).apply();toast("Scene model "+(sceneModel?"on":"off"));}
            else if(item==4){detailRestore=!detailRestore;getPreferences(MODE_PRIVATE).edit().putBoolean("detailRestore",detailRestore).apply();}
            else if(item==5)new android.app.AlertDialog.Builder(this).setTitle("Viewfinder")
                .setSingleChoiceItems(new String[]{"Off","Histogram","Zebras","Focus peaking","All"},scopes.mode(),(d,i)->{scopes.setMode(i);if(warm)scopes.pause();d.dismiss();}).setNegativeButton("Cancel",null).show();
            else if(item==7||item==8)advice(item==8);
            else if(item==6){guard(!skinGuard);toast("Skin Guard "+(skinGuard?"on":"off"));}
        }).setNegativeButton("Close",null).show();
    }
    private boolean zslRequested,actionTuned;
    void chooseQuality(int value){
        if(busy)return;
        quality=value;
        if(mode==PHOTO)refreshCaptureMode();else selectMode(PHOTO);
    }
    @androidx.annotation.OptIn(markerClass=androidx.camera.core.ExperimentalZeroShutterLag.class)
    private void refreshCaptureMode(){
        if(camera==null)return;
        boolean action=quality==2&&mode==PHOTO;
        zslRequested=action&&!constrained()&&camera.getImageCaptureFlashMode()==ImageCapture.FLASH_MODE_OFF
            &&(camera.getCameraInfo()==null||camera.getCameraInfo().isZslSupported());
        try{camera.setImageCaptureMode(zslRequested?ImageCapture.CAPTURE_MODE_ZERO_SHUTTER_LAG:
                action||quality==3||quality==4?ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY:ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY);}
        catch(RuntimeException e){zslRequested=false;camera.setImageCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY);}
        if(ready){
            if(action||actionTuned)tuneAction(action);
            if(mode==PHOTO)message(warm?"Heat Guard · single capture":action?actionLabel():quality==1?"Detail · hold steady":
                quality==4?"Best Shot · 3 originals":"Photo ready");
        }
        getPreferences(MODE_PRIVATE).edit().putInt("quality",quality).apply();
    }
    @androidx.annotation.OptIn(markerClass=androidx.camera.core.ExperimentalZeroShutterLag.class)
    private String actionLabel(){
        boolean zsl=zslRequested&&camera.getCameraInfo()!=null&&camera.getCameraInfo().isZslSupported();
        return zsl?"Action · ZSL requested":"Action · ZSL unavailable · fast capture";
    }
    @androidx.annotation.OptIn(markerClass=androidx.camera.camera2.interop.ExperimentalCamera2Interop.class)
    private void tuneAction(boolean enabled){
        if(camera.getCameraControl()==null||camera.getCameraInfo()==null)return;
        try{
            var control=androidx.camera.camera2.interop.Camera2CameraControl.from(camera.getCameraControl());
            var info=androidx.camera.camera2.interop.Camera2CameraInfo.from(camera.getCameraInfo());
            if(actionTuned){control.clearCaptureRequestOptions();actionTuned=false;}
            if(!enabled||warm||camera.getImageCaptureFlashMode()!=ImageCapture.FLASH_MODE_OFF)return;
            // Ask the camera's metering program to favour short exposures while keeping AE in control.
            int[] modes=info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES);
            int[] controls=info.getCameraCharacteristic(android.hardware.camera2.CameraCharacteristics.CONTROL_AVAILABLE_MODES);
            if(!Hardware.supports(controls,android.hardware.camera2.CaptureRequest.CONTROL_MODE_USE_SCENE_MODE))return;
            for(int scene:new int[]{android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE_ACTION,android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE_SPORTS}){
                if(!Hardware.supports(modes,scene))continue;
                var options=new androidx.camera.camera2.interop.CaptureRequestOptions.Builder()
                    .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_MODE,android.hardware.camera2.CaptureRequest.CONTROL_MODE_USE_SCENE_MODE)
                    .setCaptureRequestOption(android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE,scene).build();
                var applied=control.setCaptureRequestOptions(options);actionTuned=true;
                applied.addListener(()->{try{applied.get();}catch(Exception e){android.util.Log.w("smartCamera","Action AE unavailable",e);}},getMainExecutor());
                break;
            }
        }catch(RuntimeException ignored){actionTuned=false;}
    }

    boolean lookReadyForTest(){return lookPreview.readyForTest();}

    private static String lookName(int index){
        return ZoomFilters.contains(index)?ZoomFilters.name(index):PhotoLooks.NAMES[index];
    }
    private static String lookGroup(int index){
        return ZoomFilters.contains(index)?ZoomFilters.GROUP:PhotoLooks.GROUPS[index];
    }
    private static int suggestedStrength(int index){
        return ZoomFilters.contains(index)?100:PhotoLooks.suggested(index);
    }
    void setLook(int index,int percent){
        if(busy||index<0||index>=lookButtons.length)return;
        look=index;strength=Math.max(0,Math.min(100,percent));
        for(int g=0;g<LOOK_GROUPS.length;g++)if(LOOK_GROUPS[g].equals(lookGroup(look)))showLookGroup(g);
        updateLook();
    }

    private void updateLook(){
        syncStrength();
        boolean filtered=mode==PHOTO&&look>0;
        if(filtered!=renderingLook){
            renderingLook=filtered;
            if(preview.getController()==camera)preview.setController(null);
            preview.setImplementationMode(filtered?PreviewView.ImplementationMode.COMPATIBLE:PreviewView.ImplementationMode.PERFORMANCE);
            if(mode==PHOTO)preview.setController(camera);
        }
        if(lookPreview!=null)lookPreview.select(filtered?look:0,strength);
        looksButton.setText(lookPanel!=null&&lookPanel.getVisibility()==View.VISIBLE?"Done":look==0||mode!=PHOTO?"Looks":lookName(look));
        if(highlightedLook!=look){
            highlight(lookButtons[highlightedLook],false);
            highlight(lookButtons[look],true);
            highlightedLook=look;
        }
    }

    void showTray(boolean open){
        lookPanel.setVisibility(open?View.VISIBLE:View.GONE);
        modeStrip.setVisibility(open?View.GONE:View.VISIBLE);
        ((View)cameraTag.getParent()).setVisibility(open?View.GONE:View.VISIBLE);
        highlight(looksButton,open);
        updateLook();
    }
    private void createLooks(LinearLayout root){
        lookPanel=new LinearLayout(this);
        lookPanel.setOrientation(LinearLayout.VERTICAL);
        lookPanel.setBackground(RetroUi.plate(this,RetroUi.INK,RetroUi.PANEL,1));
        lookPanel.setVisibility(View.GONE);
        root.addView(lookPanel,-1,-2);

        LinearLayout groups=RetroUi.row(lookPanel,38);
        for(int i=0;i<LOOK_GROUPS.length;i++){final int g=i;groupButtons[i]=RetroUi.control(groups,LOOK_GROUPS[i],()->showLookGroup(g));}
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        lookScroll=scroll;
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout choices=lookChoices=new LinearLayout(this);
        scroll.addView(choices,new HorizontalScrollView.LayoutParams(-2,-1));
        lookPanel.addView(scroll,-1,dp(52));
        for(int i:new int[]{0,5,14,12,7,1,8,6,9,2,10,13,3,11,4,15,16})addLook(choices,i);
        LinearLayout levels=RetroUi.row(lookPanel,44);
        TextView value=strengthValue=RetroUi.label(this,"100%");
        levels.addView(value,new LinearLayout.LayoutParams(dp(62),-1));
        SeekBar slider=strengthSlider=new SeekBar(this);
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
                value.setText(getString(R.string.look_percent,strength));
                lookPreview.select(mode==PHOTO?look:0,strength);
            }
        });
        LinearLayout shortcuts=RetroUi.row(lookPanel,44);
        RetroUi.control(shortcuts,"Save",this::saveRecipe);
        RetroUi.control(shortcuts,"Recipes",this::recipes);
        TextView compare=RetroUi.control(shortcuts,"Hold A/B",()->{});
        compare.setContentDescription("Hold to preview the original");
        RetroUi.hold(compare,down->{
            if(down&&busy)return;
            highlight(compare,down);
            lookPreview.select(mode==PHOTO?look:0,down?0:strength);
        });
        highlight(lookButtons[0],true);
        showLookGroup(0);
    }
    private void addLook(LinearLayout choices,int index){
        TextView button=RetroUi.control(choices,lookName(index),()->{
            if(busy)return;
            look=index;strength=suggestedStrength(look);
            updateLook();
        });
        button.setMaxLines(1);
        if(index!=0&&!ZoomFilters.contains(index))Dial.swatch(button,index);
        var size=(LinearLayout.LayoutParams)button.getLayoutParams();
        size.width=dp(121);
        size.weight=0;
        button.setLayoutParams(size);
        lookButtons[index]=button;
    }
    private void showLookGroup(int group){
        if(LOOK_GROUPS[group].equals(ZoomFilters.GROUP)&&lookButtons[ZoomFilters.FIRST]==null)
            for(int i=ZoomFilters.FIRST;i<ZoomFilters.END;i++)addLook(lookChoices,i);
        for(int i=0;i<groupButtons.length;i++)highlight(groupButtons[i],i==group);
        for(int i=0;i<lookButtons.length;i++)
            if(lookButtons[i]!=null)
                lookButtons[i].setVisibility((i==0||lookGroup(i).equals(LOOK_GROUPS[group]))?View.VISIBLE:View.GONE);
        lookScroll.scrollTo(0,0);
        if(look>0&&lookGroup(look).equals(LOOK_GROUPS[group]))
            lookScroll.post(()->lookScroll.scrollTo(Math.max(0,lookButtons[look].getLeft()-dp(12)),0));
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
            flash.setText(R.string.flash_off);
        }
        if(rebind)stopCamera();
        forceFallback=false;
        mode=next;
        showTray(false);
        looksButton.setEnabled(mode==PHOTO);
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
        if(actionTuned)tuneAction(false);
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
    private void highlight(TextView control,boolean selected){RetroUi.selected(control,selected);}
    private int dp(int value){return RetroUi.dp(this,value);}
    void message(String text){
        status.setText(text);
        cameraTag.setText(warm?"HEAT GUARD":switch(mode){
            case NIGHT->"NIGHT";case HDR->"HDR";case PORTRAIT->"PORTRAIT";case GLASS->"GLASS";
            default -> switch(quality){case 1->"DETAIL SR";case 2->"ACTION";case 3->"FAST SR";case 4->"BEST SHOT";default->"ADAPTIVE SR";};
        });
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=RetroUi.screen(this);
        cameraTag=Dial.masthead(root);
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
        Dial.icon(flash,Dial.Icon.FLASH,false);Dial.icon(timer,Dial.Icon.TIMER,false);Dial.icon(gridButton,Dial.Icon.GRID,false);
        FrameLayout frame=new FrameLayout(this);
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        status=RetroUi.control(RetroUi.row(root,38),"Starting camera…",()->{
            if(ready||busy)return;
            if(allowed()) startCamera();
            else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
        });
        RetroUi.display(status);
        status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        preview=new PreviewView(this);
        frame.setBackground(RetroUi.plate(this,0xff090a0e,RetroUi.PANEL,0));
        frame.setClipToOutline(true);
        preview.setImplementationMode(PreviewView.ImplementationMode.PERFORMANCE);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        frame.addView(preview);
        lookStore=new PhotoLooks.Store(getAssets()::open);
        skinGuard=getPreferences(MODE_PRIVATE).getBoolean("guard",true);lookStore.guard(skinGuard);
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
        scopes=new ScopeOverlay(this,()->busy||warm?null:preview.getBitmap());frame.addView(scopes,-1,-1);
        boolean showGrid=getPreferences(MODE_PRIVATE).getBoolean("grid",false);
        grid.setVisibility(showGrid?View.VISIBLE:View.GONE);
        highlight(gridButton,showGrid);
        LinearLayout modes=modeStrip=RetroUi.row(root,49);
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
                showTray(lookPanel.getVisibility()!=View.VISIBLE);
        });
        toolsButton=RetroUi.control(edit,"Tools",this::tools);
        Dial.icon(looksButton,Dial.Icon.FILM,false);Dial.icon(toolsButton,Dial.Icon.SLIDERS,false);
        createLooks(root);
        quality=getPreferences(MODE_PRIVATE).getInt("quality",0);
        sceneModel=getPreferences(MODE_PRIVATE).getBoolean("sceneModel",false);
        detailRestore=getPreferences(MODE_PRIVATE).getBoolean("detailRestore",true);
        LinearLayout base=RetroUi.row(root,84);
        TextView library=RetroUi.control(base,"Gallery",()->{
            if(busy)return;
            stopCamera();
            startActivity(new Intent(this,GalleryActivity.class));
        });
        shutter=RetroUi.control(base,"",this::shoot);
        shutter.setLayoutParams(new LinearLayout.LayoutParams(dp(76),dp(76)));
        shutter.setContentDescription("Take photo");
        Dial.shutter(shutter);
        flip=RetroUi.control(base,"Flip",this::switchLens);
        Dial.icon(library,Dial.Icon.ALBUM,true);Dial.icon(flip,Dial.Icon.FLIP,true);
        camera=new LifecycleCameraController(this);
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE);
        camera.setPreviewResolutionSelector(new androidx.camera.core.resolutionselector.ResolutionSelector.Builder()
            .setAspectRatioStrategy(androidx.camera.core.resolutionselector.AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(new androidx.camera.core.resolutionselector.ResolutionStrategy(
                new android.util.Size(1280,960),
                androidx.camera.core.resolutionselector.ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build());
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
    @Override protected void onResume(){super.onResume();paused=false;
        PowerManager pm=getSystemService(PowerManager.class);
        pm.addThermalStatusListener(getMainExecutor(),thermal);
        heat(pm.getCurrentThermalStatus());
        if(scopes!=null&&!warm)scopes.resume();if(lookPreview!=null)lookPreview.resume();if(allowed()&&!ready)startCamera();}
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
                    if(mode==PHOTO)refreshCaptureMode();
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
        if(mode==PHOTO&&quality==2)refreshCaptureMode();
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
            flash.setText(R.string.flash_off);
            if(actionTuned)tuneAction(false);
            camera.setCameraSelector(lens);
            front=!front;
            if(advanced)startCamera();else if(mode==PHOTO)refreshCaptureMode();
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
        try{new Session(mode).capture();}
        catch(IllegalStateException e){finishShot(null,"Save failed · check storage");}
    }
    private volatile boolean warm;
    private final PowerManager.OnThermalStatusChangedListener thermal=this::heat;
    void heat(int level){
        boolean hot=level>=PowerManager.THERMAL_STATUS_MODERATE;
        if(warm==hot)return;
        warm=hot;lookPreview.lighter(hot);
        if(hot){scopes.pause();toast("Heat Guard · single photo, lighter preview");}
        else if(!paused)scopes.resume();
        if(!busy&&ready&&mode==PHOTO)refreshCaptureMode();
    }
    boolean constrained(){
        PowerManager pm=getSystemService(PowerManager.class);
        return warm||pm.isPowerSaveMode()||pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE
            ||getCacheDir().getUsableSpace()<160L*1024*1024;
    }
    final class Session {
        final File folder=Library.begin(MainActivity.this,(mode==PHOTO&&quality==4?"Best_":"SC_")+System.currentTimeMillis());
        final String name=folder.getName();
        final java.util.List<File> files=new java.util.ArrayList<>();
        final int target;
        final int shotLook=mode==PHOTO?look:0,shotStrength=strength;
        final boolean hdr,night;
        final boolean bestShot=mode==PHOTO&&quality==4;
        final int intended=mode==PHOTO?(quality==1||quality==4?3:quality==0?2:1):mode==NIGHT?5:mode==HDR||mode==GLASS?3:1;
        private String report="";
        private void keepAlternates(int pick)throws java.io.IOException{
            for(int i=0;i<files.size();i++)if(i!=pick){
                String key=name+"_Frame"+(i+1);
                Photos.publish(getContentResolver(),files.get(i),key,null);
            }
        }
        final int chosen;
        final boolean scene=sceneModel,restore=detailRestore;
        final ImageCapture deviceCapture=extensionCapture;
        int originalEV,stepEV;
        boolean copiesPending;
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
                            if(file.length()==0)file.delete();
                            if(deviceCapture!=null&&files.isEmpty()){
                                Library.finish(folder,!file.exists());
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
            }catch(RuntimeException e){if(file.length()==0)file.delete();worker.execute(this::save);}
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
            boolean single=deviceCapture!=null||(choice==PHOTO&&(quality==2||quality==3))||choice==PORTRAIT||(hdr&&stepEV<=0)||constrained()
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
                if(files.size()>1)try{new File(folder,"winner-"+winner.getName()).createNewFile();}
                catch(java.io.IOException ignored){}
                saved=Photos.publish(getContentResolver(),winner,name,null);
                label="Original saved";
                if(bestShot&&files.size()>1){
                    copiesPending=true;
                    keepAlternates(pick);
                    copiesPending=false;
                    report="Best Shot · pick "+(pick+1)+"/"+files.size()+" · originals kept";
                }
                if(ZoomFilters.contains(shotLook)&&shotStrength>0){
                    if(warm){label="Original saved · Heat Guard";return;}
                    label="Original saved · Zoom look unavailable";
                    saved=Photos.publish(getContentResolver(),winner,name+"_Look",ZoomFilters.matrix(shotLook,shotStrength),100);
                    label="Original + "+ZoomFilters.name(shotLook);
                    return;
                }
                // Preserve the shutter-time choice even if its preview has not loaded yet.
                PhotoLooks.Selection grade;
                try{grade=lookStore.load(shotLook,shotStrength);}
                catch(java.io.IOException e){label="Original saved - look unavailable";return;}
                if(deviceCapture!=null){
                    label=night?"Device Night · original saved":"Device HDR · original saved";
                    return;
                }
                int processing=chosen==HDR?Enhancer.HDR:chosen==NIGHT?Enhancer.NIGHT:
                    chosen==PORTRAIT?Enhancer.PORTRAIT:chosen==GLASS?Enhancer.GLASS:Enhancer.PHOTO;
                if(!constrained()){
                    try{
                        Enhancer.Result enhanced=Enhancer.run(MainActivity.this,bestShot?java.util.List.of(winner):files,winner,name,processing,grade,scene,restore,MainActivity.this::constrained,blurLevel);
                        if(enhanced==null&&chosen==PORTRAIT){label="No confident portrait · original kept";return;}
                        if(enhanced!=null){saved=enhanced.uri();label="Original + "+enhanced.label();return;}
                    }catch(RuntimeException|java.io.IOException|LinkageError|OutOfMemoryError e){
                        android.util.Log.w("smartCamera","Enhancement skipped",e);
                        if(chosen==PORTRAIT){label="Portrait unavailable · original kept";return;}
                    }
                }
                // Preserve the user-selected look even when the computational job has to fall back.
                if(grade!=null&&!warm&&getSystemService(PowerManager.class).getCurrentThermalStatus()<PowerManager.THERMAL_STATUS_MODERATE){
                    saved=LookRenderer.publish(MainActivity.this,winner,name+"_Look",grade);
                    label="Original + Look · SR skipped";
                }else label=warm||getSystemService(PowerManager.class).getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE?"Original saved · Heat Guard":"Original saved · Enhancement skipped";
            }catch(Exception | OutOfMemoryError e){android.util.Log.e("smartCamera","Photo save",e);}
            finally{
                Library.finish(folder,!copiesPending&&saved!=null);
                if(copiesPending)label="Original safe · Gallery to retry burst";
                if(deviceCapture==null&&files.size()<intended)label+=" · "+files.size()+"/"+intended+" captured";
                finishShot(saved,report.isEmpty()?label:report+" · "+label);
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
        paused=true;getSystemService(PowerManager.class).removeThermalStatusListener(thermal);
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
