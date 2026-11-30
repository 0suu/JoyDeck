package com.suu.joydeck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

/** Accepts the cursor credential from the authorized AURA shell. */
public final class BridgeSetup extends BroadcastReceiver {
    private static final String PREPARE="jp.suu.joydeck.PREPARE_BRIDGE";
    private static final String SAVE="jp.suu.joydeck.SAVE_BRIDGE_CREDENTIAL";
    private static final long CREDENTIAL_TTL_MS=86_400_000;
    private static int boot(Context c){return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
    @Override public void onReceive(Context c,Intent i){
        boolean prepare=PREPARE.equals(i.getAction());
        if(!LocalMouseRecovery.supported()||(!prepare&&!SAVE.equals(i.getAction())))return;
        String code=i.getStringExtra("code");
        if(!saveLocal(c,code))return;
        // In-app recovery checks its generation before refreshing on its own worker.
        boolean repaired=prepare&&JoyService.refreshBridge();
        if(isOrderedBroadcast())setResultCode(repaired?2:1);
    }
    private static boolean saveLocal(Context c,String code){
        if(code==null||!code.matches("[0-9a-f]{32}"))return false;
        int boot=boot(c);
        if(boot<0)return false;
        return c.getSharedPreferences("bridge_setup",Context.MODE_PRIVATE).edit()
            .putString("code",code).putLong("elapsed",SystemClock.elapsedRealtime())
            .putInt("boot",boot).commit();
    }
    static String current(Context c){
        android.content.SharedPreferences p=c.getSharedPreferences("bridge_setup",Context.MODE_PRIVATE);
        String code=p.getString("code",null);
        long timestamp=p.getLong("elapsed",0), now=SystemClock.elapsedRealtime();
        int savedBoot=p.getInt("boot",-1);
        boolean valid=code!=null&&now>=timestamp&&now-timestamp<=CREDENTIAL_TTL_MS
            &&savedBoot>=0&&savedBoot==boot(c);
        return valid?code:null;
    }
}
