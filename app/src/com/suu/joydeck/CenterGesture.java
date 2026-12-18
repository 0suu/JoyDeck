package com.suu.joydeck;

/** The bounded, button-free horizontal gesture verified on AURA. */
final class CenterGesture {
    static final long GAP_NANOS=2_800_000, TIMEOUT_NANOS=300_000_000;
    // Six full cycles keep the shake fast over 71 gaps (~200 ms).
    static final int FRAMES=72;
    static int dx(int index){
        if(index<0||index>=FRAMES)throw new IndexOutOfBoundsException();
        int phase=(index+3)/6;
        return (phase&1)==0?65:-65;
    }
    private CenterGesture(){}
}
