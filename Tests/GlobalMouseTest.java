package com.suu.joydeck;

import com.suu.joydeck.GlobalMouse.State;
import com.suu.joydeck.GlobalMouse.Wire;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public final class GlobalMouseTest {
    private static final String TOKEN="0123456789abcdef0123456789abcdef";
    private static int assertions;
    private static void check(boolean b,String label){if(!b)throw new AssertionError(label);assertions++;}
    private static void awaitState(GlobalMouse mouse,State value) throws InterruptedException {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(mouse.outputState()!=value && System.nanoTime()<end)Thread.sleep(5);
        check(mouse.outputState()==value,"state "+value);
    }
    private static int[] frame(DataInputStream in,DataOutputStream out) throws IOException {
        for(;;){
            int tag=in.readUnsignedByte();
            if(tag==Wire.HEARTBEAT){out.writeByte(Wire.ACK);out.flush();continue;}
            check(tag==Wire.POINTER,"report tag");
            return new int[]{in.readShort(),in.readShort(),in.readUnsignedByte()};
        }
    }
    private static void manualRetryAfterHandshakeFailures(ServerSocket listener,GlobalMouse mouse) throws Exception {
        int[] preparations={0};
        MouseOutputRetry retry=new MouseOutputRetry(()->{
            mouse.configure(TOKEN);
            return true;
        },()->{preparations[0]++;return true;});
        for(long now:new long[]{0,500,1500}){
            retry.check(now,mouse.outputState(),false);
            try(Socket pipe=listener.accept()){
                pipe.setSoTimeout(3000);
                new DataInputStream(pipe.getInputStream()).readFully(new byte[32]);
                // Drop only this handshake. The same helper stays available.
            }
            awaitState(mouse,State.FAILED);
            check(mouse.failure()==GlobalMouse.Failure.HANDSHAKE,"lost helper response");
        }
        retry.check(3500,mouse.outputState(),false);
        check(preparations[0]==1,"automatic recovery has used its preparation attempt");
        retry.retryNow(3700,mouse.outputState(),false);
        try(Socket pipe=listener.accept()){
            pipe.setSoTimeout(3000);
            byte[] token=new byte[32];
            new DataInputStream(pipe.getInputStream()).readFully(token);
            check(TOKEN.equals(new String(token,StandardCharsets.US_ASCII)),"manual retry reuses the saved credential");
            pipe.getOutputStream().write(Wire.HELLO);
            awaitState(mouse,State.READY);
            check(preparations[0]==1,"manual recovery connects before starting another helper");
            mouse.close();
        }
    }
    private static void queuedMotion(ServerSocket listener,GlobalMouse mouse) throws Exception {
        mouse.tune(JoyInput.GYRO,5f,true);
        mouse.configure(TOKEN);
        mouse.options(false,false,3);
        try(Socket pipe=listener.accept()){
            pipe.setSoTimeout(3000);
            DataInputStream in=new DataInputStream(pipe.getInputStream());
            DataOutputStream out=new DataOutputStream(pipe.getOutputStream());
            in.readFully(new byte[32]);
            out.writeByte(Wire.HELLO);
            // The worker waits for this ACK while the service delivers a burst of BLE reports.
            check(in.readUnsignedByte()==Wire.HEARTBEAT,"worker ready to collect a burst");
            mouse.report(0,0,0);
            for(int i=0;i<12;i++)mouse.report(1000,-350,0);
            out.writeByte(Wire.ACK);
            int x=0,y=0,tag;
            while((tag=in.readUnsignedByte())!=Wire.HEARTBEAT){
                check(tag==Wire.POINTER,"smoothed pointer frame");
                int dx=in.readShort(),dy=in.readShort();
                check(Math.abs(dx)<=8192&&Math.abs(dy)<=8192&&in.readUnsignedByte()==0,
                    "every smoothed frame fits the helper and keeps the buttons released");
                x+=dx;y+=dy;
            }
            check(x==60000&&y==-21000,"smoothing preserves a burst of valid samples at 5x");

            mouse.tune(JoyInput.OPTICAL,2f,true);
            mouse.report(0,0,1);
            mouse.report(4097,-20,0);
            out.writeByte(Wire.ACK);
            int[] press=frame(in,out),release=frame(in,out);
            check(press[2]==1&&release[2]==0,"optical spike preserves the click and release");
            check(release[0]==0&&release[1]==0&&in.readUnsignedByte()==Wire.HEARTBEAT,
                "smoothing cannot turn one oversized optical sample into movement");

            mouse.options(false,false,0);
            mouse.tune(JoyInput.GYRO,5f,true);
            mouse.report(120,-20,1);
            mouse.tune(JoyInput.OPTICAL,1f,false);
            mouse.report(10,8,0);
            out.writeByte(Wire.ACK);
            int[] previous=frame(in,out),current=frame(in,out);
            check(previous[0]==600&&previous[1]==-100&&previous[2]==1,
                "queued input keeps the gain and direction selected when it arrived");
            check(current[0]==-10&&current[1]==8&&current[2]==0,"new settings apply to the next sample");
            mouse.tune(JoyInput.OPTICAL,.25f,true);
            mouse.report(3,-3,0);
            mouse.rearm();
            mouse.report(1,-1,0);
            mouse.report(0,0,1);
            mouse.report(3,-3,1);
            int[] first=frame(in,out),whole=frame(in,out);
            check(first[0]==0&&first[1]==0&&first[2]==1,"rearming discards fractional motion from before the release");
            check(whole[0]==1&&whole[1]==-1&&whole[2]==1,"fractional counts still accumulate after rearming");
        }finally{
            mouse.close();
        }
    }
    public static void main(String[] args) throws Exception {
        MouseMotion m=new MouseMotion();
        int x=0,y=0;
        m.add(39,-17,4);
        for(int i=0;i<4;i++){int[] d=m.take();x+=d[0];y+=d[1];check(Math.abs(d[0])<=10,"even positive distribution");}
        check(!m.pending()&&x==39&&y==-17,"smoothing preserves exact distance");
        m.add(9,-7,3);int[] d=m.take();x=d[0];y=d[1];m.add(-15,10,3);
        while(m.pending()){d=m.take();x+=d[0];y+=d[1];}
        check(x==-6&&y==3,"overlap and direction reversal conserve displacement");
        AirMouse air=new AirMouse();
        for(int i=0;i<35;i++)air.sample(16,10,25,100+20*i);
        check(air.calibrated(),"gyro steady calibration");
        d=air.sample(16,10,25,800);check(d[0]==0&&d[1]==0,"compensates steady bias");
        d=air.sample(-116,10,-400,820);check(d[0]>0,"gyro movement");
        d=air.sample(-116,10,-400,1000);check(d[0]==0&&d[1]==0,"no jump on stale sample");
        air.recenter();check(air.calibrated(),"recenter preserves gyro calibration");
        d=air.sample(-116,10,-400,1020);check(d[0]==0&&d[1]==0,"recenter ignores accumulated time and fractions");
        air.reset();check(!air.calibrated(),"recalibrate");
        int[] maps=ButtonBindings.defaults();
        maps[3]=ButtonBindings.APP_LIST;maps[4]=ButtonBindings.BACK;maps[5]=ButtonBindings.CENTER_POINTER;maps[6]=ButtonBindings.OPTICAL_MODE;maps[7]=ButtonBindings.GYRO_MODE;
        ButtonBindings bindings=new ButtonBindings();
        check(bindings.set(maps),"apply assignments");
        check(bindings.apply(1<<3,0L)==0,"held Home on connect suppressed");
        check(bindings.apply(0,0L)==0,"neutral arms bindings");
        check(ButtonBindings.triggered(bindings.apply(1<<3,0L),ButtonBindings.APP_LIST),"SL can open the app list");
        check(bindings.apply(1<<3,0L)==0,"no repeat on hold");
        check(ButtonBindings.triggered(bindings.apply((1<<3)|(1<<4),0L),ButtonBindings.BACK),"separate Back edge");
        check(ButtonBindings.triggered(bindings.apply(1<<5,0L),ButtonBindings.CENTER_POINTER),"center pointer is an independent assignable action");
        check(ButtonBindings.requestedMode(bindings.apply(1<<6,0L),0)==0,"button chooses optical on press");
        check(ButtonBindings.requestedMode(bindings.apply(1<<6,0L),0)==-1,"holding button never toggles");
        check(ButtonBindings.requestedMode(bindings.apply(1<<7,0L),0)==1,"button chooses gyro on press");
        bindings.apply(0,0L);
        check(ButtonBindings.requestedMode(bindings.apply((1<<6)|(1<<7),0L),0)==-1,"simultaneous conflicting modes ignored");
        check(HomeMouseSettings.modeGain(0,37,150)==.37f&&HomeMouseSettings.modeGain(1,37,150)==3f,
            "live sensitivity doubles movement only in gyro mode");
        check((bindings.apply(1,0L)&3)==1,"click default retained");
        check(bindings.apply(0,0L)==0,"click up");
        check(ButtonBindings.fromRaw(0x20000000,true)==(1<<3),"left SL raw");
        check(ButtonBindings.fromRaw(0x00002000,false)==(1<<3),"right SL raw");
        int[] wheelMap=ButtonBindings.defaults();
        wheelMap[ButtonBindings.STICK_UP]=ButtonBindings.SCROLL_UP;
        wheelMap[ButtonBindings.STICK_DOWN]=ButtonBindings.SCROLL_DOWN;
        wheelMap[3]=ButtonBindings.SCROLL_DOWN;
        ButtonBindings wheelBindings=new ButtonBindings();
        check(wheelBindings.set(wheelMap),"accept scroll binding");
        check(wheelBindings.apply(0,2048,2048,0L)==0,"arm on neutral");
        check(ButtonBindings.scrollDirection(wheelBindings.apply(0,2048,3510,0L))==1,"up holds scroll flag");
        check(ButtonBindings.scrollDirection(wheelBindings.apply(1<<3,2048,3510,0L))==0,"opposed scroll cancels");
        check(ButtonBindings.scrollDirection(wheelBindings.apply(0,2048,590,0L))==-1,"down holds scroll flag");
        check(ButtonBindings.scrollDirection(wheelBindings.apply(0,2048,2048,0L))==0,"center releases scroll");
        WheelRepeat repeat=new WheelRepeat();
        check(repeat.sample(1,0)==1,"immediate step");
        check(repeat.sample(1,114)==0,"no second tick before one repeat interval");
        check(repeat.sample(1,115)==1,"first repeat uses the normal interval");
        check(repeat.sample(1,229)==0&&repeat.sample(1,230)==1,"bounded repeat");
        check(repeat.sample(1,3500)==1&&repeat.sample(1,3501)==0,"no burst after discontinuity");
        check(repeat.sample(-1,3502)==-1,"reverse immediately");
        check(repeat.sample(0,3600)==0&&repeat.sample(0,9000)==0,"stop on release");
        check(repeat.sample(-1,9100)==-1,"new press starts immediately");
        repeat.tune(300);repeat.reset();
        check(repeat.sample(1,0)==1&&repeat.sample(1,37)==0&&repeat.sample(1,38)==1,"300% starts repeating after 38 ms");
        check(repeat.sample(1,75)==0&&repeat.sample(1,76)==1,"300% sustained repeat interval");
        check(repeat.sample(0,77)==0,"faster wheel still stops immediately");
        repeat.tune(-1);repeat.reset();
        check(repeat.sample(-1,0)==-1&&repeat.sample(-1,459)==0&&repeat.sample(-1,460)==-1,"25% clamped minimum");
        check(repeat.sample(-1,919)==0&&repeat.sample(-1,920)==-1,"25% sustained repeat interval");
        repeat.tune(999);repeat.reset();
        check(repeat.sample(-1,0)==-1&&repeat.sample(-1,38)==-1,"300% clamped maximum");
        GlobalMouse mouse=new GlobalMouse();
        mouse.options(false,false,0);
        check(mouse.outputState()==State.OFF,"starts disabled");
        mouse.configure("not-a-token");
        check(mouse.outputState()==State.FAILED,"reject invalid token");
        check(mouse.failure()==GlobalMouse.Failure.CREDENTIAL,"invalid local credential distinguished");
        mouse.configure(TOKEN);
        awaitState(mouse,State.FAILED);
        check(mouse.failure()==GlobalMouse.Failure.CONNECT,"no listening helper");
        try(ServerSocket listener=new ServerSocket()){
            listener.setReuseAddress(true);
            listener.bind(new InetSocketAddress("127.0.0.1",GlobalMouse.PORT));
            listener.setSoTimeout(3000);
            manualRetryAfterHandshakeFailures(listener,mouse);
            queuedMotion(listener,mouse);
            for(int oldResponse:new int[]{Wire.ACK,0x45}){
                mouse.configure(TOKEN);
                try(Socket pipe=listener.accept()){
                    pipe.setSoTimeout(3000);
                    check(mouse.failure()==GlobalMouse.Failure.NONE,"new session clears prior cause");
                    DataInputStream in=new DataInputStream(pipe.getInputStream());
                    in.readFully(new byte[32]);
                    pipe.getOutputStream().write(oldResponse);
                    awaitState(mouse,State.FAILED);
                    check(mouse.failure()==GlobalMouse.Failure.HANDSHAKE,"reject old handshake response");
                    check(in.read()==-1,"old helper session closes");
                }
            }
            mouse.configure(TOKEN);
            try(Socket pipe=listener.accept()){
                pipe.setSoTimeout(3000);
                DataInputStream in=new DataInputStream(pipe.getInputStream());
                in.readFully(new byte[32]);
                pipe.getOutputStream().write(Wire.HELLO);
                check(in.readUnsignedByte()==Wire.HEARTBEAT,"worker waiting for heartbeat reply");
                for(int i=0;i<65;i++)mouse.key(2);
                awaitState(mouse,State.FAILED);
                check(in.read()==-1,"queue overload closes session");
                check(mouse.failure()==GlobalMouse.Failure.QUEUE_FULL,"socket shutdown preserves queue failure");
            }
            mouse.tune(JoyInput.OPTICAL,.22f,true);
            mouse.configure(TOKEN);
            try(Socket pipe=listener.accept()){
                pipe.setSoTimeout(3000);
                DataInputStream in=new DataInputStream(pipe.getInputStream());
                DataOutputStream out=new DataOutputStream(pipe.getOutputStream());
                byte[] code=new byte[32];in.readFully(code);
                check(TOKEN.equals(new String(code,StandardCharsets.US_ASCII)),"token handshake");
                out.writeByte(Wire.HELLO);out.flush();
                awaitState(mouse,State.READY);
                mouse.report(40,40,1); // prior pressed state must not leak into new system mouse
                mouse.report(0,0,0);
                int[] first=frame(in,out);
                check(first[0]==0&&first[1]==0&&first[2]==0,"neutral before arming");
                mouse.tune(JoyInput.OPTICAL,.5f,false);
                mouse.report(20,-12,1);
                int[] move=frame(in,out);
                check(move[0]==-10&&move[1]==-6&&move[2]==1,"live gain, inversion and primary button");
                mouse.report(0,0,2);
                check(frame(in,out)[2]==2,"secondary button");
                mouse.report(0,0,0);
                check(frame(in,out)[2]==0,"release");
                mouse.report(0,0,1);check(frame(in,out)[2]==1,"held before mapping change");
                mouse.options(true,true,3);
                check(frame(in,out)[2]==0,"mapping change releases until neutral");
                mouse.report(0,0,0);
                mouse.report(0,12,1);
                int[] button=frame(in,out);
                check(button[0]==0&&button[1]==0&&button[2]==2,"mapped button not delayed by smoothing");
                int ySum=0;
                while(ySum>-6){int[] slice=frame(in,out);check(slice[2]==2,"smoothing keeps button state");ySum+=slice[1];}
                check(ySum==-6,"inverted Y preserves displacement");
                mouse.key(1);
                for(int key=2;key<=5;key++){
                    mouse.key(key);
                    check(in.readUnsignedByte()==Wire.KEY&&in.readUnsignedByte()==key,"consumer key "+key);
                }
                mouse.options(false,true,0);
                mouse.tune(JoyInput.OPTICAL,2f,true);
                mouse.report(4096,0,1);
                int[] limit=frame(in,out);
                check(limit[0]==8192&&limit[1]==0&&limit[2]==2,"optical motion at the wire limit is forwarded");
                mouse.report(4097,1,0);
                int[] release=frame(in,out);
                check(release[0]==0&&release[1]==0&&release[2]==0,"an oversized optical delta still delivers button release");
                mouse.tune(JoyInput.GYRO,HomeMouseSettings.modeGain(JoyInput.GYRO,22,1000),true);
                mouse.report(10,-12,1);
                int[] high=frame(in,out);
                check(high[0]==200&&high[1]==-240&&high[2]==2,"1000 percent gyro setting reaches output at 20x");
                mouse.report(1001,-431,1);
                int highX=0,highY=0;
                for(int i=0;i<3;i++){
                    int[] part=frame(in,out);
                    check(Math.abs(part[0])<=8192&&Math.abs(part[1])<=8192&&part[2]==2,
                        "split gyro movement stays inside the wire limit and keeps held buttons");
                    highX+=part[0];highY+=part[1];
                }
                check(highX==20020&&highY==-8620,"split gyro frames preserve the scaled displacement");
                mouse.report(0,0,0);check(frame(in,out)[2]==0,"release before recenter test");
                mouse.report(10,0,1);check(frame(in,out)[2]==2,"drag begins before center request");
                check(!mouse.centerPointer(),"do not shake while dragging");
                mouse.report(0,0,0);check(frame(in,out)[2]==0,"release before center request");
                long nominal=(CenterGesture.FRAMES-1)*CenterGesture.GAP_NANOS;
                check(nominal>=195_000_000L&&nominal<=205_000_000L,"nominal gesture is about 200 ms");
                check(mouse.centerPointer(),"center request queued");
                check(!mouse.centerPointer(),"no overlapping center gestures");
                mouse.report(77,40,1);mouse.tap(2);mouse.scroll(1);
                int total=0, sumAbs=0;
                long firstFrame=0;
                for(int i=0;i<CenterGesture.FRAMES;i++){
                    int[] f=frame(in,out);
                    if(i==0)firstFrame=System.nanoTime();
                    check(f[0]==CenterGesture.dx(i)&&f[1]==0&&f[2]==0,"verified pattern does not produce clicks");
                    total+=f[0];sumAbs+=Math.abs(f[0]);
                }
                long duration=System.nanoTime()-firstFrame;
                check(duration>=170_000_000L&&duration<=320_000_000L,"center frame delivery stays near 200 ms");
                check(total==0&&sumAbs==4680,"bounded symmetric center gesture");
                Thread.sleep(20);
                mouse.report(0,0,1); // held through gesture; must be ignored
                mouse.report(0,0,0);
                mouse.key(5);
                check(in.readUnsignedByte()==2&&in.readUnsignedByte()==5,"no delayed click when the gesture ends");
                mouse.report(10,0,1);
                check(frame(in,out)[2]==2,"a fresh press is armed normally");
                mouse.report(0,0,0);check(frame(in,out)[2]==0,"fresh press releases");
                mouse.close();
                check(in.read()==-1,"stop closes helper session");
                check(mouse.outputState()==State.OFF&&mouse.failure()==GlobalMouse.Failure.NONE,"explicit stop clears the cause");
            }
            mouse.tune(JoyInput.OPTICAL,1,true);
            mouse.configure(TOKEN);
            try(Socket pipe=listener.accept()){
                pipe.setSoTimeout(3000);
                DataInputStream in=new DataInputStream(pipe.getInputStream());
                DataOutputStream out=new DataOutputStream(pipe.getOutputStream());
                byte[] code=new byte[32];in.readFully(code);
                out.writeByte(Wire.HELLO);out.flush();
                awaitState(mouse,State.READY);
                mouse.openAppList();
                check(in.readUnsignedByte()==Wire.APP_LIST,"app list is a dedicated protocol message");
                mouse.centerView();
                check(in.readUnsignedByte()==Wire.CENTER_VIEW,"view recenter is a separate protocol action");
                mouse.openRecents();
                check(in.readUnsignedByte()==Wire.RECENTS,"Recent apps is a dedicated protocol message");
                mouse.scroll(0);mouse.scroll(2);mouse.scroll(1);mouse.scroll(-1);
                check(in.readUnsignedByte()==Wire.WHEEL&&in.readByte()==1,"signed wheel up frame");
                check(in.readUnsignedByte()==Wire.WHEEL&&in.readByte()==-1,"signed wheel down frame");
                mouse.report(14,8,0);
                int[] movement=frame(in,out);
                check(movement[0]==14&&movement[1]==8&&movement[2]==0,"wheel does not change pointer frames");
                mouse.tap(1);
                check(frame(in,out)[2]==2,"short tap uses swapped click down");
                check(frame(in,out)[2]==0,"short tap releases on the same gesture");
                mouse.report(0,0,1);
                check(frame(in,out)[2]==2,"unrelated drag starts");
                mouse.tap(1);  // already held: do not interrupt the drag
                mouse.tap(2);
                check(frame(in,out)[2]==3,"other tap can coexist with drag");
                check(frame(in,out)[2]==2,"other tap preserves the existing drag");
                mouse.report(0,0,0);
                check(frame(in,out)[2]==0,"drag still releases normally");
            }
            awaitState(mouse,State.FAILED);
            check(mouse.failure()==GlobalMouse.Failure.DISCONNECTED,"established helper stopped responding");
            mouse.configure(TOKEN);
            try(Socket pipe=listener.accept()){
                pipe.setSoTimeout(3000);
                DataInputStream in=new DataInputStream(pipe.getInputStream());
                DataOutputStream out=new DataOutputStream(pipe.getOutputStream());
                byte[] code=new byte[32];in.readFully(code);
                out.writeByte(Wire.HELLO);out.flush();
                awaitState(mouse,State.READY);
                mouse.openQuickSettings();
                check(in.readUnsignedByte()==Wire.QUICK_SETTINGS,"Quick Settings key input has a dedicated command");
                mouse.close();
            }
        } finally {mouse.close();}
        System.out.println(assertions+" system mouse assertions passed");
    }
}
