package com.suu.joydeck;

/** Optional gyro-to-relative-mouse fallback, not an XR controller or world-space ray. */
final class AirMouse {
    static final int AXIS_LAYOUT_COUNT=3;
    private static final int MAX_STATIC_RATE=260;

    static final class Calibration {
        final double x,y;

        private Calibration(double x,double y){this.x=x;this.y=y;}

        static Calibration of(double x,double y){
            return Math.abs(x)<=MAX_STATIC_RATE&&Math.abs(y)<=MAX_STATIC_RATE?new Calibration(x,y):null;
        }
    }

    private int layout, samples;
    private double baseX,baseY,carryX,carryY;
    private long time, steadyStart;
    private boolean deliberate;
    int axes(){return layout;}
    boolean configure(int axes){
        int next=Math.max(0,Math.min(AXIS_LAYOUT_COUNT-1,axes));
        if(layout==next)return false;
        layout=next;
        reset();
        return true;
    }
    void reset(){samples=0;baseX=baseY=carryX=carryY=0;time=steadyStart=0;deliberate=false;}
    void recenter(){carryX=carryY=0;time=0;deliberate=false;}
    boolean calibrated(){return samples<0;}
    Calibration calibration(){return calibrated()?Calibration.of(baseX,baseY):null;}
    boolean restoreCalibration(Calibration saved){
        if(saved==null)return false;
        reset();
        baseX=saved.x;
        baseY=saved.y;
        samples=-1;
        return true;
    }
    boolean deliberateMotion(){return deliberate;}
    int[] sample(int x,int y,int z,long now){
        deliberate=false;
        int h=layout==0 ? -z : layout==1 ? y : -x;
        int v=layout==0 ? -x : layout==1 ? -z : y;
        long dt=time==0?0:now-time;time=now;
        if(!calibrated()){
            if(Math.abs(h)>MAX_STATIC_RATE||Math.abs(v)>MAX_STATIC_RATE){samples=0;baseX=baseY=0;steadyStart=0;return new int[2];}
            if(samples==0)steadyStart=now;
            samples++;baseX+=h;baseY+=v;
            if(now-steadyStart>=650 && samples>=12){baseX/=samples;baseY/=samples;samples=-1;}
            return new int[2];
        }
        if(dt<=0||dt>100){carryX=carryY=0;return new int[2];}
        double ax=h-baseX,ay=v-baseY;
        deliberate=Math.abs(ax)>75||Math.abs(ay)>75;
        if(Math.abs(ax)>20)carryX+=ax*dt*.00036;
        if(Math.abs(ay)>20)carryY+=ay*dt*.00036;
        int axOut=(int)carryX,ayOut=(int)carryY;
        carryX-=axOut;carryY-=ayOut;
        return new int[]{axOut,ayOut};
    }
}
