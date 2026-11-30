package com.suu.joydeck;

/** Converts held directional assignments to signed wheel ticks without accumulating missed repeats. */
final class WheelRepeat {
    private static final long REPEAT_MS=115;
    static final int MIN_PERCENT=25, DEFAULT_PERCENT=100, MAX_PERCENT=300;
    private int percent=DEFAULT_PERCENT;
    private int direction;
    private long next;
    static int clampPercent(int value){return Math.max(MIN_PERCENT,Math.min(MAX_PERCENT,value));}
    void tune(int value){percent=clampPercent(value);}
    private long scaled(long ms){return Math.round(ms*100.0/percent);}
    void reset(){direction=0;next=0;}
    int sample(int current,long now){
        if(current==0){reset();return 0;}
        if(current!=direction){
            direction=current;next=now+scaled(REPEAT_MS);return current;
        }
        if(now<next)return 0;
        next=now+scaled(REPEAT_MS);return current;
    }
}
