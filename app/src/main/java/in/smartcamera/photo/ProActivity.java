package in.smartcamera.photo;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Range;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.io.OutputStream;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static android.hardware.camera2.CameraCharacteristics.*;

/** One-shot manual capture. Pair the first RAW frame with a JPEG when supported. */
public final class ProActivity extends Activity {
    private CameraCharacteristics specs;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader,jpegReader;
    private boolean rawOnly;
    private Image backup;
    private boolean backupExpired;
    private final Runnable waitForBackup=()->{backupExpired=true;savePair(this.generation);};
    private Surface surface;
    private TextureView preview;
    private TextView status,readings;
    private long lastReading;
    private final CameraCaptureSession.CaptureCallback meter=new CameraCaptureSession.CaptureCallback(){
        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){
            long now=SystemClock.elapsedRealtime();
            if(s!=session||busy||now-lastReading<500)return;lastReading=now;
            Integer gain=r.get(CaptureResult.SENSOR_SENSITIVITY);
            Long duration=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Float focusValue=r.get(CaptureResult.LENS_FOCUS_DISTANCE);
            if(gain!=null&&duration!=null)readings.setText(String.format(Locale.US,"ISO %d   %.2f ms   %s",gain,duration/1e6,
                focusValue==null?"AF":String.format(Locale.US,"%.2f D",focusValue)));
        }
    };
    void resetPro(){
        if(busy||session==null)return;
        manual.setChecked(false);focus.setChecked(false);lock.setChecked(false);
        iso.setProgress(500);time.setProgress(500);distance.setProgress(500);
        if(compensation!=null&&compensation.getUpper()>compensation.getLower())
            ev.setProgress(Math.round(-1000f*compensation.getLower()/(compensation.getUpper()-compensation.getLower())));
        awbIndex=0;whiteBalance.setText(getString(R.string.white_balance,awbName(awbModes[0])));
        preset=0;seriesButton.setText(R.string.single);
        if(raw.isChecked()){raw.setChecked(false);closeCamera();open();}else update();
    }
    boolean rawSupported(){return rawAvailable;}
    void selectRaw(){if(!busy&&rawAvailable&&!raw.isChecked())raw.performClick();}
    private TextView shutter,seriesButton;
    TextView whiteBalance;
    private ScopeOverlay scopes;
    private int preset;
    private Series series;
    private static final String[] SERIES_NAMES={"Single","Focus stack","Astro","RAW fusion"};
    private final class Series{
        final int kind=preset,number=kind==0?1:kind==2?4:3;
        final java.io.File folder=Library.begin(ProActivity.this,"Pro_"+System.currentTimeMillis());
        final String name=folder.getName();
        final List<java.io.File> frames=new ArrayList<>();
        final List<RawFusion.Frame> raws=new ArrayList<>();
        TotalCaptureResult anchorResult;
        volatile boolean cancelled,published,jpegFallback;
        int index;
    }
    private boolean bayer(){
        Integer c=specs==null?null:specs.get(SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        return c!=null&&c>=SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB&&c<=SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR;
    }
    private boolean constrained(){
        PowerManager pm=getSystemService(PowerManager.class);
        return pm.isPowerSaveMode()||pm.getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE
            ||getCacheDir().getUsableSpace()<250L*1024*1024;
    }
    private void chooseSeries(){
        if(busy||session==null)return;
        new android.app.AlertDialog.Builder(this).setTitle("PRO SERIES")
            .setSingleChoiceItems(SERIES_NAMES,preset,(dialog,kind)->{
                dialog.dismiss();
                selectSeries(kind);
            }).setNegativeButton("Cancel",null).show();
    }
    void selectSeries(int kind){
        if(busy||session==null)return;
        if(kind==1&&!focus.isEnabled()){Toast.makeText(this,"Manual focus unavailable",Toast.LENGTH_SHORT).show();return;}
        if((kind==2||kind==3)&&!manual.isEnabled()){Toast.makeText(this,"Manual sensor unavailable",Toast.LENGTH_SHORT).show();return;}
        if(kind==3&&(!rawAvailable||!bayer())){Toast.makeText(this,"RAW unavailable",Toast.LENGTH_SHORT).show();return;}
        preset=kind;seriesButton.setText(SERIES_NAMES[kind]);
        boolean wantRaw=kind==3;
        if(raw.isChecked()!=wantRaw){raw.setChecked(wantRaw);closeCamera();open();}
        else update();
        if(kind>0)Toast.makeText(this,"Use a tripod · hold framing until all exposures finish",Toast.LENGTH_LONG).show();
    }
    private int awbIndex;
    private int[] awbModes={CaptureRequest.CONTROL_AWB_MODE_AUTO};
    CheckBox manual,raw,lock,focus;
    private SeekBar iso,time,distance,ev;
    private Range<Integer> sensitivity,compensation;
    private Range<Long> exposures;
    private float near;
    private Size previewSize;
    private String id;
    private int rotation,generation;
    private boolean resumed,busy,opening,rawAvailable;
    private ImageReader writingReader;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Image pending;
    private TotalCaptureResult result;
    private final Runnable timeout=()->{if(busy){closeCamera();status.setText(R.string.timeout);open();}};

    private SeekBar slider(LinearLayout root,String name){
        LinearLayout line=new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView label=RetroUi.label(this,name);line.addView(label,RetroUi.dp(this,76),-1);
        SeekBar bar=new SeekBar(this);bar.setMax(1000);bar.setProgress(500);bar.setContentDescription(name);
        line.addView(bar,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(line,-1,RetroUi.dp(this,45));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){if(user&&!busy)update();}
            public void onStopTrackingTouch(SeekBar b){}
        });
        return bar;
    }
    private CheckBox option(LinearLayout row,String name){
        CheckBox b=new CheckBox(this);
        b.setText(name);
        b.setTextColor(RetroUi.PAPER);
        b.setButtonTintList(android.content.res.ColorStateList.valueOf(RetroUi.AMBER));
        row.addView(b,new LinearLayout.LayoutParams(0,-1,1));
        return b;
    }
    private Size largest(Size[] sizes){
        if(sizes==null||sizes.length==0)return null;
        return Collections.max(Arrays.asList(sizes),Comparator.comparingLong(s->(long)s.getWidth()*s.getHeight()));
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=RetroUi.screen(this);
        LinearLayout header=RetroUi.row(root,48);
        RetroUi.control(header,"Camera",()->{if(!busy)finish();});
        RetroUi.control(header,"Reset",this::resetPro);
        header.addView(RetroUi.label(this,"Pro"),new LinearLayout.LayoutParams(0,-1,.6f));
        RetroUi.control(header,"Scopes",()->{
            if(scopes==null)return;
            new android.app.AlertDialog.Builder(this).setTitle("Viewfinder")
                .setSingleChoiceItems(new String[]{"Off","Histogram","Zebras","Peaking","All"},scopes.mode(),(d,i)->{scopes.setMode(i);d.dismiss();})
                .setNegativeButton("Cancel",null).show();
        });

        status=RetroUi.label(this,"Opening rear sensor…");
        RetroUi.display(status);
        root.addView(status,-1,RetroUi.dp(this,44));
        FrameLayout holder=new FrameLayout(this);
        holder.setBackground(RetroUi.plate(this,0xff090a0e,RetroUi.PANEL,0));
        holder.setClipToOutline(true);
        int inset=RetroUi.dp(this,4);
        holder.setPadding(inset,inset,inset,inset);
        root.addView(holder,new LinearLayout.LayoutParams(-1,0,1));
        preview=new TextureView(this);
        holder.addView(preview);
        scopes=new ScopeOverlay(this,()->!busy&&preview.isAvailable()&&!constrained()?preview.getBitmap(160,Math.max(1,Math.round(160f*preview.getHeight()/Math.max(1,preview.getWidth())))):null);
        holder.addView(scopes,-1,-1);
        readings=RetroUi.label(this,"PRO  /  REAR SENSOR");
        readings.setTextColor(RetroUi.TEAL);
        root.addView(readings,-1,RetroUi.dp(this,30));
        LinearLayout options=RetroUi.row(root,48);
        manual=option(options,"Manual");focus=option(options,"MF");lock=option(options,"AE-L");raw=option(options,"RAW");
        manual.setContentDescription("Manual exposure");
        focus.setContentDescription("Manual focus");
        lock.setContentDescription("Auto exposure lock");
        raw.setContentDescription("Save RAW DNG");
        iso=slider(root,"ISO");time=slider(root,"Shutter");distance=slider(root,"Focus");ev=slider(root,"EV");
        LinearLayout bottom=RetroUi.row(root,56);
        whiteBalance=RetroUi.control(bottom,"WB Auto",()->{
            if(busy)return;
            awbIndex=(awbIndex+1)%awbModes.length;
            whiteBalance.setText(getString(R.string.white_balance,awbName(awbModes[awbIndex])));
            update();
        });
        seriesButton=RetroUi.control(bottom,"Single",this::chooseSeries);
        shutter=RetroUi.control(bottom,"Take JPEG",this::shoot);
        RetroUi.display(shutter);
        shutter.setEnabled(false);
        for(View v:new View[]{manual,focus,lock,raw,iso,time,distance,ev,whiteBalance})v.setEnabled(false);
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){finish();return;}
        try{
            CameraManager manager=getSystemService(CameraManager.class);
            for(String key:manager.getCameraIdList()){
                var c=manager.getCameraCharacteristics(key);
                if(Integer.valueOf(LENS_FACING_BACK).equals(c.get(LENS_FACING))){id=key;specs=c;break;}
            }
            if(specs==null)throw new IllegalStateException();
            int[] caps=specs.get(REQUEST_AVAILABLE_CAPABILITIES);
            int[] balance=specs.get(CONTROL_AWB_AVAILABLE_MODES);
            if(balance!=null){
                int[] choicesAwb=Arrays.stream(new int[]{
                    CaptureRequest.CONTROL_AWB_MODE_AUTO,CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT,
                    CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,CaptureRequest.CONTROL_AWB_MODE_SHADE,
                    CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT,CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT
                }).filter(value->Hardware.supports(balance,value)).toArray();
                if(choicesAwb.length>0)awbModes=choicesAwb;
            }
            whiteBalance.setText(getString(R.string.white_balance,awbName(awbModes[0])));
            whiteBalance.setEnabled(awbModes.length>1);
            sensitivity=specs.get(SENSOR_INFO_SENSITIVITY_RANGE);
            exposures=specs.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
            compensation=specs.get(CONTROL_AE_COMPENSATION_RANGE);
            Float maxFocus=specs.get(LENS_INFO_MINIMUM_FOCUS_DISTANCE);near=maxFocus==null?0:maxFocus;
            focus.setEnabled(near>0&&Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_OFF));
            manual.setEnabled(sensitivity!=null&&exposures!=null&&Hardware.supports(caps,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR));
            rawAvailable=Hardware.supports(caps,REQUEST_AVAILABLE_CAPABILITIES_RAW)&&largest(specs.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.RAW_SENSOR))!=null;
            raw.setEnabled(rawAvailable);
            if(compensation!=null&&compensation.getUpper()>compensation.getLower())
                ev.setProgress(Math.round(-1000f*compensation.getLower()/(compensation.getUpper()-compensation.getLower())));
            rotation=specs.get(SENSOR_ORIENTATION);
            Size[] choices=specs.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(SurfaceTexture.class);
            previewSize=Arrays.stream(choices).filter(s->s.getWidth()<=1440&&s.getHeight()<=1080)
                .max(Comparator.comparingInt(s->s.getWidth()*s.getHeight())).orElse(choices[0]);
        }catch(Exception e){status.setText(R.string.manual_unavailable);return;}
        manual.setOnClickListener(v->update());focus.setOnClickListener(v->update());lock.setOnClickListener(v->update());
        raw.setOnClickListener(v->{preset=0;seriesButton.setText(R.string.single);closeCamera();open();});
        shutter.setOnClickListener(v->shoot());
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener(){
            public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
            public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
            public boolean onSurfaceTextureDestroyed(SurfaceTexture t){closeCamera();return true;}
            public void onSurfaceTextureUpdated(SurfaceTexture t){}
        });
        holder.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            float aspect=rotation%180==0?(float)previewSize.getWidth()/previewSize.getHeight():(float)previewSize.getHeight()/previewSize.getWidth();
            int w=Math.min(r-l,(int)((b-t)*aspect));
            if(w>0){preview.setLayoutParams(new FrameLayout.LayoutParams(w,(int)(w/aspect),Gravity.CENTER));scopes.setLayoutParams(new FrameLayout.LayoutParams(w,(int)(w/aspect),Gravity.CENTER));}
        });
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(scopes!=null)scopes.resume();if(id!=null&&previewSize!=null)open();}
    @Override protected void onPause(){resumed=false;if(scopes!=null)scopes.pause();closeCamera();super.onPause();}
    @Override protected void onDestroy(){if(scopes!=null)scopes.close();io.shutdown();super.onDestroy();}
    private void closeCamera(){
        generation++;opening=false;busy=false;main.removeCallbacks(timeout);main.removeCallbacks(waitForBackup);
        if(backup!=null){backup.close();backup=null;}
        if(jpegReader!=null){
            var old=jpegReader;
            if(writingReader!=null)io.execute(old::close);else old.close();
            jpegReader=null;
        }
        Series oldSeries=series;series=null;
        if(oldSeries!=null){oldSeries.cancelled=true;io.execute(()->{
            Library.finish(oldSeries.folder,oldSeries.published);
        });}
        if(pending!=null)pending.close();pending=null;result=null;
        if(session!=null)session.close();session=null;
        if(device!=null)device.close();device=null;
        if(reader!=null){
            ImageReader old=reader;
            if(old==writingReader)io.execute(old::close);else old.close();
        }
        reader=null;writingReader=null;
        if(surface!=null)surface.release();surface=null;
        shutter.setEnabled(false);
        raw.setEnabled(rawAvailable);
    }
    private void open(){
        if(!resumed||!preview.isAvailable()||opening||device!=null)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            status.setText(R.string.allow_access);
            return;
        }
        int token=++generation;opening=true;
        try{
            SurfaceTexture texture=preview.getSurfaceTexture();
            texture.setDefaultBufferSize(previewSize.getWidth(),previewSize.getHeight());surface=new Surface(texture);
            int fmt=raw.isChecked()?ImageFormat.RAW_SENSOR:ImageFormat.JPEG;
            Size size=largest(specs.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(fmt));
            reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),fmt,2);
            reader.setOnImageAvailableListener(r->{
                if(token!=generation)return;
                Image shot=r.acquireNextImage();
                if(shot==null)return;
                if(!busy||pending!=null){shot.close();return;}
                pending=shot;savePair(token);
            },main);
            if(fmt==ImageFormat.RAW_SENSOR&&!rawOnly){
                Size js=largest(specs.get(SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(ImageFormat.JPEG));
                if(js!=null){
                    jpegReader=ImageReader.newInstance(js.getWidth(),js.getHeight(),ImageFormat.JPEG,2);
                    jpegReader.setOnImageAvailableListener(r->{
                        if(token!=generation)return;
                        Image jpg=r.acquireNextImage();
                        if(jpg==null)return;
                        if(series==null||series.index!=0||backup!=null||!busy||writingReader!=null){jpg.close();return;}
                        backup=jpg;savePair(token);
                    },main);
                }
            }
            getSystemService(CameraManager.class).openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(token!=generation){d.close();return;}
                    device=d;opening=false;
                    try{
                        var outputs=new ArrayList<>(Arrays.asList(surface,reader.getSurface()));
                        if(jpegReader!=null)outputs.add(jpegReader.getSurface());
                        d.createCaptureSession(outputs,new CameraCaptureSession.StateCallback(){
                            @Override public void onConfigured(CameraCaptureSession s){
                                if(token!=generation){s.close();return;}
                                session=s;update();
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s){if(token==generation)configurationFailure();}
                        },main);
                    }catch(Exception e){configurationFailure();}
                }
                public void onDisconnected(CameraDevice d){d.close();if(token==generation)fail();}
                public void onError(CameraDevice d,int error){d.close();if(token==generation)fail();}
            },main);
        }catch(Exception e){fail();}
    }
    private void configurationFailure(){
        if(jpegReader!=null){
            rawOnly=true;closeCamera();open();
            Toast.makeText(this,"This sensor cannot pair RAW and JPEG",Toast.LENGTH_SHORT).show();
        }else fail();
    }
    private void fail(){
        boolean fallback=raw.isChecked();
        closeCamera();status.setText(R.string.unavailable);
        if(fallback){preset=0;seriesButton.setText(R.string.single);rawAvailable=false;raw.setEnabled(false);raw.setChecked(false);Toast.makeText(this,"RAW stream unavailable",Toast.LENGTH_LONG).show();open();}
    }
    private String awbName(int mode){
        return switch(mode){
            case CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT -> "Daylight";
            case CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT -> "Cloudy";
            case CaptureRequest.CONTROL_AWB_MODE_SHADE -> "Shade";
            case CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT -> "Tungsten";
            case CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT -> "Fluorescent";
            default -> "Auto";
        };
    }
    private long logValue(long low,long high,SeekBar b){
        return Math.max(low,Math.min(high,Math.round(low*Math.pow((double)high/low,b.getProgress()/1000.0))));
    }
    private CaptureRequest request(boolean still)throws CameraAccessException{
        var b=device.createCaptureRequest(still?CameraDevice.TEMPLATE_STILL_CAPTURE:CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(still?reader.getSurface():surface);
        if(Hardware.supports(specs.get(CONTROL_AWB_AVAILABLE_MODES),awbModes[awbIndex]))
            b.set(CaptureRequest.CONTROL_AWB_MODE,awbModes[awbIndex]);
        Series job=series;
        boolean astro=job!=null&&job.kind==2,rawSeries=job!=null&&job.kind==3;
        boolean m=manual.isChecked()||astro||rawSeries;
        boolean aeLock=!m&&Boolean.TRUE.equals(specs.get(CONTROL_AE_LOCK_AVAILABLE));
        boolean canEv=!m&&compensation!=null&&compensation.getUpper()>compensation.getLower()&&specs.get(CONTROL_AE_COMPENSATION_STEP)!=null;
        String text="Auto exposure";
        if(m){
            int gain=(int)logValue(sensitivity.getLower(),sensitivity.getUpper(),iso);
            long duration=logValue(exposures.getLower(),exposures.getUpper(),time);
            if(astro&&!manual.isChecked()){gain=Math.max(sensitivity.getLower(),Math.min(sensitivity.getUpper(),800));duration=Math.max(exposures.getLower(),Math.min(exposures.getUpper(),2000000000L));}
            if(rawSeries){
                if(!manual.isChecked()){gain=Math.max(sensitivity.getLower(),Math.min(sensitivity.getUpper(),200));duration=Math.max(exposures.getLower(),Math.min(exposures.getUpper(),16000000L));}
                long factor=job.index==2?2:1;duration=Math.min(exposures.getUpper(),duration>Long.MAX_VALUE/factor?exposures.getUpper():duration*factor);
            }
            b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
            b.set(CaptureRequest.SENSOR_SENSITIVITY,gain);
            long requested=still?duration:Math.min(duration,125000000L);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,requested);
            Long maxFrame=specs.get(SENSOR_INFO_MAX_FRAME_DURATION);
            if(maxFrame!=null&&maxFrame>=requested)
                b.set(CaptureRequest.SENSOR_FRAME_DURATION,Math.min(maxFrame,Math.max(requested,33333333L)));
            text=String.format(Locale.US,"ISO %d · %.3f ms",gain,duration/1000000.0);
        }else{
            b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
            if(aeLock)b.set(CaptureRequest.CONTROL_AE_LOCK,lock.isChecked());
            if(canEv){
                int step=Math.round(compensation.getLower()+(compensation.getUpper()-compensation.getLower())*ev.getProgress()/1000f);
                b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,step);
                text+=String.format(Locale.US," · %+.2f EV",step*specs.get(CONTROL_AE_COMPENSATION_STEP).floatValue());
            }
        }
        boolean sweep=job!=null&&job.kind==1;
        if(focus.isChecked()||sweep||(astro&&near>0&&Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_OFF))){
            float value=astro?0:sweep?near*(job.index==0?.05f:job.index==1?.4f:.9f):near*distance.getProgress()/1000f;
            b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE,value);
            text+=String.format(Locale.US," · Focus %.2f",value);
        }else if(Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE))
            b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        boolean withBackup=still&&jpegReader!=null&&job!=null&&job.index==0;
        if(withBackup)b.addTarget(jpegReader.getSurface());
        if(still&&(!raw.isChecked()||withBackup)){b.set(CaptureRequest.JPEG_ORIENTATION,rotation);b.set(CaptureRequest.JPEG_QUALITY,(byte)97);}
        if(!still&&!busy){
            iso.setEnabled(m);time.setEnabled(m);distance.setEnabled(focus.isChecked());
            lock.setEnabled(aeLock);ev.setEnabled(canEv);
            status.setText(text);
        }
        return b.build();
    }
    private void update(){
        if(session==null||busy)return;
        try{
            manual.setEnabled(sensitivity!=null&&exposures!=null&&Hardware.supports(specs.get(REQUEST_AVAILABLE_CAPABILITIES),REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR));
            focus.setEnabled(near>0&&Hardware.supports(specs.get(CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_OFF));
            whiteBalance.setEnabled(awbModes.length>1);raw.setEnabled(rawAvailable);
            session.setRepeatingRequest(request(false),meter,main);
            shutter.setText(raw.isChecked()?"Take RAW DNG":"Take JPEG");shutter.setEnabled(true);seriesButton.setEnabled(true);
        }catch(Exception e){status.setText(R.string.settings_unavailable);shutter.setEnabled(false);}
    }
    boolean readyForTest(){return shutter.isEnabled()&&!busy;}
    boolean busyForTest(){return busy;}
    void shoot(){
        if(busy||session==null)return;
        if(preset!=0&&constrained()){Toast.makeText(this,"Series unavailable in battery saver, heat or low storage",Toast.LENGTH_LONG).show();return;}
        if(preset==1&&!focus.isEnabled()||(preset==2||preset==3)&&!manual.isEnabled()||preset==3&&(!rawAvailable||!bayer()))return;
        try{series=new Series();}catch(IllegalStateException e){status.setText(R.string.storage_unavailable);return;}
        busy=true;backupExpired=false;
        for(View v:new View[]{manual,focus,lock,raw,iso,time,distance,ev,whiteBalance,seriesButton,shutter})v.setEnabled(false);
        nextShot(generation);
    }
    private void nextShot(int token){
        Series job=series;
        if(job==null||job.cancelled||!resumed||token!=generation)return;
        try{
            status.setText(job.kind==0?"Exposing":"Tripod · hold still "+(job.index+1)+"/"+job.number);
            if(job.kind==1||job.kind==2||job.kind==3){
                session.setRepeatingRequest(request(false),meter,main);
            }
            main.postDelayed(()->{
                if(token!=generation||series!=job||job.cancelled)return;
                try{
                    CaptureRequest shot=request(true);
                    Long exposure=shot.get(CaptureRequest.SENSOR_EXPOSURE_TIME);
                    main.postDelayed(timeout,12000+(exposure==null?0:exposure/1000000));
                    session.capture(shot,new CameraCaptureSession.CaptureCallback(){
                        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest q,TotalCaptureResult r){
                            if(token==generation&&busy&&series==job){result=r;savePair(token);}
                        }
                        @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest q,CaptureFailure failure){
                            if(token==generation){closeCamera();open();status.setText(R.string.shot_failed);}
                        }
                    },main);
                }catch(Exception e){closeCamera();open();}
            },job.kind==0?0:450);
        }catch(Exception e){closeCamera();open();}
    }
    private void savePair(int token){
        if(result==null||pending==null||series==null)return;
        if(jpegReader!=null&&series.index==0&&backup==null&&!backupExpired){
            main.removeCallbacks(waitForBackup);main.postDelayed(waitForBackup,1800);return;
        }
        main.removeCallbacks(waitForBackup);
        main.removeCallbacks(timeout);
        Series job=series;
        Image paired=backup;backup=null;
        Image image=pending;pending=null;
        TotalCaptureResult metadata=result;result=null;
        boolean dng=image.getFormat()==ImageFormat.RAW_SENSOR;
        Long timestamp=metadata.get(CaptureResult.SENSOR_TIMESTAMP);
        boolean mismatch=dng&&timestamp!=null&&timestamp!=image.getTimestamp();
        final int slot=job.index;
        status.setText(getString(R.string.saving_number,slot+1,job.number));
        writingReader=reader;
        io.execute(()->{
            String label="Original saved";
            boolean frameSaved=false;
            java.io.File frame=new java.io.File(job.folder,slot==0?(dng?"photo.dng":"photo.jpg"):"frame"+slot+".jpg");
            java.io.File fallback=new java.io.File(job.folder,"photo.jpg");
            try(Image shot=image;Image companion=paired){
                if(companion!=null&&companion.getTimestamp()==(timestamp==null?shot.getTimestamp():timestamp)){
                    try{commitJpeg(companion,fallback);}catch(IOException failure){android.util.Log.w("smartCamera","Backup unavailable",failure);}
                }
                if(dng){
                    if(mismatch)throw new IOException("RAW metadata mismatch");
                    if(slot==0){
                        java.io.File part=new java.io.File(job.folder,"writing.part");
                        try(var out=new java.io.FileOutputStream(part);DngCreator creator=new DngCreator(specs,metadata)){
                            creator.setOrientation(rotation==90?6:rotation==270?8:rotation==180?3:1);
                            creator.writeImage(out,shot);out.getFD().sync();
                        }
                        if(frame.exists()||!part.renameTo(frame))throw new IOException("Cannot commit DNG");
                        job.anchorResult=metadata;
                        Photos.publish(getContentResolver(),frame,job.name,null);job.published=true;
                    }
                    if(job.kind==3){
                        java.io.File packed=new java.io.File(job.folder,"raw"+slot+".bin");
                        writePacked(shot,packed);
                        Integer white=metadata.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL);
                        if(white==null)white=specs.get(SENSOR_INFO_WHITE_LEVEL);
                        int[] black=new int[4];
                        float[] dynamic=metadata.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL);
                        var pattern=specs.get(SENSOR_BLACK_LEVEL_PATTERN);
                        for(int y=0;y<2;y++)for(int x=0;x<2;x++){
                            int i=y*2+x;black[i]=dynamic!=null&&dynamic.length>=4?Math.round(dynamic[i]):pattern==null?0:pattern.getOffsetForIndex(x,y);
                        }
                        Long time=metadata.get(CaptureResult.SENSOR_EXPOSURE_TIME);Integer iso=metadata.get(CaptureResult.SENSOR_SENSITIVITY);
                        if(white==null||time==null||iso==null)throw new IOException("RAW calibration unavailable");
                        job.raws.add(new RawFusion.Frame(packed,shot.getWidth(),shot.getHeight(),(double)time*iso,white,black));
                    }
                }else{
                    commitJpeg(shot,frame);
                    job.frames.add(frame);
                    if(slot==0){Photos.publish(getContentResolver(),frame,job.name,null);job.published=true;}
                }
                frameSaved=true;
            }catch(Exception|OutOfMemoryError e){
                android.util.Log.w("smartCamera","Pro capture save",e);
                if(dng&&slot==0&&!job.published&&!frame.exists()&&fallback.isFile()){
                    try{
                        Photos.publish(getContentResolver(),fallback,job.name,null);
                        job.published=true;job.jpegFallback=true;
                        label="DNG unavailable · same-shot JPEG saved";
                    }catch(IOException|RuntimeException failure){android.util.Log.w("smartCamera","JPEG deferred",failure);}
                }
            }
            boolean more=frameSaved&&slot+1<job.number&&!job.cancelled&&!constrained();
            if(more){
                main.post(()->{
                    if(token!=generation||series!=job||job.cancelled)return;
                    writingReader=null;job.index++;nextShot(token);
                });return;
            }
            if(job.published&&!job.cancelled&&!job.jpegFallback){
                main.post(()->{if(series==job)status.setText(getString(R.string.processing_number,slot+1,job.number));});
                if(job.kind!=0&&slot+1<job.number)label="Original kept · series interrupted";
                try{
                    if(job.kind==3&&job.raws.size()>1&&!constrained()){
                        java.io.File merged=new java.io.File(job.folder,"fusion.bin");
                        int aligned=RawFusion.merge(job.raws,merged);
                        if(aligned>0){
                            java.io.File dngFile=new java.io.File(job.folder,"fusion.dng");
                            RawFusion.Frame first=job.raws.get(0);
                            try(var channel=new java.io.FileInputStream(merged).getChannel();
                                OutputStream out=new java.io.FileOutputStream(dngFile);
                                DngCreator creator=new DngCreator(specs,job.anchorResult)){
                                creator.setOrientation(rotation==90?6:rotation==270?8:rotation==180?3:1);
                                creator.writeByteBuffer(out,new Size(first.w(),first.h()),channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY,0,merged.length()).order(java.nio.ByteOrder.LITTLE_ENDIAN),0);
                            }
                            Photos.publish(getContentResolver(),dngFile,job.name+"_RAW_Fusion",null);label="Original + RAW fusion · "+(aligned+1)+"/"+job.number;
                        }else label="Original DNG · motion or poor alignment";
                    }else if(!dng&&!job.frames.isEmpty()&&!constrained()){
                        int mode=job.kind==1?Enhancer.FOCUS:job.kind==2?Enhancer.ASTRO:Enhancer.PHOTO;
                        Enhancer.Result enhanced=Enhancer.run(this,job.frames,job.frames.get(0),job.name,mode,null,false,true,this::constrained);
                        if(enhanced!=null)label="Original + "+enhanced.label();
                        else if(job.kind!=0)label="Original kept · motion or insufficient detail";
                        else label="Original retained · Enhancement skipped";
                    }
                }catch(Exception|LinkageError|OutOfMemoryError e){label="Original retained · Processing skipped";android.util.Log.w("smartCamera","Pro processing",e);}
            }
            boolean exists=new java.io.File(job.folder,"photo.jpg").isFile()||new java.io.File(job.folder,"photo.dng").isFile();
            Library.finish(job.folder,job.published);
            if(!job.published)label=exists?"Open Gallery to recover photo":dng?"DNG failed · check RAW support":"Save failed";
            final String message=label;
            main.post(()->{
                if(generation!=token||series!=job)return;
                busy=false;series=null;writingReader=null;raw.setEnabled(rawAvailable);seriesButton.setEnabled(true);
                update();Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            });
        });
    }
    private static void commitJpeg(Image image,java.io.File file)throws IOException{
        java.io.File part=new java.io.File(file.getParentFile(),file.getName()+".part");
        try(var out=new java.io.FileOutputStream(part)){
            var data=image.getPlanes()[0].getBuffer();byte[] block=new byte[65536];
            while(data.hasRemaining()){int n=Math.min(data.remaining(),block.length);data.get(block,0,n);out.write(block,0,n);}
            out.getFD().sync();
        }
        if(file.exists()||!part.renameTo(file))throw new IOException("Cannot commit JPEG");
    }
    private static void writePacked(Image shot,java.io.File file)throws IOException{
        Image.Plane plane=shot.getPlanes()[0];
        var buffer=plane.getBuffer().duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int w=shot.getWidth(),h=shot.getHeight(),stride=plane.getRowStride(),pixel=plane.getPixelStride();
        if(pixel<2)throw new IOException("Unsupported RAW pixel layout");
        int base=buffer.position();byte[] line=new byte[w*2];
        try(OutputStream out=new java.io.BufferedOutputStream(new java.io.FileOutputStream(file))){
            for(int y=0;y<h;y++){
                for(int x=0;x<w;x++){int offset=base+y*stride+x*pixel;if(offset+1>=buffer.limit())throw new IOException("RAW plane truncated");
                    line[x*2]=buffer.get(offset);line[x*2+1]=buffer.get(offset+1);}
                out.write(line);
            }
        }
    }
}
