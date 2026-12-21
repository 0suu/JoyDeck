package com.suu.joydeck;

/** Translates accepted Joy-Con reports into pointer movement and button actions. */
final class JoyInput {
    static final int OPTICAL=0, GYRO=1, OFF=2;
    private final JoyPacket.Surface surface=new JoyPacket.Surface();
    private final AirMouse gyro=new AirMouse();
    private final ButtonBindings bindings=new ButtonBindings();
    // Local adjustments must survive pointer transport rearming, including deferred short presses.
    private ButtonBindings sensitivityBindings;
    private static final int SENSITIVITY_MASK=(1<<ButtonBindings.SENSITIVITY_UP)|(1<<ButtonBindings.SENSITIVITY_DOWN);
    private final WheelRepeat wheel=new WheelRepeat();
    private int mode;

    int mode(){return mode;}
    boolean gyroMode(){return mode==GYRO;}
    static int nextMode(int current){
        switch(current){
            case OPTICAL: return GYRO;
            case GYRO: return OFF;
            default: return OPTICAL;
        }
    }
    boolean setMode(int mode){
        if(this.mode==mode)return false;
        this.mode=mode;
        surface.reset();
        gyro.reset();
        return true;
    }
    boolean setAxes(int axes){return gyro.configure(axes);}
    int gyroAxes(){return gyro.axes();}
    boolean setBindings(int[] map){
        if(!bindings.set(map))return false;
        sensitivityBindings=bindings.sensitivityTracker();
        return true;
    }
    void tuneScroll(int percent){wheel.tune(percent);}
    boolean accept(JoyPacket packet){return surface.accept(packet);}
    void observe(InputDiagnostics diagnostics,JoyPacket packet,int model,long now){
        diagnostics.observe(packet,model,surface.dx,surface.dy,surface.contact,now);
    }

    Frame map(JoyPacket packet,long now,boolean systemActions,boolean gyroVibrating){
        int actions=bindings.apply(packet.bindButtons,packet.stickX,packet.stickY,now);
        int step=0;
        if(sensitivityBindings!=null){
            int local=sensitivityBindings.apply(packet.bindButtons,packet.stickX,packet.stickY,now);
            actions&=~SENSITIVITY_MASK;
            // Respect mode shortcuts even while pointer clicks are disarmed.
            int localMode=ButtonBindings.requestedMode(local,mode);
            if(systemActions&&(localMode<0||localMode==mode)){
                actions|=local&SENSITIVITY_MASK;
                step=sensitivityBindings.sensitivityStep();
            }
        }
        int requestedMode=systemActions?ButtonBindings.requestedMode(actions,mode):-1;
        if(requestedMode>=0&&requestedMode!=mode)
            return new Frame(requestedMode,0,0,0,0,false,false,false,false,false);

        boolean deliberate=packet.bindButtons!=0||actions!=0||bindings.active();
        if(mode==OFF)return new Frame(-1,actions,step,0,0,systemActions,deliberate,false,false,true);
        if(mode==OPTICAL)return new Frame(-1,actions,step,surface.dx,surface.dy,systemActions,deliberate,false,false,true);

        boolean calibrate=systemActions&&ButtonBindings.triggered(actions,ButtonBindings.CALIBRATE);
        if(calibrate)gyro.reset();
        if(gyroVibrating){
            gyro.recenter();
            return new Frame(-1,actions,step,0,0,systemActions,deliberate,false,calibrate,gyro.calibrated());
        }
        int[] motion=gyro.sample(packet.gyroX,packet.gyroY,packet.gyroZ,now);
        return new Frame(-1,actions,step,motion[0],motion[1],systemActions,deliberate,
            gyro.deliberateMotion(),calibrate,gyro.calibrated());
    }

    int scroll(Frame frame,long now){
        int direction=ButtonBindings.scrollDirection(frame.actions);
        int step=wheel.sample(direction,now);
        return step==0&&direction==0?ButtonBindings.tapScroll(frame.actions):step;
    }
    void calibrateGyro(){gyro.reset();}
    AirMouse.Calibration gyroCalibration(){return gyro.calibration();}
    boolean restoreGyroCalibration(AirMouse.Calibration saved){return gyro.restoreCalibration(saved);}
    void recenter(){gyro.recenter();wheel.reset();}
    void resetScroll(){wheel.reset();}
    void rearmPointer(){bindings.reset();wheel.reset();}
    void resetSensitivityBindings(){if(sensitivityBindings!=null)sensitivityBindings.reset();}
    void rearm(){rearmPointer();resetSensitivityBindings();}
    void resumeHeld(int physical,long since){bindings.resumeHeld(physical,since);}
    void neutralize(){surface.reset();gyro.recenter();rearm();}
    void reset(){surface.reset();gyro.reset();rearm();}

    static final class Frame {
        final int requestedMode,dx,dy;
        final boolean deliberate,gyroMotion,calibrate,pointerReady;
        private final int actions,step;
        private final boolean systemActions;

        Frame(int requestedMode,int actions,int step,int dx,int dy,boolean systemActions,
              boolean deliberate,boolean gyroMotion,boolean calibrate,boolean pointerReady){
            this.requestedMode=requestedMode;
            this.actions=actions;
            this.step=step;
            this.dx=dx;
            this.dy=dy;
            this.systemActions=systemActions;
            this.deliberate=deliberate;
            this.gyroMotion=gyroMotion;
            this.calibrate=calibrate;
            this.pointerReady=pointerReady;
        }

        boolean triggers(int action){return systemActions&&ButtonBindings.triggered(actions,action);}
        int sensitivityStep(){return step;}
        boolean center(int action){return heldButtons()==0&&ButtonBindings.tapButtons(actions)==0&&triggers(action);}
        int heldButtons(){return actions&(ButtonBindings.PRIMARY|ButtonBindings.SECONDARY);}
        int mouseButtons(){return pointerReady?heldButtons():0;}
        int tapButtons(){return pointerReady?ButtonBindings.tapButtons(actions):0;}
    }
}
