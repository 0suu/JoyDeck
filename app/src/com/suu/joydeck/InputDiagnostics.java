package com.suu.joydeck;

import java.util.ArrayDeque;

/** In-memory session sample. Service and Home UI both call this on the main looper. */
final class InputDiagnostics {
    static final int OFF=0, MONITOR=1, MOUSE_TEST=2, HISTORY_LIMIT=9;

    enum OutputTest {
        STOPPED, STARTING, RUNNING;

        static OutputTest start(JoyLinkState link,GlobalMouse.State output,boolean handPaused){
            if(link!=JoyLinkState.READY)return STOPPED;
            if(output==GlobalMouse.State.READY)return RUNNING;
            return output==GlobalMouse.State.OFF&&handPaused?STARTING:STOPPED;
        }

        OutputTest update(JoyLinkState link,GlobalMouse.State output){
            if(this==STOPPED||link!=JoyLinkState.READY)return STOPPED;
            if(output==GlobalMouse.State.READY)return RUNNING;
            return this==STARTING&&output==GlobalMouse.State.STARTING?STARTING:STOPPED;
        }
    }

    private final ArrayDeque<Press> presses=new ArrayDeque<>();
    private final ButtonBindings.StickDirection stick=new ButtonBindings.StickDirection();
    private int mode,physical,model,samples,x,y,dx,dy,gx,gy,gz,priorDirection=-1;
    private long last,revision,sequence;
    private boolean contact,hasReport,needsBaseline=true;
    boolean setMode(int value){
        if(mode==value)return false;
        if(mode==OFF||value==OFF){
            samples=0;hasReport=false;physical=model=0;sequence=0;
            presses.clear();revision++;resetBaseline();
        }
        mode=value;return true;
    }
    boolean active(){return mode!=OFF;}
    boolean permitsMouse(){return mode!=MONITOR;}
    boolean permitsSystemActions(){return mode==OFF;}
    void resetBaseline(){needsBaseline=true;stick.reset();priorDirection=-1;}
    void observe(JoyPacket p,int side,int opticalX,int opticalY,boolean onSurface,long now){
        if(!active())return;
        if(needsBaseline||side!=model||now-last>=InputSilence.RELEASE_MS)resetBaseline();
        int buttons=p.bindButtons;
        int changed=needsBaseline?0:buttons&~physical;
        for(int slot=0;slot<ButtonBindings.PHYSICAL_COUNT;slot++){
            if((changed&(1<<slot))!=0)record(side,slot);
        }
        int direction=stick.update(p.stickX,p.stickY);
        if(direction>=0&&direction!=priorDirection)record(side,direction);
        priorDirection=direction;needsBaseline=false;
        physical=buttons;model=side;hasReport=true;
        if(samples<Integer.MAX_VALUE)samples++;
        x=p.stickX;y=p.stickY;dx=opticalX;dy=opticalY;gx=p.gyroX;gy=p.gyroY;gz=p.gyroZ;
        contact=onSurface;last=now;
    }
    private void record(int side,int slot){
        if(presses.size()==HISTORY_LIMIT)presses.removeLast();
        presses.addFirst(new Press(++sequence,side,slot));revision++;
    }
    long revision(){return revision;}
    Press[] history(){return presses.toArray(new Press[0]);}
    Sample sample(long now){
        return new Sample(hasReport,samples,model,physical,x,y,dx,dy,gx,gy,gz,contact,hasReport?Math.max(0,now-last):-1);
    }
    static final class Press {
        final long number;
        final int model,slot;
        Press(long number,int model,int slot){this.number=number;this.model=model;this.slot=slot;}
    }
    static final class Sample {
        final boolean present,contact;
        final int samples,model,held,x,y,dx,dy,gx,gy,gz;
        final long age;
        Sample(boolean present,int samples,int model,int held,int x,int y,int dx,int dy,int gx,int gy,int gz,boolean contact,long age){
            this.present=present;this.samples=samples;this.model=model;this.held=held;
            this.x=x;this.y=y;this.dx=dx;this.dy=dy;this.gx=gx;this.gy=gy;this.gz=gz;this.contact=contact;this.age=age;
        }
    }
}
