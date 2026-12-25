package in.smartcamera.photo;

import android.graphics.Bitmap;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.*;

final class Codes {
    static Bitmap show(float[] m)throws WriterException{
        var bits=new QRCodeWriter().encode(Recipe.encode(m),BarcodeFormat.QR_CODE,600,600);
        int[] pixels=new int[600*600];
        for(int i=0;i<pixels.length;i++)pixels[i]=bits.get(i%600,i/600)?0xff000000:0xffffffff;
        return Bitmap.createBitmap(pixels,600,600,Bitmap.Config.ARGB_8888);
    }
    static float[] read(Bitmap bitmap)throws Exception{
        var source=new RGBLuminanceSource(bitmap.getWidth(),bitmap.getHeight(),Stack.pixels(bitmap));
        var data=new BinaryBitmap(new HybridBinarizer(source));
        return Recipe.decode(new QRCodeReader().decode(data).getText());
    }
}