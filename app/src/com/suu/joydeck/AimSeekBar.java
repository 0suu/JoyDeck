package com.suu.joydeck;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.widget.SeekBar;

/** Give the whole tall slider lane to its thumb, not the surrounding page scroll. */
final class AimSeekBar extends SeekBar {
    AimSeekBar(Context context){
        super(context);
        GradientDrawable thumb=new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);thumb.setColor(Monochrome.CONTROL);
        thumb.setStroke(dp(2),0xffffffff);thumb.setSize(dp(26),dp(26));
        setThumb(thumb);setThumbOffset(dp(13));
    }
    private int dp(int i){return Math.round(i*getResources().getDisplayMetrics().density);}
    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN&&isEnabled()&&getParent()!=null)
            getParent().requestDisallowInterceptTouchEvent(true);
        boolean handled=super.onTouchEvent(event);
        if((!handled||action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)&&getParent()!=null)
            getParent().requestDisallowInterceptTouchEvent(false);
        return handled;
    }
}
