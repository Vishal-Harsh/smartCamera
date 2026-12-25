package in.smartcamera.photo;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;

final class RetroUi {
    static final int INK=0xff101117, PANEL=0xff333746, BLUE=0xff20232e;
    static final int TEAL=0xffc4caff, MINT=0xffbcc5ff, AMBER=0xffffca87, PAPER=0xfff3f4fa;

    static int dp(Context c,int value){
        return Math.round(c.getResources().getDisplayMetrics().density*value);
    }

    static GradientDrawable plate(Context context,int fill,int edge,int stroke){
        var shape=new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(context,14));
        if(stroke>0)shape.setStroke(dp(context,stroke),edge);
        return shape;
    }

    static LinearLayout screen(Activity activity){
        var root=new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            var margins=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            int spacing=dp(activity,10);
            view.setPadding(margins.left+spacing,margins.top+spacing,margins.right+spacing,margins.bottom+spacing);
            return insets;
        });
        activity.setContentView(root);
        return root;
    }

    static LinearLayout row(LinearLayout parent,int height){
        var row=new LinearLayout(parent.getContext());
        row.setGravity(Gravity.CENTER);
        parent.addView(row,-1,dp(parent.getContext(),height));
        return row;
    }

    static TextView label(Context context,String text){
        var label=new TextView(context);
        label.setText(text);
        label.setGravity(Gravity.CENTER);
        label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        label.setTextColor(PAPER);
        label.setTextSize(15);
        label.setMaxLines(2);
        label.setPadding(dp(context,8),0,dp(context,8),0);
        label.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return label;
    }

    static TextView control(LinearLayout row,String text,Runnable action){
        Context context=row.getContext();
        TextView control=label(context,text);
        var params=new LinearLayout.LayoutParams(0,-1,1);
        int gap=dp(context,3);
        params.setMargins(gap,gap,gap,gap);
        row.addView(control,params);
        control.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        control.setFocusable(true);
        control.setOnClickListener(view->action.run());
        selected(control,false);
        return control;
    }

    static void selected(TextView control,boolean selected){
        control.setSelected(selected);
        control.setTextColor(selected?INK:PAPER);
        var shape=plate(control.getContext(),selected?MINT:BLUE,selected?TEAL:PANEL,selected?0:1);
        control.setBackground(new RippleDrawable(ColorStateList.valueOf(selected?0x22000000:0x25ffffff),shape,null));
    }

    // Touch shows the original until release. Keyboard and accessibility clicks
    // provide a timed comparison even without a pointer-down event.
    static void hold(View view,java.util.function.Consumer<Boolean> show){
        class Hold implements View.OnTouchListener,View.OnClickListener {
            boolean pointer;
            final Runnable release=()->show.accept(false);
            @Override public boolean onTouch(View v,android.view.MotionEvent event){
                switch(event.getActionMasked()){
                    case android.view.MotionEvent.ACTION_DOWN -> {
                        pointer=true;v.removeCallbacks(release);show.accept(true);
                    }
                    case android.view.MotionEvent.ACTION_UP -> {
                        show.accept(false);v.performClick();pointer=false;
                    }
                    case android.view.MotionEvent.ACTION_CANCEL -> {pointer=false;show.accept(false);}
                }
                return true;
            }
            @Override public void onClick(View v){
                if(pointer)return;
                v.removeCallbacks(release);show.accept(true);v.postDelayed(release,1500);
            }
        }
        Hold handler=new Hold();view.setOnClickListener(handler);view.setOnTouchListener(handler);
    }
    static void display(TextView label){
        label.setTextColor(TEAL);
        label.setBackground(plate(label.getContext(),BLUE,PANEL,0));
        label.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
}
