package com.suu.joydeck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class GattSetupTest {
    private static int assertions;
    private static void check(boolean condition,String description){
        if(!condition)throw new AssertionError(description);
        assertions++;
    }

    private static final class Timer {
        final Object connection;
        final long delay;
        final Runnable action;
        Timer(Object connection,long delay,Runnable action){
            this.connection=connection;this.delay=delay;this.action=action;
        }
    }
    private static final class Radio implements GattSetup.Operations<Object> {
        final GattSetup<Object> setup=new GattSetup<>(this);
        final List<String> commands=new ArrayList<>();
        final List<Timer> timers=new ArrayList<>();
        final List<JoyLinkState> failures=new ArrayList<>();
        String refuse;
        boolean send(String command){commands.add(command);return !command.equals(refuse);}
        public boolean requestMtu(Object link,int mtu){return send("mtu "+mtu);}
        public boolean discoverServices(Object link){return send("discover");}
        public boolean subscribe(Object link){return send("subscribe");}
        public boolean enableInput(Object link){return send("enable");}
        public boolean configureInput(Object link){return send("configure");}
        public void fail(JoyLinkState reason){failures.add(reason);}
        public void after(Object link,long delay,Runnable action){timers.add(new Timer(link,delay,action));}
        Runnable timer(Object link,long delay){
            for(Timer timer:timers)if(timer.connection==link&&timer.delay==delay)return timer.action;
            throw new AssertionError("No timer for "+delay+" ms");
        }
        Object start(boolean reconnect){
            Object link=new Object();
            setup.begin(link,reconnect,reconnect?8000:14000);
            return link;
        }
        void enable(Object link){
            setup.connected(link);
            setup.mtuChanged(link,66,true);
            setup.servicesDiscovered(link,true);
            setup.subscribed(link,true);
        }
        void awaitReport(Object link){
            enable(link);
            setup.commandWritten(link,true);
            timer(link,500).run();
            setup.commandWritten(link,true);
        }
    }

    private static void commandOrder(){
        Radio radio=new Radio();
        Object link=radio.start(false);
        radio.setup.subscribed(link,true);
        radio.setup.commandWritten(link,true);
        check(radio.commands.isEmpty()&&!radio.setup.firstReport(link),"out-of-order events cannot start input");
        radio.enable(link);
        check(radio.commands.equals(Arrays.asList("mtu 247","discover","subscribe","enable")),"MTU and subscription precede enable");
        radio.timer(link,4000).run();
        radio.setup.commandWritten(link,true);
        Runnable configure=radio.timer(link,500);
        radio.setup.commandWritten(link,true);
        radio.setup.commandWritten(link,false);
        check(!radio.setup.acceptsReports()&&!radio.setup.firstReport(link),"a duplicate enable completion cannot acknowledge configuration");
        configure.run();configure.run();
        check(radio.commands.equals(Arrays.asList("mtu 247","discover","subscribe","enable","configure")),"the delayed configuration is written exactly once");
        check(!radio.setup.acceptsReports(),"configuration must complete before accepting reports");
        radio.setup.commandWritten(link,true);
        radio.timer(link,14000).run();
        check(radio.setup.acceptsReports()&&!radio.setup.streaming(),"pairing waits for a valid first report on its own deadline");
        check(radio.setup.firstReport(link)&&radio.setup.streaming()&&!radio.setup.firstReport(link),"only the first valid report starts streaming");
        radio.timer(link,4500).run();
        check(radio.failures.isEmpty(),"completed phases ignore their old timers");
    }

    private static void reconnect(){
        Radio radio=new Radio();
        Object old=radio.start(true);
        radio.enable(old);
        radio.setup.commandWritten(old,true);
        radio.setup.clear();
        check(!radio.setup.owns(old)&&radio.setup.connection()==null&&!radio.setup.acceptsReports(),"disconnect releases the GATT identity and input phase");
        Object next=radio.start(true);
        radio.enable(next);
        radio.setup.commandWritten(next,true);
        int sent=radio.commands.size();
        radio.timer(old,500).run();radio.timer(old,4000).run();radio.timer(old,8000).run();
        radio.setup.mtuChanged(old,66,false);
        radio.setup.servicesDiscovered(old,false);
        radio.setup.subscribed(old,false);
        radio.setup.commandWritten(old,true);
        check(radio.commands.size()==sent&&radio.failures.isEmpty()&&!radio.setup.acceptsReports(),"old callbacks and timers cannot change the replacement link");
        radio.timer(next,500).run();
        radio.setup.commandWritten(next,true);
        check(!radio.setup.firstReport(old)&&radio.setup.firstReport(next),"only the new connection can start streaming");
        radio.timer(next,8000).run();
        check(radio.failures.isEmpty(),"streaming disarms the reconnect deadline");
    }

    private static void failures(){
        for(String refused:Arrays.asList("mtu 247","discover","subscribe","enable","configure")){
            Radio radio=new Radio();
            radio.refuse=refused;
            Object link=radio.start(false);
            radio.enable(link);
            radio.setup.commandWritten(link,true);
            if(refused.equals("configure"))radio.timer(link,500).run();
            radio.timer(link,14000).run();
            check(radio.failures.equals(Arrays.asList(JoyLinkState.SETUP_ERROR))&&!radio.setup.acceptsReports(),
                "refused "+refused+" closes the handshake once");
        }
        Radio mtu=new Radio();
        Object link=mtu.start(false);
        mtu.setup.connected(link);
        mtu.setup.mtuChanged(link,65,true);
        check(mtu.failures.contains(JoyLinkState.SETUP_ERROR)&&mtu.commands.size()==1,"insufficient MTU never starts discovery");
        Radio discovery=new Radio();
        link=discovery.start(false);
        discovery.setup.connected(link);
        discovery.setup.mtuChanged(link,247,true);
        discovery.setup.servicesDiscovered(link,false);
        check(discovery.failures.contains(JoyLinkState.SETUP_ERROR)&&!discovery.commands.contains("subscribe"),"failed discovery does not enumerate characteristics");
        Radio subscription=new Radio();
        link=subscription.start(false);
        subscription.setup.connected(link);subscription.setup.mtuChanged(link,247,true);
        subscription.setup.servicesDiscovered(link,true);subscription.setup.subscribed(link,false);
        check(subscription.failures.contains(JoyLinkState.SETUP_ERROR)&&!subscription.commands.contains("enable"),"failed subscription cannot enable input");
        for(boolean configuring:new boolean[]{false,true}){
            Radio writes=new Radio();
            link=writes.start(false);
            writes.enable(link);
            if(configuring){writes.setup.commandWritten(link,true);writes.timer(link,500).run();}
            writes.setup.commandWritten(link,false);
            check(writes.failures.contains(JoyLinkState.SETUP_ERROR)&&!writes.setup.acceptsReports(),"failed input command prevents streaming");
        }
    }

    private static void timeouts(){
        Radio mtu=new Radio();
        Object link=mtu.start(false);
        mtu.setup.connected(link);mtu.timer(link,4000).run();
        check(mtu.failures.contains(JoyLinkState.TIMED_OUT),"MTU callback timeout");
        for(boolean reconnect:new boolean[]{false,true}){
            Radio radio=new Radio();
            link=radio.start(reconnect);
            radio.awaitReport(link);
            radio.timer(link,reconnect?8000:4500).run();
            check(radio.failures.contains(JoyLinkState.TIMED_OUT)&&!radio.setup.firstReport(link),"a late first report cannot revive an expired link");
        }
    }
    public static void main(String[] args){
        commandOrder();reconnect();failures();timeouts();
        System.out.println(assertions+" GATT setup assertions passed");
    }
}
