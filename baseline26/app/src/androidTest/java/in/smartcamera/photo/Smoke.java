package in.smartcamera.photo;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.GridView;
import androidx.camera.view.PreviewView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

public final class Smoke extends Instrumentation {
    private PhotoLooks.Store looks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}

    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context ctx=getTargetContext();
            looks=new PhotoLooks.Store(ctx.getAssets()::open);
            verifyRecoveryAndFusion(ctx);
            result.putString("controlled HDR and recovery","passed");
            result.putString("Gallery exact deletion","passed");
            PhotoLooks.Selection[] loaded=new PhotoLooks.Selection[PhotoLooks.NAMES.length];
            for(int i=1;i<loaded.length;i++){
                loaded[i]=looks.load(i,100);
                if(loaded[i].lut!=looks.load(i,25).lut)throw new AssertionError("Slider reload");
            }
            if(android.os.Build.VERSION.SDK_INT>=33){
                runOnMainSync(()->{
                    GpuLook gpu=new GpuLook();
                    for(int i=1;i<loaded.length;i++)
                        if(gpu.effect(loaded[i],640,480)==null)throw new AssertionError("GPU look "+i);
                });
                result.putString("Film GPU preview shader","passed");
            }else result.putString("Film GPU preview shader","Android 12 matrix path");
            result.putString("Local filter tables","passed");
            verifyReferenceEffects();
            result.putString("Reference optical and ink effects","passed");
            MainActivity camera=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            for(int mode:new int[]{MainActivity.PHOTO,MainActivity.NIGHT,MainActivity.HDR,MainActivity.PORTRAIT,MainActivity.GLASS,MainActivity.PHOTO}){
                runOnMainSync(()->camera.selectMode(mode));
                await(120,()->camera.ready&&camera.preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING);
                var before=Library.photos(ctx,null);
                runOnMainSync(camera::shoot);
                await(240,()->!camera.busy);
                var after=Library.photos(ctx,null);
                String label=mode==MainActivity.PHOTO?"Photo":mode==MainActivity.NIGHT?"Night":mode==MainActivity.HDR?"HDR":mode==MainActivity.PORTRAIT?"Portrait":"Glass";
                if(after.isEmpty()||after.equals(before))throw new AssertionError(label+" did not save");
                if(mode==MainActivity.PHOTO){
                    var pair=new ArrayList<>(after);pair.removeAll(before);
                    if(pair.size()!=2||pair.stream().noneMatch(uri->name(ctx,uri).endsWith("_SR.jpg")))
                        throw new AssertionError("Photo missing enhanced copy");
                    result.putString("Super-resolution photo","passed");
                }
                runOnMainSync(()->result.putString(label,camera.status.getText().toString()));
            }
            runOnMainSync(()->{
                camera.setLook(2,100);
                camera.setLook(12,100);
                for(int amount=1;amount<=100;amount++)camera.setLook(12,amount);
            });
            await(60,camera::lookReadyForTest);
            result.putString("Live look switching","passed");
            await(120,()->camera.ready&&camera.preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING);
            var beforeLook=Library.photos(ctx,null);
            runOnMainSync(camera::shoot);
            await(240,()->!camera.busy);
            var added=new ArrayList<>(Library.photos(ctx,null));
            added.removeAll(beforeLook);
            if(added.size()!=2)throw new AssertionError("Expected original plus graded copy");
            String a=name(ctx,added.get(0)),b=name(ctx,added.get(1));
            if(!(a.equals(b.replace("_Look",""))||b.equals(a.replace("_Look","")))||a.equals(b))
                throw new AssertionError("Original and look naming: "+a+" / "+b);
            result.putString("Look capture pair","passed");
            runOnMainSync(()->camera.setLook(0,100));
            runOnMainSync(camera::stopCamera);
            ProActivity pro=(ProActivity)startActivitySync(new Intent(ctx,ProActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(120,pro::readyForTest);
            var beforePro=Library.photos(ctx,null);
            runOnMainSync(pro::shoot);
            await(240,()->!pro.busyForTest());
            var proAdded=new ArrayList<>(Library.photos(ctx,null));
            proAdded.removeAll(beforePro);
            if(proAdded.size()!=2||proAdded.stream().noneMatch(uri->name(ctx,uri).matches("Pro_[0-9]+\\.jpg"))||proAdded.stream().noneMatch(uri->name(ctx,uri).endsWith("_SR.jpg")))throw new AssertionError("Pro original and enhanced JPEG did not save");
            result.putString("Pro JPEG","passed");
            runOnMainSync(pro::finish);
            await(120,()->camera.ready);
            runOnMainSync(camera::stopCamera);
            GalleryActivity gallery=(GalleryActivity)startActivitySync(new Intent(ctx,GalleryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(90,()->{
                GridView grid=gallery.findViewById(android.R.id.list);
                return grid!=null&&grid.getAdapter()!=null&&grid.getCount()>0&&grid.getChildCount()>0;
            });
            runOnMainSync(()->{
                GridView grid=gallery.findViewById(android.R.id.list);
                if(!grid.performItemClick(grid.getChildAt(0),0,0))throw new AssertionError("Gallery selection");
            });
            await(90,()->{
                android.widget.ImageView image=gallery.findViewById(android.R.id.icon);
                return image.getVisibility()==View.VISIBLE&&image.getDrawable()!=null;
            });
            result.putString("Gallery and photo viewer","passed");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("error",android.util.Log.getStackTraceString(e));
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private String name(Context ctx,android.net.Uri uri){
        try(var c=ctx.getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
            if(c==null||!c.moveToFirst())throw new AssertionError("Missing photo");
            return c.getString(0);
        }
    }

    private void await(int attempts,java.util.function.BooleanSupplier condition)throws InterruptedException{
        for(int i=0;i<attempts;i++){
            boolean[] ready={false};
            runOnMainSync(()->ready[0]=condition.getAsBoolean());
            if(ready[0])return;
            Thread.sleep(500);
        }
        throw new AssertionError("Expected state timed out");
    }

    private void verifyReferenceEffects()throws Exception{
        Bitmap chart=Bitmap.createBitmap(256,192,Bitmap.Config.ARGB_8888);
        try{
            chart.eraseColor(Color.rgb(30,30,30));
            for(int y=80;y<112;y++)for(int x=112;x<144;x++)chart.setPixel(x,y,Color.WHITE);
            int base=PhotoLooks.tone(chart.getPixel(109,95),109,95,256,192,looks.load(12,100));
            Bitmap halo=chart.copy(Bitmap.Config.ARGB_8888,true);
            try{
                if(!LookRenderer.apply(halo,looks.load(12,100),()->false))throw new AssertionError("Halo render");
                if(PhotoLooks.lum(halo.getPixel(109,95))<=PhotoLooks.lum(base)+2)throw new AssertionError("No spatial diffusion");
            }finally{halo.recycle();}
            for(int i:new int[]{3,4,15,16}){
                Bitmap styled=chart.copy(Bitmap.Config.ARGB_8888,true);
                try{
                    if(!LookRenderer.apply(styled,looks.load(i,100),()->false)||styled.sameAs(chart)||styled.getWidth()!=256)
                        throw new AssertionError("Spatial look "+i);
                }finally{styled.recycle();}
            }
        }finally{chart.recycle();}
    }

    private void verifyRecoveryAndFusion(Context ctx)throws Exception{
        String name="SC_"+System.currentTimeMillis();
        File folder=Library.begin(ctx,name);
        writeChart(new File(folder,"0.jpg"),0);
        Library.finish(folder,false);
        Library.recover(ctx);
        Library.recover(ctx);
        if(folder.exists()||Library.photos(ctx,name).size()!=1)throw new AssertionError("Photo recovery");

        File lookFile=File.createTempFile("look-fixture",".jpg",ctx.getCacheDir());
        try{
            writeChart(lookFile,0);
            byte[] original=java.nio.file.Files.readAllBytes(lookFile.toPath());
            var untouched=Photos.publish(ctx.getContentResolver(),lookFile,name+"_untouched",null);
            var graded=LookRenderer.publish(ctx,lookFile,name+"_graded",looks.load(3,100));
            try(var in=ctx.getContentResolver().openInputStream(untouched)){
                if(!java.util.Arrays.equals(original,in.readAllBytes()))throw new AssertionError("Original bytes changed");
            }
            try(var in=ctx.getContentResolver().openInputStream(graded)){
                if(java.util.Arrays.equals(original,in.readAllBytes()))throw new AssertionError("Look unchanged");
            }
            var art=LookRenderer.publish(ctx,lookFile,name+"_film",looks.load(16,100));
            try(var in=ctx.getContentResolver().openInputStream(art)){
                if(java.util.Arrays.equals(original,in.readAllBytes()))throw new AssertionError("Film look unchanged");
            }
            if(!Library.deleteOwned(ctx,graded))throw new AssertionError("Owned photo deletion failed");
            if(Library.photos(ctx,null).contains(graded))throw new AssertionError("Deleted photo still visible");
            try(var in=ctx.getContentResolver().openInputStream(untouched)){
                if(!java.util.Arrays.equals(original,in.readAllBytes()))throw new AssertionError("Deletion affected original");
            }
            if(!Library.photos(ctx,null).contains(art))throw new AssertionError("Deletion affected other look");
            if(!java.util.Arrays.equals(original,java.nio.file.Files.readAllBytes(lookFile.toPath())))
                throw new AssertionError("Source changed");
        }finally{lookFile.delete();}
        File srFile=File.createTempFile("sr-fixture",".jpg",ctx.getCacheDir());
        try{
            writeChart(srFile,0);byte[] original=java.nio.file.Files.readAllBytes(srFile.toPath());
            var enhanced=Enhancer.run(ctx,java.util.List.of(srFile),srFile,name+"_srfixture",Enhancer.PHOTO,null,false,true,()->false);
            if(enhanced==null||enhanced.w()<380||enhanced.h()<285||!java.util.Arrays.equals(original,java.nio.file.Files.readAllBytes(srFile.toPath())))
                throw new AssertionError("Controlled SR");
        }finally{srFile.delete();}
        var frames=new ArrayList<File>();
        try{
            for(int offset:new int[]{0,-30,30}){
                File file=File.createTempFile("bracket",".jpg",ctx.getCacheDir());
                frames.add(file);
                writeChart(file,offset);
            }
            if(Stack.merge(ctx.getContentResolver(),frames,frames.get(0),name+"_chart",null,true)==null)
                throw new AssertionError("Controlled HDR");
        }finally{
            for(File frame:frames)frame.delete();
        }
    }

    private void writeChart(File file,int offset)throws Exception{
        Bitmap chart=Bitmap.createBitmap(256,192,Bitmap.Config.ARGB_8888);
        try(var out=new FileOutputStream(file)){
            for(int y=0;y<192;y++)for(int x=0;x<256;x++){
                int gray=offset+50+(x*3+y*2)%150;
                chart.setPixel(x,y,Color.rgb(gray,gray,gray));
            }
            if(!chart.compress(Bitmap.CompressFormat.JPEG,98,out))throw new AssertionError("JPEG encode");
        }finally{chart.recycle();}
    }
}
