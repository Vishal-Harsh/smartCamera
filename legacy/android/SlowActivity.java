package in.smartcamera.photo;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Silent 30 fps playback. Use only a fixed high-speed range with an advertised encoder profile. */
public final class SlowActivity extends Activity implements TextureView.SurfaceTextureListener {
    private final Handler main=new Handler(Looper.getMainLooper());
    private CameraDevice device;
    private CameraConstrainedHighSpeedCaptureSession session;
    private CameraManager manager;
    private Surface finder,encoder;
    private TextureView preview;
    TextView info;
    private Button shutter;
    private MediaRecorder recorder;
    private String id;
    private EncoderProfiles.VideoProfile profile;
    private Uri output;
    private ParcelFileDescriptor fd;
    private int token,orientation;
    private boolean live,recording,opening;

    private void find()throws CameraAccessException{
        manager=getSystemService(CameraManager.class);
        for(String key:manager.getCameraIdList()){
            var c=manager.getCameraCharacteristics(key);
            if(!Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(c.get(CameraCharacteristics.LENS_FACING)))continue;
            if(!Hardware.supports(c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO))continue;
            var map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if(map==null)continue;
            for(int q:new int[]{CamcorderProfile.QUALITY_HIGH_SPEED_1080P,CamcorderProfile.QUALITY_HIGH_SPEED_720P}){
                var profiles=CamcorderProfile.getAll(key,q);
                if(profiles==null)continue;
                for(var p:profiles.getVideoProfiles()){
                    int fps=p.getFrameRate();
                    if(fps<120||fps%30!=0)continue;
                    Size size=new Size(p.getWidth(),p.getHeight());
                    if(!Arrays.asList(map.getHighSpeedVideoSizes()).contains(size))continue;
                    if(!Arrays.asList(map.getHighSpeedVideoFpsRangesFor(size)).contains(new Range<>(fps,fps)))continue;
                    profile=p;id=key;orientation=c.get(CameraCharacteristics.SENSOR_ORIENTATION);return;
                }
            }
        }
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        var root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            var b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(b.left,b.top,b.right,b.bottom);return insets;
        });
        setContentView(root);
        var back=new Button(this);back.setText("Back to photo");back.setOnClickListener(v->finish());
        root.addView(back,-1,-2);
        var holder=new FrameLayout(this);
        root.addView(holder,new LinearLayout.LayoutParams(-1,0,1));
        preview=new TextureView(this);holder.addView(preview);
        info=new TextView(this);info.setTextSize(16);info.setGravity(Gravity.CENTER);info.setPadding(24,24,24,24);
        root.addView(info,-1,-2);
        shutter=new Button(this);shutter.setText("Record slow motion");shutter.setEnabled(false);
        root.addView(shutter,-1,-2);
        try{find();}catch(Exception e){Log.w("smartCamera","Slow motion profiles",e);}
        if(profile==null){
            info.setText("No compatible high-speed rear camera profile. Use Studio → Motion to slow an imported clip.");
            shutter.setText("Open Studio");shutter.setEnabled(true);
            shutter.setOnClickListener(v->{startActivity(new Intent(this,StudioActivity.class));finish();});
            return;
        }
        preview.setSurfaceTextureListener(this);
        holder.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->{
            float ratio=(float)profile.getWidth()/profile.getHeight();
            if(orientation%180!=0)ratio=1/ratio;
            int w=Math.min(r-x,Math.round((b-y)*ratio));
            preview.setLayoutParams(new FrameLayout.LayoutParams(w,Math.round(w/ratio),Gravity.CENTER));
        });
        shutter.setOnClickListener(v->{
            if(recording){close();info.setText(lastStatus);finish();}
            else start();
        });
    }
    private String lastStatus="No clip saved";
    private void start(){
        if(recorder==null||recording)return;
        try{
            recorder.start();recording=true;
            shutter.setText("Stop and save");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            info.setText("Recording · "+profile.getFrameRate()+" fps · Silent");
        }catch(RuntimeException e){fail(e);}
    }
    private void open(){
        if(!live||opening||profile==null||!preview.isAvailable()||device!=null)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            info.setText("Camera access required");return;
        }
        int gen=++token;
        opening=true;
        info.setText("Starting high-speed preview…");
        try{
            manager.openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(gen!=token){d.close();return;}
                    device=d;
                    try{configure(gen);}catch(Exception e){fail(e);}
                }
                public void onError(CameraDevice d,int error){d.close();if(gen==token)fail(new IOException("Camera error "+error));}
                public void onDisconnected(CameraDevice d){d.close();if(gen==token)fail(new IOException("Camera disconnected"));}
            },main);
        }catch(Exception e){fail(e);}
    }
    private void configure(int gen)throws Exception{
        int width=profile.getWidth(),height=profile.getHeight(),fps=profile.getFrameRate();
        SurfaceTexture texture=preview.getSurfaceTexture();
        texture.setDefaultBufferSize(width,height);finder=new Surface(texture);
        ContentValues v=new ContentValues();
        v.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/smartCamera");
        v.put(MediaStore.Video.Media.DISPLAY_NAME,"Slow_"+System.currentTimeMillis()+".mp4");
        v.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
        v.put(MediaStore.Video.Media.IS_PENDING,1);
        output=getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,v);
        if(output==null)throw new IOException();
        fd=getContentResolver().openFileDescriptor(output,"rw");
        if(fd==null)throw new IOException();
        recorder=new MediaRecorder(this);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoSize(width,height);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate((int)(profile.getBitrate()*30L/fps));
        recorder.setVideoEncoder(profile.getCodec());
        recorder.setCaptureRate(fps);
        recorder.setOrientationHint((orientation-getDisplay().getRotation()*90+360)%360);
        recorder.setOutputFile(fd.getFileDescriptor());
        recorder.setOnErrorListener((m,error,extra)->{if(gen==token)fail(new IOException("Recorder "+error));});
        recorder.prepare();encoder=recorder.getSurface();
        device.createConstrainedHighSpeedCaptureSession(Arrays.asList(finder,encoder),new CameraCaptureSession.StateCallback(){
            public void onConfigured(CameraCaptureSession s){
                if(gen!=token){s.close();return;}
                try{
                    session=(CameraConstrainedHighSpeedCaptureSession)s;
                    var request=device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                    request.addTarget(finder);request.addTarget(encoder);
                    request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<>(fps,fps));
                    session.setRepeatingBurst(session.createHighSpeedRequestList(request.build()),null,main);
                    info.setText(height+"p · "+fps+" fps → 30 fps · "+(fps/30)+"× slower · Silent");
                    shutter.setEnabled(true);
                }catch(Exception e){fail(e);}
            }
            public void onConfigureFailed(CameraCaptureSession s){s.close();if(gen==token)fail(new IOException("Stream rejected"));}
        },main);
    }
    private void fail(Exception e){
        Log.w("smartCamera","Slow motion",e);
        close();info.setText("High-speed capture unavailable. Return to Photo and try Video.");
    }
    private void close(){
        token++;opening=false;shutter.setEnabled(false);
        boolean saved=false;
        if(session!=null){
            try{session.stopRepeating();}catch(Exception ignored){}
            session.close();session=null;
        }
        if(recording){
            try{recorder.stop();saved=true;}catch(RuntimeException ignored){}
            recording=false;
        }
        if(device!=null){device.close();device=null;}
        if(recorder!=null){recorder.release();recorder=null;}
        if(fd!=null){try{fd.close();}catch(IOException ignored){}fd=null;}
        if(finder!=null){finder.release();finder=null;}
        if(encoder!=null){encoder.release();encoder=null;}
        if(output!=null){
            try{
                if(saved){
                    ContentValues v=new ContentValues();v.put(MediaStore.Video.Media.IS_PENDING,0);
                    saved=getContentResolver().update(output,v,null,null)==1;
                }
                if(!saved)getContentResolver().delete(output,null,null);
            }catch(RuntimeException e){saved=false;}
            output=null;
            lastStatus=saved?"Saved to Movies/smartCamera":"No clip saved";
            if(saved||shutter.getText().toString().startsWith("Stop"))Toast.makeText(this,lastStatus,Toast.LENGTH_SHORT).show();
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        shutter.setText("Record slow motion");
    }
    @Override protected void onResume(){super.onResume();live=true;open();}
    @Override protected void onPause(){live=false;if(profile!=null)close();super.onPause();}
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){}
    public void onSurfaceTextureUpdated(SurfaceTexture t){}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){close();return true;}
}
