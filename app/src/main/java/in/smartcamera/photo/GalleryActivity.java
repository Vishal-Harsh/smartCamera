package in.smartcamera.photo;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class GalleryActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private List<Uri> photos=List.of();
    private LinearLayout root;
    private FrameLayout frame;
    private TextView display,back;
    private LinearLayout viewerControls;
    private GridView grid;
    private ImageView image;
    private TextView previous,next,share,delete;
    private boolean deleting,holding;
    private Bitmap after,before;
    private String readout;
    boolean canCompare(){return before!=null;}
    void compare(boolean down){
        holding=down&&before!=null&&!deleting;
        if(after!=null&&!deleting){
            image.setImageBitmap(holding?before:after);
            display.setText(holding?"ORIGINAL   /   release to return":readout);
        }
    }
    private int index=-1;
    private volatile int request;

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        root=RetroUi.screen(this);
        LinearLayout header=RetroUi.row(root,49);
        back=RetroUi.control(header,"Camera",this::goBack);
        TextView title=RetroUi.label(this,"Gallery");
        header.addView(title,new LinearLayout.LayoutParams(0,-1,2));
        display=RetroUi.label(this,"Reading photos…");
        RetroUi.display(display);
        root.addView(display,-1,RetroUi.dp(this,42));
        frame=new FrameLayout(this);
        frame.setBackground(RetroUi.plate(this,RetroUi.INK,RetroUi.PANEL,1));
        int inset=RetroUi.dp(this,8);
        frame.setPadding(inset,inset,inset,inset);
        root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        grid=new GridView(this);
        grid.setId(android.R.id.list);
        grid.setNumColumns(3);
        grid.setHorizontalSpacing(inset);
        grid.setVerticalSpacing(inset);
        grid.setOnItemClickListener((parent,view,position,id)->showPhoto(position));
        frame.addView(grid,-1,-1);
        image=new ImageView(this);
        image.setId(android.R.id.icon);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        RetroUi.hold(image,this::compare);
        image.setVisibility(View.GONE);
        frame.addView(image,-1,-1);
        viewerControls=RetroUi.row(root,52);
        previous=RetroUi.control(viewerControls,"Previous",()->showPhoto(index-1));
        share=RetroUi.control(viewerControls,"Share",this::sharePhoto);
        delete=RetroUi.control(viewerControls,"Delete",this::confirmDelete);
        next=RetroUi.control(viewerControls,"Next",()->showPhoto(index+1));
        viewerControls.setVisibility(View.GONE);
        io.execute(()->{
            String recovery=Library.recover(this);
            try{
                List<Uri> items=Library.photos(this,null);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    photos=items;
                    grid.setAdapter(new Tiles());
                    galleryStatus();
                    if(!recovery.isEmpty())Toast.makeText(this,recovery,Toast.LENGTH_SHORT).show();
                });
            }catch(RuntimeException e){
                runOnUiThread(()->{if(!isDestroyed())display.setText(R.string.gallery_unavailable);});
            }
        });
    }

    private void galleryStatus(){
        display.setText(photos.isEmpty()?"No photos yet":photos.size()+" recent photos");
    }

    @Override public void onBackPressed(){goBack();}

    private void goBack(){
        if(deleting)return;
        if(index<0){finish();return;}
        index=-1;
        after=before=null;holding=false;
        request++;
        image.setImageDrawable(null);
        image.setVisibility(View.GONE);
        grid.setVisibility(View.VISIBLE);
        viewerControls.setVisibility(View.GONE);
        back.setText(R.string.camera_button);
        galleryStatus();
    }

    private void showPhoto(int position){
        if(deleting||holding||position<0||position>=photos.size())return;
        index=position;
        after=before=null;holding=false;
        int token=++request;
        Uri uri=photos.get(position);
        grid.setVisibility(View.GONE);
        image.setVisibility(View.VISIBLE);
        image.setImageDrawable(null);
        viewerControls.setVisibility(View.VISIBLE);
        previous.setEnabled(position>0);
        next.setEnabled(position+1<photos.size());
        share.setEnabled(false);
        delete.setEnabled(false);
        back.setText(R.string.gallery_button);
        display.setText(R.string.loading_image);
        int viewWidth=frame.getWidth()>0?frame.getWidth():getResources().getDisplayMetrics().widthPixels;
        int viewHeight=frame.getHeight()>0?frame.getHeight():getResources().getDisplayMetrics().heightPixels;
        int limit=Math.max(viewWidth,viewHeight);
        io.execute(()->{
            if(token!=request)return;
            Bitmap photo=null;
            final int[] dimensions={0,0};
            String kind="ORIGINAL",paired=null;
            try(var cursor=getContentResolver().query(uri,new String[]{"_display_name"},null,null,null)){
                if(cursor!=null&&cursor.moveToFirst()){
                    String n=cursor.getString(0);
                    if(n.matches("(SC|Best|Pro)_[0-9]+_(Look|SR|Night|HDR|Portrait|Glass|Focus|Astro)\\.jpg"))
                        paired=n.substring(0,n.lastIndexOf('_'));
                    if(n.matches("Best_[0-9]+[.]jpg"))kind="BEST SHOT";
                    else if(n.endsWith("_Look.jpg"))kind="FILTERED";
                    else if(n.endsWith("_SR.jpg"))kind="ENHANCED";
                    else if(n.endsWith(".dng"))kind="RAW";
                    else if(n.matches(".*_(Night|HDR|Portrait|Glass|Focus|Astro)\\.jpg"))kind="PROCESSED";
                }
            }catch(RuntimeException ignored){}
            final String photoKind=kind;
            try{
                photo=ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),uri),(decoder,info,src)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    dimensions[0]=w;dimensions[1]=h;
                    double scale=Math.min(1,Math.min((double)viewWidth/w,(double)viewHeight/h));
                    decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                });
            }catch(IOException|RuntimeException e){android.util.Log.w("smartCamera","Open photo",e);}
            if(photo==null)try{photo=getContentResolver().loadThumbnail(uri,new Size(limit,limit),null);}catch(IOException|RuntimeException ignored){}
            Bitmap result=photo;
            final String original=paired;
            runOnUiThread(()->{
                if(isDestroyed()||token!=request){if(result!=null)result.recycle();return;}
                after=result;image.setImageBitmap(result);
                display.setText(result==null?"Photo unavailable":photoKind+" "+(position+1)+"/"+photos.size()+
                    (dimensions[0]>0?"  |  "+dimensions[0]+"x"+dimensions[1]+"  "+String.format(java.util.Locale.US,"%.1f MP",(double)dimensions[0]*dimensions[1]/1e6):""));
                image.setContentDescription("Photo "+(position+1));
                readout=display.getText().toString();
                share.setEnabled(true);delete.setEnabled(result!=null);
            });
            if(original==null||result==null||token!=request)return;
            try{
                var matches=Library.photos(this,original);
                if(matches.size()!=1)return;
                Bitmap base=ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),matches.get(0)),(d,info,source)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    double scale=Math.min(1,Math.min((double)viewWidth/w,(double)viewHeight/h));
                    d.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                });
                runOnUiThread(()->{
                    if(token!=request||isDestroyed()||deleting){base.recycle();return;}
                    before=base;
                    readout+="  ·  Hold for original";display.setText(readout);
                    image.setContentDescription("Hold to compare with the original");
                });
            }catch(IOException|RuntimeException|OutOfMemoryError ignored){}

        });
    }

    private void confirmDelete(){
        if(deleting||holding||index<0||index>=photos.size())return;
        final Uri target=photos.get(index);
        new android.app.AlertDialog.Builder(this)
            .setTitle("Delete this photograph?")
            .setMessage("This permanently removes only the selected file. Other original and edited copies stay untouched.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Delete",(dialog,which)->{
                deleting=true;delete.setEnabled(false);share.setEnabled(false);
                previous.setEnabled(false);next.setEnabled(false);back.setEnabled(false);
                display.setText(R.string.deleting_image);
                io.execute(()->{
                    boolean removed=false;
                    try{removed=Library.deleteOwned(this,target);}
                    catch(RuntimeException e){android.util.Log.w("smartCamera","Delete denied",e);}
                    final boolean success=removed;
                    runOnUiThread(()->{
                        if(isDestroyed()||isFinishing())return;
                        deleting=false;back.setEnabled(true);
                        if(success){
                            photos=new java.util.ArrayList<>(photos);photos.remove(target);
                            grid.setAdapter(new Tiles());goBack();
                            Toast.makeText(this,"Photo deleted",Toast.LENGTH_SHORT).show();
                            io.execute(()->{
                                try{
                                    List<Uri> refreshed=Library.photos(this,null);
                                    runOnUiThread(()->{
                                        if(!isDestroyed()&&!isFinishing()&&index<0&&!deleting){
                                            photos=refreshed;grid.setAdapter(new Tiles());galleryStatus();
                                        }
                                    });
                                }catch(RuntimeException ignored){}
                            });
                        }else{
                            showPhoto(index);
                            Toast.makeText(this,"Could not delete this photo",Toast.LENGTH_LONG).show();
                        }
                    });
                });
            }).show();
    }

    private void sharePhoto(){
        if(index<0||holding)return;
        Uri photo=photos.get(index);
        String mime=getContentResolver().getType(photo);
        Intent send=new Intent(Intent.ACTION_SEND).setType(mime==null?"image/*":mime)
            .putExtra(Intent.EXTRA_STREAM,photo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send,"Share photo"));
    }

    private final class Tiles extends BaseAdapter {
        @Override public int getCount(){return photos.size();}
        @Override public Uri getItem(int position){return photos.get(position);}
        @Override public long getItemId(int position){return position;}
        @Override public View getView(int position,View recycled,ViewGroup parent){
            ImageView tile=recycled==null?new ImageView(GalleryActivity.this):(ImageView)recycled;
            tile.setLayoutParams(new AbsListView.LayoutParams(-1,RetroUi.dp(GalleryActivity.this,108)));
            tile.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if(recycled==null){
                tile.setBackground(RetroUi.plate(GalleryActivity.this,RetroUi.BLUE,RetroUi.PANEL,0));
                tile.setClipToOutline(true);
            }
            tile.setContentDescription("Open photo "+(position+1));
            tile.setImageDrawable(null);
            Uri uri=getItem(position);
            tile.setTag(uri);
            io.execute(()->{
                try{
                    Bitmap thumb=getContentResolver().loadThumbnail(uri,new Size(300,300),null);
                    runOnUiThread(()->{
                        if(!isDestroyed()&&uri.equals(tile.getTag()))tile.setImageBitmap(thumb);
                        else thumb.recycle();
                    });
                }catch(IOException|RuntimeException|OutOfMemoryError e){android.util.Log.d("smartCamera","Thumbnail unavailable",e);}
            });
            return tile;
        }
    }

    @Override protected void onDestroy(){
        request++;
        io.shutdownNow();
        super.onDestroy();
    }
}
