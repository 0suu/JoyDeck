package com.suu.joydeck;

/** Debounced foreground pointer release; independent from Bluetooth connectivity. */
final class HandIdlePolicy {
    static final int NONE=0, PAUSE=1, WAKE=2;
    static final long IDLE_MS=6000, MOTION_WINDOW_MS=160;
    private long lastActivity=-1, sumStart=-1;
    private int netX,netY,gyroSamples;
    private volatile boolean paused;

    boolean paused(){return paused;}
    void reset(long now){
        paused=false;lastActivity=now;resetSums();
    }
    void resetSums(){sumStart=-1;netX=netY=gyroSamples=0;}

    int sample(long now,boolean enabled,boolean allowSleep,boolean allowWake,
               boolean outputReady,boolean intent,int dx,int dy,boolean gyroMotion){
        if(lastActivity<0)lastActivity=now;
        if(sumStart<0||now-sumStart>=MOTION_WINDOW_MS){
            sumStart=now;netX=netY=gyroSamples=0;
        }
        netX=limit(netX+limit(dx));netY=limit(netY+limit(dy));
        if(gyroMotion)gyroSamples++;
        // Signed accumulation cancels surface jitter; gyro wake needs more than one sharp sample.
        boolean moved=Math.max(Math.abs(netX),Math.abs(netY))>=5||gyroSamples>=2;
        if(intent||moved){
            lastActivity=now;resetSums();
            if(paused&&allowWake){reset(now);return WAKE;}
        }
        if(!enabled){
            if(paused&&allowWake){reset(now);return WAKE;}
            return NONE;
        }
        if(!allowSleep){
            lastActivity=now;
            return NONE;
        }
        if(!paused&&outputReady&&now-lastActivity>=IDLE_MS){
            paused=true;resetSums();return PAUSE;
        }
        return NONE;
    }
    private static int limit(int value){return Math.max(-1024,Math.min(1024,value));}
}
