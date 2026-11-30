package com.suu.joydeck;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static com.suu.joydeck.LocalMouseRecoveryHandoff.Outcome.*;

public final class LocalMouseRecoveryHandoffTest {
    private static int assertions;

    private static void check(boolean condition,String label){
        if(!condition)throw new AssertionError(label);
        assertions++;
    }

    private static <T> T unexpected(String token){throw new AssertionError("unexpected call for "+token);}

    public static void main(String[] args) throws Exception {
        Object lock=new Object();
        AtomicBoolean needed=new AtomicBoolean(false);
        AtomicInteger refreshes=new AtomicInteger();
        Runnable refresh=()->{
            check(Thread.holdsLock(lock),"refresh is atomic with the generation check");
            refreshes.incrementAndGet();
        };
        check(LocalMouseRecoveryHandoff.start("token",needed::get,LocalMouseRecoveryHandoffTest::unexpected,
            LocalMouseRecoveryHandoffTest::unexpected,refresh,lock)==CANCELLED,"cancelled before launch");

        needed.set(true);
        check(LocalMouseRecoveryHandoff.start("token",needed::get,token->{
            check(!Thread.holdsLock(lock),"receiver can run during launch");
            needed.set(false);
            return READY;
        },LocalMouseRecoveryHandoffTest::unexpected,refresh,lock)==CANCELLED,"cancelled after acknowledgement");
        check(refreshes.get()==0,"cancelled generation cannot refresh");

        needed.set(true);
        check(LocalMouseRecoveryHandoff.start("token",needed::get,token->CREDENTIAL_SAVE_FAILED,
            LocalMouseRecoveryHandoffTest::unexpected,refresh,lock)==CREDENTIAL_SAVE_FAILED,"definitive save failure propagates");
        check(LocalMouseRecoveryHandoff.start("token",needed::get,token->CANCELLED,
            LocalMouseRecoveryHandoffTest::unexpected,refresh,lock)==CANCELLED,"launch cancelled before executing shell");
        check(refreshes.get()==0,"unpublished helper cannot refresh");

        check(LocalMouseRecoveryHandoff.start("token",needed::get,token->READY,
            LocalMouseRecoveryHandoffTest::unexpected,refresh,lock)==READY,"explicit acknowledgement accepted");
        check(refreshes.get()==1,"fresh generation refreshes once");

        IOException lostReply=new IOException("ADB stream closed");
        LocalMouseRecoveryHandoff.HelperStarter lost=token->{throw lostReply;};
        check(LocalMouseRecoveryHandoff.start("saved",needed::get,lost,"saved"::equals,refresh,lock)==READY,
            "lost reply can be recovered with the saved credential and listener");
        check(refreshes.get()==2,"recovered reply refreshes once");
        try {
            LocalMouseRecoveryHandoff.start("new",needed::get,lost,"old"::equals,refresh,lock);
            throw new AssertionError("unconfirmed launch appeared successful");
        } catch(IOException failure){
            check(failure==lostReply,"unconfirmed launch preserves the original error");
        }
        check(LocalMouseRecoveryHandoff.start("saved",needed::get,lost,token->{
            needed.set(false);
            return true;
        },refresh,lock)==CANCELLED,"cancellation during lost-reply check wins");
        check(refreshes.get()==2,"cancelled or unconfirmed launch never refreshes");
        System.out.println(assertions+" local mouse recovery handoff assertions passed");
    }
}
