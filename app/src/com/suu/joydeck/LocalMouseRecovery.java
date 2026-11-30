package com.suu.joydeck;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;
import io.github.muntashirakon.adb.AdbAuthenticationFailedException;
import io.github.muntashirakon.adb.AdbPairingRequiredException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** User-approved local setup for the existing Home mouse helper. */
final class LocalMouseRecovery {
    enum Result { OFF, STARTING, READY, LISTENER_FOUND, WIRELESS_DEBUGGING, DEBUGGING_OFF, WIFI, PAIRING, PAIRING_SERVICE_MISSING, HELPER_START_FAILED, CREDENTIAL_SAVE_FAILED, UNAVAILABLE }
    enum BootDebuggingResult { STARTING, ENABLED, WIFI, DEBUGGING, PAIRING, PERMISSION, SAVE_FAILED, CANCELLED }

    private static final String TAG="JoyDeckLocalMouse";
    private static final ExecutorService work=Executors.newSingleThreadExecutor();
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static volatile Result state=Result.OFF;
    private static boolean recoveryQueued;
    private static long pairingGeneration;
    private static long bootDebuggingGeneration;
    private static BootDebuggingResult bootDebuggingState;
    private static final ArrayList<Consumer<BootDebuggingResult>> bootDebuggingObservers=new ArrayList<>();
    private static Consumer<Result> pairingObserver;

    static boolean supported(){return "axrpuck".equals(Build.DEVICE);}
    private static SharedPreferences preferences(Context c){return c.getSharedPreferences("local_mouse",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return supported()&&preferences(c).getBoolean("enabled",false);}
    static boolean setupWasStopped(Context c){return supported()&&preferences(c).contains("enabled")&&!enabled(c);}
    static Result state(){return state;}

    static boolean bootChoiceMade(Context c){
        return supported()&&BootDebuggingSettings.bootChoiceMade(preferences(c));
    }
    static boolean autoRecoverAtBoot(Context c){
        return supported()&&BootDebuggingSettings.autoRecoverAtBoot(preferences(c));
    }
    static synchronized void setAutoRecoverAtBoot(Context c,boolean enable){
        if(!enable)bootDebuggingGeneration++;
        if(supported())BootDebuggingSettings.setAutoRecoverAtBoot(preferences(c).edit(),enable);
    }

    static boolean bootDebuggingEnabled(Context c){
        return supported()&&BootDebuggingSettings.enabled(preferences(c));
    }
    static boolean mayManageBootDebugging(Context c){
        if(!supported())return false;
        UserManager users=c.getSystemService(UserManager.class);
        if(users==null||users.hasUserRestriction(UserManager.DISALLOW_DEBUGGING_FEATURES))return false;
        return users.isAdminUser();
    }
    static boolean canEnableBootDebugging(Context c){
        return mayManageBootDebugging(c)
            &&c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)==PackageManager.PERMISSION_GRANTED;
    }
    static synchronized boolean setBootDebuggingEnabled(Context c,boolean enable){
        if(!enable)bootDebuggingGeneration++;
        return BootDebuggingSettings.setEnabled(preferences(c),deviceSettings(c),enable);
    }

    // Requests and their UI observers run on the main looper. The grant itself runs on work.
    static synchronized void enableBootDebugging(Context context){
        if(bootDebuggingState==BootDebuggingResult.STARTING)return;
        Context c=context.getApplicationContext();
        long generation=bootDebuggingGeneration;
        notifyBootDebugging(BootDebuggingResult.STARTING);
        work.execute(()->{
            BootDebuggingResult result=enableBootDebugging(c,generation);
            main.post(()->notifyBootDebugging(bootDebuggingRequested(c,generation)?result:BootDebuggingResult.CANCELLED));
        });
    }

    static void observeBootDebugging(Consumer<BootDebuggingResult> observer,boolean restoreResult){
        bootDebuggingObservers.add(observer);
        if(bootDebuggingState==BootDebuggingResult.STARTING||(restoreResult&&bootDebuggingState!=null))
            observer.accept(bootDebuggingState);
    }

    static void stopObservingBootDebugging(Consumer<BootDebuggingResult> observer){
        bootDebuggingObservers.remove(observer);
    }

    private static void notifyBootDebugging(BootDebuggingResult result){
        bootDebuggingState=result;
        for(Consumer<BootDebuggingResult> observer:new ArrayList<>(bootDebuggingObservers))observer.accept(result);
    }

    private static BootDebuggingResult enableBootDebugging(Context c,long generation){
        if(!bootDebuggingRequested(c,generation))return BootDebuggingResult.CANCELLED;
        try{
            if(!mayManageBootDebugging(c))return BootDebuggingResult.PERMISSION;
            if(!canEnableBootDebugging(c)){
                if(!enabled(c))return BootDebuggingResult.PAIRING;
                Set<InetAddress> addresses=LocalMouseAdb.wifiAddresses(c);
                if(addresses.isEmpty())return BootDebuggingResult.WIFI;
                int port=LocalMouseAdb.discover(c,false,addresses,8_000);
                if(port<0)return BootDebuggingResult.DEBUGGING;
                if(!bootDebuggingRequested(c,generation))return BootDebuggingResult.CANCELLED;
                boolean granted=new LocalMouseAdb(c).grantBootDebuggingPermission(port,c.getPackageName(),
                    ()->bootDebuggingRequested(c,generation));
                if(!granted||!canEnableBootDebugging(c))return BootDebuggingResult.PERMISSION;
            }
        }catch(AdbAuthenticationFailedException|AdbPairingRequiredException e){
            Log.i(TAG,"Boot debugging permission setup requires pairing");
            return BootDebuggingResult.PAIRING;
        }catch(Exception|LinkageError e){
            Log.w(TAG,"Boot debugging permission setup failed: "+e.getClass().getSimpleName());
            return e instanceof IOException?BootDebuggingResult.DEBUGGING:BootDebuggingResult.PERMISSION;
        }
        synchronized(LocalMouseRecovery.class){
            if(!bootDebuggingRequested(c,generation))return BootDebuggingResult.CANCELLED;
            return setBootDebuggingEnabled(c,true)?BootDebuggingResult.ENABLED:BootDebuggingResult.SAVE_FAILED;
        }
    }

    private static synchronized boolean bootDebuggingRequested(Context c,long generation){
        return generation==bootDebuggingGeneration&&autoRecoverAtBoot(c);
    }

    private static void restoreDebuggingForBoot(Context c,long generation,boolean atBoot){
        if(!atBoot)return;
        synchronized(LocalMouseRecovery.class){
            try{
                BootDebuggingSettings.restore(preferences(c),deviceSettings(c),atBoot,mayContinue(c,generation,true));
            }catch(SecurityException e){Log.i(TAG,"Boot setting permission unavailable");}
        }
    }

    private static BootDebuggingSettings.DeviceSettings deviceSettings(Context c){
        return new BootDebuggingSettings.DeviceSettings(){
            @Override public boolean canWrite(){return canEnableBootDebugging(c);}
            @Override public int bootCount(){
                return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
            }
            @Override public boolean needsWirelessDebugging(){
                return Settings.Global.getInt(c.getContentResolver(),Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,0)==1
                    &&Settings.Global.getInt(c.getContentResolver(),"adb_wifi_enabled",0)==0;
            }
            @Override public void enableWirelessDebugging(){
                Settings.Global.putInt(c.getContentResolver(),"adb_wifi_enabled",1);
            }
        };
    }

    static void observePairing(Consumer<Result> observer){pairingObserver=observer;}
    static void stopObservingPairing(Consumer<Result> observer){
        if(pairingObserver==observer)pairingObserver=null;
    }

    static synchronized void disable(Context c){
        pairingGeneration++;
        bootDebuggingGeneration++;
        BootDebuggingSettings.setAutoRecoverAtBoot(preferences(c).edit().putBoolean("enabled",false),false);
        state=Result.OFF;
    }

    static Result pairingAccess(Context c){
        if(!supported())return Result.UNAVAILABLE;
        if(LocalMouseAdb.wifiAddresses(c).isEmpty())return Result.WIFI;
        return Result.READY;
    }

    static synchronized void pair(Context context,String code){
        Context c=context.getApplicationContext();
        if(!code.matches("[0-9]{6}"))return;
        long generation=pairingGeneration;
        submit(result->{
            synchronized(LocalMouseRecovery.class){
                if(generation!=pairingGeneration)result=Result.OFF;
            }
            Consumer<Result> observer=pairingObserver;
            if(observer!=null)observer.accept(result);
        },()->{
            Result access=pairingAccess(c);
            if(access!=Result.READY)return access;
            int port=LocalMouseAdb.discover(c,true,LocalMouseAdb.wifiAddresses(c),8_000);
            if(port<0)return missingDebugService(c,true);
            if(!current(generation))return Result.OFF;
            try{
                if(!new LocalMouseAdb(c).pairLocal(port,code))return Result.PAIRING;
            }catch(Exception|LinkageError e){
                Log.w(TAG,"Local pairing failed: "+e.getClass().getSimpleName());
                return Result.PAIRING;
            }
            synchronized(LocalMouseRecovery.class){
                if(generation!=pairingGeneration)return Result.OFF;
                if(!preferences(c).edit().putBoolean("enabled",true).commit())return Result.UNAVAILABLE;
            }
            Log.i(TAG,"JoyDeck local ADB pairing approved");
            return recover(c,generation,false);
        },Result.UNAVAILABLE);
    }

    static void prepareOnResume(Context context){
        Context c=context.getApplicationContext();
        prepareWhileNeeded(c,()->!JoyService.autoReconnectPaused(c)&&JoyService.output()!=GlobalMouse.State.READY);
    }

    /** Returns false only when a previous preparation is still finishing and this request should retry. */
    static synchronized boolean prepareWhileNeeded(Context context,BooleanSupplier needed){
        Context c=context.getApplicationContext();
        if(!enabled(c)||!needed.getAsBoolean())return true;
        if(recoveryQueued)return false;
        recoveryQueued=true;
        long generation=pairingGeneration;
        submit(result->preparationFinished(),()->recover(c,generation,false,needed),Result.UNAVAILABLE);
        return true;
    }

    static synchronized boolean prepareAtBoot(Context context,Consumer<Result> completion){
        Context c=context.getApplicationContext();
        if(!autoRecoverAtBoot(c)||!enabled(c))return false;
        long generation=pairingGeneration;
        submit(completion,()->recover(c,generation,true),Result.UNAVAILABLE);
        return true;
    }

    private static synchronized void preparationFinished(){
        recoveryQueued=false;
    }

    private static synchronized boolean current(long generation){return generation==pairingGeneration;}
    private static synchronized boolean mayContinue(Context c,long generation,boolean atBoot){
        return current(generation)&&enabled(c)&&(!atBoot||
            (autoRecoverAtBoot(c)&&!JoyService.autoReconnectPaused(c)&&JoyService.hasRememberedJoyCon(c)));
    }

    private static Result recover(Context c,long generation,boolean atBoot) throws Exception {
        return recover(c,generation,atBoot,()->true);
    }

    private static Result recover(Context c,long generation,boolean atBoot,BooleanSupplier needed) throws Exception {
        BooleanSupplier continueRecovery=()->needed.getAsBoolean()&&mayContinue(c,generation,atBoot);
        if(!continueRecovery.getAsBoolean())return Result.OFF;
        String existing=BridgeSetup.current(c);
        if(existing!=null&&JoyService.outputFailure()!=GlobalMouse.Failure.HANDSHAKE&&helperListening()){
            synchronized(LocalMouseRecovery.class){
                if(!continueRecovery.getAsBoolean())return Result.OFF;
                JoyService.refreshBridge();
            }
            return Result.LISTENER_FOUND;
        }
        long deadline=SystemClock.elapsedRealtime()+20_000;
        boolean checkBootSettings=atBoot;
        while(continueRecovery.getAsBoolean()&&SystemClock.elapsedRealtime()<deadline){
            Set<InetAddress> addresses=LocalMouseAdb.wifiAddresses(c);
            if(addresses.isEmpty()){
                Thread.sleep(750);
                continue;
            }
            if(checkBootSettings){
                restoreDebuggingForBoot(c,generation,true);
                checkBootSettings=false;
            }
            int port=LocalMouseAdb.discover(c,false,addresses,Math.min(4_000,Math.max(1,deadline-SystemClock.elapsedRealtime())));
            if(port<0)continue;
            LocalMouseRecoveryHandoff.Outcome handoff=LocalMouseRecoveryHandoff.start(token(),continueRecovery,
                credential->new LocalMouseAdb(c).startHelper(port,credential,continueRecovery),
                credential->credential.equals(BridgeSetup.current(c))&&helperListening(),
                JoyService::refreshBridge,LocalMouseRecovery.class);
            if(handoff==LocalMouseRecoveryHandoff.Outcome.CANCELLED)return Result.OFF;
            if(handoff==LocalMouseRecoveryHandoff.Outcome.CREDENTIAL_SAVE_FAILED)return Result.CREDENTIAL_SAVE_FAILED;
            Log.i(TAG,"AURA local mouse helper prepared");
            return Result.READY;
        }
        if(!continueRecovery.getAsBoolean())return Result.OFF;
        return LocalMouseAdb.wifiAddresses(c).isEmpty()?Result.WIFI:missingDebugService(c,false);
    }

    private static Result missingDebugService(Context c,boolean pairing){
        // Service discovery can fail even when debugging is on. Report "off" only if Android confirms it.
        try{
            if(Settings.Global.getInt(c.getContentResolver(),"adb_wifi_enabled",-1)==0)return Result.DEBUGGING_OFF;
        }catch(SecurityException ignored){}
        return pairing?Result.PAIRING_SERVICE_MISSING:Result.WIRELESS_DEBUGGING;
    }

    private static boolean helperListening(){
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress("127.0.0.1",GlobalMouse.PORT),500);
            return true;
        } catch(IOException e){return false;}
    }

    private static String token(){
        byte[] random=new byte[16];
        new SecureRandom().nextBytes(random);
        char[] result=new char[32];
        String alphabet="0123456789abcdef";
        for(int i=0;i<random.length;i++){
            result[i*2]=alphabet.charAt((random[i]&255)>>>4);
            result[i*2+1]=alphabet.charAt(random[i]&15);
        }
        return new String(result);
    }

    private interface Operation { Result run() throws Exception; }

    private static void submit(Consumer<Result> completion,Operation operation,Result failure){
        long generation=pairingGeneration;
        state=Result.STARTING;
        work.execute(()->{
            Result result;
            try{result=operation.run();}
            catch(AdbAuthenticationFailedException|AdbPairingRequiredException e){
                Log.i(TAG,"JoyDeck local pairing needs renewal");
                result=Result.PAIRING;
            }
            catch(LocalMouseAdb.HelperNotReadyException e){result=Result.HELPER_START_FAILED;}
            catch(Exception|LinkageError e){
                Log.w(TAG,"Local mouse preparation failed: "+e.getClass().getSimpleName());
                result=failure;
            }
            Result finished=result;
            synchronized(LocalMouseRecovery.class){
                if(current(generation))state=finished;
            }
            if(completion!=null)main.post(()->completion.accept(current(generation)?finished:Result.OFF));
        });
    }
}
