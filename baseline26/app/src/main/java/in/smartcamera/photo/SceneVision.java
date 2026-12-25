package in.smartcamera.photo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PointF;
import android.media.FaceDetector;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Optional single-image inference. Never called from a viewfinder or the UI thread. */
final class SceneVision {
    static final class Mask{final float[] pixels;final int w,h;Mask(float[] pixels,int w,int h){this.pixels=pixels;this.w=w;this.h=h;}
        float at(float x,float y,int width,int height){
            float xx=Detail.clamp(x*w/width,0,w-1),yy=Detail.clamp(y*h/height,0,h-1);
            int i=(int)xx,j=(int)yy,k=Math.min(w-1,i+1),l=Math.min(h-1,j+1);
            float fx=xx-i,fy=yy-j;
            return (pixels[j*w+i]*(1-fx)+pixels[j*w+k]*fx)*(1-fy)+(pixels[l*w+i]*(1-fx)+pixels[l*w+k]*fx)*fy;
        }
    }
    static final class Face{final float x;final float y;final float radius;Face(float x, float y, float radius){this.x=x;this.y=y;this.radius=radius;}float x(){return x;}float y(){return y;}float radius(){return radius;}}
    static final class Scene{final String name;final float shadows;final float contrast;final float saturation;Scene(String name, float shadows, float contrast, float saturation){this.name=name;this.shadows=shadows;this.contrast=contrast;this.saturation=saturation;}String name(){return name;}float shadows(){return shadows;}float contrast(){return contrast;}float saturation(){return saturation;}}
    static Bitmap thumbnail(int[] pixels,int w,int h,int limit){
        float scale=Math.min(1,(float)limit/Math.max(w,h));
        int dw=Math.max(2,Math.round(w*scale)),dh=Math.max(2,Math.round(h*scale));
        int[] out=new int[dw*dh];
        for(int y=0;y<dh;y++)for(int x=0;x<dw;x++)out[y*dw+x]=Detail.sample(pixels,w,h,(x+.5f)*w/dw-.5f,(y+.5f)*h/dh-.5f);
        return Bitmap.createBitmap(out,dw,dh,Bitmap.Config.ARGB_8888);
    }
    static Mask person(Bitmap b){
        var segmenter=Segmentation.getClient(new SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).enableRawSizeMask().build());
        try{
            var mask=Tasks.await(segmenter.process(InputImage.fromBitmap(b,0)),8,TimeUnit.SECONDS);
            int w=mask.getWidth(),h=mask.getHeight();float[] values=new float[w*h];var buffer=mask.getBuffer();buffer.rewind();
            int confident=0;for(int i=0;i<values.length;i++){values[i]=buffer.getFloat();if(values[i]>.72f)confident++;}
            return confident<values.length/50||confident>values.length*.97?null:new Mask(values,w,h);
        }catch(Exception|LinkageError e){android.util.Log.w("smartCamera","Portrait mask unavailable",e);return null;}
        finally{segmenter.close();}
    }
    static List<Face> faces(Bitmap b,int w,int h){
        int bw=b.getWidth()&~1,bh=b.getHeight();
        if(bw<80||bh<80)return List.of();
        Bitmap rgb=Bitmap.createBitmap(bw,bh,Bitmap.Config.RGB_565);
        try{
            new Canvas(rgb).drawBitmap(b,0,0,null);
            FaceDetector.Face[] faces=new FaceDetector.Face[6];int count=new FaceDetector(bw,bh,faces.length).findFaces(rgb,faces);
            List<Face> out=new ArrayList<>();
            for(int i=0;i<count;i++)if(faces[i].confidence()>.5f){
                PointF center=new PointF();faces[i].getMidPoint(center);
                out.add(new Face(center.x*w/bw,(center.y+faces[i].eyesDistance()*.35f)*h/bh,faces[i].eyesDistance()*1.6f*w/bw));
            }
            return out;
        }catch(RuntimeException e){return List.of();}finally{rgb.recycle();}
    }
    static float faceWeight(List<Face> faces,float x,float y){
        float best=0;
        for(Face f:faces){
            float dx=(x-f.x)/f.radius,dy=(y-f.y)/(f.radius*1.3f);
            best=Math.max(best,Detail.clamp((1.3f-dx*dx-dy*dy)*1.5f,0,1));
        }
        return best;
    }
    static Scene classify(Bitmap thumb,int[] a,boolean model){
        long sum=0;int n=0,shadows=0,highlights=0;
        int step=Math.max(1,a.length/16000);
        for(int i=0;i<a.length;i+=step){int l=Burst.y(a[i]);sum+=l;n++;if(l<55)shadows++;if(l>235)highlights++;}
        float mean=(float)sum/Math.max(1,n);
        Scene scene=mean<75?new Scene("Low light",9,1,1):shadows>n*.18&&highlights>n*.13?new Scene("High contrast",6,.96f,1):new Scene("Natural",2,1.025f,1.015f);
        if(!model)return scene;
        var labeler=ImageLabeling.getClient(new ImageLabelerOptions.Builder().setConfidenceThreshold(.65f).build());
        try{
            var labels=Tasks.await(labeler.process(InputImage.fromBitmap(thumb,0)),8,TimeUnit.SECONDS);
            for(var label:labels){
                String name=label.getText().toLowerCase(Locale.ROOT);
                if(name.contains("person")||name.contains("portrait")||name.contains("selfie")||name.contains("face"))return new Scene("Person",4,1,1);
                if(name.contains("document")||name.contains("text")||name.contains("paper"))return new Scene("Document",2,1.06f,.96f);
                if(name.contains("landscape")||name.contains("plant")||name.contains("flower")||name.contains("nature")||name.contains("sky"))return new Scene("Nature",4,1.035f,1.06f);
                if(name.contains("food"))return new Scene("Food",3,1.02f,1.06f);
            }
        }catch(Exception|LinkageError e){android.util.Log.w("smartCamera","Scene model unavailable",e);}
        finally{labeler.close();}
        return scene;
    }
}
