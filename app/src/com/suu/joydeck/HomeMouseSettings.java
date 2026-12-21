package com.suu.joydeck;

import android.content.Context;
import android.content.SharedPreferences;

/** Stable preference schema shared by the Home UI and the background Joy-Con service. */
final class HomeMouseSettings {
    static final int OPTICAL_DEFAULT=22, OPTICAL_MAX=200, GYRO_DEFAULT=300, GYRO_MIN=100, GYRO_MAX=1000;
    private static final int GYRO_GAIN_MULTIPLIER=2;
    static final float MAX_GYRO_GAIN=GYRO_MAX*GYRO_GAIN_MULTIPLIER/100f;
    static final String FILE="mouse", LANGUAGE="language";
    static final String NEARBY_SETTINGS="nearby_permission_needs_settings", NOTIFICATIONS_PROMPTED="notifications_prompted";
    private static final String MODE="mode", AXIS="axis", SMOOTH="smooth";
    private static final String OPTICAL_GAIN="gainOptical", GYRO_GAIN="gainGyro", SCROLL_GAIN="gainScroll";
    private static final String FLIP_X="flip", FLIP_Y="flipY", SWAP="swap", FAST="fast", AUTO_HAND="autoHand";
    private static final String BINDING="binding", HOLD_BINDING="holdBinding";

    private final SharedPreferences prefs;

    HomeMouseSettings(Context context) {
        this(context.getSharedPreferences(FILE,Context.MODE_PRIVATE));
    }

    HomeMouseSettings(SharedPreferences prefs) { this.prefs=prefs; }

    void listen(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }
    void stopListening(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    static boolean isOpticalGainKey(String key){return OPTICAL_GAIN.equals(key);}
    static boolean isGyroGainKey(String key){return GYRO_GAIN.equals(key);}
    static boolean isSensitivityKey(String key){
        return isOpticalGainKey(key)||isGyroGainKey(key)||SCROLL_GAIN.equals(key);
    }
    static boolean isModeKey(String key) { return MODE.equals(key); }
    static boolean affectsInput(String key) {
        if(key==null||isSensitivityKey(key))return true;
        switch(key){
            case MODE: case AXIS: case SMOOTH:
            case FLIP_X: case FLIP_Y: case SWAP: case FAST: case AUTO_HAND:
                return true;
            default:
                return key.startsWith(BINDING)||key.startsWith(HOLD_BINDING);
        }
    }
    int mode() { return validMode(prefs.getInt(MODE,JoyInput.OPTICAL)); }
    int axes() { return clamp(prefs.getInt(AXIS,0),0,2); }
    int smoothing() { return clamp(prefs.getInt(SMOOTH,2),0,3); }
    int opticalPercent() {
        return clampOpticalPercent(prefs.getInt(OPTICAL_GAIN,OPTICAL_DEFAULT));
    }
    int gyroPercent() {
        return clampGyroPercent(prefs.getInt(GYRO_GAIN,GYRO_DEFAULT));
    }
    int scrollPercent() { return WheelRepeat.clampPercent(prefs.getInt(SCROLL_GAIN,WheelRepeat.DEFAULT_PERCENT)); }
    boolean invertX() { return prefs.getBoolean(FLIP_X,false); }
    boolean invertY() { return prefs.getBoolean(FLIP_Y,false); }
    boolean swapButtons() { return prefs.getBoolean(SWAP,false); }
    boolean fastBle() { return prefs.getBoolean(FAST,true); }
    boolean preferHands() { return prefs.getBoolean(AUTO_HAND,true); }
    float gainFor(int mode) { return modeGain(mode,opticalPercent(),gyroPercent()); }

    static float modeGain(int mode,int optical,int gyro){
        return mode==JoyInput.GYRO?clampGyroPercent(gyro)*GYRO_GAIN_MULTIPLIER/100f:clampOpticalPercent(optical)/100f;
    }

    private static int validMode(int mode) {
        return mode==JoyInput.GYRO||mode==JoyInput.OFF?mode:JoyInput.OPTICAL;
    }
    void setMode(int mode) { prefs.edit().putInt(MODE,validMode(mode)).apply(); }

    // Shared by the controls and service on the main thread. No Activity or View references.
    static final class Preview {
        private int optical,gyro,scroll;
        private boolean pending;

        void update(int optical,int gyro,int scroll){
            this.optical=optical;
            this.gyro=gyro;
            this.scroll=scroll;
            pending=true;
        }
        int scrollPercent(HomeMouseSettings settings){
            return pending?scroll:settings.scrollPercent();
        }
        int percent(HomeMouseSettings settings,int mode){
            if(pending)return mode==JoyInput.GYRO?gyro:optical;
            return mode==JoyInput.GYRO?settings.gyroPercent():settings.opticalPercent();
        }
        float gainFor(HomeMouseSettings settings,int mode){
            return pending?modeGain(mode,optical,gyro):settings.gainFor(mode);
        }
        void save(HomeMouseSettings settings){
            if(!pending)return;
            pending=false;
            settings.saveSensitivities(optical,gyro,scroll);
        }
    }

    // Return zero when no change should be announced.
    int adjustSensitivity(int mode,int step){
        if(mode!=JoyInput.OPTICAL&&mode!=JoyInput.GYRO)return 0;
        boolean gyro=mode==JoyInput.GYRO;
        int current=gyro?gyroPercent():opticalPercent();
        int next=gyro?clampGyroPercent(current+step):clampOpticalPercent(current+step);
        if(next==current)return 0;
        prefs.edit().putInt(gyro?GYRO_GAIN:OPTICAL_GAIN,next).apply();
        return next;
    }

    void saveSensitivities(int optical,int gyro,int scroll){
        prefs.edit().putInt(OPTICAL_GAIN,clampOpticalPercent(optical))
            .putInt(GYRO_GAIN,clampGyroPercent(gyro))
            .putInt(SCROLL_GAIN,WheelRepeat.clampPercent(scroll)).apply();
    }

    void saveAdvancedOptions(int axes,int smoothing,boolean invertX,boolean invertY,boolean swap,boolean fast,boolean hands) {
        prefs.edit().putInt(AXIS,clamp(axes,0,2)).putInt(SMOOTH,clamp(smoothing,0,3))
            .putBoolean(FLIP_X,invertX).putBoolean(FLIP_Y,invertY).putBoolean(SWAP,swap)
            .putBoolean(FAST,fast).putBoolean(AUTO_HAND,hands).apply();
    }

    int[] bindings() {
        int[] map=ButtonBindings.defaults();
        for(int i=0;i<ButtonBindings.COUNT;i++){
            int hold=ButtonBindings.COUNT+i;
            map[i]=prefs.getInt(BINDING+i,map[i]);
            map[hold]=prefs.getInt(HOLD_BINDING+i,map[hold]);
        }
        return ButtonBindings.clean(map);
    }

    void saveBindings(int[] values) {
        int[] map=ButtonBindings.clean(values);
        SharedPreferences.Editor edit=prefs.edit();
        for(int i=0;i<ButtonBindings.COUNT;i++)
            edit.putInt(BINDING+i,map[i]).putInt(HOLD_BINDING+i,map[ButtonBindings.COUNT+i]);
        edit.apply();
    }

    private static int clampOpticalPercent(int percent) { return clamp(percent,2,OPTICAL_MAX); }
    private static int clampGyroPercent(int percent) { return clamp(percent,GYRO_MIN,GYRO_MAX); }
    private static int clamp(int value,int min,int max) { return Math.max(min,Math.min(max,value)); }
}
