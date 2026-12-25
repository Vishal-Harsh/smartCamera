package in.smartcamera.photo;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;

/** Only the packaged document is loaded. All exports require a system destination picker. */
public final class StudioActivity extends Activity {
    private static final String ORIGIN="https://studio.invalid/";
    private WebView web;
    private PermissionRequest permission;
    private ValueCallback<Uri[]> chooser;
    private final Output output=new Output();
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        web=new WebView(this);
        web.setOnApplyWindowInsetsListener((v,w)->{
            Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);
            return w;
        });
        setContentView(web);
        WebSettings s=web.getSettings();
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setBlockNetworkLoads(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> result,FileChooserParams opts){
                if(chooser!=null)chooser.onReceiveValue(null);
                chooser=result;
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,opts.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE);
                try{startActivityForResult(intent,70);}
                catch(RuntimeException e){chooser=null;result.onReceiveValue(null);}
                return true;
            }
            @Override public void onPermissionRequest(PermissionRequest request){
                if(!"https".equals(request.getOrigin().getScheme())||!"studio.invalid".equals(request.getOrigin().getAuthority())||permission!=null){request.deny();return;}
                ArrayList<String> needed=new ArrayList<>();
                for(String resource:request.getResources()){
                    String p;
                    if(PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource))p=Manifest.permission.CAMERA;
                    else if(PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource))p=Manifest.permission.RECORD_AUDIO;
                    else {request.deny();return;}
                    if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)needed.add(p);
                }
                if(needed.isEmpty())request.grant(request.getResources());
                else {permission=request;requestPermissions(needed.toArray(new String[0]),72);}
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest request){
                if(permission==request)permission=null;
            }
        });
        web.addJavascriptInterface(output,"StudioOutput");
        try(InputStream in=getAssets().open("Studio.html");ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] block=new byte[8192];int n;
            while((n=in.read(block))!=-1)bytes.write(block,0,n);
            web.loadDataWithBaseURL(ORIGIN,bytes.toString("UTF-8"),"text/html","UTF-8",null);
        }catch(IOException e){toast("Studio asset unavailable");finish();}
    }
    @Override public void onRequestPermissionsResult(int code,String[] keys,int[] results){
        super.onRequestPermissionsResult(code,keys,results);
        if(code==72&&permission!=null){
            PermissionRequest r=permission;permission=null;
            boolean ok=results.length>0;
            for(int value:results)ok&=value==PackageManager.PERMISSION_GRANTED;
            if(ok)r.grant(r.getResources());else r.deny();
        }
    }
    private void toast(String s){runOnUiThread(()->Toast.makeText(this,s,Toast.LENGTH_SHORT).show());}
    public final class Output {
        private File tmp;
        private OutputStream sink;
        private String name;
        private int expected,written;
        @JavascriptInterface public synchronized boolean begin(String filename,int size){
            if(tmp!=null||size<1||size>115000000||filename==null||!filename.matches("smartCamera-[0-9]+[.](jpeg|png|webp|json|cube|zip|webm|mp4|pdf)"))return false;
            try{
                tmp=File.createTempFile("studio-",".part",getCacheDir());
                sink=new BufferedOutputStream(new FileOutputStream(tmp));name=filename;expected=size;written=0;
                return true;
            }catch(IOException e){clear();return false;}
        }
        @JavascriptInterface public synchronized boolean append(String base64){
            if(sink==null||base64==null||base64.length()>65536)return false;
            try{
                byte[] data=Base64.decode(base64,Base64.NO_WRAP);
                if(written+data.length>expected)return false;
                sink.write(data);written+=data.length;return true;
            }catch(Exception e){clear();return false;}
        }
        @JavascriptInterface public synchronized void cancel(){if(sink!=null)clear();}
        @JavascriptInterface public synchronized void finish(){
            if(sink==null)return;
            if(written!=expected){clear();return;}
            try{sink.close();sink=null;}catch(IOException e){clear();return;}
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.')+1));
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(mime==null?"application/octet-stream":mime).putExtra(Intent.EXTRA_TITLE,name);
            runOnUiThread(()->{
                try{startActivityForResult(intent,71);}catch(RuntimeException e){clear();toast("No destination picker");}
            });
        }
        synchronized void clear(){
            if(sink!=null)try{sink.close();}catch(IOException ignored){}
            sink=null;if(tmp!=null)tmp.delete();tmp=null;
        }
        synchronized File detach(){File f=tmp;tmp=null;return f;}
    }
    @Override protected void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(code==70&&chooser!=null){
            ArrayList<Uri> chosen=new ArrayList<>();
            if(result==RESULT_OK&&intent!=null){
                if(intent.getClipData()!=null){
                    for(int i=0;i<Math.min(16,intent.getClipData().getItemCount());i++)chosen.add(intent.getClipData().getItemAt(i).getUri());
                }else chosen.add(intent.getData());
            }
            chosen.removeIf(u->u==null||!"content".equals(u.getScheme()));
            chooser.onReceiveValue(chosen.isEmpty()?null:chosen.toArray(new Uri[0]));chooser=null;
        }else if(code==71){
            File file=output.detach();
            if(file==null)return;
            if(result!=RESULT_OK||intent==null||intent.getData()==null){file.delete();return;}
            new Thread(()->{
                try(OutputStream out=getContentResolver().openOutputStream(intent.getData())){
                    if(out==null)throw new IOException();
                    Files.copy(file.toPath(),out);out.flush();toast("Export saved");
                }catch(Exception e){toast("Save failed · Check destination");}
                finally{file.delete();}
            }).start();
        }
    }
    @Override protected void onPause(){web.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();web.onResume();}
    @Override protected void onDestroy(){
        if(chooser!=null)chooser.onReceiveValue(null);
        web.removeJavascriptInterface("StudioOutput");web.destroy();output.clear();super.onDestroy();
    }
}