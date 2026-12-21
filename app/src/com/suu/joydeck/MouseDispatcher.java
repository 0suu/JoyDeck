package com.suu.joydeck;

/** Applies accepted Joy-Con frames to the local pointer output and its resume state. */
final class MouseDispatcher {
    interface Host {
        void log(String message);
        void onSensitivityStep(int step);
        void onModeRequested(int mode);
        void onFrameMapped(JoyInput.Frame frame);
        void onHandPauseStarting();
        boolean mayResumeHandOutput();
        void onHandOutputResumed(long now);
    }

    private final JoyInput input=new JoyInput();
    private final GlobalMouse global;
    private final InputDiagnostics diagnostics;
    private final HandIdlePolicy handIdle=new HandIdlePolicy();
    private GlobalMouse.State lastOutputState=GlobalMouse.State.OFF;
    private int wakingButtons;
    private long wakePressAt;
    private boolean centerAfterWake,viewCenterAfterWake;
    private boolean moveObserved,clickObserved,rightObserved,gyroObserved;

    MouseDispatcher(GlobalMouse global,InputDiagnostics diagnostics) {
        this.global=global;
        this.diagnostics=diagnostics;
    }

    JoyInput input(){return input;}
    boolean accept(JoyPacket packet){return input.accept(packet);}
    boolean handPaused(){return handIdle.paused();}
    void resetHandActivity(long now){handIdle.reset(now);}
    void resetHandActivitySums(){handIdle.resetSums();}

    private void synchronizeOutput(GlobalMouse.State output,int physicalButtons,Host host) {
        wakingButtons&=physicalButtons;
        if(output==lastOutputState)return;
        lastOutputState=output;
        host.log("System mouse output state "+output);
        if(output==GlobalMouse.State.READY){
            input.rearm();
            if(wakingButtons!=0){
                input.resumeHeld(wakingButtons,wakePressAt);
                global.report(0,0,0);
            }
            wakingButtons=0;
        }else input.resetScroll();
    }

    void outputStarting(){lastOutputState=GlobalMouse.State.STARTING;}

    JoyInput.Frame processAcceptedReport(JoyPacket packet,int model,long now,boolean gyroVibrating,
                                         boolean preferHands,Host host) {
        GlobalMouse.State output=global.outputState();
        synchronizeOutput(output,packet.bindButtons,host);
        input.observe(diagnostics,packet,model,now);
        JoyInput.Frame frame=input.map(packet,now,diagnostics.permitsSystemActions(),gyroVibrating);
        if(frame.requestedMode>=0){
            host.onModeRequested(frame.requestedMode);
            return frame;
        }
        host.onFrameMapped(frame);
        int transition=handIdle.sample(now,preferHands,!diagnostics.active(),diagnostics.permitsMouse(),
            output==GlobalMouse.State.READY,frame.deliberate,frame.dx,frame.dy,frame.gyroMotion);
        if(transition==HandIdlePolicy.PAUSE){
            host.onHandPauseStarting();
            global.close();
            input.resetScroll();
            host.log("Mouse output paused for hand input; BLE retained");
            return frame;
        }
        if(transition==HandIdlePolicy.WAKE){
            if(!host.mayResumeHandOutput())return frame;
            resumeAfterHandActivity(now,packet.bindButtons,frame);
            host.onHandOutputResumed(now);
            return frame;
        }
        if(output==GlobalMouse.State.READY&&diagnostics.permitsMouse())
            dispatch(frame,now,host);
        else input.resetScroll();
        return frame;
    }

    void resumeHandOutput(long now){
        handIdle.reset(now);
        rearmOutput();
        input.recenter();
    }

    private void resumeAfterHandActivity(long now,int physicalButtons,JoyInput.Frame frame){
        resumeHandOutput(now);
        wakingButtons=physicalButtons;
        wakePressAt=now;
        centerAfterWake=frame.center(ButtonBindings.CENTER_POINTER);
        viewCenterAfterWake=frame.center(ButtonBindings.CENTER_VIEW);
    }

    void rearmOutput(){
        clearResumeState();
        input.rearm();
        global.rearm();
    }

    void neutralize(){
        // A gap invalidates the optical baseline and any button held across it.
        input.neutralize();
        clearResumeState();
        global.rearm();
    }

    void resetForLink(long now){
        input.reset();
        clearResumeState();
        handIdle.reset(now);
        moveObserved=clickObserved=rightObserved=gyroObserved=false;
        lastOutputState=GlobalMouse.State.OFF;
    }

    void deferCenterPointer(){centerAfterWake=true;}

    void sendCenterPointer(Host host){
        if(global.centerPointer()){
            input.recenter();
            host.log("AURA center-pointer mouse gesture queued");
        }
    }

    private void dispatch(JoyInput.Frame frame,long now,Host host) {
        if(diagnostics.permitsSystemActions()&&frame.heldButtons()==0){
            if(frame.center(ButtonBindings.CENTER_VIEW)||viewCenterAfterWake)global.centerView();
            else if(frame.center(ButtonBindings.CENTER_POINTER)||centerAfterWake)sendCenterPointer(host);
        }
        centerAfterWake=viewCenterAfterWake=false;
        boolean up=frame.triggers(ButtonBindings.SENSITIVITY_UP);
        boolean down=frame.triggers(ButtonBindings.SENSITIVITY_DOWN);
        if(up!=down&&input.mode()!=JoyInput.OFF)host.onSensitivityStep(up?20:-20);
        if(frame.triggers(ButtonBindings.APP_LIST))global.openAppList();
        if(frame.triggers(ButtonBindings.RECENTS))global.openRecents();
        if(frame.triggers(ButtonBindings.QUICK_SETTINGS))global.openQuickSettings();
        if(frame.triggers(ButtonBindings.BACK))global.key(ButtonBindings.helperKey(ButtonBindings.BACK));
        if(frame.triggers(ButtonBindings.VUP))global.key(ButtonBindings.helperKey(ButtonBindings.VUP));
        if(frame.triggers(ButtonBindings.VDOWN))global.key(ButtonBindings.helperKey(ButtonBindings.VDOWN));
        if(frame.triggers(ButtonBindings.MUTE))global.key(ButtonBindings.helperKey(ButtonBindings.MUTE));
        logFirstMouseInput(frame,host);
        global.report(frame.dx,frame.dy,frame.mouseButtons());
        global.tap(frame.tapButtons());
        int scroll=input.scroll(frame,now);
        if(scroll!=0)global.scroll(scroll);
    }

    private void logFirstMouseInput(JoyInput.Frame frame,Host host){
        boolean moved=frame.dx!=0||frame.dy!=0;
        if(input.mode()==JoyInput.OPTICAL&&!moveObserved&&moved){
            moveObserved=true;
            host.log("Forwarded first optical movement");
        }
        if(input.gyroMode()&&!gyroObserved&&frame.pointerReady&&moved){
            gyroObserved=true;
            host.log("Forwarded first gyro movement");
        }
        if(!clickObserved&&(frame.mouseButtons()&ButtonBindings.PRIMARY)!=0){
            clickObserved=true;
            host.log("Forwarded first primary click");
        }
        if(!rightObserved&&(frame.mouseButtons()&ButtonBindings.SECONDARY)!=0){
            rightObserved=true;
            host.log("Forwarded first secondary click");
        }
    }

    private void clearResumeState(){
        wakingButtons=0;
        centerAfterWake=viewCenterAfterWake=false;
    }

}
