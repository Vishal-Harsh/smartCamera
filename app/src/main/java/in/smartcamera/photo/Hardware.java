package in.smartcamera.photo;

import android.content.Context;
import android.hardware.camera2.*;
import android.graphics.ImageFormat;
import android.util.Size;
import java.util.Arrays;
import static android.hardware.camera2.CameraCharacteristics.*;

final class Hardware {
    static boolean supports(int[] caps,int target){
        if(caps!=null)for(int c:caps)if(c==target)return true;
        return false;
    }
    static String read(Context context){
        StringBuilder report=new StringBuilder("Android camera access\n");
        CameraManager manager=context.getSystemService(CameraManager.class);
        try{
            for(String id:manager.getCameraIdList()){
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                Integer side=c.get(LENS_FACING);
                int[] caps=c.get(REQUEST_AVAILABLE_CAPABILITIES);
                report.append("\nCamera ").append(id).append(Integer.valueOf(LENS_FACING_FRONT).equals(side)?" · front":
                    Integer.valueOf(LENS_FACING_BACK).equals(side)?" · back":" · external");
                report.append("\nFocal lengths (mm) ").append(Arrays.toString(c.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS)));
                report.append("\nZoom ").append(c.get(CONTROL_ZOOM_RATIO_RANGE));
                report.append("\nISO ").append(c.get(SENSOR_INFO_SENSITIVITY_RANGE));
                report.append("\nExposure (ns) ").append(c.get(SENSOR_INFO_EXPOSURE_TIME_RANGE));
                report.append("\nRAW ").append(supports(caps,REQUEST_AVAILABLE_CAPABILITIES_RAW));
                report.append("   Manual ").append(supports(caps,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR));
                report.append("\nOptical stabilization ").append(supports(c.get(LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),LENS_OPTICAL_STABILIZATION_MODE_ON));
                var map=c.get(SCALER_STREAM_CONFIGURATION_MAP);
                Size max=null;
                if(map!=null){
                    Size[] sizes=map.getOutputSizes(ImageFormat.JPEG);
                    if(sizes!=null)for(Size s:sizes)if(max==null||s.getWidth()*s.getHeight()>max.getWidth()*max.getHeight())max=s;
                }
                report.append("\nLargest standard JPEG ").append(max).append("\n");
            }
        }catch(Exception e){report.append("\nCould not read all camera details.");}
        return report.toString().replace("null","unreported");
    }
}