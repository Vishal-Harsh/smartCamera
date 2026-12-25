package in.smartcamera.photo;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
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
    static final int INK=0xff081926, PANEL=0xff225065, BLUE=0xff102e43;
    static final int TEAL=0xff72d5cf, MINT=0xffb6df9c, AMBER=0xffffb067, PAPER=0xffeff8ec;

    static int dp(Context c,int value){
        return Math.round(c.getResources().getDisplayMetrics().density*value);
    }

    static GradientDrawable plate(Context context,int fill,int edge,int stroke){
        var shape=new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(context,5));
        shape.setStroke(dp(context,stroke),edge);
        return shape;
    }

    static LinearLayout screen(Activity activity){
        var root=new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PANEL);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            var margins=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            int spacing=dp(activity,8);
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
        label.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        label.setTextColor(PAPER);
        label.setTextSize(15);
        label.setMaxLines(2);
        label.setPadding(dp(context,5),0,dp(context,5),0);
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
        var shape=plate(control.getContext(),selected?MINT:BLUE,INK,2);
        control.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55ffffff),shape,null));
    }

    static void display(TextView label){
        label.setTextColor(INK);
        label.setBackground(plate(label.getContext(),AMBER,INK,2));
    }
}
