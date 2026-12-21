package com.suu.joydeck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.suu.joydeck.JoyPacket.RIGHT;

public final class MouseDispatcherTest {
    private static int assertions;

    private static void check(boolean condition,String name) {
        if(!condition)throw new AssertionError(name);
        assertions++;
    }

    private static final class RecordingMouse extends GlobalMouse {
        State state=State.OFF;
        final List<String> events=new ArrayList<>();

        @Override State outputState(){return state;}
        @Override void report(int dx,int dy,int buttons){events.add("report:"+dx+":"+dy+":"+buttons);}
        @Override void tap(int buttons){if(buttons!=0)events.add("tap:"+buttons);}
        @Override boolean centerPointer(){events.add("centerPointer");return true;}
        @Override void centerView(){events.add("centerView");}
        @Override void openAppList(){events.add("appList");}
        @Override void openRecents(){events.add("recents");}
        @Override void openQuickSettings(){events.add("quickSettings");}
        @Override void key(int key){events.add("key:"+key);}
        @Override void scroll(int step){events.add("scroll:"+step);}
        @Override void rearm(){events.add("rearm");}
        @Override void close(){events.add("close");state=State.OFF;}
    }

    private static final class Rig {
        final RecordingMouse output=new RecordingMouse();
        final InputDiagnostics diagnostics=new InputDiagnostics();
        final MouseDispatcher dispatcher=new MouseDispatcher(output,diagnostics);
        boolean mayResume=true;
        final MouseDispatcher.Host host=new MouseDispatcher.Host(){
            @Override public void log(String message){events("log:"+message);}
            @Override public void onModeRequested(int mode){dispatcher.input().setMode(mode);}
            @Override public void onFrameMapped(JoyInput.Frame frame){
                if(frame.sensitivityStep()!=0)events("step:"+frame.sensitivityStep());
            }
            @Override public void onHandPauseStarting(){}
            @Override public boolean mayResumeHandOutput(){return mayResume;}
            @Override public void onHandOutputResumed(long now){
                output.state=GlobalMouse.State.STARTING;
                dispatcher.outputStarting();
            }
        };

        JoyInput.Frame report(int sequence,int x,int y,int distance,int flags,long now,
                              boolean preferHands,InputSilence silence) {
            JoyPacket packet=packet(sequence,x,y,distance,flags);
            if(silence!=null&&silence.releaseDue(now))dispatcher.neutralize();
            if(!dispatcher.accept(packet))return null;
            if(silence!=null)silence.accepted(now,now);
            // In the service, first-report setup finishes before this shared accepted-report path.
            return dispatcher.processAcceptedReport(packet,RIGHT,now,false,preferHands,host);
        }

        void events(String message){output.events.add(message);}
    }

    private static JoyPacket packet(int sequence,int x,int y,int distance,int flags){
        byte[] bytes=new byte[63];
        bytes[0]=(byte)sequence;bytes[1]=(byte)(sequence>>>8);bytes[2]=(byte)(sequence>>>16);
        for(int i=0;i<4;i++)bytes[3+i]=(byte)(flags>>>(i*8));
        word(bytes,16,x);word(bytes,18,y);word(bytes,22,distance);
        bytes[13]=0;bytes[14]=8;bytes[15]=(byte)0x80;
        return JoyPacket.parse(bytes,RIGHT);
    }

    private static void word(byte[] bytes,int index,int value){
        bytes[index]=(byte)value;bytes[index+1]=(byte)(value>>>8);
    }

    private static void reportGapReleasesInput(){
        Rig rig=new Rig();
        InputSilence silence=new InputSilence();
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,100,200,150,0,0,false,silence);
        rig.report(2,110,210,150,0x4000,20,false,silence);
        check(rig.output.events.contains("report:10:10:1"),"accepted surface reports reach the mouse");

        rig.output.events.clear();
        check(silence.releaseDue(520),"report gap releases input at 500 ms");
        rig.dispatcher.neutralize();
        JoyInput.Frame resumed=rig.report(3,900,900,150,0x4000,520,false,silence);
        check(resumed.dx==0&&resumed.dy==0,"a post-gap optical report starts a fresh surface baseline");
        check(resumed.mouseButtons()==0,"a held click cannot remain down across a report gap");
        check(rig.output.events.contains("report:0:0:0"),"gap recovery emits a neutral mouse report");
        check(!rig.output.events.contains("tap:1"),"gap recovery cannot replay a short click");
    }

    private static void releaseBeforeReadyDoesNotReplayShortPress(){
        Rig rig=new Rig();
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,true,null);
        rig.report(2,0,0,150,0,6_000,true,null);
        check(rig.dispatcher.handPaused(),"six seconds without desk movement pauses mouse output");

        rig.report(3,0,0,150,0x4000,6_010,true,null);
        check(!rig.dispatcher.handPaused(),"deliberate button input wakes hand-idle output");
        rig.report(4,0,0,150,0x4000,6_100,true,null);
        rig.report(5,0,0,150,0,6_200,true,null);
        rig.output.events.clear();
        rig.output.state=GlobalMouse.State.READY;
        rig.report(6,0,0,150,0,6_300,true,null);

        check(!rig.output.events.contains("tap:1"),"a press released before output READY has no short-press replay");
        check(!rig.output.events.contains("report:0:0:1"),"a released pre-ready press is not restored as held");
    }

    private static void heldPressKeepsOneLongActionAcrossReady(){
        Rig rig=new Rig();
        int[] bindings=ButtonBindings.defaults();
        bindings[0]=ButtonBindings.PRIMARY;
        bindings[ButtonBindings.COUNT]=ButtonBindings.APP_LIST;
        rig.dispatcher.input().setBindings(bindings);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,true,null);
        rig.report(2,0,0,150,0,6_000,true,null);
        rig.report(3,0,0,150,0x4000,6_010,true,null);
        rig.report(4,0,0,150,0x4000,6_200,true,null);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(5,0,0,150,0x4000,6_600,true,null);
        rig.report(6,0,0,150,0x4000,6_620,true,null);
        rig.report(7,0,0,150,0,6_700,true,null);

        check(count(rig.output.events,"appList")==1,"continued pre-ready hold fires its long action once");
        check(!rig.output.events.contains("tap:1"),"continued long hold does not replay the short click");
    }

    private static void stoppingServiceDoesNotRearmOnWake(){
        Rig rig=new Rig();
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,true,null);
        rig.report(2,0,0,150,0,6_000,true,null);
        rig.mayResume=false;
        rig.output.events.clear();
        rig.report(3,0,0,150,0x4000,6_010,true,null);
        check(rig.output.state==GlobalMouse.State.OFF&&!rig.output.events.contains("rearm"),
            "a wake delivered during shutdown cannot reopen or rearm the output");
    }

    private static void wakeKeepsCenterRequestPending(){
        Rig rig=new Rig();
        int[] bindings=ButtonBindings.defaults();
        bindings[0]=ButtonBindings.CENTER_POINTER;
        rig.dispatcher.input().setBindings(bindings);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,true,null);
        rig.report(2,0,0,150,0,6_000,true,null);
        rig.report(3,0,0,150,0x4000,6_010,true,null);
        rig.report(4,0,0,150,0x4000,6_200,true,null);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(5,0,0,150,0x4000,6_600,true,null);
        check(count(rig.output.events,"centerPointer")==1,"center request during wake is sent after output becomes READY");
        rig.report(6,0,0,150,0,6_700,true,null);
        check(count(rig.output.events,"centerPointer")==1,"a later accepted frame cannot send the consumed center request again");
    }

    private static void sensitivityAcrossWake(){
        for(boolean readyBeforeRelease:new boolean[]{false,true}){
            for(boolean hold:new boolean[]{false,true}){
                Rig rig=new Rig();
                int[] map=ButtonBindings.defaults();
                map[0]=ButtonBindings.SENSITIVITY_UP;
                map[ButtonBindings.COUNT]=ButtonBindings.SENSITIVITY_DOWN;
                rig.dispatcher.input().setBindings(map);
                rig.output.state=GlobalMouse.State.READY;
                rig.report(1,0,0,150,0,0,true,null);
                rig.report(2,0,0,150,0,6000,true,null);
                check(rig.dispatcher.handPaused(),"sensitivity test starts paused");
                rig.report(3,0,0,150,0x4000,6010,true,null);
                if(readyBeforeRelease)rig.output.state=GlobalMouse.State.READY;
                rig.report(4,0,0,150,0x4000,6050,true,null);
                long release=hold?6600:6100;
                rig.report(5,0,0,150,0x4000,release-10,true,null);
                rig.report(6,0,0,150,0,release,true,null);
                rig.output.state=GlobalMouse.State.READY;
                rig.report(7,0,0,150,0,release+10,true,null);
                check(count(rig.output.events,"step:20")== (hold?0:1)
                    &&count(rig.output.events,"step:-20")== (hold?1:0),"exactly one adjustment across wake");
            }
        }
    }

    private static void sensitivityAfterModeSwitch(boolean idle){
        Rig rig=new Rig();
        int[] map=ButtonBindings.defaults();
        map[0]=ButtonBindings.SENSITIVITY_UP;
        map[1]=ButtonBindings.OPTICAL_MODE;
        rig.dispatcher.input().setBindings(map);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,false,null);
        rig.report(2,0,0,150,0,6000,idle,null);
        rig.report(3,0,0,150,0x20000,6020,idle,null);
        check(rig.dispatcher.input().gyroMode(),"plus selected gyro");
        rig.dispatcher.rearmPointerOutput();
        check(rig.dispatcher.handPaused()==idle,"mode switch starts in expected hand state");
        if(idle)rig.dispatcher.resumeHandOutput(6020);
        rig.report(4,0,0,150,0x24000,6040,idle,null);
        rig.report(5,0,0,150,0x24000,6060,idle,null);
        check(count(rig.output.events,"step:20")==1,"new press works while plus stays down");
        rig.report(6,0,0,150,0x20000,6080,idle,null);
        rig.report(7,0,0,150,0x2c000,6100,idle,null);
        check(count(rig.output.events,"step:20")==1,"simultaneous mode selection blocks the step during rearm");
    }

    private static void sensitivityGuards(){
        int[] map=ButtonBindings.defaults();
        map[0]=ButtonBindings.SENSITIVITY_UP;
        for(int diagnostic:new int[]{InputDiagnostics.MONITOR,InputDiagnostics.MOUSE_TEST}){
            Rig rig=new Rig();
            rig.dispatcher.input().setBindings(map);
            rig.diagnostics.setMode(diagnostic);
            rig.output.state=GlobalMouse.State.READY;
            rig.report(1,0,0,150,0,0,false,null);
            rig.report(2,0,0,150,0x4000,20,false,null);
            check(!rig.output.events.contains("step:20"),"diagnostics suppress sensitivity");
        }
        Rig rig=new Rig();
        rig.dispatcher.input().setBindings(map);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,false,null);
        JoyInput.Frame frame=rig.report(2,0,0,150,0x24000,20,false,null);
        check(frame.requestedMode==JoyInput.GYRO&&frame.sensitivityStep()==0,
            "mode change wins over a simultaneous sensitivity press");
    }

    private static void diagnosticsLimitOutput(){
        Rig monitor=new Rig();
        monitor.diagnostics.setMode(InputDiagnostics.MONITOR);
        monitor.output.state=GlobalMouse.State.READY;
        monitor.report(1,0,0,150,0,0,false,null);
        monitor.report(2,100,100,150,0x4000,20,false,null);
        check(monitor.output.events.stream().noneMatch(event->event.startsWith("report:")&&!event.equals("report:0:0:0")),
            "monitor mode suppresses pointer movement and button output");

        Rig mouseTest=new Rig();
        int[] bindings=ButtonBindings.defaults();
        bindings[0]=ButtonBindings.APP_LIST;
        mouseTest.dispatcher.input().setBindings(bindings);
        mouseTest.diagnostics.setMode(InputDiagnostics.MOUSE_TEST);
        mouseTest.output.state=GlobalMouse.State.READY;
        mouseTest.report(1,0,0,150,0,0,false,null);
        mouseTest.report(2,100,100,150,0x4000,20,false,null);
        check(mouseTest.output.events.contains("report:100:100:0"),"mouse test mode permits pointer output");
        check(!mouseTest.output.events.contains("appList"),"mouse test mode suppresses system actions");
    }

    private static void outputOrderIsStable(){
        Rig rig=new Rig();
        int[] bindings=ButtonBindings.defaults();
        bindings[0]=ButtonBindings.APP_LIST;
        bindings[1]=ButtonBindings.RECENTS;
        bindings[2]=ButtonBindings.QUICK_SETTINGS;
        bindings[3]=ButtonBindings.BACK;
        bindings[4]=ButtonBindings.VUP;
        bindings[ButtonBindings.COUNT+2]=ButtonBindings.NONE;
        rig.dispatcher.input().setBindings(bindings);
        rig.output.state=GlobalMouse.State.READY;
        rig.report(1,0,0,150,0,0,false,null);
        rig.output.events.clear();
        int buttons=0x4000|0x8000|0x40000|0x2000|0x1000;
        JoyInput.Frame frame=rig.report(2,10,20,150,buttons,20,false,null);
        check(frame.triggers(ButtonBindings.QUICK_SETTINGS),"Quick Settings binding survives report mapping");

        List<String> actual=new ArrayList<>(rig.output.events);
        check(actual.equals(Arrays.asList(
            "appList","recents","quickSettings","key:2","key:3",
            "log:Forwarded first optical movement","report:10:20:0")),
            "shortcut and pointer commands retain their dispatch order: "+actual);
    }

    private static int count(List<String> events,String item){
        int count=0;
        for(String event:events)if(item.equals(event))count++;
        return count;
    }

    public static void main(String[] args){
        reportGapReleasesInput();
        releaseBeforeReadyDoesNotReplayShortPress();
        heldPressKeepsOneLongActionAcrossReady();
        stoppingServiceDoesNotRearmOnWake();
        wakeKeepsCenterRequestPending();
        sensitivityAcrossWake();
        sensitivityAfterModeSwitch(false);
        sensitivityAfterModeSwitch(true);
        sensitivityGuards();
        diagnosticsLimitOutput();
        outputOrderIsStable();
        System.out.println(assertions+" mouse dispatcher assertions passed");
    }
}
