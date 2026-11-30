package com.suu.joydeck;

import java.util.function.BooleanSupplier;

/** A retry budget for one interruption in the authenticated mouse connection. */
final class MouseOutputRetry {
    private static final long SOCKET_RETRY_MS=500, STABLE_OUTPUT_MS=10_000;
    private static final int MAX_SOCKET_ATTEMPTS=3;

    private final BooleanSupplier connectWithSavedCredential, prepareUnlessBusy;
    private int socketAttempts;
    private boolean preparationHandled;
    private long nextAttemptAt,readySince=-1;

    MouseOutputRetry(BooleanSupplier connectWithSavedCredential,BooleanSupplier prepareUnlessBusy){
        this.connectWithSavedCredential=connectWithSavedCredential;
        this.prepareUnlessBusy=prepareUnlessBusy;
    }

    void reset(){
        socketAttempts=0;
        preparationHandled=false;
        nextAttemptAt=0;
        readySince=-1;
    }

    void retryNow(long now,GlobalMouse.State output,boolean preparing){
        if(output==GlobalMouse.State.READY||output==GlobalMouse.State.STARTING)return;
        reset();
        check(now,output,preparing);
    }

    void bridgeAvailable(long now){
        // A preparation can publish a credential. Keep its one-preparation limit.
        socketAttempts=0;
        readySince=-1;
        tryConnect(now);
    }

    private boolean tryConnect(long now){
        if(!connectWithSavedCredential.getAsBoolean()){
            socketAttempts=MAX_SOCKET_ATTEMPTS;
            return false;
        }
        nextAttemptAt=now+(SOCKET_RETRY_MS<<socketAttempts);
        socketAttempts++;
        return true;
    }

    void check(long now,GlobalMouse.State output,boolean preparing){
        if(output==GlobalMouse.State.READY){
            if(readySince<0)readySince=now;
            if(now-readySince>=STABLE_OUTPUT_MS)reset();
            return;
        }
        readySince=-1;
        if(output==GlobalMouse.State.STARTING||preparing||now<nextAttemptAt)return;
        if(socketAttempts<MAX_SOCKET_ATTEMPTS&&tryConnect(now))return;
        if(!preparationHandled)preparationHandled=prepareUnlessBusy.getAsBoolean();
    }
}
