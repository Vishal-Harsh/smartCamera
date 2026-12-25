package in.smartcamera.photo;

import android.graphics.Bitmap;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.*;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;
import static com.google.mlkit.vision.pose.PoseLandmark.*;

final class Coach {
    private static boolean seen(PoseLandmark p){
        return p!=null && p.getInFrameLikelihood()>.75f;
    }
    static String guide(Bitmap image)throws Exception{
        var options=new PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE).build();
        PoseDetector detector=PoseDetection.getClient(options);
        try{
            var pose=Tasks.await(detector.process(InputImage.fromBitmap(image,0)));
            var left=pose.getPoseLandmark(LEFT_SHOULDER);
            var right=pose.getPoseLandmark(RIGHT_SHOULDER);
            if(!seen(left)||!seen(right))return "";
            var a=left.getPosition();
            var b=right.getPosition();
            float w=image.getWidth(),h=image.getHeight();
            if(Math.min(a.x,b.x)<.055*w||Math.max(a.x,b.x)>.945*w)
                return "Step back to leave space around both shoulders.";
            if(seen(pose.getPoseLandmark(LEFT_KNEE))&&seen(pose.getPoseLandmark(RIGHT_KNEE))){
                for(int id:new int[]{LEFT_ANKLE,RIGHT_ANKLE}){
                    var ankle=pose.getPoseLandmark(id);
                    if(!seen(ankle)||ankle.getPosition().y>.92*h)
                        return "For a full-length portrait leave room below the feet.";
                }
            }
            if(Math.abs(a.y-b.y)>.22*Math.abs(a.x-b.x))
                return "For a level portrait check the camera tilt and shoulder line.";
            if(Math.abs(a.x+b.x-w)>.38*w)return "Move the subject towards the centre for a balanced portrait.";
            return "Shoulders in frame. Try turning slightly toward the light.";
        }finally{detector.close();}
    }
}
