package com.suu.joydeck;

import android.content.Context;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.widget.TextView;

/** Counts real Android mouse delivery under the test surface, not frames merely sent by JoyDeck. */
final class MouseTestSurface extends TextView {
    private static final int BUTTONS=MotionEvent.BUTTON_PRIMARY|MotionEvent.BUTTON_SECONDARY;
    private boolean armed;
    private final boolean japanese;
    private int buttons,left,right,up,down,motion;
    MouseTestSurface(Context context){
        super(context);
        japanese=UiLanguage.japanese(context);
        setText(japanese?"出力テストは停止中":"Output test is off");
    }
    boolean arm(boolean value){
        if(armed==value)return false;
        armed=value;buttons=0;
        setText(japanese?(value?"カーソルをここに置いて操作":"出力テストは停止中"):(value?"Move and click here":"Output test is off"));
        return true;
    }
    void reset(){buttons=left=right=up=down=motion=0;}
    String counters(){
        return japanese?"移動 "+motion+"    左クリック "+left+"    右クリック "+right+"\n上スクロール "+up+"    下スクロール "+down:
            "Moves "+motion+"    Left click "+left+"    Right click "+right+"\nScroll up "+up+"    Scroll down "+down;
    }
    private boolean accepts(MotionEvent e){
        if(!armed||!e.isFromSource(InputDevice.SOURCE_MOUSE))return false;
        InputDevice device=e.getDevice();
        return device!=null&&"JoyDeck Relative Mouse".equals(device.getName());
    }
    private void buttons(int state){
        int next=state&BUTTONS,pressed=next&~buttons;buttons=next;
        if((pressed&MotionEvent.BUTTON_PRIMARY)!=0)left++;
        if((pressed&MotionEvent.BUTTON_SECONDARY)!=0)right++;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!accepts(e))return super.onTouchEvent(e);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN: buttons(e.getButtonState());break;
            case MotionEvent.ACTION_MOVE: motion++;buttons(e.getButtonState());break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: buttons(0);break;
            default:break;
        }
        return true;
    }
    @Override public boolean onHoverEvent(MotionEvent e){
        if(!accepts(e))return super.onHoverEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_HOVER_MOVE)motion++;
        if(e.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT)buttons=0;
        return true;
    }
    @Override public boolean onGenericMotionEvent(MotionEvent e){
        if(!accepts(e))return super.onGenericMotionEvent(e);
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_SCROLL:
                float y=e.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if(y>0)up++;else if(y<0)down++;
                return true;
            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                buttons(e.getButtonState());return true;
            default:return super.onGenericMotionEvent(e);
        }
    }
}
