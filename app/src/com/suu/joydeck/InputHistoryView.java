package com.suu.joydeck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import static com.suu.joydeck.Monochrome.*;

/** Bounded input timeline. Each physical press is a row, even when the same button repeats. */
final class InputHistoryView extends FrameLayout {
    private final ArrayList<Row> rows=new ArrayList<>(InputDiagnostics.HISTORY_LIMIT);
    private final TextView empty;
    private final int rowHeight;
    private final boolean japanese;
    InputHistoryView(Context context){
        super(context);
        japanese=UiLanguage.japanese(context);
        rowHeight=dp(34);
        setMinimumHeight(rowHeight*InputDiagnostics.HISTORY_LIMIT);
        setBackground(chip(BG,LINE,7));
        empty=new TextView(context);empty.setText(japanese?"ボタンやスティックを操作すると、ここに表示されます。":"Press a button or tilt the stick to see it here.");
        empty.setTextSize(13);empty.setTextColor(MUTED);empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(14),0,dp(14),0);
        addView(empty,new FrameLayout.LayoutParams(-1,-1));
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable chip(int fill,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);
        if(stroke!=0)d.setStroke(dp(1),stroke);
        d.setCornerRadius(dp(radius));return d;
    }
    void render(InputDiagnostics.Press[] presses){
        empty.setVisibility(presses.length==0?VISIBLE:GONE);
        for(int i=rows.size()-1;i>=0;i--){
            Row row=rows.get(i);boolean retain=false;
            for(InputDiagnostics.Press press:presses)if(row.press==press){retain=true;break;}
            if(!retain){row.animate().cancel();rows.remove(i);removeView(row);}
        }
        for(int i=0;i<presses.length;i++){
            Row row=null;
            for(Row existing:rows)if(existing.press==presses[i]){row=existing;break;}
            boolean fresh=row==null;
            if(fresh){
                row=new Row(presses[i]);rows.add(row);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,rowHeight,Gravity.TOP);
                lp.setMargins(dp(5),0,dp(5),0);addView(row,lp);
            }
            row.position(i,fresh);
        }
    }
    private String name(InputDiagnostics.Press p){
        switch(p.slot){
            case ButtonBindings.STICK_UP:return japanese?"スティック上":"Stick up";
            case ButtonBindings.STICK_DOWN:return japanese?"スティック下":"Stick down";
            case ButtonBindings.STICK_LEFT:return japanese?"スティック左":"Stick left";
            case ButtonBindings.STICK_RIGHT:return japanese?"スティック右":"Stick right";
            default:return BindingDiagram.name(japanese,p.model!=JoyPacket.LEFT,p.slot);
        }
    }
    private final class Row extends LinearLayout {
        final InputDiagnostics.Press press;
        final TextView label, ordinal;
        final Icon icon;
        int position=-1;
        Row(InputDiagnostics.Press press){
            super(InputHistoryView.this.getContext());this.press=press;
            setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(7),0,dp(7),0);
            icon=new Icon(press);addView(icon,new LinearLayout.LayoutParams(dp(40),dp(31)));
            label=new TextView(getContext());label.setText(name(press));label.setTextSize(14);
            label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPaddingRelative(dp(10),0,dp(5),0);
            addView(label,new LinearLayout.LayoutParams(0,-2,1));
            ordinal=new TextView(getContext());ordinal.setText("#"+press.number);
            ordinal.setTextSize(12);ordinal.setTextColor(MUTED);
            addView(ordinal,new LinearLayout.LayoutParams(-2,-2));
        }
        void position(int index,boolean fresh){
            if(position==index)return;
            position=index;
            boolean newest=index==0;
            setBackground(newest?chip(SELECTED,0,6):null);
            label.setTextColor(newest?CONTROL:INK);
            label.setTypeface(null,newest?Typeface.BOLD:Typeface.NORMAL);
            icon.latest=newest;icon.invalidate();
            animate().cancel();
            if(fresh){setTranslationY(index*rowHeight);setAlpha(.55f);}
            animate().translationY(index*rowHeight).alpha(1f).setDuration(110).start();
        }
    }
    private final class Icon extends View {
        final InputDiagnostics.Press press;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final Typeface bold=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        boolean latest;
        Icon(InputDiagnostics.Press p){super(InputHistoryView.this.getContext());press=p;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth()/40f,getHeight()/31f);
            int color=latest?CONTROL:MUTED,slot=press.slot;
            if(slot==ButtonBindings.STICK_PRESS||slot>=ButtonBindings.STICK_UP){
                float x=20,y=15.5f;
                if(slot==ButtonBindings.STICK_UP)y-=6;
                if(slot==ButtonBindings.STICK_DOWN)y+=6;
                if(slot==ButtonBindings.STICK_LEFT)x-=6;
                if(slot==ButtonBindings.STICK_RIGHT)x+=6;
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xffdedede);
                canvas.drawCircle(20,15.5f,11,paint);
                paint.setStrokeWidth(1);paint.setStyle(Paint.Style.STROKE);paint.setColor(color);
                canvas.drawCircle(20,15.5f,11,paint);
                paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(5);
                canvas.drawLine(20,15.5f,x,y,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(color);
                canvas.drawCircle(x,y,7.4f,paint);
                paint.setColor(0xffffffff);
                if(slot==ButtonBindings.STICK_PRESS){
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f);
                    canvas.drawCircle(x,y,3.2f,paint);
                }else canvas.drawCircle(x,y,2.4f,paint);
            }else{
                boolean compact=slot>=5;
                float left=compact?8:3,right=compact?32:37;
                paint.setStyle(Paint.Style.FILL);paint.setColor(0xffffffff);
                canvas.drawRoundRect(left,4,right,27,compact?11:6,compact?11:6,paint);
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1);paint.setColor(latest?CONTROL:LINE);
                canvas.drawRoundRect(left,4,right,27,compact?11:6,compact?11:6,paint);
                paint.setColor(color);
                if(slot==10){
                    paint.setStrokeWidth(1.45f);
                    if(press.model==JoyPacket.LEFT){
                        canvas.drawRoundRect(15,10.5f,25,20.5f,2,2,paint);
                        canvas.drawCircle(20,15.5f,2.1f,paint);
                    }else{
                        path.reset();path.moveTo(14,15);path.lineTo(20,10);path.lineTo(26,15);
                        path.moveTo(16,14);path.lineTo(16,21);path.lineTo(24,21);path.lineTo(24,14);
                        canvas.drawPath(path,paint);
                    }
                }else{
                    paint.setStyle(Paint.Style.FILL);paint.setTypeface(bold);
                    paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(13);
                    canvas.drawText(BindingDiagram.mark(press.model!=JoyPacket.LEFT,slot),20,20,paint);
                }
            }
            canvas.restore();
        }
    }
}
