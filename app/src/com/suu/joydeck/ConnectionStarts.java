package com.suu.joydeck;

/** Owned by the main looper. A queued foreground start must be delivered even after cancellation. */
final class ConnectionStarts {
    enum Delivery { START_BLE, KEEP_RUNNING, STOP }

    // Avoid reusing an old notification's generation after the app process restarts.
    private long sequence=System.nanoTime();
    private long requested;
    private boolean active;

    long request(){
        if(requested!=0)return 0;
        requested=++sequence;
        return requested;
    }

    boolean isCurrent(long generation){return generation!=0&&requested==generation;}
    boolean hasRequest(){return requested!=0;}

    Delivery deliver(long generation,long sessionGeneration,Runnable promote){
        // Android keeps an active FGS in the foreground when another start is delivered.
        if(active&&isCurrent(sessionGeneration))return Delivery.KEEP_RUNNING;
        promote.run();
        if(!isCurrent(generation)||active)return Delivery.STOP;
        active=true;
        return Delivery.START_BLE;
    }

    /** Only an already promoted service may be stopped immediately. */
    boolean cancel(){
        boolean stopNow=active;
        requested=0;
        active=false;
        return stopNow;
    }

    boolean finish(long generation){
        if(!isCurrent(generation))return false;
        cancel();
        return true;
    }
}
