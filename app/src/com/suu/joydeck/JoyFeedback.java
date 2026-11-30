package com.suu.joydeck;

/** Schedules rumble pulses and player LED commands for one active Joy-Con link. */
final class JoyFeedback<C> {
    interface Scheduler {
        long now();
        void postDelayed(Runnable action,long delayMs);
    }

    interface Output<C> {
        boolean isStreaming(C connection);
        boolean hasRumble(C connection);
        boolean rumble(C connection,int sequence,boolean active);
        boolean command(C connection,byte[] data);
        void pulseQueued();
        void playerLedsQueued(int player);
    }

    private final Scheduler scheduler;
    private final Output<C> output;
    private int rumbleSequence,pulseGeneration,ledGeneration;
    private long ignoreGyroUntil;

    JoyFeedback(Scheduler scheduler,Output<C> output) {
        this.scheduler=scheduler;
        this.output=output;
    }

    boolean ignoresGyro(long now) {
        return now<ignoreGyroUntil;
    }

    private void cancelPulses(C connection) {
        pulseGeneration++;
        if(ignoresGyro(scheduler.now()))writeRumble(connection,false);
    }

    void playMode(C connection,int mode) {
        cancelPulses(connection);
        int pulses=mode==JoyInput.GYRO?2:1;
        long durationMs=mode==JoyInput.OFF?JoyHaptics.LONG_PULSE_MS:JoyHaptics.SHORT_PULSE_MS;
        sendPulse(connection,pulseGeneration,pulses,durationMs,true);
    }

    void startPlayerLeds(C connection,int player) {
        int generation=++ledGeneration;
        scheduler.postDelayed(()->showPlayerLeds(connection,player,false,3,generation),150);
        scheduler.postDelayed(()->refreshPlayerLeds(connection,player,generation),4_000);
    }

    void clear(C connection) {
        cancelPulses(connection);
        ledGeneration++;
        rumbleSequence=0;
        ignoreGyroUntil=0;
    }

    private void sendPulse(C connection,int generation,int remaining,long durationMs,boolean retry) {
        if(!current(connection,generation)||!output.hasRumble(connection))return;
        if(!output.rumble(connection,rumbleSequence++,true)) {
            if(retry&&current(connection,generation))
                scheduler.postDelayed(()->sendPulse(connection,generation,remaining,durationMs,false),35);
            return;
        }

        long finish=scheduler.now()+durationMs;
        ignoreGyroUntil=finish+JoyHaptics.SETTLE_MS;
        for(long delay=JoyHaptics.FRAME_MS;delay<durationMs;delay+=JoyHaptics.FRAME_MS)
            scheduler.postDelayed(()->{
                if(current(connection,generation)&&scheduler.now()<finish)writeRumble(connection,true);
            },delay);
        scheduler.postDelayed(()->{
            if(!current(connection,generation))return;
            if(!writeRumble(connection,false))scheduler.postDelayed(()->{
                if(current(connection,generation))writeRumble(connection,false);
            },JoyHaptics.FRAME_MS);
            if(remaining>1)scheduler.postDelayed(
                ()->sendPulse(connection,generation,remaining-1,durationMs,true),55);
        },durationMs);
        output.pulseQueued();
    }

    private void showPlayerLeds(C connection,int player,boolean pattern,int retries,int generation) {
        if(!currentLeds(connection,generation))return;
        byte[] command=pattern?JoyHaptics.playerLeds(player):JoyHaptics.disableLedFlashing();
        if(output.command(connection,command)) {
            if(pattern)output.playerLedsQueued(player);
            else scheduler.postDelayed(()->showPlayerLeds(connection,player,true,3,generation),100);
        } else if(retries>0) {
            scheduler.postDelayed(
                ()->showPlayerLeds(connection,player,pattern,retries-1,generation),150);
        } else if(!pattern) {
            showPlayerLeds(connection,player,true,3,generation);
        }
    }

    private void refreshPlayerLeds(C connection,int player,int generation) {
        if(!currentLeds(connection,generation))return;
        output.command(connection,JoyHaptics.playerLeds(player));
        scheduler.postDelayed(()->refreshPlayerLeds(connection,player,generation),4_000);
    }

    private boolean current(C connection,int generation) {
        return generation==pulseGeneration&&output.isStreaming(connection);
    }

    private boolean currentLeds(C connection,int generation) {
        return generation==ledGeneration&&output.isStreaming(connection);
    }

    private boolean writeRumble(C connection,boolean active) {
        return output.rumble(connection,rumbleSequence++,active);
    }
}
