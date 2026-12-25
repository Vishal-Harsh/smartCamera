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
    private boolean charts,proOnly;
    @Override public void onCreate(Bundle args){super.onCreate(args);proOnly=args!=null&&"yes".equals(args.getString("pro"));charts=args!=null&&"yes".equals(args.getString("charts"));start();}

    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            Context ctx=getTargetContext();
            looks=new PhotoLooks.Store(ctx.getAssets()::open);
            if(charts&&android.os.Build.VERSION.SDK_INT>=33){ColourCheck.run(ctx,looks,result);finish(Activity.RESULT_OK,result);return;}
            verifyRecoveryAndFusion(ctx);
            result.putString("controlled HDR and recovery","passed");
            result.putString("Simulated full storage","Pending row rolled back, staged JPEG recovered");
            result.putString("Gallery exact deletion","passed");
            String burstName="Best_"+System.currentTimeMillis();
            File interrupted=Library.begin(ctx,burstName);
            File collision=Library.begin(ctx,burstName);
            if(collision.equals(interrupted))throw new AssertionError("Capture collision");
            Library.finish(collision,true);
            for(int i=0;i<3;i++)writeChart(new File(interrupted,i+".jpg"),i*5);
            if(!new File(interrupted,"winner-1.jpg").createNewFile())throw new AssertionError("winner marker");
            Photos.publish(ctx.getContentResolver(),new File(interrupted,"1.jpg"),burstName,null);
            Library.finish(interrupted,false);
            Library.recover(ctx);Library.recover(ctx);
            for(String suffix:new String[]{"","_Frame1","_Frame3"})
                if(Library.photos(ctx,burstName+suffix).size()!=1)throw new AssertionError("Interrupted burst recovery "+suffix);
            result.putString("Interrupted Best Shot and collision","passed");
            boolean refused=false;
            File empty=File.createTempFile("empty",".jpg",ctx.getCacheDir());
            try{Photos.publish(ctx.getContentResolver(),empty,burstName+"_empty",null);}
            catch(java.io.IOException e){refused=true;}finally{empty.delete();}
            if(!refused||!Library.photos(ctx,burstName+"_empty").isEmpty())throw new AssertionError("Empty file published");
            result.putString("Empty source rejected","passed");
            String proKey="Pro_"+System.currentTimeMillis();
            File deferred=Library.begin(ctx,proKey);
            writeChart(new File(deferred,"photo.jpg.part"),0);
            Library.finish(deferred,false);Library.recover(ctx);
            if(deferred.exists()||Library.photos(ctx,proKey).size()!=1)throw new AssertionError("Interrupted JPEG rename");
            result.putString("Pro private JPEG recovery","passed");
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
            Bitmap sceneChart=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);
            sceneChart.eraseColor(Color.rgb(41,41,41));
            int[] scenePixels=Stack.pixels(sceneChart);
            if(SceneVision.classify(sceneChart,scenePixels,false)!=SceneVision.OFF)throw new AssertionError("Scene off");
            var prediction=SceneVision.classify(sceneChart,scenePixels,true);
            if(!"Low light".equals(prediction.name()))throw new AssertionError("False semantic label on dark card");
            for(int i=0;i<scenePixels.length;i++)scenePixels[i]=Color.rgb(i%250,90,(i/64)%240);
            sceneChart.setPixels(scenePixels,0,128,0,0,128,128);
            SceneVision.classify(sceneChart,scenePixels,true);
            result.putString("Offline scene toggle","Off / "+prediction.name());
            sceneChart.recycle();
            int[] background=new int[24*24];java.util.Arrays.fill(background,Color.BLUE);
            float[] mask=new float[background.length];
            for(int y=0;y<24;y++)for(int x=12;x<24;x++){background[y*24+x]=Color.RED;mask[y*24+x]=1;}
            int[] blur=Enhancer.background(background,24,24,6,6,new SceneVision.Mask(mask,24,24));
            if(Color.red(blur[3*6+2])!=0)throw new AssertionError("Portrait foreground bled into background");
            result.putString("Portrait boundary","Red subject excluded from blue background");
            verifyReferenceEffects();
            result.putString("Reference optical and ink effects","passed");
            MainActivity camera=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(120,()->camera.ready&&camera.preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING);
            if(!proOnly){
            runOnMainSync(()->{
                camera.showTray(true);camera.setLook(5,61);camera.saveRecipe();
                camera.setLook(1,30);camera.recall(5);camera.guard(false);camera.guard(true);
                camera.showTray(false);
            });
            await(60,camera::lookReadyForTest);
            if(camera.recipeStrength()!=61)throw new AssertionError("Recipe recall failed");
            result.putString("Recipe and Skin Guard","passed");
            runOnMainSync(()->{
                camera.setLook(0,100);
                camera.scopes.setMode(ScopeOverlay.ALL);
                camera.heat(android.os.PowerManager.THERMAL_STATUS_MODERATE);
                if(!camera.status.getText().toString().contains("Heat Guard"))throw new AssertionError("Heat status");
                camera.heat(android.os.PowerManager.THERMAL_STATUS_NONE);
            });
            result.putString("Simulated heat and scope pause","passed");
            for(int mode:new int[]{MainActivity.PHOTO,MainActivity.NIGHT,MainActivity.HDR,MainActivity.PORTRAIT,MainActivity.GLASS,MainActivity.PHOTO}){
                runOnMainSync(()->camera.selectMode(mode));
                await(120,()->camera.ready&&camera.preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING);
                var before=Library.photos(ctx,null);
                runOnMainSync(camera::shoot);
                await(240,()->!camera.busy);
                var after=Library.photos(ctx,null);
                String label=mode==MainActivity.PHOTO?"Photo":mode==MainActivity.NIGHT?"Night":mode==MainActivity.HDR?"HDR":mode==MainActivity.PORTRAIT?"Portrait":"Glass";
                if(after.isEmpty()||after.equals(before))throw new AssertionError(label+" did not save");
                if(mode==MainActivity.PORTRAIT){
                    var images=new ArrayList<>(after);images.removeAll(before);
                    if(camera.status.getText().toString().contains("No confident")&&images.size()!=1)throw new AssertionError("False portrait edit");
                }
                if(mode==MainActivity.PHOTO){
                    runOnMainSync(()->camera.scopes.setMode(ScopeOverlay.OFF));
                    var pair=new ArrayList<>(after);pair.removeAll(before);
                    if(pair.size()!=2||pair.stream().noneMatch(uri->name(ctx,uri).endsWith("_SR.jpg")))
                        throw new AssertionError("Photo missing enhanced copy");
                    result.putString("Super-resolution photo","passed");
                }
                runOnMainSync(()->result.putString(label,camera.status.getText().toString()));
            }
            for(int quality:new int[]{2,4,1,3}){
                runOnMainSync(()->camera.chooseQuality(quality));
                await(120,()->camera.ready&&camera.preview.getPreviewStreamState().getValue()==PreviewView.StreamState.STREAMING);
                if(quality==2)runOnMainSync(()->result.putString("Action availability",camera.status.getText().toString()));
                var previous=Library.photos(ctx,null);
                long t=android.os.SystemClock.elapsedRealtime();
                runOnMainSync(camera::shoot);
                await(240,()->!camera.busy);
                long elapsed=android.os.SystemClock.elapsedRealtime()-t;
                var images=new ArrayList<>(Library.photos(ctx,null));images.removeAll(previous);
                if(images.size()!=(quality==4?4:2))throw new AssertionError("Quality "+quality+" returned "+images.size()+" files");
                String tag=quality==4?"Best Shot":quality==2?"Action":quality==1?"Detail":"Fast";
                runOnMainSync(()->result.putString(tag,camera.status.getText()+" in "+elapsed+" ms"));
            }
            runOnMainSync(()->{
                camera.chooseQuality(0);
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
            runOnMainSync(()->camera.setLook(ZoomFilters.FIRST,100));
            await(60,()->camera.lookReadyForTest()&&camera.preview.getForeground()!=null);
            var beforeZoom=Library.photos(ctx,null);
            runOnMainSync(camera::shoot);
            await(240,()->!camera.busy);
            var zoomPhotos=new ArrayList<>(Library.photos(ctx,null));
            zoomPhotos.removeAll(beforeZoom);
            if(zoomPhotos.size()!=2||!name(ctx,zoomPhotos.get(0)).endsWith("_Look.jpg"))
                throw new AssertionError("Expected original plus Zoom matrix copy");
            runOnMainSync(()->camera.setLook(0,100));
            await(60,()->camera.preview.getForeground()==null);
            result.putString("Zoom filters","Preview tint, saved matrix copy, and Original passed");
            }
            runOnMainSync(camera::stopCamera);
            ProActivity pro=(ProActivity)startActivitySync(new Intent(ctx,ProActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(120,pro::readyForTest);
            runOnMainSync(()->{
                if(pro.manual.isEnabled())pro.manual.performClick();
                if(pro.focus.isEnabled())pro.focus.performClick();
                if(pro.whiteBalance.isEnabled())pro.whiteBalance.performClick();
                pro.resetPro();
                if(pro.manual.isChecked()||pro.focus.isChecked()||pro.lock.isChecked()||pro.raw.isChecked())throw new AssertionError("Pro reset");
            });
            result.putString("Pro reset","passed");
            if(pro.rawSupported()){
                var rawBefore=Library.photos(ctx,null);
                runOnMainSync(pro::selectRaw);
                await(120,pro::readyForTest);
                if(pro.rawSupported()){
                    runOnMainSync(pro::shoot);
                    await(160,()->!pro.busyForTest());
                    var rawAdded=new ArrayList<>(Library.photos(ctx,null));rawAdded.removeAll(rawBefore);
                    if(rawAdded.size()!=1)throw new AssertionError("RAW and backup missing");
                    if(name(ctx,rawAdded.get(0)).endsWith(".jpg")){
                        try(var input=ctx.getContentResolver().openInputStream(rawAdded.get(0))){
                            Bitmap jpeg=android.graphics.BitmapFactory.decodeStream(input);
                            if(jpeg==null)throw new AssertionError("Invalid fallback");
                            result.putString("Pro RAW","DNG unavailable, same-shot JPEG decoded "+jpeg.getWidth()+"x"+jpeg.getHeight());
                            jpeg.recycle();
                        }
                    }else{
                    if(!name(ctx,rawAdded.get(0)).endsWith(".dng"))throw new AssertionError("Unexpected RAW output");
                    try(var stream=ctx.getContentResolver().openInputStream(rawAdded.get(0))){
                        byte[] header=new byte[4];
                        if(stream.read(header)!=4||header[0]!='I'||header[1]!='I'||header[2]!=42||header[3]!=0)
                            throw new AssertionError("TIFF signature missing");
                    }
                    verifyInterruptedDng(ctx,rawAdded.get(0));
                    result.putString("Pro RAW","DNG row, TIFF header and interrupted rename recovery passed");
                    }
                    runOnMainSync(pro::resetPro);
                    await(120,pro::readyForTest);
                }else result.putString("Pro RAW","RAW stream unavailable");
            }else result.putString("Pro RAW","device does not advertise RAW");
            for(int kind:new int[]{1,2}){
                String tag=kind==1?"Focus sweep":"Astro";
                if(kind==1?!pro.focus.isEnabled():!pro.manual.isEnabled()){result.putString(tag,"unsupported");continue;}
                var prior=Library.photos(ctx,null);
                runOnMainSync(()->{pro.selectSeries(kind);pro.shoot();});
                await(240,()->!pro.busyForTest());
                var series=new ArrayList<>(Library.photos(ctx,null));series.removeAll(prior);
                if(series.isEmpty()||series.stream().noneMatch(uri->name(ctx,uri).matches("Pro_[0-9]+[.]jpg")))
                    throw new AssertionError(tag+" original missing");
                result.putString(tag,series.size()>1?"Original and processed JPEG":"Original retained, no confident stack");
                runOnMainSync(pro::resetPro);await(80,pro::readyForTest);
            }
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
            await(40,gallery::canCompare);
            runOnMainSync(()->{
                android.widget.ImageView img=gallery.findViewById(android.R.id.icon);
                var edited=((android.graphics.drawable.BitmapDrawable)img.getDrawable()).getBitmap();
                gallery.compare(true);
                if(edited==((android.graphics.drawable.BitmapDrawable)img.getDrawable()).getBitmap())throw new AssertionError("No comparison");
                gallery.compare(false);
                if(edited!=((android.graphics.drawable.BitmapDrawable)img.getDrawable()).getBitmap())throw new AssertionError("Release lost edit");
            });
            result.putString("Before and after","passed");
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

    private void verifyInterruptedDng(Context ctx,android.net.Uri original) throws Exception {
        File folder=Library.begin(ctx,"Pro_"+System.currentTimeMillis());
        try(var input=ctx.getContentResolver().openInputStream(original)){
            java.nio.file.Files.copy(input,new File(folder,"writing.part").toPath());
        }finally{
            Library.finish(folder,false);
        }
        var before=Library.photos(ctx,null);
        Library.recover(ctx);
        Library.recover(ctx);
        var recovered=new ArrayList<>(Library.photos(ctx,null));
        recovered.removeAll(before);
        if(folder.exists()||recovered.size()!=1||!name(ctx,recovered.get(0)).equals(folder.getName()+".dng"))
            throw new AssertionError("Interrupted DNG rename");
        try(var expected=ctx.getContentResolver().openInputStream(original);
            var actual=ctx.getContentResolver().openInputStream(recovered.get(0))){
            byte[] chunk;
            do{
                chunk=expected.readNBytes(32768);
                if(!java.util.Arrays.equals(chunk,actual.readNBytes(32768)))
                    throw new AssertionError("Recovered DNG bytes changed");
            }while(chunk.length!=0);
        }
        if(!Library.deleteOwned(ctx,recovered.get(0)))throw new AssertionError("Cannot remove recovery test DNG");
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
        StorageCheck.verify(ctx,new File(folder,"0.jpg"));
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
            var actual=Enhancer.run(ctx,frames,frames.get(0),name+"_real",Enhancer.HDR,null,false,true,()->false);
            if(actual==null||actual.aligned()!=2)throw new AssertionError("Production HDR bracket merge");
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
