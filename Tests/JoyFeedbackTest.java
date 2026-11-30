package com.suu.joydeck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

public final class JoyFeedbackTest {
    private static int assertions;

    private static void check(boolean condition,String name) {
        if(!condition)throw new AssertionError(name);
        assertions++;
    }

    private static final class Task implements Comparable<Task> {
        final long at,order;
        final Runnable action;
        Task(long at,long order,Runnable action){this.at=at;this.order=order;this.action=action;}
        @Override public int compareTo(Task other){
            int time=Long.compare(at,other.at);
            return time!=0?time:Long.compare(order,other.order);
        }
    }

    private static final class Clock implements JoyFeedback.Scheduler {
        long now,order;
        final PriorityQueue<Task> tasks=new PriorityQueue<>();
        @Override public long now(){return now;}
        @Override public void postDelayed(Runnable action,long delayMs){tasks.add(new Task(now+delayMs,order++,action));}
        void advance(long time){
            while(!tasks.isEmpty()&&tasks.peek().at<=time){
                Task task=tasks.remove();
                now=task.at;
                task.action.run();
            }
            now=time;
        }
    }

    private static final class FakeOutput implements JoyFeedback.Output<String> {
        final Clock clock;
        String active="joy-a";
        int rumbleFailures,commandFailures,pulseLogs,ledLogs;
        final List<String> rumble=new ArrayList<>();
        final List<byte[]> commands=new ArrayList<>();
        FakeOutput(Clock clock){this.clock=clock;}
        @Override public boolean isStreaming(String connection){return connection.equals(active);}
        @Override public boolean hasRumble(String connection){return isStreaming(connection);}
        @Override public boolean rumble(String connection,int sequence,boolean enabled){
            if(!isStreaming(connection))return false;
            if(rumbleFailures>0){rumbleFailures--;return false;}
            rumble.add(clock.now+":"+connection+":"+sequence+":"+enabled);
            return true;
        }
        @Override public boolean command(String connection,byte[] data){
            if(!isStreaming(connection))return false;
            if(commandFailures>0){commandFailures--;return false;}
            commands.add(data.clone());
            return true;
        }
        @Override public void pulseQueued(){pulseLogs++;}
        @Override public void playerLedsQueued(int player){ledLogs++;}
    }

    private static void singlePulseForMode(int mode,int durationMs){
        Clock clock=new Clock();
        FakeOutput output=new FakeOutput(clock);
        JoyFeedback<String> feedback=new JoyFeedback<>(clock,output);
        feedback.playMode("joy-a",mode);
        clock.advance(durationMs-1);
        int activeFrames=durationMs/24;
        check(output.rumble.size()==activeFrames,"single pulse keeps its 24 ms refresh cadence");
        for(int i=0;i<activeFrames;i++){
            check(output.rumble.get(i).equals((i*24)+":joy-a:"+i+":true"),
                "single pulse stays on until its scheduled stop");
        }
        clock.advance(durationMs);
        check(output.rumble.get(activeFrames).equals(durationMs+":joy-a:"+activeFrames+":false"),
            "single pulse stops at the selected mode's duration");
        clock.advance(500);
        check(output.rumble.size()==activeFrames+1&&output.pulseLogs==1,"single pulse does not restart");
    }

    private static void gyroPulsesAndSettling(){
        Clock clock=new Clock();
        FakeOutput output=new FakeOutput(clock);
        JoyFeedback<String> feedback=new JoyFeedback<>(clock,output);
        feedback.playMode("joy-a",JoyInput.GYRO);
        check(output.rumble.equals(Arrays.asList("0:joy-a:0:true")),"first pulse starts immediately");
        check(feedback.ignoresGyro(136),"gyro stays suppressed through pulse settling");
        clock.advance(71);
        check(output.rumble.size()==3,"active rumble is refreshed every 24 ms");
        clock.advance(72);
        check(output.rumble.get(3).equals("72:joy-a:3:false"),"pulse ends at 72 ms");
        clock.advance(127);
        check(output.rumble.get(4).equals("127:joy-a:4:true"),"next pulse starts after the 55 ms gap");
        clock.advance(199);
        check(output.rumble.get(7).equals("199:joy-a:7:false"),"second gyro pulse also lasts 72 ms");
        clock.advance(263);
        check(feedback.ignoresGyro(clock.now),"gyro remains suppressed while the second pulse settles");
        clock.advance(264);
        check(!feedback.ignoresGyro(clock.now),"gyro suppression ends after the final settle period");
        check(output.rumble.size()==8&&output.pulseLogs==2,"gyro plays exactly two pulses");
    }

    private static void retriesAndCancellation(){
        Clock clock=new Clock();
        FakeOutput output=new FakeOutput(clock);
        JoyFeedback<String> feedback=new JoyFeedback<>(clock,output);
        output.rumbleFailures=1;
        feedback.playMode("joy-a",JoyInput.OFF);
        clock.advance(34);
        check(output.rumble.isEmpty(),"failed start is retried after 35 ms");
        clock.advance(35);
        check(output.rumble.equals(Arrays.asList("35:joy-a:1:true")),"pulse retry keeps the sequence order");
        clock.advance(50);
        feedback.playMode("joy-a",JoyInput.OPTICAL);
        check(output.rumble.get(1).equals("50:joy-a:2:false"),"changing modes stops the previous long pulse");
        check(output.rumble.get(2).equals("50:joy-a:3:true"),"the newly selected pattern starts immediately");
        clock.advance(500);
        check(output.rumble.size()==6&&output.rumble.get(5).equals("122:joy-a:6:false"),
            "only the new short pulse runs after the mode change");
        check(!feedback.ignoresGyro(187),"gyro suppression ends after the new pulse and its settle period");
    }

    private static void ledScheduleAndStaleLink(){
        Clock clock=new Clock();
        FakeOutput output=new FakeOutput(clock);
        JoyFeedback<String> feedback=new JoyFeedback<>(clock,output);
        output.commandFailures=1;
        feedback.startPlayerLeds("joy-a",1);
        clock.advance(149);
        check(output.commands.isEmpty(),"LED initialization waits 150 ms");
        clock.advance(150);
        check(output.commands.isEmpty(),"initial LED write failure is retried");
        clock.advance(300);
        check(Arrays.equals(output.commands.get(0),JoyHaptics.disableLedFlashing()),"disable-flash command succeeds on retry");
        clock.advance(400);
        check(Arrays.equals(output.commands.get(1),JoyHaptics.playerLeds(1)),"solid player LED follows 100 ms later");
        clock.advance(4_000);
        check(Arrays.equals(output.commands.get(2),JoyHaptics.playerLeds(1)),"player LED is refreshed every four seconds");

        feedback.playMode("joy-a",JoyInput.OPTICAL);
        feedback.startPlayerLeds("joy-a",1);
        feedback.clear("joy-a");
        output.active="joy-b";
        int rumbleCount=output.rumble.size(),commandCount=output.commands.size();
        clock.advance(8_000);
        check(output.rumble.size()==rumbleCount,"cleared link rejects delayed rumble callbacks");
        check(output.commands.size()==commandCount,"cleared link rejects delayed LED callbacks");
        feedback.playMode("joy-b",JoyInput.OPTICAL);
        check(output.rumble.get(rumbleCount).equals(clock.now+":joy-b:0:true"),"new link resets the rumble sequence");
    }

    public static void main(String[] args){
        singlePulseForMode(JoyInput.OPTICAL,72);
        gyroPulsesAndSettling();
        singlePulseForMode(JoyInput.OFF,240);
        retriesAndCancellation();
        ledScheduleAndStaleLink();
        System.out.println(assertions+" Joy-Con feedback assertions passed");
    }
}
