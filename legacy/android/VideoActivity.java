package in.smartcamera.photo;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.PowerManager;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Range;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.view.PreviewView;
import java.util.*;

public final class VideoActivity extends ComponentActivity {
    private ProcessCameraProvider provider;
    private Camera camera;
    private Preview preview;
    private VideoCapture<Recorder> video;
    PreviewView screen;
    private Button quality, rate, steady, mic, flip, record, pause, play;
    private TextView status;
    private Quality selected;
    private int fps;
    private boolean front, stabilized, sound, stopping, started, leaving;
    boolean paused;
    Recording recording;
    Uri last;
    String outcome="";
    private final List<Quality> profiles=new ArrayList<>();
    private final List<Integer> rates=new ArrayList<>();
    private boolean canStabilize;
    private FaceDetector detector;
    private boolean follow,scanning;
    private int trackGeneration;
    private PointF prior,markA,markB;
    private Integer faceId;
    private Button tracking,pull,hdr,split;
    long segmentMillis;
    private int partNumber;
    private boolean hlg,canHdr;
    private final Runnable scan=this::scanFace;
    private void focusAt(float x,float y){
        if(camera==null)return;
        var point=screen.getMeteringPointFactory().createPoint(x,y);
        camera.getCameraControl().startFocusAndMetering(new FocusMeteringAction.Builder(point).build());
    }
    void followFace(boolean enable){
        follow=enable;
        trackGeneration++;prior=null;faceId=null;
        screen.removeCallbacks(scan);
        tracking.setText(enable?"Face AF on":"Face AF off");
        if(enable)screen.post(scan);
    }
    private void scanFace(){
        if(!follow||isDestroyed())return;
        screen.postDelayed(scan,600);
        if(recording!=null||scanning||camera==null||getSystemService(PowerManager.class).getCurrentThermalStatus()>=PowerManager.THERMAL_STATUS_MODERATE)return;
        Bitmap source=null;
        try{
            source=screen.getBitmap();
            if(source==null)return;
            float scale=Math.min(1f,480f/Math.max(source.getWidth(),source.getHeight()));
            Bitmap input=Bitmap.createScaledBitmap(source,Math.max(1,Math.round(source.getWidth()*scale)),Math.max(1,Math.round(source.getHeight()*scale)),true);
            if(input==source)source=null;
            if(detector==null)detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).enableTracking().build());
            int generation=trackGeneration;
            scanning=true;
            detector.process(InputImage.fromBitmap(input,0)).addOnCompleteListener(getMainExecutor(),task->{
                scanning=false;
                input.recycle();
                if(generation!=trackGeneration||!follow)return;
                if(!task.isSuccessful()){followFace(false);return;}
                Face best=null;
                for(Face candidate:task.getResult()){
                    if(faceId!=null&&faceId.equals(candidate.getTrackingId())){best=candidate;break;}
                    if(best==null||candidate.getBoundingBox().width()>best.getBoundingBox().width())best=candidate;
                }
                if(best==null){prior=null;faceId=null;tracking.setText("Finding face");return;}
                faceId=best.getTrackingId();
                Rect r=best.getBoundingBox();
                float x=r.exactCenterX()/scale,y=r.exactCenterY()/scale;
                tracking.setText("Face locked");
                if(prior==null||Math.hypot(x-prior.x,y-prior.y)>screen.getWidth()*.065){
                    prior=new PointF(x,y);
                    focusAt(x,y);
                }
            });
        }catch(RuntimeException|OutOfMemoryError e){scanning=false;followFace(false);}
        finally{if(source!=null)source.recycle();}
    }
    private final androidx.activity.result.ActivityResultLauncher<String> askMic=
        registerForActivityResult(new ActivityResultContracts.RequestPermission(),ok->{
            sound=ok;
            refresh();
            if(!ok)status.setText("Microphone denied · Recording will be silent");
        });

    private LinearLayout row(LinearLayout parent){
        LinearLayout bar=new LinearLayout(this);
        parent.addView(bar,-1,Math.round(56*getResources().getDisplayMetrics().density));
        return bar;
    }
    private Button button(LinearLayout bar,String label,Runnable action){
        Button b=new Button(this);
        b.setAllCaps(false); b.setTextSize(14); b.setText(label);
        b.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff272a30));
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{0xff899097,0xfff5f4eb}));
        b.setPadding(2,0,2,0);
        b.setOnClickListener(v->action.run());
        bar.addView(b,new LinearLayout.LayoutParams(0,-1,1));
        return b;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        front=getIntent().getBooleanExtra("front",false);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101113);
        root.setOnApplyWindowInsetsListener((v,w)->{
            var i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);
            return w;
        });
        setContentView(root);
        LinearLayout top=row(root);
        button(top,"Photo",()->{if(recording==null)finish();else{leaving=true;stop();}});
        quality=button(top,"Quality",()->{
            selected=profiles.get((profiles.indexOf(selected)+1)%profiles.size());
            bind(false);
        });
        rate=button(top,"Auto",()->{
            fps=rates.get((rates.indexOf(fps)+1)%rates.size());
            bind(false);
        });
        steady=button(top,"Steady",()->{stabilized=!stabilized;bind(false);});
        screen=new PreviewView(this);
        screen.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        screen.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(screen,new LinearLayout.LayoutParams(-1,0,1));
        ScaleGestureDetector zoom=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector gesture){
                if(camera==null)return false;
                var z=camera.getCameraInfo().getZoomState().getValue();
                if(z==null)return false;
                float ratio=z.getZoomRatio()*gesture.getScaleFactor();
                camera.getCameraControl().setZoomRatio(Math.max(z.getMinZoomRatio(),Math.min(z.getMaxZoomRatio(),ratio)));
                return true;
            }
        });
        GestureDetector focus=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(android.view.MotionEvent e){return true;}
            public boolean onSingleTapUp(android.view.MotionEvent e){
                if(camera==null)return false;
                followFace(false);
                markA=markB;markB=new PointF(e.getX()/screen.getWidth(),e.getY()/screen.getHeight());
                pull.setEnabled(markA!=null);
                focusAt(e.getX(),e.getY());
                screen.performClick();
                return true;
            }
        });
        screen.setOnTouchListener((v,e)->{zoom.onTouchEvent(e);focus.onTouchEvent(e);return true;});
        status=new TextView(this);
        status.setTextColor(MainActivity.GOLD);status.setGravity(Gravity.CENTER);status.setPadding(6,12,6,12);
        status.setText("Opening video camera…");root.addView(status,-1,-2);
        LinearLayout focusRow=row(root);
        hdr=button(focusRow,"SDR",()->{hlg=!hlg;bind(false);});
        tracking=button(focusRow,"Face AF off",()->followFace(!follow));
        pull=button(focusRow,"Switch focus",()->{
            followFace(false);
            PointF next=markA;markA=markB;markB=next;
            focusAt(next.x*screen.getWidth(),next.y*screen.getHeight());
        });
        pull.setEnabled(false);
        split=button(focusRow,"Split off",()->{
            segmentMillis=segmentMillis==0?60000:0;
            split.setText(segmentMillis==0?"Split off":"60 s clips");
            if(segmentMillis>0)Toast.makeText(this,"Separate one-minute clips. Brief gaps between files.",Toast.LENGTH_LONG).show();
        });
        pull.setOnLongClickListener(v->{Toast.makeText(this,"Tap two points, then switch focus between them.",Toast.LENGTH_LONG).show();return true;});
        LinearLayout controls=row(root);
        mic=button(controls,"Mic off",()->{
            if(sound)sound=false;
            else if(granted(Manifest.permission.RECORD_AUDIO))sound=true;
            else askMic.launch(Manifest.permission.RECORD_AUDIO);
            refresh();
        });
        flip=button(controls,"Flip",()->{
            try{
                if(!provider.hasCamera(front?CameraSelector.DEFAULT_BACK_CAMERA:CameraSelector.DEFAULT_FRONT_CAMERA)){
                    status.setText("Other camera unavailable");return;
                }
                front=!front;bind(true);
            }catch(Exception e){status.setText("Cannot switch cameras");}
        });
        play=button(controls,"Last clip",()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(last,"video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(ActivityNotFoundException e){status.setText("Open Movies/smartCamera in your gallery");}
        });
        LinearLayout bottom=row(root);
        pause=button(bottom,"Pause",this::togglePause);
        record=button(bottom,"Record",()->{if(recording==null)startClip();else stop();});
        refresh();
        if(!granted(Manifest.permission.CAMERA)){finish();return;}
        var future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{
            if(isFinishing()||isDestroyed())return;
            try{provider=future.get();bind(true);}
            catch(Exception e){status.setText("Camera unavailable · Return to Photo");}
        },getMainExecutor());
    }
    private boolean granted(String permission){return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private String label(){
        if(selected==Quality.UHD)return "4K";
        if(selected==Quality.FHD)return "1080p";
        if(selected==Quality.HD)return "720p";
        return selected==Quality.SD?"SD":"Auto";
    }
    private void refresh(){
        boolean idle=recording==null;
        quality.setEnabled(idle&&profiles.size()>1);quality.setText(label());
        rate.setEnabled(idle&&rates.size()>1);rate.setText(fps==0?"Auto fps":fps+" fps");
        steady.setEnabled(idle&&canStabilize);steady.setText(stabilized?"Steady on":"Steady off");
        split.setEnabled(idle);
        hdr.setEnabled(idle&&canHdr);hdr.setText(hlg?"HLG 10":"SDR");
        flip.setEnabled(idle&&provider!=null);
        mic.setEnabled(idle);mic.setText(sound?"Mic on":"Mic off");
        play.setEnabled(idle&&last!=null);
        pause.setEnabled(started&&!stopping);pause.setText(paused?"Resume":"Pause");
        record.setEnabled(!stopping&&camera!=null);
        record.setText(idle?"Record":stopping?"Saving…":"Stop");
        record.setTextColor(idle?0xffffb1a9:Color.WHITE);
        record.setBackgroundColor(idle?0xff602d31:0xffb92435);
    }
    private void bind(boolean reset){
        if(recording!=null)return;
        followFace(false);markA=markB=null;pull.setEnabled(false);
        var selector=front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA;
        camera=null;
        try{
            if(preview!=null&&video!=null)provider.unbind(preview,video);
            var info=selector.filter(provider.getAvailableCameraInfos()).get(0);
            var caps=Recorder.getVideoCapabilities(info);
            canHdr=caps.getSupportedDynamicRanges().contains(DynamicRange.HLG_10_BIT);
            if(reset||!canHdr)hlg=false;
            var range=hlg?DynamicRange.HLG_10_BIT:DynamicRange.SDR;
            profiles.clear();profiles.addAll(caps.getSupportedQualities(range));
            if(profiles.isEmpty())throw new IllegalStateException("No SDR profiles");
            rates.clear();rates.add(0);
            for(int f:new int[]{24,25,30,50,60})
                if(info.getSupportedFrameRateRanges().contains(new Range<>(f,f)))rates.add(f);
            canStabilize=caps.isStabilizationSupported();
            if(reset||!profiles.contains(selected)){
                selected=profiles.contains(Quality.FHD)?Quality.FHD:profiles.get(0);
                fps=0;stabilized=false;
            }
            var recorder=new Recorder.Builder().setQualitySelector(QualitySelector.from(selected)).build();
            var builder=new VideoCapture.Builder<>(recorder);
            builder.setDynamicRange(range);
            if(fps>0)builder.setTargetFrameRate(new Range<>(fps,fps));
            if(stabilized)builder.setVideoStabilizationEnabled(true);
            video=builder.build();
            preview=new Preview.Builder().build();
            preview.setSurfaceProvider(screen.getSurfaceProvider());
            camera=provider.bindToLifecycle(this,selector,preview,video);
            status.setText("Tap to focus · Pinch to zoom");
        }catch(RuntimeException e){
            android.util.Log.w("smartCamera","Video configuration",e);
            if(!reset){bind(true);status.setText(camera==null?"Video unavailable":"Combination unavailable · Settings reset");}
            else status.setText("Video unavailable · Try the other lens");
        }
        refresh();
    }
    void startClip(){partNumber=1;beginPart();}
    private void beginPart(){
        if(recording!=null||camera==null||!granted(Manifest.permission.CAMERA))return;
        if(sound&&!granted(Manifest.permission.RECORD_AUDIO)){
            sound=false;refresh();status.setText("Microphone unavailable · Tap Record for silent video");return;
        }
        if(getFilesDir().getUsableSpace()<128L*1024*1024){status.setText("Free space before recording");return;}
        ContentValues values=new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME,"SC_"+System.currentTimeMillis()+".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/smartCamera");
        var options=new MediaStoreOutputOptions.Builder(getContentResolver(),MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values);
        if(segmentMillis>0)options.setDurationLimitMillis(segmentMillis);
        var output=options.build();
        try{
            video.setTargetRotation(screen.getDisplay().getRotation());
            var request=video.getOutput().prepareRecording(this,output);
            if(sound){
                if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
                    throw new SecurityException("Microphone permission revoked");
                request=request.withAudioEnabled();
            }
            recording=request.start(getMainExecutor(),this::event);
            outcome="";
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            status.setText("Starting…");
        }catch(RuntimeException e){status.setText("Recording failed · Check camera and microphone access");}
        refresh();
    }
    void togglePause(){
        if(recording==null||stopping||!started)return;
        if(paused)recording.resume();else recording.pause();
        pause.setEnabled(false);
    }
    void stop(){
        if(recording==null||stopping)return;
        stopping=true;refresh();recording.stop();
    }
    private void event(VideoRecordEvent e){
        if(e instanceof VideoRecordEvent.Finalize done){
            boolean boundary=done.getError()==VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED;
            boolean again=boundary&&segmentMillis>0&&!stopping&&!leaving&&!isFinishing()&&!isDestroyed()
                &&getLifecycle().getCurrentState()==androidx.lifecycle.Lifecycle.State.RESUMED;
            recording=null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            started=stopping=paused=false;
            Uri uri=done.getOutputResults().getOutputUri();
            boolean hasClip=!Uri.EMPTY.equals(uri)&&done.getRecordingStats().getRecordedDurationNanos()>0;
            if(hasClip)last=uri;
            outcome=(!done.hasError()||boundary)&&hasClip?"Saved in Movies/smartCamera":
                (hasClip?"Check partial clip":"Recording failed")+" · "+done.getError();
            status.setText(outcome);refresh();
            if(again&&hasClip){partNumber++;beginPart();}
            if(leaving)finish();
            return;
        }
        if(e instanceof VideoRecordEvent.Start)started=true;
        if(e instanceof VideoRecordEvent.Pause)paused=true;
        if(e instanceof VideoRecordEvent.Resume)paused=false;
        if(!(e instanceof VideoRecordEvent.Status))refresh();
        var stats=e.getRecordingStats();
        long t=stats.getRecordedDurationNanos()/1000000000;
        status.setText(String.format(Locale.ROOT,"%s  %02d:%02d  ·  %.1f MB  ·  %s",
            paused?"Paused":segmentMillis>0?"REC "+partNumber:"REC",t/60,t%60,stats.getNumBytesRecorded()/1e6,sound?"Mic on":"Silent"));
    }
    @Override protected void onPause(){followFace(false);stop();super.onPause();}
    @Override protected void onDestroy(){if(detector!=null)detector.close();super.onDestroy();}
}
