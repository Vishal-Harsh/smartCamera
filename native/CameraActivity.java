package in.smartcamera.photo;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.ExtensionSessionConfiguration;
import android.hardware.camera2.params.OutputConfiguration;
import static android.hardware.camera2.CameraExtensionCharacteristics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static android.hardware.camera2.CameraCharacteristics.*;

public final class CameraActivity extends Activity implements TextureView.SurfaceTextureListener {
    static final int MINT=0xffb5f7cc,INK=0xff101316;
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Map<String,CameraCharacteristics> cameras=new LinkedHashMap<>();
    CameraManager manager;
    CameraCharacteristics specs;
    CameraDevice device;
    CameraCaptureSession session;
    CameraExtensionSession extension;
    int effect=-1,peopleMode;
    TextView effects;
    final Map<Integer,String> available=new LinkedHashMap<>();
    CameraExtensionCharacteristics vendor;
    boolean ready(){return session!=null||extension!=null;}
    void discover(){
        available.clear();available.put(-1,"Standard");vendor=null;
        try{
            vendor=manager.getCameraExtensionCharacteristics(lens);
            for(int id:vendor.getSupportedExtensions()){
                String name=switch(id){
                    case EXTENSION_HDR -> "HDR";
                    case EXTENSION_NIGHT -> "Night";
                    case EXTENSION_BOKEH -> "Bokeh";
                    case EXTENSION_FACE_RETOUCH -> "Retouch";
                    case EXTENSION_AUTOMATIC -> "Auto";
                    default -> null;
                };
                if(name!=null&&!vendor.getExtensionSupportedSizes(id,ImageFormat.JPEG).isEmpty()
                    &&!vendor.getExtensionSupportedSizes(id,SurfaceTexture.class).isEmpty())available.put(id,name);
            }
        }catch(Exception ignored){}
        if(!available.containsKey(effect))effect=-1;
        labelMode();
    }
    void modes(){
        if(!ready()){toast("Camera unavailable");return;}
        available.put(-2,"Portrait · soft mask");
        available.put(-3,"Group · eye detail");
        Integer[] keys=available.keySet().toArray(new Integer[0]);
        new AlertDialog.Builder(this).setTitle("Device processing").setItems(available.values().toArray(new String[0]),(dialog,i)->{
            int selected=keys[i];
            peopleMode=selected==-2?1:selected==-3?2:0;
            if(selected<0)selected=-1;
            if(effect!=selected){close();effect=selected;open();}
            labelMode();
            if(peopleMode>0)say(peopleMode==1?"Face-guided soft blur · Keep original":"3 shots · Blend sharper eye detail if aligned");
        }).show();
    }
    void labelMode(){
        effects.setText(peopleMode==1?"Portrait":peopleMode==2?"Group":effect<0?"Modes":available.get(effect));
        effects.setTextColor(peopleMode>0||effect>=0?MINT:Color.WHITE);
    }
    void startVendor(CameraDevice d,int token)throws CameraAccessException {
        List<OutputConfiguration> outputs=Arrays.asList(new OutputConfiguration(surface),new OutputConfiguration(jpeg.getSurface()));
        var state=new CameraExtensionSession.StateCallback(){
            public void onConfigured(CameraExtensionSession s){
                if(token!=epoch){try{s.close();}catch(Exception ignored){}return;}
                extension=s;
                try{
                    var preview=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                    preview.addTarget(surface);
                    s.setRepeatingRequest(preview.build(),getMainExecutor(),new CameraExtensionSession.ExtensionCaptureCallback(){});
                    say(available.get(effect)+" · Single shot · Hold steady");
                }catch(Exception e){fail(token);}
            }
            public void onConfigureFailed(CameraExtensionSession s){fail(token);}
        };
        d.createExtensionSession(new ExtensionSessionConfiguration(effect,outputs,getMainExecutor(),state));
    }
    CaptureRequest.Builder repeating;
    ImageReader jpeg;
    Surface surface;
    TextureView view;
    FrameLayout viewport;
    View grid,ring;
    TextView status,shutter,light,timer,zoomLabel,latestButton;
    SeekBar power;
    Uri latest;
    boolean active,opening,busy,torch,mirror;
    int epoch,angle,style,mode,delay;
    String lens;
    float zoom=1;
    MeteringRectangle[] region;
    Batch batch;
    final Runnable timeout=()->{if(batch!=null){finishBatch();close();open();}};
    final Runnable resetFocus=()->{region=null;ring.setVisibility(View.INVISIBLE);repeat();};
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    LinearLayout row(LinearLayout root,int height){
        LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER);root.addView(r,-1,dp(height));return r;
    }
    TextView key(LinearLayout r,String label,Runnable action){
        TextView t=new TextView(this);t.setText(label);t.setTextColor(Color.WHITE);t.setTextSize(13);
        t.setGravity(Gravity.CENTER);t.setMaxLines(2);t.setOnClickListener(v->{if(!busy)action.run();});
        r.addView(t,new LinearLayout.LayoutParams(0,-1,1));return t;
    }
    void say(String s){status.setText(s);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void options(LinearLayout row,String[] labels,boolean filters){
        TextView[] keys=new TextView[labels.length];
        for(int i=0;i<labels.length;i++){
            int n=i;
            keys[i]=key(row,labels[i],()->{
                for(int k=0;k<keys.length;k++)keys[k].setTextColor(k==n?MINT:0xffeeeeee);
                if(filters){style=n;grade();}
                else{peopleMode=0;if(effect>=0){close();effect=-1;open();}labelMode();mode=n;say(new String[]{"One photo","Choose the sharpest of three","Hold steady for noise reduction"}[n]);}
            });
        }
        keys[0].setTextColor(MINT);
    }
    float[] matrix(){return style==0||power.getProgress()==0?null:Looks.matrix(style,power.getProgress());}
    void grade(){
        float[] m=matrix();power.setEnabled(style!=0);
        view.setRenderEffect(m==null?null:RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(m)));
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);manager=getSystemService(CameraManager.class);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((v,w)->{Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(i.left,i.top,i.right,i.bottom);return w;});
        setContentView(root);
        LinearLayout top=row(root,46);
        key(top,"Studio",()->startActivity(new Intent(this,StudioActivity.class))).setTextColor(MINT);
        key(top,"Pro",()->{if(permitted())startActivity(new Intent(this,ProActivity.class));else ask();});
        key(top,"Sensor",()->{if(permitted())new AlertDialog.Builder(this).setMessage(Hardware.read(this)).setPositiveButton("Done",null).show();else ask();});
        key(top,"Guide",this::guide);
        effects=key(top,"Modes",this::modes);
        FrameLayout frame=new FrameLayout(this);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        viewport=new FrameLayout(this);frame.addView(viewport,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        view=new TextureView(this);viewport.addView(view);view.setSurfaceTextureListener(this);
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fit());
        grid=new View(this){
            final Paint pen=new Paint();
            protected void onDraw(Canvas c){
                pen.setColor(0x80ffffff);int w=getWidth(),h=getHeight();
                for(int n=1;n<=2;n++){c.drawLine(w*n/3,0,w*n/3,h,pen);c.drawLine(0,h*n/3,w,h*n/3,pen);}
            }
        };
        viewport.addView(grid);grid.setVisibility(View.INVISIBLE);
        ring=new View(this);GradientDrawable focus=new GradientDrawable();focus.setStroke(dp(2),MINT);focus.setCornerRadius(dp(12));ring.setBackground(focus);
        viewport.addView(ring,dp(56),dp(56));ring.setVisibility(View.INVISIBLE);
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector detector){zoomTo(zoom*detector.getScaleFactor());return true;}
        });
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapUp(MotionEvent e){focusAt(e.getX(),e.getY());return true;}
        });
        view.setOnTouchListener((v,e)->{if(!busy){pinch.onTouchEvent(e);tap.onTouchEvent(e);}return true;});
        status=key(row(root,36),"Opening camera…",()->{
            if(!permitted())startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
            else if(!ready()){close();open();}
        });status.setTextColor(MINT);
        LinearLayout bar=row(root,40);
        light=key(bar,"Torch",()->{torch=!torch;repeat();light.setTextColor(torch?MINT:Color.WHITE);});
        timer=key(bar,"Timer",()->{delay=delay==0?3:delay==3?10:0;timer.setText(delay==0?"Timer":delay+" s");});
        key(bar,"Grid",()->grid.setVisibility(grid.isShown()?View.INVISIBLE:View.VISIBLE));
        zoomLabel=key(bar,"1×",()->zoomTo(1f));
        options(row(root,40),Looks.names,true);
        power=new SeekBar(this);power.setProgress(80);power.setContentDescription("Look intensity");root.addView(power,-1,dp(32));
        power.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean user){grade();}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){}
        });grade();
        options(row(root,40),new String[]{"Photo","Best 3","Clean 3"},false);
        LinearLayout bottom=row(root,82);
        latestButton=key(bottom,"Last shot",()->{
            if(latest==null){toast("Take a photo first");return;}
            try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(latest,"image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(ActivityNotFoundException e){toast("Open DCIM/smartCamera");}
        });
        shutter=key(bottom,"",this::shoot);shutter.setContentDescription("Take photo");
        shutter.setLayoutParams(new LinearLayout.LayoutParams(dp(68),dp(68)));
        GradientDrawable disc=new GradientDrawable();disc.setShape(GradientDrawable.OVAL);disc.setStroke(dp(5),MINT);disc.setColor(Color.WHITE);shutter.setBackground(disc);
        key(bottom,"Lenses",this::lenses);
        if(!permitted())ask();
        else offerRecovery();
    }
    boolean permitted(){return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED;}
    void ask(){requestPermissions(new String[]{Manifest.permission.CAMERA},1);}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(permitted()){open();offerRecovery();}else say("Camera denied · Tap for settings or open Studio");
    }
    @Override protected void onResume(){
        super.onResume();active=true;
        if(permitted())open();else say("Allow camera access · Tap for settings");
    }
    @Override protected void onPause(){active=false;close();super.onPause();}
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
    public void onSurfaceTextureUpdated(SurfaceTexture t){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){close();return true;}
    File recoveryDir(){return new File(getNoBackupFilesDir(),"pending-capture");}
    void offerRecovery(){
        File[] pending=recoveryDir().listFiles(f->f.getName().matches("SC_[0-9]+[.]jpg"));
        if(pending==null||pending.length==0)return;
        new AlertDialog.Builder(this).setTitle("Interrupted saves")
            .setMessage("Found "+pending.length+" unpublished or interrupted photos. Recover copies to DCIM? A shot already saved may be duplicated.")
            .setPositiveButton("Recover",(dialog,index)->worker.execute(()->{
                int count=0;
                for(File f:pending){
                    try{
                        Photos.publish(getContentResolver(),f,"Recovered_"+f.getName().replace(".jpg",""),null);
                        f.delete();count++;
                    }catch(Exception ignored){}
                }
                int done=count;main.post(()->toast("Recovered "+done+" of "+pending.length));
            })).setNeutralButton("Keep for later",null).show();
    }
    void lenses(){
        if(cameras.isEmpty()){open();return;}
        String[] ids=cameras.keySet().toArray(new String[0]);String[] labels=new String[ids.length];
        for(int i=0;i<ids.length;i++){
            CameraCharacteristics c=cameras.get(ids[i]);Integer side=c.get(LENS_FACING);
            labels[i]=(Objects.equals(side,LENS_FACING_FRONT)?"Front":Objects.equals(side,LENS_FACING_BACK)?"Rear":"External")+" · "+ids[i]+" · "+Arrays.toString(c.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS))+" mm";
        }
        new AlertDialog.Builder(this).setTitle("Available cameras").setItems(labels,(dialog,i)->{close();effect=-1;peopleMode=0;lens=ids[i];open();}).show();
    }
    Size previewSize;
    void fit(){
        if(previewSize==null)return;
        View parent=(View)viewport.getParent();
        float a=(float)previewSize.getWidth()/previewSize.getHeight();if(angle%180!=0)a=1/a;
        int w=Math.min(parent.getWidth(),Math.round(parent.getHeight()*a));
        if(w>0)viewport.setLayoutParams(new FrameLayout.LayoutParams(w,Math.round(w/a),Gravity.CENTER));
    }
    void open(){
        if(!active||!permitted()||!view.isAvailable()||opening||device!=null)return;
        int token=++epoch;opening=true;
        try{
            cameras.clear();
            for(String key:manager.getCameraIdList()){
                var c=manager.getCameraCharacteristics(key);
                var m=c.get(SCALER_STREAM_CONFIGURATION_MAP);
                if(m==null||m.getOutputSizes(ImageFormat.JPEG)==null||m.getOutputSizes(SurfaceTexture.class)==null)continue;
                cameras.put(key,c);
                if(lens==null&&Objects.equals(c.get(LENS_FACING),LENS_FACING_BACK))lens=key;
            }
            if(!cameras.containsKey(lens))lens=cameras.keySet().iterator().next();
            specs=cameras.get(lens);angle=specs.get(SENSOR_ORIENTATION);mirror=Objects.equals(specs.get(LENS_FACING),LENS_FACING_FRONT);
            var map=specs.get(SCALER_STREAM_CONFIGURATION_MAP);
            discover();
            Size[] stills=effect<0?map.getOutputSizes(ImageFormat.JPEG):vendor.getExtensionSupportedSizes(effect,ImageFormat.JPEG).toArray(new Size[0]);
            Size[] previews=effect<0?map.getOutputSizes(SurfaceTexture.class):vendor.getExtensionSupportedSizes(effect,SurfaceTexture.class).toArray(new Size[0]);
            Size target=Arrays.stream(stills).filter(s->(long)s.getWidth()*s.getHeight()<=16500000)
                .max(Comparator.comparingInt(s->s.getWidth()*s.getHeight())).orElse(stills[0]);
            float aspect=(float)target.getWidth()/target.getHeight();
            previewSize=Arrays.stream(previews).min(Comparator.comparingDouble(s->
                5000*Math.abs((double)s.getWidth()/s.getHeight()-aspect)+Math.abs(s.getWidth()-1280))).get();
            fit();SurfaceTexture st=view.getSurfaceTexture();st.setDefaultBufferSize(previewSize.getWidth(),previewSize.getHeight());
            surface=new Surface(st);jpeg=ImageReader.newInstance(target.getWidth(),target.getHeight(),ImageFormat.JPEG,2);
            jpeg.setOnImageAvailableListener(r->imageReady(r,token),main);
            light.setEnabled(effect<0&&Boolean.TRUE.equals(specs.get(FLASH_INFO_AVAILABLE)));light.setAlpha(light.isEnabled()?1f:.35f);
            manager.openCamera(lens,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(token!=epoch){d.close();return;}
                    device=d;opening=false;
                    try{
                        if(effect>=0){startVendor(d,token);return;}
                        d.createCaptureSession(Arrays.asList(surface,jpeg.getSurface()),new CameraCaptureSession.StateCallback(){
                            public void onConfigured(CameraCaptureSession s){
                                if(token!=epoch){s.close();return;}
                                session=s;say("Tap to focus · Pinch to zoom");repeat();
                            }
                            public void onConfigureFailed(CameraCaptureSession s){fail(token);}
                        },main);
                    }catch(Exception e){fail(token);}
                }
                public void onError(CameraDevice d,int e){d.close();fail(token);}
                public void onDisconnected(CameraDevice d){d.close();fail(token);}
            },main);
        }catch(Exception e){fail(token);}
    }
    void fail(int token){
        if(token!=epoch)return;
        close();
        if(effect>=0){effect=-1;toast("Device mode unavailable · Reopening standard camera");main.postDelayed(this::open,350);}
        else say("Camera unavailable · Tap to retry or choose a lens");
    }
    void close(){
        epoch++;opening=false;main.removeCallbacks(timeout);main.removeCallbacks(resetFocus);
        if(batch!=null)finishBatch();
        if(extension!=null)try{extension.close();}catch(Exception ignored){}extension=null;
        if(session!=null)session.close();session=null;
        if(device!=null)device.close();device=null;
        if(jpeg!=null)jpeg.close();jpeg=null;
        if(surface!=null)surface.release();surface=null;
        region=null;ring.setVisibility(View.INVISIBLE);zoom=1;zoomLabel.setText("1×");torch=false;light.setTextColor(Color.WHITE);
    }
    void zoomTo(float value){
        if(session==null)return;
        var limits=specs.get(CONTROL_ZOOM_RATIO_RANGE);
        if(limits==null)return;
        zoom=limits.clamp(value);zoomLabel.setText(String.format(Locale.US,"%.1f×",zoom));region=null;repeat();
    }
    void focusAt(float x,float y){
        if(session==null||specs==null)return;
        Rect sensor=specs.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(sensor==null)return;
        float u=x/view.getWidth(),v=y/view.getHeight();if(mirror)u=1-u;
        float a=angle==90?v:angle==180?1-u:angle==270?1-v:u;
        float b=angle==90?1-u:angle==180?1-v:angle==270?u:v;
        int d=Math.min(sensor.width(),sensor.height())/12;
        int cx=sensor.left+Math.max(d,Math.min(sensor.width()-d,(int)(a*sensor.width())));
        int cy=sensor.top+Math.max(d,Math.min(sensor.height()-d,(int)(b*sensor.height())));
        region=new MeteringRectangle[]{new MeteringRectangle(cx-d,cy-d,d*2,d*2,900)};
        ring.setX(x-dp(28));ring.setY(y-dp(28));ring.setVisibility(View.VISIBLE);
        main.removeCallbacks(resetFocus);main.postDelayed(resetFocus,2400);repeat();
        try{
            if(Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_AUTO)){
                var bld=builder(false);bld.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_START);
                session.capture(bld.build(),null,main);
            }
        }catch(Exception ignored){}
    }
    CaptureRequest.Builder builder(boolean still)throws CameraAccessException{
        var b=device.createCaptureRequest(still?CameraDevice.TEMPLATE_STILL_CAPTURE:CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(still?jpeg.getSurface():surface);
        if(zoom!=1)b.set(CaptureRequest.CONTROL_ZOOM_RATIO,zoom);
        if(torch)b.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_TORCH);
        if(region!=null){
            if(specs.get(CONTROL_MAX_REGIONS_AF)>0)b.set(CaptureRequest.CONTROL_AF_REGIONS,region);
            if(specs.get(CONTROL_MAX_REGIONS_AE)>0)b.set(CaptureRequest.CONTROL_AE_REGIONS,region);
            if(Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_AUTO))
                b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_AUTO);
        }
        if(still){b.set(CaptureRequest.JPEG_ORIENTATION,angle);b.set(CaptureRequest.JPEG_QUALITY,(byte)96);}
        return b;
    }
    void repeat(){
        if(session==null)return;
        try{repeating=builder(false);session.setRepeatingRequest(repeating.build(),null,main);}
        catch(Exception e){say("Preview setting unavailable");}
    }
    void guide(){
        if(!ready()){toast("Open a camera first");return;}
        Bitmap b=view.getBitmap(320,Math.max(1,320*view.getHeight()/Math.max(1,view.getWidth())));if(b==null)return;
        String hint=People.hint(b);
        int[] pixels=Stack.pixels(b);b.recycle();int low=0,high=0;
        for(int c:pixels){int y=Burst.y(c);if(y<14)low++;if(y>246)high++;}
        String advice=high>pixels.length*.08?"Bright highlights. Try lowering EV in Pro.":low>pixels.length*.2?"Dark shadows. Hold still and try Clean 3.":"Light looks balanced. Tap the subject to focus.";
        new AlertDialog.Builder(this).setTitle("Exposure guide").setMessage(advice+hint+"\n\nStudio opens the video recorder, editor and frame stacks. Pro gives manual controls. Sensor lists hardware support.")
            .setPositiveButton("Done",null).show();
    }
    boolean limited(){
        PowerManager pm=getSystemService(PowerManager.class);
        return pm.isPowerSaveMode()||pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE||getCacheDir().getUsableSpace()<160L*1024*1024;
    }
    final class Batch {
        final String name="SC_"+System.currentTimeMillis();
        final int people=peopleMode;
        final int wanted=effect>=0||people==1||(people==0&&mode==0)||limited()?1:3;
        final boolean clean=mode==2&&people==0;
        final float[] grade=matrix();
        final ArrayList<byte[]> frames=new ArrayList<>();
        int remaining=delay;
    }
    void shoot(){
        if(busy||!ready())return;
        busy=true;shutter.setAlpha(.45f);shutter.performHapticFeedback(HapticFeedbackConstants.CONFIRM);batch=new Batch();next(batch);
    }
    void next(Batch b){
        if(batch!=b||!ready())return;
        if(b.remaining>0){say("Photo in "+b.remaining--+" s");main.postDelayed(()->next(b),1000);return;}
        say("Capturing "+(b.frames.size()+1)+" / "+b.wanted);
        main.removeCallbacks(timeout);main.postDelayed(timeout,extension==null?10000:45000);
        try{
            if(extension!=null){
                var shot=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                shot.addTarget(jpeg.getSurface());
                shot.set(CaptureRequest.JPEG_ORIENTATION,angle);
                extension.capture(shot.build(),getMainExecutor(),new CameraExtensionSession.ExtensionCaptureCallback(){
                    @Override public void onCaptureFailed(CameraExtensionSession s,CaptureRequest r){if(batch==b)finishBatch();}
                });
                return;
            }
            session.capture(builder(true).build(),new CameraCaptureSession.CaptureCallback(){
                public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){if(batch==b)finishBatch();}
            },main);
        }catch(Exception e){finishBatch();}
    }
    void imageReady(ImageReader r,int token){
        if(token!=epoch)return;
        try(Image image=r.acquireNextImage()){
            if(image==null||batch==null)return;
            var buffer=image.getPlanes()[0].getBuffer();byte[] data=new byte[buffer.remaining()];buffer.get(data);batch.frames.add(data);
        }catch(Exception|OutOfMemoryError e){finishBatch();return;}
        if(batch.frames.size()<batch.wanted&&!limited())next(batch);else finishBatch();
    }
    void finishBatch(){
        Batch b=batch;if(b==null)return;batch=null;main.removeCallbacks(timeout);
        if(b.frames.isEmpty()){complete(null,"Capture cancelled");return;}
        say("Saving…");worker.execute(()->{
            List<File> files=new ArrayList<>();Uri saved=null;String label="Save failed · Check storage";
            try{
                for(byte[] data:b.frames){
                    File f=File.createTempFile("shot-",".jpg",getCacheDir());files.add(f);
                    try(FileOutputStream out=new FileOutputStream(f)){out.write(data);}
                }
                b.frames.clear();
                int index=0;
                if(files.size()>1){
                    try{index=Stack.pick(files);}
                    catch(OutOfMemoryError e){Log.w("smartCamera","Saving first frame after memory pressure");}
                }
                File winner=files.get(index);
                File pendingDir=recoveryDir();
                if(pendingDir.isDirectory()||pendingDir.mkdirs()){
                    File durable=new File(pendingDir,b.name+".jpg");
                    if(winner.renameTo(durable)){
                        winner=durable;files.set(index,durable);
                    }
                }
                saved=Photos.publish(getContentResolver(),winner,b.name,null);
                label=files.size()>1?"Kept "+(index+1)+" of "+files.size():"Original saved";
                Uri copy=null;
                if(b.people>0){
                    if(!limited())try{copy=People.render(getContentResolver(),files,winner,b.name,b.people==2,b.grade);}
                    catch(LinkageError e){Log.w("smartCamera","Face detection unavailable",e);}
                    label+=copy==null?" · People edit skipped":b.people==1?" + Portrait":" + Group";
                }
                if(b.clean&&files.size()>1&&!limited()){
                    copy=Stack.merge(getContentResolver(),files,winner,b.name,b.grade,false);
                    if(copy!=null)label+=" + Clean";
                }
                if(copy==null&&b.grade!=null){copy=Photos.publish(getContentResolver(),winner,b.name+"_grade",b.grade);label+=" + look";}
                if(copy!=null)saved=copy;
            }catch(Exception|OutOfMemoryError e){if(saved!=null)label="Original saved · Edit skipped";Log.e("smartCamera","Save",e);}
            finally{
                for(File f:files)if(saved!=null||!f.getParentFile().equals(recoveryDir()))f.delete();
                complete(saved,label);
            }
        });
    }
    void complete(Uri uri,String text){main.post(()->{if(uri!=null)latest=uri;busy=false;shutter.setAlpha(1);say(text);});}
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN){if(e.getRepeatCount()==0)shoot();return true;}
        return super.onKeyDown(key,e);
    }
}
