package in.smartcamera.photo;

import android.content.ContentResolver;
import android.graphics.*;
import android.net.Uri;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.*;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.segmentation.Segmentation;
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions;
import java.io.*;
import java.nio.ByteOrder;
import java.util.List;

/** Invoke only on the background capture executor. Models use the bundled SDK artifacts. */
final class Vision {
    static int pick(List<File> shots,int fallback)throws Exception{
        FaceDetector detector=FaceDetection.getClient(new FaceDetectorOptions.Builder()
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(.08f).build());
        int index=fallback;
        double best=-1;
        try{
            for(int i=0;i<shots.size();i++){
                Bitmap b=Stack.load(shots.get(i),1024);
                try{
                    List<Face> faces=Tasks.await(detector.process(InputImage.fromBitmap(b,0)));
                    double weakest=1,mean=0;
                    int count=0;
                    for(Face face:faces){
                        Float l=face.getLeftEyeOpenProbability(),r=face.getRightEyeOpenProbability();
                        if(l==null||r==null)continue;
                        double open=Math.min(l,r);
                        weakest=Math.min(weakest,open);mean+=open;count++;
                    }
                    if(count==0)continue;
                    double rank=count*3+weakest+mean/count*.5+(i==fallback?.14:0);
                    if(rank>best){best=rank;index=i;}
                }finally{b.recycle();}
            }
        }finally{detector.close();}
        return best<0?-1:index;
    }

    static String describe(Bitmap bitmap)throws Exception{
        var labeler=ImageLabeling.getClient(new ImageLabelerOptions.Builder().setConfidenceThreshold(.65f).build());
        try{
            var result=Tasks.await(labeler.process(InputImage.fromBitmap(bitmap,0)));
            StringBuilder text=new StringBuilder();
            for(int i=0;i<Math.min(3,result.size());i++){
                var item=result.get(i);
                text.append(item.getText()).append(" · ").append(Math.round(item.getConfidence()*100)).append("%\n");
            }
            int[] pixels=Stack.pixels(bitmap);
            int low=0,high=0;
            for(int p:pixels){int y=Burst.y(p);if(y<15)low++;if(y>244)high++;}
            FaceDetector faces=FaceDetection.getClient(new FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build());
            try{
                var people=Tasks.await(faces.process(InputImage.fromBitmap(bitmap,0)));
                if(!people.isEmpty()){
                    text.append("\nFaces detected · ").append(people.size()).append("\n");
                    var face=people.get(0);
                    Rect box=face.getBoundingBox();
                    if(box.left<bitmap.getWidth()*.04||box.right>bitmap.getWidth()*.96||box.top<bitmap.getHeight()*.04)
                        text.append("Leave more room around the face.\n");
                    else if(Math.abs(face.getHeadEulerAngleY())>30)
                        text.append("For a front-facing portrait, turn slightly toward the lens.\n");
                    else if(box.width()<bitmap.getWidth()*.13)
                        text.append("Move closer for more facial detail.\n");
                    else text.append("Try soft side lighting for the portrait.\n");
                }
            }finally{faces.close();}
            text.append("\n").append(high>pixels.length*.09?"Bright areas are clipping. Reframe away from the light or reduce exposure.":
                low>pixels.length*.25?"Deep shadows. Try Clean 3 with a steady grip and add light to the subject.":
                "Check the edges of the frame and tap your subject to focus.");
            try{
                String pose=Coach.guide(bitmap);
                if(!pose.isEmpty())text.append("\n\n").append(pose);
            }catch(Exception e){text.append("\nPose guidance unavailable");}
            return text.toString();
        }finally{labeler.close();}
    }
    static Uri portrait(ContentResolver resolver,File file,String name,float[] matrix,boolean relight,Uri backdrop)throws Exception{
        var model=Segmentation.getClient(new SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build());
        Bitmap image=null;
        File tmp=new File(file.getParentFile(),name+"_portrait.jpg");
        try{
            image=Stack.load(file,2048);
            int w=image.getWidth(),h=image.getHeight();
            var mask=Tasks.await(model.process(InputImage.fromBitmap(image,0)));
            if(mask.getWidth()!=w||mask.getHeight()!=h)return null;
            var values=mask.getBuffer().order(ByteOrder.nativeOrder()).asFloatBuffer();
            int[] pixels=Stack.pixels(image);
            int[] blurred;
            if(backdrop!=null){
                Bitmap scene=ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,backdrop),(d,info,source)->{
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int sw=info.getSize().getWidth(),sh=info.getSize().getHeight();
                    double scale=Math.min(1,2048.0/Math.max(sw,sh));
                    d.setTargetSize(Math.max(1,(int)(sw*scale)),Math.max(1,(int)(sh*scale)));
                });
                Bitmap cover=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                try{
                    float scale=Math.max((float)w/scene.getWidth(),(float)h/scene.getHeight());
                    float x=(w-scale*scene.getWidth())/2,y=(h-scale*scene.getHeight())/2;
                    new Canvas(cover).drawBitmap(scene,null,new RectF(x,y,w-x,h-y),new Paint(Paint.FILTER_BITMAP_FLAG));
                    blurred=Stack.pixels(cover);
                }finally{scene.recycle();cover.recycle();}
            }else{
            Bitmap small=Bitmap.createScaledBitmap(image,Math.max(1,w/26),Math.max(1,h/26),true);
            Bitmap soft=Bitmap.createScaledBitmap(small,w,h,true);
            blurred=Stack.pixels(soft);
            if(soft!=image)soft.recycle();
            if(small!=soft&&small!=image)small.recycle();
            }
            // Refine uncertain edges using nearby mask values of similar luminance.
            int[] original=pixels.clone();
            int foreground=0;
            for(int j=0;j<pixels.length;j++){
                float a=values.get(j);
                int x=j%w,y=j/w;
                int colour=original[j],light=Burst.y(colour);
                if(x>1&&x<w-2&&y>1&&y<h-2){
                    float total=0,maskSum=0;
                    int r=colour>>16&255,g=colour>>8&255,b=colour&255;
                    boolean skin=relight&&a>.6f&&r>g&&g>=b&&r-b>10&&r-b<115;
                    boolean edge=a>.04f&&a<.96f;
                    if(skin||edge){
                        float delta=0;
                        for(int v=-2;v<=2;v++)for(int u=-2;u<=2;u++){
                            int k=j+u+v*w;
                            int diff=Burst.y(original[k])-light;
                            float weight=1f/(1+u*u+v*v+diff*diff/90f);
                            maskSum+=weight*values.get(k);total+=weight;
                            delta+=weight*diff;
                        }
                        if(edge)a=.35f*a+.65f*maskSum/total;
                        if(skin){
                            int d=Math.round(.48f*delta/total);
                            pixels[j]=android.graphics.Color.rgb(Math.max(0,Math.min(255,r+d)),Math.max(0,Math.min(255,g+d)),Math.max(0,Math.min(255,b+d)));
                        }
                    }
                }
                if(a>.65f)foreground++;
                a=Math.max(0,Math.min(1,(a-.15f)/.7f));
                a=a*a*(3-2*a);
                int mixed=0xff000000;
                for(int shift=0;shift<24;shift+=8){
                    float value=((pixels[j]>>shift)&255)*a+((blurred[j]>>shift)&255)*(1-a);
                    if(relight){
                        float strength=(1f-(float)(j%w)/w)*.42f;
                        value+=a*strength*value*(1-value/255f)-(1-a)*value*.17f;
                    }
                    mixed|=Math.min(255,Math.max(0,Math.round(value)))<<shift;
                }
                pixels[j]=mixed;
            }
            if(foreground<w*h*.015)return null;
            Bitmap output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            try(FileOutputStream out=new FileOutputStream(tmp)){
                Paint paint=new Paint();
                if(matrix!=null)paint.setColorFilter(new ColorMatrixColorFilter(matrix));
                new Canvas(output).drawBitmap(pixels,0,w,0f,0f,w,h,false,paint);
                if(!output.compress(Bitmap.CompressFormat.JPEG,95,out))throw new IOException();
            }finally{output.recycle();}
            return Photos.publish(resolver,tmp,name+"_Portrait",null);
        }finally{
            model.close();if(image!=null)image.recycle();tmp.delete();
        }
    }
}