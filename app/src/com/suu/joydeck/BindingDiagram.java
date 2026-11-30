package com.suu.joydeck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;

/** Interactive line drawing: front on the left, magnetic edge and trigger profile on the right. */
final class BindingDiagram extends ViewGroup {
    interface Selection { void select(int index); }
    private static final int SHOULDER = 0, TRIGGER = 1, SL = 3, SR = 4;
    private static final String[][] JA_NAMES={
        {"L","ZL","スティック押し込み","SL","SR","下ボタン","左ボタン","上ボタン","右ボタン","−","キャプチャー",""},
        {"R","ZR","スティック押し込み","SL","SR","B","Y","X","A","+","HOME","C"}
    };
    private static final String[][] EN_NAMES={
        {"L","ZL","Stick press","SL","SR","Down button","Left button","Up button","Right button","−","Capture",""},
        {"R","ZR","Stick press","SL","SR","B","Y","X","A","+","HOME","C"}
    };
    private static final String[][] MARK={
        {"L","ZL","","SL","SR","↓","←","↑","→","−","",""},
        {"R","ZR","","SL","SR","B","Y","X","A","+","","C"}
    };
    // Coordinates for each ButtonBindings index. On the rail, SL and SR trade top/bottom between hands.
    private static final float[][] X={
        {80,248,96,213,213,96,72,96,120,127,116,0},
        {112,248,96,213,213,96,72,96,120,65,77,77}
    };
    private static final float[][] Y={
        {24,44,101,102,229,194,170,146,170,61,220,0},
        {24,44,170,229,102,118,94,70,94,61,220,248}
    };
    private static final int INK=0xff303030, STROKE=0xff565656, LIGHT=0xffbdbdbd, ACCENT=0xff202020;
    private final Button[] targets=new Button[ButtonBindings.PHYSICAL_COUNT];
    private final int[] actions=new int[ButtonBindings.PHYSICAL_COUNT];
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline=new Path();
    private final RectF rect=new RectF();
    private boolean right=true;
    private int selected,pressed=-1;
    private final int touchSlop;
    private final boolean japanese;
    private float pressX,pressY;
    private float scale=1, originX, originY;
    BindingDiagram(Context context,Selection selection){
        super(context);
        japanese=UiLanguage.japanese(context);
        touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();
        setWillNotDraw(false);
        for(int i=0;i<targets.length;i++){
            int index=i;
            Button button=new Button(context);
            button.setBackground(null);button.setStateListAnimator(null);button.setPadding(0,0,0,0);
            button.setOnClickListener(v->selection.select(index));
            button.setOnFocusChangeListener((v,focused)->invalidate());
            targets[i]=button;addView(button);
        }
    }
    static String name(boolean japanese,boolean right,int index){return (japanese?JA_NAMES:EN_NAMES)[right?1:0][index];}
    static String mark(boolean right,int index){return MARK[right?1:0][index];}
    void update(boolean side,int active,int[] mapping){
        boolean changed=right!=side;right=side;selected=active;
        if(changed)pressed=-1;
        for(int i=0;i<targets.length;i++)actions[i]=effectiveAction(mapping,i);
        if(actions[ButtonBindings.STICK_PRESS]==ButtonBindings.NONE)
            for(int i=ButtonBindings.STICK_UP;i<ButtonBindings.COUNT;i++)if(effectiveAction(mapping,i)!=ButtonBindings.NONE){
                actions[ButtonBindings.STICK_PRESS]=effectiveAction(mapping,i);break;
            }
        for(int i=0;i<targets.length;i++){
            Button button=targets[i];
            boolean chosen=i==selected,assigned=actions[i]!=ButtonBindings.NONE;
            button.setVisibility(right||i!=ButtonBindings.C?VISIBLE:GONE);
            button.setContentDescription(name(japanese,right,i));button.setSelected(chosen);
            button.setStateDescription(japanese?
                (chosen?(assigned?"選択中、割り当てあり":"選択中、未割り当て"):(assigned?"割り当てあり":"未割り当て")):
                (chosen?(assigned?"Selected, assigned":"Selected, unassigned"):(assigned?"Assigned":"Unassigned")));
        }
        if(changed)requestLayout();
        invalidate();
    }
    private static int effectiveAction(int[] mapping,int index){
        return mapping[index]!=ButtonBindings.NONE?mapping[index]:mapping[ButtonBindings.COUNT+index];
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w,h);
        scale=Math.min(w/289f,h/332f);
        originX=(w-289f*scale)*.5f;
        originY=(h-332f*scale)*.5f;
        for(int i=0;i<targets.length;i++){
            if(targets[i].getVisibility()==GONE)continue;
            boolean stick = i == ButtonBindings.STICK_PRESS;
            boolean rail = i == SL || i == SR;
            int dw = stick ? 49 : rail ? 44 : 38;
            int dh = rail ? 56 : stick ? 46 : i >= ButtonBindings.PLUS_OR_MINUS ? 28 : 36;
            targets[i].measure(MeasureSpec.makeMeasureSpec(Math.round(dw*scale),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.round(dh*scale),MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        int side=right?1:0;
        for(int i=0;i<targets.length;i++){
            Button target=targets[i];if(target.getVisibility()==GONE)continue;
            int w=target.getMeasuredWidth(),h=target.getMeasuredHeight();
            int x=Math.round(originX+X[side][i]*scale-w*.5f),y=Math.round(originY+Y[side][i]*scale-h*.5f);
            target.layout(x,y,x+w,y+h);
        }
    }
    // Large hit areas can overlap diagonally on the face. Their nearest centre wins, not child draw order.
    private int hit(float x,float y){
        int best=-1;
        float distance=Float.POSITIVE_INFINITY;
        for(int i=0;i<targets.length;i++){
            View v=targets[i];
            if(v.getVisibility()!=VISIBLE||x<v.getLeft()||x>=v.getRight()||y<v.getTop()||y>=v.getBottom())continue;
            float dx=x-(v.getLeft()+v.getRight())*.5f,dy=y-(v.getTop()+v.getBottom())*.5f;
            float d=dx*dx+dy*dy;
            if(d<distance){best=i;distance=d;}
        }
        return best;
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent event){
        return event.getActionMasked()==MotionEvent.ACTION_DOWN&&hit(event.getX(),event.getY())>=0;
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        float x=event.getX(),y=event.getY();
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                pressed=hit(x,y);pressX=x;pressY=y;
                return pressed>=0;
            case MotionEvent.ACTION_MOVE:
                float dx=x-pressX,dy=y-pressY;
                if(dx*dx+dy*dy>touchSlop*touchSlop)pressed=-1;
                return true;
            case MotionEvent.ACTION_UP:
                int target=pressed;pressed=-1;
                if(target>=0&&target==hit(x,y))targets[target].performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                pressed=-1;return true;
            default: return true;
        }
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        c.save();c.translate(originX,originY);c.scale(scale,scale);
        drawFront(c);drawEdge(c);
        for(int i=0;i<targets.length;i++)if(targets[i].getVisibility()==VISIBLE)drawTarget(c,i);
        caption(c,japanese?"正面":"Front",96,316);
        caption(c,japanese?"側面・トリガー":"Side / trigger",224,316);
        c.restore();
    }
    private void drawFront(Canvas c){
        c.save();
        if(!right){c.translate(192,0);c.scale(-1,1);}
        outline.reset();outline.moveTo(53,23);outline.cubicTo(104,17,136,37,140,82);
        outline.lineTo(140,224);outline.cubicTo(140,271,113,293,53,293);outline.close();
        p.setStyle(Paint.Style.FILL);p.setColor(0xfff5f5f5);c.drawPath(outline,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.65f);p.setColor(INK);c.drawPath(outline,p);
        outline.reset();outline.moveTo(54,29);outline.cubicTo(99,25,127,42,134,76);
        p.setColor(LIGHT);p.setStrokeWidth(1);c.drawPath(outline,p);
        shape(c,43,37,53,281,3,0xffe7e7e7,LIGHT,1);
        for(int i=0;i<4;i++)shape(c,46,140+i*8,49,143+i*8,1,STROKE,STROKE,0);
        c.restore();
    }
    private void drawEdge(Canvas c){
        outline.reset();outline.moveTo(224,24);outline.cubicTo(237,26,241,35,250,37);
        outline.cubicTo(264,40,268,50,263,62);outline.cubicTo(258,73,240,73,229,90);
        outline.lineTo(225,260);outline.lineTo(224,24);outline.close();
        p.setStyle(Paint.Style.FILL);p.setColor(0xffefefef);c.drawPath(outline,p);
        p.setStyle(Paint.Style.STROKE);p.setColor(INK);p.setStrokeWidth(1.5f);c.drawPath(outline,p);
        shape(c,198,23,230,292,10,0xfff5f5f5,INK,1.5f);
        shape(c,202,38,225,278,8,0xffebebeb,LIGHT,1);
        for(int y:new int[]{46,268})ring(c,214,y,6,0xfff9f9f9,STROKE,1);
        shape(c,209,149,219,161,3,0xff767676,STROKE,1);
        shape(c,210,167,218,188,2,0xffdadada,LIGHT,1);
        ring(c,214,198,3,0xfff9f9f9,STROKE,1);
    }
    private void drawTarget(Canvas c,int i){
        int side=right?1:0;
        float x=X[side][i],y=Y[side][i];
        boolean active=i==selected,assigned=actions[i]!=ButtonBindings.NONE;
        int stroke=active||assigned?ACCENT:STROKE;
        int fill=active?0xffd9d9d9:assigned?0xffeeeeee:0xfffbfbfb;
        float line=active?2.1f:1.15f;
        boolean stick = i == ButtonBindings.STICK_PRESS;
        boolean rail = i == SL || i == SR;
        boolean shoulderOrTrigger = i == SHOULDER || i == TRIGGER;
        if(targets[i].isFocused())ring(c,x,y,stick?25:16,0xffeeeeee,ACCENT,1);
        if(stick){
            ring(c,x,y,22,fill,stroke,line);ring(c,x,y,16,fill,stroke,1);
            ring(c,x,y,12,active?0xffededed:0xfff8f8f8,LIGHT,1);
        }else if(rail){
            shape(c,x-8,y-22,x+8,y+22,4,fill,stroke,line);
        }else if(shoulderOrTrigger){
            int half=i==SHOULDER?17:13;
            shape(c,x-half,y-7,x+half,y+7,5,fill,stroke,line);
        }else if(i==ButtonBindings.C||(!right&&i==ButtonBindings.HOME_OR_CAPTURE)){
            shape(c,x-8,y-8,x+8,y+8,2.4f,fill,stroke,line);
        }else{
            ring(c,x,y,i==ButtonBindings.PLUS_OR_MINUS?7.5f:9.5f,fill,stroke,line);
        }
        if(i==ButtonBindings.HOME_OR_CAPTURE){
            if(right){
                outline.reset();outline.moveTo(x-4,y);outline.lineTo(x,y-4);outline.lineTo(x+4,y);
                outline.lineTo(x+3,y);outline.lineTo(x+3,y+3);outline.lineTo(x-3,y+3);outline.lineTo(x-3,y);outline.close();
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);p.setColor(INK);c.drawPath(outline,p);
            }else ring(c,x,y,4,fill,INK,1);
        }
        String s=MARK[side][i];
        if(!s.isEmpty())write(c,s,x,y,shoulderOrTrigger||rail?9:11,active?ACCENT:INK,true);
    }
    private void shape(Canvas c,float l,float t,float r,float b,float rad,int fill,int stroke,float weight){
        rect.set(l,t,r,b);p.setStyle(Paint.Style.FILL);p.setColor(fill);c.drawRoundRect(rect,rad,rad,p);
        if(weight>0){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(weight);p.setColor(stroke);c.drawRoundRect(rect,rad,rad,p);}
    }
    private void ring(Canvas c,float x,float y,float radius,int fill,int stroke,float width){
        p.setStyle(Paint.Style.FILL);p.setColor(fill);c.drawCircle(x,y,radius,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setColor(stroke);c.drawCircle(x,y,radius,p);
    }
    private void caption(Canvas c,String s,float x,float y){write(c,s,x,y,12,STROKE,false);}
    private void write(Canvas c,String s,float x,float y,float size,int color,boolean bold){
        p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);
        c.drawText(s,x,y-(p.ascent()+p.descent())*.5f,p);
    }
}
