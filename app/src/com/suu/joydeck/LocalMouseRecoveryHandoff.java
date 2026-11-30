package com.suu.joydeck;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** The device launcher commits the credential. Only the current recovery may refresh the bridge. */
final class LocalMouseRecoveryHandoff {
    enum Outcome { CANCELLED, CREDENTIAL_SAVE_FAILED, READY }

    @FunctionalInterface
    interface HelperStarter { Outcome start(String token) throws Exception; }

    private LocalMouseRecoveryHandoff() {}

    static Outcome start(String token,BooleanSupplier stillNeeded,HelperStarter helper,
                         Predicate<String> savedAndListening,Runnable refreshBridge,Object stateLock) throws Exception {
        if(!stillNeeded.getAsBoolean())return Outcome.CANCELLED;
        // The shell calls a receiver in this process, so never hold the recovery lock during launch.
        Outcome result;
        try {
            result=helper.start(token);
        } catch(IOException lostReply){
            if(!stillNeeded.getAsBoolean())return Outcome.CANCELLED;
            if(!savedAndListening.test(token))throw lostReply;
            result=Outcome.READY;
        }
        synchronized(stateLock){
            if(!stillNeeded.getAsBoolean())return Outcome.CANCELLED;
            if(result==Outcome.READY)refreshBridge.run();
        }
        return result;
    }
}
