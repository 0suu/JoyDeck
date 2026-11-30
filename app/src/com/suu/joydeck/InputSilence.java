package com.suu.joydeck;

/** Release held input before deciding that the wireless link itself has failed. */
final class InputSilence {
    static final long RELEASE_MS=500;
    static final long DISCONNECT_MS=8_000;
    private long lastReport=-1,lastAwakeReport=-1;
    private boolean released;
    void accepted(long now,long awake){lastReport=now;lastAwakeReport=awake;released=false;}
    void clear(){lastReport=lastAwakeReport=-1;released=false;}
    boolean releaseDue(long now){
        if(lastReport<0||released||now-lastReport<RELEASE_MS)return false;
        released=true;
        return true;
    }
    boolean waiting(){return released;}
    boolean linkExpired(long awake){return lastAwakeReport>=0&&awake-lastAwakeReport>=DISCONNECT_MS;}
}
