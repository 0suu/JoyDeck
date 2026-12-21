package com.suu.joydeck;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.widget.SeekBar;

/** Give the whole tall slider lane to its thumb, not the surrounding page scroll. */
final class AimSeekBar extends SeekBar {
    private boolean touching;
    private int overrideProgress=-1;

    AimSeekBar(Context context){
        super(context);
        GradientDrawable thumb=new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);thumb.setColor(Monochrome.CONTROL);
        thumb.setStroke(dp(2),0xffffffff);thumb.setSize(dp(26),dp(26));
        setThumb(thumb);setThumbOffset(dp(13));
    }
    private int dp(int i){return Math.round(i*getResources().getDisplayMetrics().density);}
    // In a scroll container tracking can start on UP, after the button changed the value.
    void syncProgress(int value){
        if(touching&&value!=getProgress())overrideProgress=value;
        setProgress(value);
    }
    boolean restoreButtonOverride(){
        if(overrideProgress<0)return false;
        setProgress(overrideProgress);
        return true;
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            touching=isEnabled();
            overrideProgress=-1;
            if(touching&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        }
        boolean handled=super.onTouchEvent(event);
        if(!handled||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            touching=false;
            overrideProgress=-1;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        }
        return handled;
    }
}
