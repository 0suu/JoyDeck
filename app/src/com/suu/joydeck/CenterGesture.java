package com.suu.joydeck;

/** The bounded, button-free horizontal gesture verified on AURA. */
final class CenterGesture {
    static final long GAP_NANOS=2_700_000, TIMEOUT_NANOS=180_000_000;
    static final int FRAMES=36;
    static int dx(int index){
        if(index<0||index>=FRAMES)throw new IndexOutOfBoundsException();
        int phase=(index+3)/6;
        return (phase&1)==0?65:-65;
    }
    private CenterGesture(){}
}
