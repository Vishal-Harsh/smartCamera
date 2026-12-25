package in.smartcamera.photo;

import android.content.ContentResolver;
import android.graphics.*;
import android.media.FaceDetector;
import android.net.Uri;
import java.io.*;
import java.util.List;
import java.util.ArrayList;

/** Android platform face detection. No identity matching or biometric storage. */
final class People {
    static final class Point {
        final float x,y,d;
        Point(float x,float y,float d){this.x=x;this.y=y;this.d=d;}
    }
    static List<Point> detect(Bitmap input){
        int w=input.getWidth()&~1,h=input.getHeight();
        List<Point> found=new ArrayList<>();
        if(w<80||h<80)return found;
        Bitmap rgb=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
        try{
            new Canvas(rgb).drawBitmap(input,0,0,null);
            FaceDetector.Face[] faces=new FaceDetector.Face[10];
            int n=new FaceDetector(w,h,faces.length).findFaces(rgb,faces);
            for(int i=0;i<n;i++){
                FaceDetector.Face f=faces[i];PointF p=new PointF();f.getMidPoint(p);
                if(f.confidence()>=.5f&&f.eyesDistance()>=10)found.add(new Point(p.x,p.y,f.eyesDistance()));
            }
        }finally{rgb.recycle();}
        return found;
    }
    static String hint(Bitmap input){
        try{
            List<Point> people=detect(input);
            if(people.isEmpty())return "";
            for(Point p:people)if(p.x-1.3*p.d<0||p.x+1.3*p.d>input.getWidth()||p.y-p.d*1.8<0)
                return "\n\nLeave a little more space around the face.";
            return "\n\n"+people.size()+" face(s) detected. Try soft side lighting.";
        }catch(RuntimeException|LinkageError|OutOfMemoryError e){return "";}
    }
    static double details(int[] pixels,int w,int h,Point point){
        double sum=0;int n=0;
        int gap=Math.max(1,Math.round(point.d/50));
        for(int y=Math.max(1,(int)(point.y-.32*point.d));y<Math.min(h-1,point.y+.32*point.d);y++)
        for(int x=Math.max(gap,(int)(point.x-.92*point.d));x<Math.min(w-gap,point.x+.92*point.d);x++){
            int i=y*w+x;
            int a=Burst.y(pixels[i+gap])-Burst.y(pixels[i-gap]);
            int b=Burst.y(pixels[i+w])-Burst.y(pixels[i-w]);
            sum+=Math.min(16000,a*a+b*b);n++;
        }
        return sum/Math.max(1,n);
    }
    static int blend(int a,int b,float weight){
        int value=0xff000000;
        for(int i=0;i<24;i+=8){
            int x=(a>>>i)&255,y=(b>>>i)&255;
            value|=Math.round(x+(y-x)*weight)<<i;
        }
        return value;
    }
    static void portrait(int[] a,int[] blur,int w,int h,List<Point> people){
        for(int j=0;j<h;j++)for(int i=0;i<w;i++){
            double distance=100;
            for(Point f:people){
                double dx=(i-f.x)/(f.d*1.55),dy=(j-f.y-f.d*.5)/(f.d*2.2);
                double head=dx*dx+dy*dy;
                double torso=dx*dx*.34+Math.pow((j-f.y-f.d*4.2)/(f.d*3.1),2);
                distance=Math.min(distance,Math.min(head,torso));
            }
            float alpha=(float)Math.max(0,Math.min(1,(distance-.87)/.78));
            int k=j*w+i;a[k]=blend(a[k],blur[k],alpha*alpha*(3-2*alpha));
        }
    }
    static boolean fuse(int[] a,int[] b,int w,int h,List<Point> original,List<Point> other){
        boolean changed=false;
        for(Point f:original){
            Point match=null;
            for(Point p:other){
                if(Math.abs(p.d/f.d-1)>.06||Math.hypot(f.x-p.x,f.y-p.y)>.22*f.d)continue;
                if(match!=null){match=null;break;}
                match=p;
            }
            if(match==null||details(b,w,h,match)<details(a,w,h,f)*1.16+15)continue;
            int dx=Math.round(match.x-f.x),dy=Math.round(match.y-f.y);
            int left=Math.max(0,(int)(f.x-f.d*1.15)),right=Math.min(w,(int)(f.x+f.d*1.15));
            int top=Math.max(0,(int)(f.y-f.d*.75)),bottom=Math.min(h,(int)(f.y+f.d*.75));
            if(left+dx<0||right+dx>w||top+dy<0||bottom+dy>h)continue;
            int sum=0,n=0;
            for(int y=top;y<bottom;y+=3)for(int x=left;x<right;x+=3){
                int i=y*w+x;sum+=Math.abs(Burst.y(a[i])-Burst.y(b[i+dx+w*dy]));n++;
            }
            if(n==0||sum>n*17)continue;
            for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
                float u=(x-f.x)/(f.d*1.15f),v=(y-f.y)/(f.d*.75f);
                float alpha=Math.min(1,Math.max(0,(1-u*u-v*v)*2));
                int i=y*w+x;a[i]=blend(a[i],b[i+dx+w*dy],alpha);
            }
            changed=true;
        }
        return changed;
    }
    static Uri render(ContentResolver resolver,List<File> files,File winner,String name,boolean group,float[] matrix)throws Exception{
        Bitmap b=Stack.load(winner,1440);
        int w=b.getWidth(),h=b.getHeight();
        int[] a;List<Point> people;
        try{
            people=detect(b);
            if(people.isEmpty())return null;
            a=Stack.pixels(b);
            if(!group){
                Bitmap tiny=Bitmap.createScaledBitmap(b,Math.max(1,w/22),Math.max(1,h/22),true);
                Bitmap blur=Bitmap.createScaledBitmap(tiny,w,h,true);
                try{portrait(a,Stack.pixels(blur),w,h,people);}finally{tiny.recycle();blur.recycle();}
            }
        }finally{b.recycle();}
        if(group){
            boolean changed=false;
            for(File file:files)if(!file.equals(winner)){
                Bitmap candidate=Stack.load(file,1440);
                try{
                    if(candidate.getWidth()!=w||candidate.getHeight()!=h)continue;
                    changed|=fuse(a,Stack.pixels(candidate),w,h,people,detect(candidate));
                }finally{candidate.recycle();}
            }
            if(!changed)return null;
        }
        Bitmap dst=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        File temp=File.createTempFile("people-",".jpg",winner.getParentFile());
        try{
            Paint paint=new Paint();
            if(matrix!=null)paint.setColorFilter(new ColorMatrixColorFilter(matrix));
            new Canvas(dst).drawBitmap(a,0,w,0f,0f,w,h,false,paint);
            try(FileOutputStream stream=new FileOutputStream(temp)){
                if(!dst.compress(Bitmap.CompressFormat.JPEG,95,stream))throw new IOException();
            }
            return Photos.publish(resolver,temp,name+(group?"_Group":"_Portrait"),null);
        }finally{temp.delete();dst.recycle();}
    }
}