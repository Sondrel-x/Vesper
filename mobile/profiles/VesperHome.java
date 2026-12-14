package net.kdt.pojavlaunch.fragments;
import android.content.Context;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.*;
import android.widget.*;
import androidx.constraintlayout.widget.ConstraintLayout;

public class VesperHome extends ConstraintLayout {
    public VesperHome(Context c, AttributeSet attrs){super(c,attrs);}
    protected void onAttachedToWindow(){super.onAttachedToWindow();apply();}
    public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)apply();}
    void apply(){
        String[] palette=getContext().getSharedPreferences("vesperTheme",0).getString("palette","").split(",");
        if(palette.length!=5)return;
        int[] colors=new int[5];
        for(int i=0;i<5;i++){
            if(!palette[i].matches("#[A-Fa-f0-9]{6}"))return;
            colors[i]=Color.parseColor(palette[i]);
        }
        setBackgroundColor(colors[0]);tint(this,colors);
    }
    private final java.util.Map<View,Integer> originalColors=new java.util.WeakHashMap<>();
    void tint(ViewGroup group,int[] colors){
        for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);
            boolean play="vesper-play".equals(child.getTag());
            if(child.getBackground()!=null&&(child instanceof LinearLayout||child instanceof Button||play))
                child.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colors[play?2:1]));
            if(child instanceof TextView){
                TextView label=(TextView)child;
                if(!originalColors.containsKey(label))originalColors.put(label,label.getCurrentTextColor());
                int original=originalColors.get(label);
                label.setTextColor(colors[play?0:original==0xff85e8c4?2:original==0xffb1c4c6?4:3]);
            }
            if(child instanceof ViewGroup)tint((ViewGroup)child,colors);
        }
    }
}
