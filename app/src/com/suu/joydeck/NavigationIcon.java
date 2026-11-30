package com.suu.joydeck;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Small local vector marks; navigation labels remain visible and accessible. */
final class NavigationIcon extends Drawable {
    private final int symbol, size;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    NavigationIcon(int symbol,int size){
        this.symbol=symbol;this.size=size;
        paint.setColor(Monochrome.CONTROL);paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
    }
    @Override public void draw(Canvas c){
        Rect b=getBounds();c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
        path.reset();
        switch(symbol){
            case 0:
                path.moveTo(7,3);path.lineTo(19,15);path.lineTo(13,16);path.lineTo(10,21);path.close();c.drawPath(path,paint);
                break;
            case 1:
                c.drawRoundRect(2.5f,5,21.5f,19,4,4,paint);
                c.drawLine(6,12,12,12,paint);c.drawLine(9,9,9,15,paint);
                c.drawPoint(16,10,paint);c.drawPoint(18,13,paint);break;
            case 2:
                path.moveTo(2,12);path.lineTo(7,12);path.lineTo(10,6);path.lineTo(14,18);
                path.lineTo(17,12);path.lineTo(22,12);c.drawPath(path,paint);break;
            case 4:
                path.moveTo(9,6);path.lineTo(15,12);path.lineTo(9,18);c.drawPath(path,paint);break;
            default:
                for(int i=0;i<3;i++){
                    int y=6+6*i,x=i==1?16:8;
                    c.drawLine(3,y,x-2.5f,y,paint);c.drawLine(x+2.5f,y,21,y,paint);c.drawCircle(x,y,2.5f,paint);
                }
        }
        c.restore();
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    @Override public int getIntrinsicWidth(){return size;}
    @Override public int getIntrinsicHeight(){return size;}
}
