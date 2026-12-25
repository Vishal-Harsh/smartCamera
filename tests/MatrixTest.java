package in.smartcamera.photo;
import java.nio.file.*;
import java.util.Locale;
public class MatrixTest {
    public static void main(String[] args)throws Exception{
        var store=new PhotoLooks.Store(path->Files.newInputStream(Path.of(args[0],path)));
        for(int id:new int[]{5,14,12,7,1}){
            double error=0;int count=0;
            for(int amount:new int[]{35,65,100}){
                var grade=store.load(id,amount);float[] matrix=grade.previewMatrix();
                for(int y=12;y<=244;y+=8)for(int a=-48;a<=48;a+=8)for(int b=-40;b<=40;b+=8){
                    int src=PhotoLooks.pack(y+a,y,y+b);
                    int target=PhotoLooks.blend(src,PhotoLooks.color(src,grade),grade.strength);
                    int approx=Detail.colorMatrix(src,matrix);
                    error+=Burst.delta(target,approx,0)+Burst.delta(target,approx,8)+Burst.delta(target,approx,16);count+=3;
                }
            }
            System.out.printf(Locale.US,"%s Android 12 matrix colour only MAE %.2f%n",PhotoLooks.NAMES[id],error/count);
        }
    }
}
