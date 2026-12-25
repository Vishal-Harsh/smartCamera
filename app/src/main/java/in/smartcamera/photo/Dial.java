package in.smartcamera.photo;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.PathParser;
import android.view.Gravity;
import android.widget.*;

/** Small native line drawings. No bitmap assets or animated redraws in the camera UI. */
final class Dial extends Drawable {
    enum Icon {
        LENS("M12 2 L20 6 L22 14 L16 21 L8 21 L2 14 L4 6 Z M4 6 L15 6 L19 15 M20 6 L14 17 L5 17 M16 21 L8 10 L10 6 M2 14 L8 10 M22 14 L19 15"),
        GRID("M3 3H21V21H3Z M9 3V21 M15 3V21 M3 9H21 M3 15H21"),
        FLASH("M13 2L4 14H11L10 22L20 9H13Z"),
        TIMER("M9 2H15 M12 2V5 M19 5L21 7 M12 9V14L15 16 M20 13A8 8 0 1 1 4 13A8 8 0 1 1 20 13Z"),
        ALBUM("M3 7H18V21H3Z M7 3H22V17 M3 17L8 12L13 17L15 15L18 18 M13 10H14V11H13Z"),
        FLIP("M2 10L6 5L10 10 M6 5V14L9 18H12 M22 14L18 19L14 14 M18 19V10L15 6H12"),
        SLIDERS("M3 5H8 M12 5H21 M3 12H14 M18 12H21 M3 19H6 M10 19H21 M8 3H12V7H8Z M14 10H18V14H14Z M6 17H10V21H6Z"),
        FILM("M2 4H22V20H2Z M2 8H22 M2 16H22 M8 4V8 M16 4V8 M8 16V20 M16 16V20 M12 8V16");
        final String path;Icon(String path){this.path=path;}
    }
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path;
    private final int size;
    private final TextView owner;
    Dial(TextView owner,Icon icon,boolean stacked){
        this.owner=owner;
        size=RetroUi.dp(owner.getContext(),stacked?25:18);
        path=PathParser.createPathFromPathData(icon.path);
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeJoin(Paint.Join.ROUND);
        ink.setStrokeCap(Paint.Cap.ROUND);ink.setStrokeWidth(1.9f);
    }
    @Override public void draw(Canvas canvas){
        int n=canvas.save();
        ink.setColor(owner.isSelected()?RetroUi.INK:RetroUi.TEAL);
        canvas.translate(getBounds().left,getBounds().top);canvas.scale(size/24f,size/24f);
        canvas.drawPath(path,ink);canvas.restoreToCount(n);
    }
    @Override public int getIntrinsicWidth(){return size;}
    @Override public int getIntrinsicHeight(){return size;}
    @Override public void setAlpha(int alpha){ink.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){ink.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    static TextView icon(TextView key,Icon symbol,boolean vertical){
        Dial icon=new Dial(key,symbol,vertical);
        key.setCompoundDrawablesWithIntrinsicBounds(vertical?null:icon,vertical?icon:null,null,null);
        key.setCompoundDrawablePadding(RetroUi.dp(key.getContext(),vertical?5:2));
        if(vertical){
            key.setBackground(null);
            key.setGravity(Gravity.CENTER);key.setTextColor(RetroUi.PAPER);
            key.setAutoSizeTextTypeUniformWithConfiguration(11,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        return key;
    }
    static TextView masthead(LinearLayout root){
        Context c=root.getContext();
        LinearLayout top=RetroUi.row(root,44);
        TextView brand=icon(RetroUi.label(c,"smartCamera"),Icon.LENS,false);
        brand.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        brand.setLetterSpacing(.015f);brand.setCompoundDrawablePadding(RetroUi.dp(c,8));
        brand.setAutoSizeTextTypeUniformWithConfiguration(15,21,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        top.addView(brand,new LinearLayout.LayoutParams(0,-1,1));
        TextView tag=RetroUi.label(c,"ADAPTIVE");
        tag.setTextColor(RetroUi.TEAL);
        tag.setLetterSpacing(.07f);
        tag.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        tag.setBackground(RetroUi.plate(c,RetroUi.BLUE,RetroUi.PANEL,1));
        top.addView(tag,RetroUi.dp(c,111),RetroUi.dp(c,25));
        return tag;
    }
    // Compact colour cues for film stocks, drawn once with no camera-frame thumbnails.
    static void swatch(TextView key,int index){
        int[] cues={0,0x3292ac,0x869552,0xd46636,0x998f7e,0xf4afa4,0x2b9570,0xffc350,0xff8245,
            0xb0a16d,0xe2c2a4,0xb6572e,0xcb98dc,0x89b16d,0xce7551,0xea535a,0xdfd7bd};
        var strip=new android.graphics.drawable.GradientDrawable();
        strip.setColor(0xff000000|cues[index]);strip.setSize(RetroUi.dp(key.getContext(),46),RetroUi.dp(key.getContext(),3));
        strip.setCornerRadius(2);
        key.setCompoundDrawablesWithIntrinsicBounds(null,null,null,strip);
        key.setCompoundDrawablePadding(RetroUi.dp(key.getContext(),2));
        key.setPadding(10,5,10,12);
    }
    static void shutter(TextView button){
        var face=new android.graphics.drawable.LayerDrawable(new Drawable[]{
            circle(button,RetroUi.INK,RetroUi.TEAL,2),circle(button,RetroUi.PAPER,RetroUi.PAPER,0)});
        int gap=RetroUi.dp(button.getContext(),6);
        face.setLayerInset(1,gap,gap,gap,gap);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x99ffffff),face,null));
    }
    static Drawable circle(TextView view,int fill,int stroke,int width){
        var d=new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);d.setColor(fill);
        d.setStroke(RetroUi.dp(view.getContext(),width),stroke);return d;
    }
}
