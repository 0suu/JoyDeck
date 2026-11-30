package com.suu.joydeck;

import android.content.SharedPreferences;

final class BootDebuggingSettings {
    private static final String AUTO_RECOVER="auto_recover_at_boot";
    private static final String RESTORE_DEBUGGING="restore_debugging_at_boot";
    private static final String LAST_DEBUG_BOOT="last_debug_boot";

    interface DeviceSettings {
        boolean canWrite();
        int bootCount();
        boolean needsWirelessDebugging();
        void enableWirelessDebugging();
    }

    static boolean enabled(SharedPreferences prefs){
        return autoRecoverAtBoot(prefs)&&prefs.getBoolean(RESTORE_DEBUGGING,false);
    }

    static boolean bootChoiceMade(SharedPreferences prefs){
        return prefs.contains(AUTO_RECOVER);
    }

    static boolean autoRecoverAtBoot(SharedPreferences prefs){
        return prefs.getBoolean(AUTO_RECOVER,false);
    }

    static void setAutoRecoverAtBoot(SharedPreferences.Editor edit,boolean enable){
        edit.putBoolean(AUTO_RECOVER,enable);
        if(!enable)edit.putBoolean(RESTORE_DEBUGGING,false);
        edit.apply();
    }

    static boolean setEnabled(SharedPreferences prefs,DeviceSettings device,boolean enable){
        SharedPreferences.Editor edit=prefs.edit();
        if(enable){
            if(!autoRecoverAtBoot(prefs)||!device.canWrite())return false;
            int boot=device.bootCount();
            if(boot<0)return false;
            edit.putInt(LAST_DEBUG_BOOT,boot);
        }
        return edit.putBoolean(RESTORE_DEBUGGING,enable).commit();
    }

    static void restore(SharedPreferences prefs,DeviceSettings device,boolean atBoot,boolean current){
        if(!atBoot||!current||!prefs.getBoolean("enabled",false)||!enabled(prefs)||!device.canWrite())return;
        int boot=device.bootCount();
        if(boot<0||prefs.getInt(LAST_DEBUG_BOOT,boot)>=boot)return;
        // Persist the attempt before writing so a later manual switch-off wins.
        if(!prefs.edit().putInt(LAST_DEBUG_BOOT,boot).commit())return;
        if(device.needsWirelessDebugging())device.enableWirelessDebugging();
    }
}
