package com.suu.joydeck;

/** Linear distribution of exact relative counts over at most four 6 ms output ticks. */
final class MouseMotion {
    private int x,y,ticks;
    void add(int dx,int dy,int steps){
        x+=dx;y+=dy;
        if(dx!=0||dy!=0)ticks=Math.max(ticks,Math.max(1,Math.min(4,steps)));
    }
    boolean pending(){return ticks>0;}
    int[] take(){
        if(!pending())return new int[]{0,0};
        int a=Math.round((float)x/ticks), b=Math.round((float)y/ticks);
        ticks--;x-=a;y-=b;
        return new int[]{a,b};
    }
}
