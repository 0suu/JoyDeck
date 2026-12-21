package com.suu.joydeck;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import com.suu.joydeck.InputDiagnostics.OutputTest;
import static com.suu.joydeck.JoyPacket.*;

public final class TransportTest {
    static int n;
    static void eq(Object a,Object b,String name){n++;if(!java.util.Objects.equals(a,b))throw new AssertionError(name+": "+a+" != "+b);}
    static void word(byte[] b,int i,int value){b[i]=(byte)value;b[i+1]=(byte)(value>>8);}
    private static byte[] hex(String s){
        s=s.replace(" ","");byte[] b=new byte[s.length()/2];
        for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
        return b;
    }
    static byte[] packet(int s,int x,int y,int distance,int flags){
        byte[] b=new byte[63];b[0]=(byte)s;b[1]=(byte)(s>>8);b[2]=(byte)(s>>16);
        for(int i=0;i<4;i++)b[3+i]=(byte)(flags>>(i*8));
        word(b,16,x);word(b,18,y);word(b,22,distance);
        b[10]=0x45;b[11]=0x23;b[12]=0x61;
        b[13]=0x34;b[14]=0x12;b[15]=0x71;
        word(b,54,-700);word(b,56,210);word(b,58,15500);
        return b;
    }
    static JoyPacket right(int s,int x,int y,int distance,int flags){return parse(packet(s,x,y,distance,flags),RIGHT);}
    static void await(java.util.function.BooleanSupplier f)throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(!f.getAsBoolean()&&System.nanoTime()<until) Thread.sleep(10);
        if(!f.getAsBoolean())throw new AssertionError("Timed out");
    }
    static void actionDefinitions(){
        int[] expected={
            ButtonBindings.NONE,ButtonBindings.PRIMARY,ButtonBindings.SECONDARY,
            ButtonBindings.SCROLL_UP,ButtonBindings.SCROLL_DOWN,ButtonBindings.BACK,
            ButtonBindings.APP_LIST,ButtonBindings.RECENTS,ButtonBindings.QUICK_SETTINGS,
            ButtonBindings.VUP,ButtonBindings.VDOWN,ButtonBindings.MUTE,ButtonBindings.TOGGLE_MODE,
            ButtonBindings.OPTICAL_MODE,ButtonBindings.GYRO_MODE,ButtonBindings.OFF_MODE,
            ButtonBindings.SENSITIVITY_UP,ButtonBindings.SENSITIVITY_DOWN,
            ButtonBindings.CENTER_POINTER,ButtonBindings.CENTER_VIEW,ButtonBindings.CALIBRATE
        };
        int[] actual=ButtonBindings.selectableActionIds();
        eq(java.util.Arrays.equals(actual,expected),true,"action table preserves binding picker order");
        for(int action:actual)
            eq(action<ButtonBindings.ACTION_BIT_LIMIT,true,"action ID leaves the short-press pulse bits free");
        eq(ButtonBindings.helperKey(ButtonBindings.BACK),2,"BACK maps to helper key 2");
        eq(ButtonBindings.helperKey(ButtonBindings.VUP),3,"volume up maps to helper key 3");
        eq(ButtonBindings.helperKey(ButtonBindings.VDOWN),4,"volume down maps to helper key 4");
        eq(ButtonBindings.helperKey(ButtonBindings.MUTE),5,"mute maps to helper key 5");
        eq(ButtonBindings.helperKey(ButtonBindings.APP_LIST),-1,"non-key actions have no helper key");
        eq(ButtonBindings.actionLabel(ButtonBindings.OFF_MODE,true),"オフモードへ切り替え","Japanese action label uses its stable ID");
        eq(ButtonBindings.actionLabel(ButtonBindings.OFF_MODE,false),"Switch to Off","English action label uses its stable ID");
        eq(ButtonBindings.actionLabel(3,true),"","retired action ID keeps its blank label");
        eq(ButtonBindings.clean(new int[]{3})[0],ButtonBindings.NONE,"retired action ID is not accepted in profiles");
    }
    static void protocol() throws Exception {
        eq(advertisedModel(null),0,"no advertisement");
        eq(advertisedModel(new byte[15]),0,"short advertisement");
        byte[] ad=new byte[16];ad[5]=0x66;ad[6]=0x20;
        eq(advertisedModel(ad),RIGHT,"right sync"); ad[5]=0x67;
        eq(advertisedModel(ad),LEFT,"left sync");ad[15]=1;
        eq(advertisedModel(ad),0,"bonded wake ignored");ad[15]=0;ad[5]=0x69;
        eq(advertisedModel(ad),0,"Pro unsupported");
        eq(parse(new byte[62],LEFT),null,"short");eq(parse(new byte[64],RIGHT),null,"other packet size");
        eq(parse(packet(0,0,0,0,0),0),null,"invalid device");
        JoyPacket p=right(0x785634,-12345,26678,151,0xc000|0x40000);
        eq(p.sequence,0x785634,"24-bit timestamp");eq(p.bindButtons,7,"right map");eq(p.stickX,0x234,"right x");eq(p.stickY,0x711,"right y");
        eq(p.x,-12345,"signed mouse x");eq(p.y,26678,"mouse y");eq(p.distance,151,"contact distance");
        eq(p.gyroX,-700,"gyro X");eq(p.gyroY,210,"gyro Y");eq(p.gyroZ,15500,"gyro Z");
        p=parse(packet(0,0,0,0,0xc0080000),LEFT);
        eq(p.bindButtons,7,"left map");eq(p.stickX,0x345,"left x");eq(p.stickY,0x612,"left y");
        eq(right(0,0,0,0,0xc0080000).bindButtons,0,"left bits don't trigger right");
        eq(delta(-32768,32767),1,"positive wrap");eq(delta(32767,-32768),-1,"negative wrap");
        Surface w=new Surface();
        eq(w.accept(right(0xfffffe,32765,-32766,150,0)),true,"first");eq(w.dx,0,"first baseline");
        w.accept(right(0xffffff,-32765,32767,1290,0));eq(w.dx,6,"counter wrap");eq(w.dy,-3,"negative wrapped Y");eq(w.contact,true,"surface hysteresis");
        eq(w.accept(right(0xffffff,10,20,150,0)),false,"drop repeated sequence");
        w.accept(right(0,1000,1000,3200,0));eq(w.dx,0,"lift does not jump");
        w.accept(right(1,2000,2000,1100,0));eq(w.contact,false,"requires lower threshold to acquire");
        w.accept(right(2,2500,3500,151,0));eq(w.dx,0,"setdown baseline");
        w.accept(right(3,2542,3447,152,0));eq(w.dx,42,"delta");eq(w.dy,-53,"dy");
        w.reset();eq(w.previous,null,"reset");eq(w.contact,false,"reset contact");
    }
    private static JoyPacket stickPacket(int model,int x,int y,int rawButtons){
        byte[] bytes=packet(1,0,0,0,rawButtons);
        int i=model==LEFT?10:13;
        bytes[i]=(byte)x;bytes[i+1]=(byte)((x>>>8)|(y<<4));bytes[i+2]=(byte)(y>>>4);
        return parse(bytes,model);
    }
    private static int stickReport(ButtonBindings binding,int model,int x,int y,int rawButtons){
        JoyPacket p=stickPacket(model,x,y,rawButtons);
        return binding.apply(p.bindButtons,p.stickX,p.stickY,0L);
    }
    static void defaultBindings(){
        for(int model:new int[]{LEFT,RIGHT}){
            ButtonBindings b=new ButtonBindings();
            stickReport(b,model,2048,2048,0);
            int plusOrMinus=model==LEFT?0x00010000:0x00020000;
            int homeOrCapture=model==LEFT?0x00200000:0x00100000;
            int view=stickReport(b,model,2048,2048,homeOrCapture);
            eq(ButtonBindings.triggered(view,ButtonBindings.APP_LIST),true,"default HOME or Capture opens the app list");
            int recent=stickReport(b,model,2048,2048,0x00400000);
            eq(ButtonBindings.triggered(recent,ButtonBindings.RECENTS),model==RIGHT,"default C opens recent apps on the right Joy-Con");
            int mode=stickReport(b,model,2048,2048,plusOrMinus);
            eq(ButtonBindings.requestedMode(mode,0),1,"default + or − switches optical to gyro");
            eq(ButtonBindings.requestedMode(mode,1),2,"default + or − switches gyro to off");
            eq(ButtonBindings.requestedMode(mode,2),0,"default + or − switches off to optical");
            eq(ButtonBindings.scrollDirection(stickReport(b,model,2048,3450,0)),1,"default stick up scrolls up");
            eq(ButtonBindings.scrollDirection(stickReport(b,model,2048,620,0)),-1,"default stick down scrolls down");
            eq(ButtonBindings.scrollDirection(stickReport(b,model,2048,2048,0)),0,"centered stick stops scrolling");
            int press=1<<ButtonBindings.STICK_PRESS;
            b.apply(press,100L);
            eq(ButtonBindings.triggered(b.apply(0,200L),ButtonBindings.CENTER_POINTER),true,"default short stick press centers the cursor");
            b.apply(press,300L);
            eq(ButtonBindings.triggered(b.apply(press,800L),ButtonBindings.CALIBRATE),true,"default long stick press recalibrates");
            eq(b.apply(0,850L),0,"default long press does not also center the cursor");
        }
    }
    static void stickDirections(){
        int[] old={2,1,9,0,0,0,0,0,0,0,0,0};
        int[] map=ButtonBindings.clean(old);
        eq(map.length,32,"partial profiles are filled with defaults");
        eq(map[2],9,"provided press assignment preserved");
        eq(map[ButtonBindings.STICK_UP],ButtonBindings.SCROLL_UP,"missing up direction uses new default");
        eq(map[ButtonBindings.STICK_DOWN],ButtonBindings.SCROLL_DOWN,"missing down direction uses new default");
        eq(map[ButtonBindings.STICK_LEFT],ButtonBindings.NONE,"missing left direction stays unassigned");
        eq(map[ButtonBindings.STICK_RIGHT],ButtonBindings.NONE,"missing right direction stays unassigned");
        map[ButtonBindings.COUNT+ButtonBindings.STICK_PRESS]=ButtonBindings.NONE;
        map[ButtonBindings.STICK_UP]=ButtonBindings.APP_LIST;
        map[ButtonBindings.STICK_DOWN]=ButtonBindings.BACK;
        map[ButtonBindings.STICK_LEFT]=ButtonBindings.PRIMARY;
        map[ButtonBindings.STICK_RIGHT]=ButtonBindings.OPTICAL_MODE;
        for(int model:new int[]{LEFT,RIGHT}){
            ButtonBindings b=new ButtonBindings();
            eq(b.set(map),true,"map directions");
            eq(stickReport(b,model,2048,3450,0),0,"held at connect does not fire");
            eq(stickReport(b,model,2048,2048,0),0,"centering arms direction");
            eq(stickReport(b,model,2620,2070,0),0,"small movement ignored");
            eq(stickReport(b,model,3410,3440,0),0,"neutral diagonal does not double fire");
            eq(ButtonBindings.triggered(stickReport(b,model,2100,3440,0),ButtonBindings.APP_LIST),true,"up");
            eq(stickReport(b,model,2048,3140,0),0,"held direction does not repeat");
            eq(stickReport(b,model,2048,2780,0),0,"sticky near threshold");
            eq(stickReport(b,model,2048,3130,0),0,"small edge movement cannot refire");
            eq(stickReport(b,model,2048,2048,0),0,"releases at center");
            eq(ButtonBindings.triggered(stickReport(b,model,2048,3420,0),ButtonBindings.APP_LIST),true,"second up");
            eq(ButtonBindings.triggered(stickReport(b,model,2070,620,0),ButtonBindings.BACK),true,"down");
            int press=model==LEFT?0x00080000:0x00040000;
            int both=stickReport(b,model,650,2048,press);
            eq(both&3,ButtonBindings.PRIMARY,"left holds mouse");
            eq(ButtonBindings.triggered(both,ButtonBindings.CENTER_POINTER),true,"press independent of direction");
            eq(stickReport(b,model,720,2048,0)&3,ButtonBindings.PRIMARY,"left remains held");
            eq(stickReport(b,model,2048,2048,0)&3,0,"left releases");
            eq(ButtonBindings.requestedMode(stickReport(b,model,3650,2070,0),1),0,"right can switch mode");
            b.reset();
            eq(stickReport(b,model,3650,2070,0),0,"reset will not re-fire held direction");
        }
    }
    static void toggleBinding(){
        int[] map=ButtonBindings.defaults();
        map[7]=ButtonBindings.TOGGLE_MODE;map[8]=ButtonBindings.OPTICAL_MODE;map[9]=ButtonBindings.GYRO_MODE;
        map[6]=ButtonBindings.OFF_MODE;
        map[ButtonBindings.COUNT+4]=ButtonBindings.OFF_MODE;
        map[10]=ButtonBindings.CENTER_VIEW;map[11]=127;map[ButtonBindings.STICK_UP]=ButtonBindings.RECENTS;
        ButtonBindings b=new ButtonBindings();
        eq(b.set(map),true,"new toggle persists");
        eq(ButtonBindings.clean(map)[11],ButtonBindings.NONE,"unknown actions do not become toggles");
        eq(b.apply(0,0L),0,"arm from neutral");
        int view=b.apply(1<<10,0L);
        eq(ButtonBindings.triggered(view,ButtonBindings.CENTER_VIEW),true,"view reset survives profile cleaning");
        eq(ButtonBindings.tapButtons(view),0,"view reset does not alias mouse tap bits");
        eq(ButtonBindings.tapScroll(view),0,"view reset does not alias scroll tap bits");
        int recent=b.apply(1<<ButtonBindings.STICK_UP,0L);
        eq(ButtonBindings.triggered(recent,ButtonBindings.RECENTS),true,"recent apps survives profile cleaning");
        eq(ButtonBindings.triggered(recent,ButtonBindings.APP_LIST),false,"recent apps does not open the launcher");
        eq(b.apply(1<<ButtonBindings.STICK_UP,0L),0,"holding a recent apps binding does not repeat");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply(1<<7,0L),0),1,"first press switches optical to gyro");
        eq(ButtonBindings.requestedMode(b.apply(1<<7,0L),1),-1,"held toggle does not fire twice");
        b.reset();
        eq(ButtonBindings.requestedMode(b.apply(1<<7,0L),1),-1,"mode rearm does not repeat held button");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply(1<<7,0L),1),2,"another press switches gyro to off");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply(1<<7,0L),2),0,"the next press switches off to optical");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply((1<<7)|(1<<8),0L),0),0,"explicit optical beats same-report toggle");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply((1<<8)|(1<<9),0L),0),-1,"conflicting direct commands do not switch");
        b.apply(0,0L);
        int off=b.apply((1<<6)|(1<<7),0L);
        eq(ButtonBindings.requestedMode(off,0),2,"direct off takes priority over the cycle");
        eq(ButtonBindings.tapButtons(off),0,"off is separate from a click pulse");
        eq(ButtonBindings.tapScroll(off),0,"off is separate from a scroll pulse");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply((1<<6)|(1<<9),0L),0),-1,"off and gyro together do not switch");
        b.apply(0,0L);
        eq(ButtonBindings.requestedMode(b.apply(1<<4,100L),1),-1,"long press for off waits for the threshold");
        eq(ButtonBindings.requestedMode(b.apply(1<<4,600L),1),2,"long press can select off directly");
        eq(ButtonBindings.requestedMode(b.apply(1<<4,700L),2),-1,"holding the off key does not repeat");
    }
    static void quickSettingsBindings(){
        int[] map=ButtonBindings.defaults();
        int button=3, bit=1<<button;
        map[button]=ButtonBindings.QUICK_SETTINGS;
        map[ButtonBindings.COUNT+button]=ButtonBindings.QUICK_SETTINGS;
        ButtonBindings b=new ButtonBindings();
        eq(b.set(map),true,"Quick Settings can be assigned to both gestures");
        b.apply(0,0L);b.apply(bit,100L);
        int keys=b.apply(0,200L);
        eq(ButtonBindings.triggered(keys,ButtonBindings.QUICK_SETTINGS),true,"short press opens Quick Settings");
        b.apply(bit,300L);
        int keyboard=b.apply(bit,800L);
        eq(ButtonBindings.triggered(keyboard,ButtonBindings.QUICK_SETTINGS),true,"long press opens Quick Settings");
        eq(ButtonBindings.tapButtons(keys|keyboard),0,"Quick Settings does not click the mouse");
        eq(ButtonBindings.tapScroll(keys|keyboard),0,"Quick Settings does not scroll the mouse");
        eq(b.apply(0,900L),0,"long press does not repeat on release");
    }
    static void holdBinding(){
        int i=ButtonBindings.STICK_PRESS,bit=1<<i;
        int[] base=ButtonBindings.defaults();
        eq(base[i],ButtonBindings.CENTER_POINTER,"stock short stick press centers the cursor");
        eq(base[ButtonBindings.COUNT+i],ButtonBindings.CALIBRATE,"stock stick hold calibrates");
        ButtonBindings b=new ButtonBindings();
        base[i]=ButtonBindings.PRIMARY;base[1]=ButtonBindings.BACK;
        b.set(base);b.apply(0,0L);
        eq(b.apply(bit,100L),0,"do not click while deciding the gesture");
        eq(b.apply(bit,599L),0,"not yet a long press");
        eq(ButtonBindings.tapButtons(b.apply(0,599L)),ButtonBindings.PRIMARY,"short taps only on release");
        eq(b.apply(0,600L),0,"no duplicate short pulse");
        b.apply(bit,1000L);
        eq(ButtonBindings.triggered(b.apply(bit,1500L),ButtonBindings.CALIBRATE),true,"long fires exactly at threshold");
        eq(b.apply(bit,1600L),0,"long shortcut does not repeat");
        eq(b.apply(0,1610L),0,"long does not also activate short on release");
        b.apply(bit,2000L);
        eq(ButtonBindings.triggered(b.apply(0,2501L),ButtonBindings.CALIBRATE),true,"release just over threshold still counts as long");
        eq(ButtonBindings.triggered(b.apply(2,2510L),ButtonBindings.BACK),true,"short-only stays immediate");
        b.reset();b.resumeHeld(bit|1,3000L);
        eq(b.apply(bit|1,3100L),0,"mouse wake with held buttons cannot click");
        eq(ButtonBindings.triggered(b.apply(bit|1,3500L),ButtonBindings.CALIBRATE),true,"deliberate long survives wake handshake");
        eq(b.apply(0,3520L),0,"wake never emits a release tap");
        b.reset();b.resumeHeld(bit,4000L);
        eq(b.apply(0,4150L),0,"short wake gesture swallowed");
        b.apply(bit,4200L);b.reset();
        eq(b.apply(bit,5000L),0,"interrupted press cannot activate after transport reset");
        b.apply(0,5100L);
        base[ButtonBindings.COUNT+i]=ButtonBindings.SECONDARY;base[i]=ButtonBindings.SCROLL_UP;
        b.set(base);b.apply(0,6000L);b.apply(bit,6100L);
        eq(b.apply(bit,6600L)&3,ButtonBindings.SECONDARY,"long click starts a drag");
        eq(b.apply(bit,6700L)&3,ButtonBindings.SECONDARY,"long drag stays held");
        eq(b.apply(0,6800L)&3,0,"long drag releases");
        b.apply(bit,7000L);
        eq(ButtonBindings.tapScroll(b.apply(0,7100L)),1,"short scroll sends a single tick");
        base[ButtonBindings.COUNT+ButtonBindings.STICK_DOWN]=ButtonBindings.APP_LIST;
        b.set(base);b.apply(0,2048,2048,8000L);
        eq(b.apply(0,2048,500,8050L),0,"direction can begin hold without a short action");
        eq(ButtonBindings.triggered(b.apply(0,2048,500,8550L),ButtonBindings.APP_LIST),true,"four-way hold works");
    }
    static void hapticReports(){
        byte[] on=JoyHaptics.frame(31,true),off=JoyHaptics.frame(32,false);
        eq(java.util.Arrays.equals(JoyHaptics.playerLeds(1),hex("09 91 01 07 00 08 00 00 01 00 00 00 00 00 00 00")),true,"P1 one solid LED");
        eq(java.util.Arrays.equals(JoyHaptics.playerLeds(2),hex("09 91 01 07 00 08 00 00 03 00 00 00 00 00 00 00")),true,"P2 two solid LEDs");
        eq(java.util.Arrays.equals(JoyHaptics.disableLedFlashing(),hex("09 91 01 08 00 08 00 00 00 00 00 00 00 00 00 00")),true,"disable flash explicitly");
        try {JoyHaptics.playerLeds(0);throw new AssertionError("invalid player accepted");}
        catch(IllegalArgumentException expected){n++;}
        eq(on.length,17,"BLE vibration length");
        eq(on[0],(byte)0,"BLE report ID");
        eq(on[1],(byte)0x5f,"sequence upper bound");
        eq(off[1],(byte)0x50,"sequence modulo 16");
        for(int i=2;i<17;i+=5){
            int hi=(on[i+1]&255)>>>2|((on[i+2]&15)<<6);
            int lo=((on[i+3]&255)>>>6)|((on[i+4]&255)<<2);
            eq(hi,110,"conservative high amplitude");
            eq(lo,70,"conservative low amplitude");
            eq((off[i+1]&255)>>>2|((off[i+2]&15)<<6),0,"stop cancels high amplitude");
            eq(((off[i+3]&255)>>>6)|((off[i+4]&255)<<2),0,"stop cancels low amplitude");
        }
    }
    static void reconnectPolicy(){
        ReconnectBudget budget=new ReconnectBudget();
        eq(budget.recover(0),true,"first recovery");
        eq(budget.recover(1000),true,"second recovery");
        eq(budget.recover(2000),true,"third recovery");
        eq(budget.recover(3000),false,"rapidly flapping links are bounded");
        eq(budget.recover(60000),true,"new recovery once the oldest expires");
        String address="01:23:45:67:89:AB";
        RememberedJoyCon profile=RememberedJoyCon.of(address,RIGHT,RememberedJoyCon.UNKNOWN);
        byte[] sync=hex("01 00 03 7e 05 66 20 00 01 00 00 00 00 00 00 00 0f");
        byte[] wake=hex("01 00 03 7e 05 66 20 00 01 00 09 a7 9a 55 e2 98 0f");
        eq(profile.matches(address,advertisedModel(wake)),false,"ordinary wake from the saved controller keeps the scan open");
        eq(profile.matches(address,advertisedModel(null)),false,"missing metadata cannot consume a reconnect attempt");
        eq(profile.matches("01:23:45:67:89:AC",advertisedModel(sync)),false,"a different right Joy-Con in SYNC is ignored");
        eq(profile.matches(address,advertisedModel(sync)),true,"SYNC from the saved controller after ordinary wake is accepted");
        sync[5]=0x67;
        eq(profile.matches(address,advertisedModel(sync)),false,"a different variant is rejected even at the same address");
    }
    static void inputSilence(){
        InputSilence quiet=new InputSilence();
        long deadline=InputSilence.DISCONNECT_MS;
        eq(quiet.releaseDue(700),false,"not armed before first input");
        quiet.accepted(0,0);
        eq(quiet.releaseDue(499),false,"brief radio jitter does not release");
        eq(quiet.releaseDue(500),true,"release held input before disconnect");
        eq(quiet.releaseDue(800),false,"release only once per gap");
        eq(quiet.linkExpired(deadline-1),false,"keep connection while awaiting resumed input");
        eq(quiet.linkExpired(deadline),true,"disconnect at the service watchdog deadline");
        quiet.accepted(deadline+100,deadline+100);
        eq(quiet.linkExpired(deadline+100),false,"new report restarts watchdog");
        eq(quiet.releaseDue(deadline+600),true,"next gap can release again");
        quiet.clear();
        eq(quiet.linkExpired(90_000),false,"disconnect clears watchdog");
        quiet.accepted(100,100);
        eq(quiet.releaseDue(30_000),true,"wake neutralizes stale held buttons");
        eq(quiet.linkExpired(110),false,"host sleep alone does not discard BLE");
        eq(quiet.linkExpired(100+deadline),true,"awake report loss still recovers");
    }
    static void inputMapping(){
        JoyInput input=new JoyInput();
        JoyPacket first=right(0,30,-30,150,0);
        eq(input.accept(first),true,"first report sets the optical baseline");
        eq(input.map(first,0,true,false).dx,0,"no jump from the first report");
        JoyPacket movement=right(1,36,-32,150,0x4000);
        eq(input.accept(movement),true,"new movement report");
        JoyInput.Frame frame=input.map(movement,20,true,false);
        eq(frame.dx,6,"raw packet becomes horizontal movement");
        eq(frame.dy,-2,"raw packet becomes vertical movement");
        eq(frame.mouseButtons(),ButtonBindings.PRIMARY,"R becomes a left click");
        eq(input.accept(movement),false,"duplicate movement is filtered");
        input.neutralize();
        JoyPacket held=right(2,80,-40,150,0x4000);
        input.accept(held);
        frame=input.map(held,800,true,false);
        eq(frame.dx,0,"a report gap resets the baseline");
        eq(frame.mouseButtons(),0,"a held click cannot resume after a gap");
        JoyPacket released=right(3,80,-40,150,0);
        input.accept(released);
        input.map(released,820,true,false);
        JoyPacket toggle=right(4,80,-40,150,0x20000);
        input.accept(toggle);
        frame=input.map(toggle,840,true,false);
        eq(frame.requestedMode,1,"controller shortcut selects gyro mode");
        input.setMode(frame.requestedMode);
        JoyPacket vibrating=right(5,82,-41,150,0x4000);
        input.accept(vibrating);
        frame=input.map(vibrating,860,true,true);
        eq(frame.dx,0,"feedback vibration cannot move the gyro pointer");
        eq(frame.mouseButtons(),0,"gyro clicks wait for calibration");
        JoyPacket home=right(6,83,-41,150,0x00100000);
        input.accept(home);
        eq(input.map(home,880,false,false).triggers(ButtonBindings.APP_LIST),false,
            "input test suppresses system shortcuts");
    }
    static void gyroRecalibration(){
        JoyInput input=new JoyInput();
        input.setMode(JoyInput.GYRO);
        byte[] report=packet(1,0,0,150,0);
        report[13]=0;report[14]=8;report[15]=(byte)128;
        word(report,54,-24);word(report,58,36);
        JoyPacket neutral=parse(report,RIGHT);
        eq(input.restoreGyroCalibration(null),false,"missing offsets use the existing calibration path");
        eq(input.map(neutral,100,true,false).pointerReady,false,"a first sample alone cannot calibrate");
        eq(input.restoreGyroCalibration(AirMouse.Calibration.of(-36,24)),true,"saved offsets are ready immediately");
        JoyInput.Frame restored=input.map(neutral,120,true,false);
        eq(restored.pointerReady,true,"restored offsets skip the stationary wait");
        eq(restored.dx,0,"first report after restore has no carried movement");
        word(report,5,4); // Right stick press occupies bit 18 of the button field.
        JoyPacket pressed=parse(report,RIGHT);
        input.map(pressed,200,true,false);
        JoyInput.Frame held=input.map(pressed,700,true,false);
        eq(held.calibrate,true,"long stick press discards the active offsets");
        eq(held.pointerReady,false,"manual recalibration waits for stationary samples");
        eq(input.gyroCalibration(),null,"partial recalibration cannot overwrite stored offsets");
        for(int i=1;i<=33;i++)input.map(neutral,700+20L*i,true,false);
        eq(input.gyroCalibration().x,-36.0,"completed recalibration exposes the new horizontal offset");
        eq(input.gyroCalibration().y,24.0,"completed recalibration exposes the new vertical offset");
        eq(input.setAxes(1),true,"changing layout invalidates active offsets");
        eq(input.gyroCalibration(),null,"the active calibration cannot follow a different layout");
    }
    private static JoyInput.Frame movingReport(JoyInput input,int sequence,int buttons){
        JoyPacket report=right(sequence,sequence*40,-sequence*20,150,buttons);
        input.accept(report);
        return input.map(report,sequence*20L,true,false);
    }
    static void sensitivityBindings(){
        JoyInput input=new JoyInput();
        int[] map=ButtonBindings.defaults();
        map[3]=ButtonBindings.SENSITIVITY_UP;
        map[4]=ButtonBindings.SENSITIVITY_DOWN;
        input.setBindings(map);
        movingReport(input,0,0);
        eq(movingReport(input,1,0x2000).sensitivityStep(),20,"increase on press");
        eq(movingReport(input,2,0x2000).sensitivityStep(),0,"holding does not repeat");
        movingReport(input,3,0);
        eq(movingReport(input,4,0x2000).sensitivityStep(),20,"another press increases again");
        movingReport(input,5,0);
        eq(movingReport(input,6,0x3000).sensitivityStep(),0,"opposite steps cancel");
        movingReport(input,7,0);
        eq(input.map(right(8,0,0,150,0x1000),160,false,false).sensitivityStep(),0,"input test suppresses changes");
        movingReport(input,9,0);
        eq(movingReport(input,10,0x1000).sensitivityStep(),-20,"decrease on press");
        map[ButtonBindings.COUNT+3]=ButtonBindings.SENSITIVITY_DOWN;
        input.setBindings(map);
        movingReport(input,11,0);
        eq(movingReport(input,12,0x2000).sensitivityStep(),0,"wait for short or long press");
        eq(movingReport(input,38,0x2000).sensitivityStep(),-20,"long press decreases once");
        eq(movingReport(input,39,0x2000).sensitivityStep(),0,"no long press repeat");
        eq(movingReport(input,40,0).sensitivityStep(),0,"release does not also increase");
        movingReport(input,41,0x2000);
        eq(movingReport(input,42,0).sensitivityStep(),20,"short press increases on release");
        map[4]=ButtonBindings.SENSITIVITY_UP;
        input.setBindings(map);
        movingReport(input,43,0);
        movingReport(input,44,0x2000);
        eq(movingReport(input,45,0x1000).sensitivityStep(),40,"release and press count independently");
        eq(movingReport(input,46,0x1000).sensitivityStep(),0,"no repeat after combined steps");
        movingReport(input,47,0);
        movingReport(input,48,0x2000);
        input.neutralize();
        eq(movingReport(input,49,0).sensitivityStep(),0,"an input gap drops pending short presses");
        movingReport(input,50,0x2000);
        input.setBindings(ButtonBindings.defaults());
        eq(movingReport(input,51,0).sensitivityStep(),0,"remapping drops pending short presses");
        eq(movingReport(input,52,0x1000).sensitivityStep(),0,"removing all sensitivity bindings disables adjustment");
        map[3]=ButtonBindings.NONE;
        map[4]=ButtonBindings.NONE;
        input.setBindings(map);
        movingReport(input,53,0);
        movingReport(input,54,0x2000);
        eq(movingReport(input,80,0x2000).sensitivityStep(),-20,"a hold-only binding enables sensitivity again");
    }
    static void offMode(){
        JoyInput input=new JoyInput();
        int[] map=ButtonBindings.defaults();
        map[3]=ButtonBindings.OFF_MODE;
        map[4]=ButtonBindings.SCROLL_DOWN;
        input.setBindings(map);
        movingReport(input,0,0);
        eq(movingReport(input,1,0).dx,40,"optical movement before turning off");
        JoyInput.Frame selectOff=movingReport(input,2,0x2000); // right SL
        eq(selectOff.requestedMode,JoyInput.OFF,"button selects off while optical is active");
        input.setMode(selectOff.requestedMode);
        movingReport(input,3,0);
        JoyInput.Frame idle=movingReport(input,4,0);
        eq(idle.dx,0,"off discards horizontal movement");
        eq(idle.dy,0,"off discards vertical movement");
        eq(idle.gyroMotion||idle.deliberate,false,"optical and gyro motion cannot wake the pointer in off");
        JoyInput.Frame click=movingReport(input,5,0x4000);
        eq(click.mouseButtons(),ButtonBindings.PRIMARY,"off keeps primary click");
        eq(movingReport(input,6,0).mouseButtons(),0,"off releases click");
        JoyInput.Frame scroll=movingReport(input,7,0x1000); // right SR
        eq(input.scroll(scroll,140),-1,"off keeps assigned scrolling");
        eq(movingReport(input,8,0x00100000).triggers(ButtonBindings.APP_LIST),true,"off keeps system shortcuts");
        JoyInput.Frame cycle=movingReport(input,9,0x00020000);
        eq(cycle.requestedMode,JoyInput.OPTICAL,"the controller can leave off without reconnecting");
        input.setMode(cycle.requestedMode);
        eq(movingReport(input,10,0).dx,0,"return to optical starts with a fresh baseline");
        eq(movingReport(input,11,0).dx,40,"optical resumes on the same input stream");
    }
    static void outputRetry(){
        class Output {
            int credentialReads,preparations;
            boolean credential=true,busy;
            boolean connect(){credentialReads++;return credential;}
            boolean prepare(){preparations++;return !busy;}
        }
        Output output=new Output();
        MouseOutputRetry retry=new MouseOutputRetry(output::connect,output::prepare);
        GlobalMouse.State failed=GlobalMouse.State.FAILED;
        retry.check(0,GlobalMouse.State.OFF,false);
        retry.check(100,failed,false);
        eq(output.credentialReads,1,"no credential reads during socket backoff");
        retry.check(500,failed,false);
        retry.check(1499,failed,false);
        eq(output.credentialReads,2,"second socket backoff");
        retry.check(1500,failed,false);
        output.busy=true;
        retry.check(3500,failed,false);
        eq(output.preparations,1,"prepare after three socket attempts");
        output.busy=false;
        retry.check(3700,failed,false);
        eq(output.preparations,2,"a busy preparation does not consume the budget");
        for(int t=3900;t<7000;t+=200)retry.check(t,failed,false);
        eq(output.credentialReads,3,"exhausted watchdog does not read credentials");
        eq(output.preparations,2,"exhausted watchdog does not check setup again");
        retry.check(7000,GlobalMouse.State.READY,false);
        retry.check(7010,failed,false);
        eq(output.credentialReads,3,"brief READY does not refill retry budget");
        retry.check(9000,GlobalMouse.State.READY,false);
        retry.check(19_000,GlobalMouse.State.READY,false);
        retry.check(19_010,failed,false);
        eq(output.credentialReads,4,"stable ready output refills retry budget");

        retry.reset();
        output.credential=false;
        retry.check(20_000,GlobalMouse.State.OFF,false);
        retry.check(20_200,failed,false);
        eq(output.credentialReads,5,"a missing credential is checked once");
        eq(output.preparations,3,"missing credentials go straight to setup");
        output.credential=true;
        retry.bridgeAvailable(21_000);
        retry.check(21_100,GlobalMouse.State.STARTING,false);
        retry.check(21_500,failed,false);
        retry.check(22_500,failed,false);
        retry.check(24_500,failed,false);
        eq(output.credentialReads,8,"published credential gets bounded socket retries");
        eq(output.preparations,3,"publishing a credential cannot loop back into preparation");
        retry.retryNow(25_000,failed,true);
        eq(output.credentialReads,8,"manual retry waits for in-flight setup");
        retry.check(25_200,failed,false);
        eq(output.credentialReads,9,"manual retry resumes when setup finishes");
    }
    static void diagnostics(){
        InputDiagnostics d=new InputDiagnostics();
        JoyPacket p=stickPacket(RIGHT,2048,2048,0x4000);
        eq(d.permitsMouse(),true,"normal mouse untouched");
        eq(d.permitsSystemActions(),true,"normal system keys untouched");
        d.observe(p,RIGHT,-4,5,true,100);
        eq(d.sample(100).present,false,"no diagnostic capture outside page");
        eq(d.setMode(InputDiagnostics.MONITOR),true,"enter raw-only monitor");
        eq(d.permitsMouse(),false,"monitor suppresses mouse");
        eq(d.permitsSystemActions(),false,"monitor suppresses system actions");
        d.observe(p,RIGHT,-4,5,true,100);
        eq(d.history().length,0,"button already held on entry is not a press");
        d.observe(stickPacket(RIGHT,2048,2048,0),RIGHT,0,0,false,110);
        InputDiagnostics.Sample raw=d.sample(150);
        eq(raw.samples,2,"raw report count");
        eq(raw.held,0,"currently released");
        eq(raw.age,40L,"age from most recent accepted report");
        eq(raw.contact,false,"updated optical context");
        int[] rawButtons={0x800,0x800,0x800,0x800,0x400,0x400,0x800,0x200,0x100};
        int[] slots={8,8,8,8,5,5,8,7,6};
        long t=150;
        for(int bits:rawButtons){
            JoyPacket down=stickPacket(RIGHT,2048,2048,bits);
            d.observe(down,RIGHT,0,0,false,t++);
            long revision=d.revision();
            d.observe(down,RIGHT,0,0,false,t++);
            eq(d.revision(),revision,"held button does not duplicate event");
            d.observe(stickPacket(RIGHT,2048,2048,0),RIGHT,0,0,false,t++);
        }
        eq(d.history().length,9,"rapid presses all survive until rendering");
        for(int i=0;i<9;i++){
            eq(d.history()[i].slot,slots[8-i],"AAAABBAXY newest first");
            eq(d.history()[i].number,(long)(9-i),"repeated button identities remain distinct");
        }
        d.setMode(InputDiagnostics.MOUSE_TEST);
        eq(d.permitsMouse(),true,"explicit mouse test enables mouse only");
        eq(d.permitsSystemActions(),false,"key and mode dispatch stay disabled");
        eq(d.history().length,9,"switching test stage preserves raw history");
        int[][] movement={{2048,700,ButtonBindings.STICK_DOWN},{2048,3450,ButtonBindings.STICK_UP},
                          {700,2048,ButtonBindings.STICK_LEFT},{3450,2048,ButtonBindings.STICK_RIGHT}};
        for(int[] m:movement){
            JoyPacket direction=stickPacket(RIGHT,m[0],m[1],0);
            d.observe(direction,RIGHT,0,0,false,t++);
            eq(d.history()[0].slot,m[2],"stick direction logs even when unbound");
            long revision=d.revision();
            d.observe(direction,RIGHT,0,0,false,t++);
            eq(d.revision(),revision,"held direction does not duplicate event");
        }
        d.observe(stickPacket(RIGHT,3450,2048,0x40000),RIGHT,0,0,false,t++);
        eq(d.history()[0].slot,ButtonBindings.STICK_PRESS,"stick push distinct from held direction");
        eq(d.history().length,9,"bounded history");
        eq(d.history()[8].number,6L,"oldest entries drop first");
        long revision=d.revision();
        d.observe(stickPacket(RIGHT,3450,2048,0x40000),RIGHT,0,0,false,t+500);
        eq(d.revision(),revision,"gap does not revive held press or deflection");
        d.observe(stickPacket(LEFT,2048,2048,0x01000000),LEFT,0,0,false,t+501);
        eq(d.revision(),revision,"switching sides does not fabricate an input");
        d.observe(stickPacket(LEFT,2048,2048,0),LEFT,0,0,false,t+502);
        d.observe(stickPacket(LEFT,2048,2048,0x08000000|0x02000000),LEFT,0,0,false,t+503);
        eq(d.history()[0].model,LEFT,"event retains the original controller side");
        eq(d.history()[0].slot,7,"batch retains second simultaneous button");
        eq(d.history()[1].slot,6,"batch retains first simultaneous button");
        d.setMode(InputDiagnostics.OFF);
        eq(d.sample(t+510).present,false,"leaving the page clears collected telemetry");
        eq(d.history().length,0,"leaving the page clears timeline");
        eq(d.permitsSystemActions(),true,"normal input resumes outside diagnostics");

        OutputTest stopped=OutputTest.STOPPED;
        OutputTest starting=OutputTest.STARTING;
        OutputTest running=OutputTest.RUNNING;
        JoyLinkState ready=JoyLinkState.READY;
        eq(OutputTest.start(JoyLinkState.IDLE,GlobalMouse.State.READY,false),stopped,"no test without Joy-Con");
        eq(OutputTest.start(ready,GlobalMouse.State.OFF,false),stopped,"no test without cursor output");
        eq(OutputTest.start(ready,GlobalMouse.State.STARTING,false),stopped,"wait for unrequested output startup");
        eq(OutputTest.start(ready,GlobalMouse.State.READY,false),running,"start with both connections");
        eq(OutputTest.start(ready,GlobalMouse.State.OFF,true),starting,"explicit start can wake intentionally paused output");
        eq(starting.update(ready,GlobalMouse.State.STARTING),starting,"wait for requested output startup");
        eq(starting.update(ready,GlobalMouse.State.READY),running,"measure once requested output is ready");
        eq(starting.update(ready,GlobalMouse.State.FAILED),stopped,"failed startup cancels the test");
        eq(running.update(JoyLinkState.LOST,GlobalMouse.State.READY),stopped,"Joy-Con loss cancels the test");
        eq(running.update(ready,GlobalMouse.State.STARTING),stopped,"running output stops on reconnection");
        eq(stopped.update(ready,GlobalMouse.State.READY),stopped,"restoring connections does not start the test");
    }
    static void handIdle(){
        HandIdlePolicy h=new HandIdlePolicy();h.reset(100);
        eq(h.sample(6099,true,true,true,true,false,0,0,false),HandIdlePolicy.NONE,"grace before desk pause");
        eq(h.sample(6100,true,true,true,true,false,0,0,false),HandIdlePolicy.PAUSE,"six idle seconds releases mouse");
        eq(h.paused(),true,"paused flag");
        eq(h.sample(6130,true,true,true,false,false,1,0,false),HandIdlePolicy.NONE,"small oscillation alone is not wake");
        eq(h.sample(6160,true,true,true,false,false,-1,0,false),HandIdlePolicy.NONE,"surface jitter cancels");
        eq(h.sample(6200,true,true,true,false,false,2,0,false),HandIdlePolicy.NONE,"small intentional motion accumulates");
        eq(h.sample(6230,true,true,true,false,false,3,0,false),HandIdlePolicy.WAKE,"intentional optical movement resumes mouse");
        eq(h.paused(),false,"wake clears suspended state");
        eq(h.sample(12230,true,true,true,true,true,0,0,false),HandIdlePolicy.NONE,"held button or active action never sleeps");
        eq(h.sample(18230,true,true,true,true,false,0,0,false),HandIdlePolicy.PAUSE,"can sleep again after release");
        eq(h.sample(18260,true,true,true,false,false,0,0,true),HandIdlePolicy.NONE,"single sharp gyro sample does not wake");
        eq(h.sample(18291,true,true,true,false,false,0,0,true),HandIdlePolicy.WAKE,"two gyro samples resume output");
        eq(h.sample(25000,true,false,true,true,false,0,0,false),HandIdlePolicy.NONE,"explicit mouse test cannot sleep");
        eq(h.sample(31000,true,true,true,true,false,0,0,false),HandIdlePolicy.PAUSE,"enter sleep after diagnostic leaves");
        eq(h.sample(31001,true,false,false,false,true,0,0,false),HandIdlePolicy.NONE,"passive monitor never revives pointer");
        eq(h.sample(31002,false,true,true,false,false,0,0,false),HandIdlePolicy.WAKE,"disable automatic pause restores output");
        eq(h.sample(40000,false,true,true,true,false,0,0,false),HandIdlePolicy.NONE,"off stays continuously connected");
        eq(h.sample(49000,true,true,true,false,false,0,0,false),HandIdlePolicy.NONE,"failed output not labelled a hand pause");
        h.reset(49500);
        eq(h.sample(55000,true,true,true,true,false,0,0,false),HandIdlePolicy.NONE,"new BLE connection gets fresh grace");
    }
    static void global() throws Exception {
        GlobalMouse sink=new GlobalMouse();
        sink.configure("");eq(sink.outputState(),GlobalMouse.State.FAILED,"invalid token");
        try(ServerSocket ss=new ServerSocket()){
            ss.setReuseAddress(true);ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),GlobalMouse.PORT));ss.setSoTimeout(4000);
            String token="dcb5463a839caf8f43567aa22206d866";
            sink.tune(JoyInput.OPTICAL,.5f,false);
            sink.configure(token);
            try(Socket sock=ss.accept()){
                sock.setSoTimeout(3000);
                var in=new DataInputStream(sock.getInputStream());var out=sock.getOutputStream();
                byte[] t=new byte[32];in.readFully(t);eq(new String(t,StandardCharsets.US_ASCII),token,"exact token");
                out.write(GlobalMouse.Wire.HELLO);out.flush();await(()->sink.outputState()==GlobalMouse.State.READY);
                sink.report(10,20,1); // ignored: release must arm output
                sink.report(2,-4,0);
                eq(in.readUnsignedByte(),1,"motion frame");eq(in.readShort(),(short)-1,"invert and gain");
                eq(in.readShort(),(short)-2,"signed Y");eq(in.readUnsignedByte(),0,"no held click");
                sink.report(0,0,7);
                eq(in.readUnsignedByte(),1,"button frame");eq(in.readShort(),(short)0,"x");eq(in.readShort(),(short)0,"y");
                eq(in.readUnsignedByte(),3,"only mouse button bits");
                eq(in.readUnsignedByte(),0,"idle heartbeat"); // Close while the client is waiting, before sending a reply.
                sink.close();
                eq(in.read(),-1,"disabled socket closes");
            }
        }
        eq(sink.outputState(),GlobalMouse.State.OFF,"disabled");
    }
    static void rememberedJoyCon(){
        String address="01:23:45:67:89:AB";
        RememberedJoyCon saved=RememberedJoyCon.of(address,RIGHT,RememberedJoyCon.RANDOM);
        eq(saved!=null,true,"right side remembered");
        RememberedJoyCon restored=RememberedJoyCon.parse(saved.encode());
        eq(restored.address,address,"exact address retained");
        eq(restored.variant,RIGHT,"variant retained");
        eq(restored.addressType,RememberedJoyCon.RANDOM,"LE type retained");
        eq(restored.matches(address,RIGHT),true,"same device eligible");
        eq(restored.matches(address,LEFT),false,"wrong variant cannot reconnect");
        eq(restored.matches("01:23:45:67:89:AC",RIGHT),false,"same model at different address cannot reconnect");
        eq(RememberedJoyCon.of(address,0,0),null,"unsupported model is not saved");
        eq(RememberedJoyCon.of("00:00:00:00:00:00",LEFT,0),null,"invalid null address rejected");
        eq(RememberedJoyCon.of("not an address",RIGHT,0),null,"invalid address rejected");
        eq(RememberedJoyCon.parse(null),null,"no saved controller");
        eq(RememberedJoyCon.parse(address+"/broken/0"),null,"corrupt preferences rejected");
        eq(RememberedJoyCon.parse(address+"/8295"),null,"incomplete preferences rejected");
        eq(RememberedJoyCon.of(address,LEFT,65535).addressType,RememberedJoyCon.UNKNOWN,"older API or unknown LE type remains unknown");
    }
    public static void main(String[] args)throws Exception{
        protocol();rememberedJoyCon();actionDefinitions();defaultBindings();stickDirections();toggleBinding();quickSettingsBindings();holdBinding();hapticReports();reconnectPolicy();inputSilence();inputMapping();gyroRecalibration();sensitivityBindings();offMode();outputRetry();diagnostics();handIdle();if(args.length==0||!args[0].equals("--packet-only"))global();
        System.out.println(n+" transport assertions passed");
    }
}
