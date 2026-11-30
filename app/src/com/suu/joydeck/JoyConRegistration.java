package com.suu.joydeck;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Registered controllers, their gyro calibrations, and the automatic connection pause for this boot. */
final class JoyConRegistration {
    private static final String PREFS="joycon_connection", REMEMBERED="remembered", DISCONNECTED_BOOT="disconnected_boot";
    private static final String REGISTERED="registered_controllers";
    private static final String GYRO_CALIBRATION="gyro_calibration_";
    private final SharedPreferences prefs;

    JoyConRegistration(Context context){this(context.getSharedPreferences(PREFS,Context.MODE_PRIVATE));}
    JoyConRegistration(SharedPreferences prefs){this.prefs=prefs;}

    List<RememberedJoyCon> controllers(){
        List<RememberedJoyCon> controllers=new ArrayList<>();
        String saved=prefs.getString(REGISTERED,prefs.getString(REMEMBERED,""));
        for(String record:saved.split("\n")){
            RememberedJoyCon controller=RememberedJoyCon.parse(record);
            if(controller!=null&&find(controllers,controller.address,controller.variant)==null)controllers.add(controller);
        }
        return controllers;
    }

    static RememberedJoyCon find(List<RememberedJoyCon> controllers,String address,int variant){
        for(RememberedJoyCon controller:controllers)
            if(controller.matches(address,variant))return controller;
        return null;
    }

    void remember(RememberedJoyCon controller){
        List<RememberedJoyCon> controllers=controllers();
        controllers.removeIf(saved->saved.matches(controller.address,controller.variant));
        controllers.add(controller);
        writeControllers(prefs.edit(),controllers).apply();
    }

    boolean forget(RememberedJoyCon controller){
        List<RememberedJoyCon> controllers=controllers();
        if(!controllers.removeIf(saved->saved.matches(controller.address,controller.variant)))return false;
        SharedPreferences.Editor edit=writeControllers(prefs.edit(),controllers);
        for(int axes=0;axes<AirMouse.AXIS_LAYOUT_COUNT;axes++)
            edit.remove(calibrationKey(controller.address,controller.variant,axes));
        edit.apply();
        return true;
    }

    private static SharedPreferences.Editor writeControllers(SharedPreferences.Editor edit,List<RememberedJoyCon> controllers){
        if(controllers.isEmpty())return edit.remove(REGISTERED).remove(REMEMBERED);
        List<String> records=new ArrayList<>(controllers.size());
        for(RememberedJoyCon controller:controllers)records.add(controller.encode());
        // Older JoyDeck builds can still read the latest registration.
        return edit.putString(REGISTERED,String.join("\n",records)).putString(REMEMBERED,records.get(records.size()-1));
    }

    private static String calibrationKey(String address,int variant,int axes){
        return GYRO_CALIBRATION+address+"/"+variant+"/"+axes;
    }

    AirMouse.Calibration gyroCalibration(String address,int variant,int axes){
        String stored=prefs.getString(calibrationKey(address,variant,axes),null);
        if(stored==null)return null;
        String[] offsets=stored.split("/",-1);
        if(offsets.length!=2)return null;
        try{return AirMouse.Calibration.of(Double.parseDouble(offsets[0]),Double.parseDouble(offsets[1]));}
        catch(NumberFormatException e){return null;}
    }

    void saveGyroCalibration(String address,int variant,int axes,AirMouse.Calibration calibration){
        if(calibration==null||find(controllers(),address,variant)==null)return;
        prefs.edit().putString(calibrationKey(address,variant,axes),calibration.x+"/"+calibration.y).apply();
    }

    boolean autoReconnectPaused(int bootCount){
        return prefs.getInt(DISCONNECTED_BOOT,Integer.MIN_VALUE)==bootCount;
    }
    void pauseAutoReconnect(int bootCount){prefs.edit().putInt(DISCONNECTED_BOOT,bootCount).apply();}
    void resumeAutoReconnect(){prefs.edit().remove(DISCONNECTED_BOOT).apply();}
}
