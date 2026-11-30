package com.suu.joydeck;

/** Main-looper handshake for one Joy-Con. All callbacks and timers belong to their connection. */
final class GattSetup<C> {
    interface Operations<C> {
        boolean requestMtu(C connection,int mtu);
        boolean discoverServices(C connection);
        boolean subscribe(C connection);
        boolean enableInput(C connection);
        boolean configureInput(C connection);
        void after(C connection,long delayMs,Runnable action);
        void fail(JoyLinkState reason);
    }

    enum Phase {
        IDLE, CONNECTING, REQUESTING_MTU, DISCOVERING, SUBSCRIBING, ENABLING_INPUT,
        CONFIGURE_DELAY, CONFIGURING_INPUT, WAITING_REPORT, STREAMING, FAILED
    }

    private final Operations<C> io;
    private C connection;
    private Phase phase=Phase.IDLE;

    GattSetup(Operations<C> io){this.io=io;}
    C connection(){return connection;}
    Phase phase(){return phase;}
    boolean owns(C source){return source!=null&&connection==source;}
    boolean streaming(){return phase==Phase.STREAMING;}
    boolean acceptsReports(){return phase==Phase.WAITING_REPORT||streaming();}
    private boolean at(C source,Phase expected){return owns(source)&&phase==expected;}

    void begin(C source,boolean reconnect,long timeoutMs){
        connection=source;
        phase=Phase.CONNECTING;
        io.after(source,timeoutMs,()->{
            if(owns(source)&&(reconnect?!streaming():!acceptsReports()))fail(JoyLinkState.TIMED_OUT);
        });
    }
    void clear(){connection=null;phase=Phase.IDLE;}

    void connected(C source){
        if(!at(source,Phase.CONNECTING))return;
        phase=Phase.REQUESTING_MTU;
        if(!io.requestMtu(source,247)){fail(JoyLinkState.SETUP_ERROR);return;}
        io.after(source,4000,()->{if(at(source,Phase.REQUESTING_MTU))fail(JoyLinkState.TIMED_OUT);});
    }
    void mtuChanged(C source,int mtu,boolean success){
        if(!at(source,Phase.REQUESTING_MTU))return;
        if(!success||mtu<66){fail(JoyLinkState.SETUP_ERROR);return;}
        phase=Phase.DISCOVERING;
        if(!io.discoverServices(source))fail(JoyLinkState.SETUP_ERROR);
    }
    void servicesDiscovered(C source,boolean success){
        if(!at(source,Phase.DISCOVERING))return;
        if(!success){fail(JoyLinkState.SETUP_ERROR);return;}
        phase=Phase.SUBSCRIBING;
        if(!io.subscribe(source))fail(JoyLinkState.SETUP_ERROR);
    }
    void subscribed(C source,boolean success){
        if(!at(source,Phase.SUBSCRIBING))return;
        if(!success){fail(JoyLinkState.SETUP_ERROR);return;}
        phase=Phase.ENABLING_INPUT;
        if(!io.enableInput(source))fail(JoyLinkState.SETUP_ERROR);
    }
    void commandWritten(C source,boolean success){
        if(!owns(source))return;
        if(phase==Phase.ENABLING_INPUT){
            if(!success){fail(JoyLinkState.SETUP_ERROR);return;}
            phase=Phase.CONFIGURE_DELAY;
            io.after(source,500,()->{
                if(!at(source,Phase.CONFIGURE_DELAY))return;
                phase=Phase.CONFIGURING_INPUT;
                if(!io.configureInput(source))fail(JoyLinkState.SETUP_ERROR);
            });
        }else if(phase==Phase.CONFIGURING_INPUT){
            if(!success){fail(JoyLinkState.SETUP_ERROR);return;}
            phase=Phase.WAITING_REPORT;
            io.after(source,4500,()->{if(at(source,Phase.WAITING_REPORT))fail(JoyLinkState.TIMED_OUT);});
        }
    }
    boolean firstReport(C source){
        if(!at(source,Phase.WAITING_REPORT))return false;
        phase=Phase.STREAMING;
        return true;
    }
    private void fail(JoyLinkState reason){
        if(phase==Phase.FAILED)return;
        phase=Phase.FAILED;
        io.fail(reason);
    }
}
