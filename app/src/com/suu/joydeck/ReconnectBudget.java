package com.suu.joydeck;

/** Limits direct recovery attempts when an established link drops repeatedly. */
final class ReconnectBudget {
    static final long QUICK_RECOVERY_MS=3_000;
    private static final int MAX_RECOVERIES=3;
    private static final long WINDOW_MS=60_000;
    private final long[] recent=new long[MAX_RECOVERIES];
    private int count;
    boolean recover(long now){
        int keep=0;
        for(int i=0;i<count;i++)if(now-recent[i]<WINDOW_MS)recent[keep++]=recent[i];
        count=keep;
        if(count>=MAX_RECOVERIES)return false;
        recent[count++]=now;
        return true;
    }
    void reset(){count=0;}
}
