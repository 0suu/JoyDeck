package com.suu.joydeck;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

public final class HomeMouseSettingsTest {
    private static int assertions;

    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
        assertions++;
    }

    private static Object prefsCall(Map<String,Object> values,String method,Object[] args) {
        switch(method){
            case "getInt":
            case "getBoolean":
            case "getString":
                return values.getOrDefault(args[0],args[1]);
            case "edit":
                Map<String,Object> pending=new HashMap<>();
                return Proxy.newProxyInstance(HomeMouseSettingsTest.class.getClassLoader(),
                    new Class<?>[]{SharedPreferences.Editor.class},(proxy,m,a)->{
                        switch(m.getName()){
                            case "putInt":
                            case "putString":
                            case "putBoolean": pending.put((String)a[0],a[1]);return proxy;
                            case "remove": pending.put((String)a[0],null);return proxy;
                            case "apply":
                                pending.forEach((key,value)->{
                                    if(value==null)values.remove(key);
                                    else values.put(key,value);
                                });
                                return null;
                            default: throw new AssertionError(m.getName());
                        }
                    });
            default: throw new AssertionError(method);
        }
    }

    private static void checkGyroCalibrationStorage(SharedPreferences prefs,JoyConRegistration registration,
                                                    RememberedJoyCon controller){
        String address=controller.address;
        int variant=controller.variant;
        check(registration.gyroCalibration(address,variant,0)==null,"an existing registration starts without a calibration");
        registration.saveGyroCalibration(address,variant,0,AirMouse.Calibration.of(17.25,-27.5));
        JoyConRegistration reopened=new JoyConRegistration(prefs);
        AirMouse.Calibration restored=reopened.gyroCalibration(address,variant,0);
        check(restored!=null&&restored.x==17.25&&restored.y==-27.5,"saved offsets survive a new registration reader exactly");
        check(reopened.gyroCalibration(address,variant,1)==null,"another axis layout starts without a calibration");
        check(reopened.gyroCalibration(address,JoyPacket.LEFT,0)==null,"the other variant cannot reuse the calibration");
        check(reopened.gyroCalibration("01:23:45:67:89:AC",variant,0)==null,"another controller cannot reuse the calibration");
        reopened.saveGyroCalibration(address,variant,1,AirMouse.Calibration.of(-24,36));
        reopened.saveGyroCalibration(address,variant,0,AirMouse.Calibration.of(30,55));
        check(registration.gyroCalibration(address,variant,0).x==30,"the completed recalibration replaces the previous offsets");
        check(registration.gyroCalibration(address,variant,1).x==-24,"the other layout keeps its offsets");
    }

    private static void checkMouseStatus(){
        HomeMouseStatus.Bluetooth on=HomeMouseStatus.Bluetooth.ON, unknown=HomeMouseStatus.Bluetooth.UNKNOWN;
        JoyLinkState connected=JoyLinkState.READY;
        GlobalMouse.State ready=GlobalMouse.State.READY, off=GlobalMouse.State.OFF, failed=GlobalMouse.State.FAILED;
        check(HomeMouseStatus.resolve(HomeMouseStatus.Bluetooth.MISSING_PERMISSION,connected,ready,false,false,false,false)==HomeMouseStatus.PERMISSION,"revoked permission masks stale ready");
        check(HomeMouseStatus.resolve(HomeMouseStatus.Bluetooth.UNSUPPORTED,connected,ready,false,false,false,false)==HomeMouseStatus.NO_BLUETOOTH,"missing adapter masks stale ready");
        check(HomeMouseStatus.resolve(HomeMouseStatus.Bluetooth.OFF,connected,ready,false,false,false,false)==HomeMouseStatus.BLUETOOTH_OFF,"disabled adapter masks stale ready");
        check(HomeMouseStatus.resolve(unknown,JoyLinkState.BLUETOOTH_OFF,ready,false,false,false,false)==HomeMouseStatus.BLUETOOTH_OFF,"unknown adapter uses service status");
        check(HomeMouseStatus.resolve(unknown,JoyLinkState.BLUETOOTH_PERMISSION,ready,false,false,false,false)==HomeMouseStatus.PERMISSION,"unknown permission uses service status");
        check(HomeMouseStatus.resolve(on,JoyLinkState.BLUETOOTH_OFF,ready,false,false,false,false)==HomeMouseStatus.DISCONNECTED,"adapter now on clears stale Bluetooth off");
        check(HomeMouseStatus.resolve(on,JoyLinkState.BLUETOOTH_PERMISSION,ready,false,false,false,false)==HomeMouseStatus.DISCONNECTED,"permission now granted clears stale denial");
        check(HomeMouseStatus.resolve(on,JoyLinkState.LOST,ready,true,true,true,true)==HomeMouseStatus.LOST,"lost link overrides every output flag");
        check(HomeMouseStatus.resolve(on,JoyLinkState.RECONNECT_FAILED,off,false,false,false,false)==HomeMouseStatus.RECONNECT_FAILED,"retry failure remains distinguishable");
        check(HomeMouseStatus.resolve(on,connected,off,false,true,false,true)==HomeMouseStatus.HAND_PAUSED,"hand pause intentionally stops output");
        check(HomeMouseStatus.resolve(on,connected,off,false,true,true,true)==HomeMouseStatus.INPUT_PAUSED,"missing input overrides intentional hand pause");
        check(HomeMouseStatus.resolve(on,connected,failed,false,true,true,true)==HomeMouseStatus.OUTPUT_FAILED,"unexpected failure overrides hand and input pause");
        check(HomeMouseStatus.resolve(on,connected,off,false,false,true,true)==HomeMouseStatus.OUTPUT_OFF,"unexpected output shutdown overrides input pause");
        check(HomeMouseStatus.resolve(on,connected,failed,true,false,true,false)==HomeMouseStatus.OUTPUT_STARTING,"failure under recovery is starting");
        check(HomeMouseStatus.resolve(on,connected,off,true,false,false,false)==HomeMouseStatus.OUTPUT_STARTING,"off under recovery is starting");
        check(HomeMouseStatus.resolve(on,connected,GlobalMouse.State.STARTING,false,false,true,true)==HomeMouseStatus.OUTPUT_STARTING,"starting precedes calibration");
        check(HomeMouseStatus.resolve(on,connected,ready,false,true,true,true)==HomeMouseStatus.INPUT_PAUSED,"stale ready and hand pause cannot mask inactive input");
        check(HomeMouseStatus.resolve(on,connected,ready,false,false,false,true)==HomeMouseStatus.CALIBRATING,"calibrating with ready output");
        check(HomeMouseStatus.resolve(on,connected,ready,false,false,false,false)==HomeMouseStatus.READY,"ready for input");
    }

    public static void main(String[] args) {
        checkMouseStatus();
        Map<String,Object> values=new HashMap<>();
        SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(HomeMouseSettingsTest.class.getClassLoader(),
            new Class<?>[]{SharedPreferences.class},(proxy,m,a)->prefsCall(values,m.getName(),a));
        HomeMouseSettings settings=new HomeMouseSettings(prefs);
        check(settings.mode()==0&&settings.gainFor(0)==.22f&&settings.gyroPercent()==300&&settings.gainFor(1)==6f,
            "fresh defaults display 300 percent and double gyro movement");
        check(settings.preferHands()&&settings.fastBle()&&!settings.invertX(),"fresh misc defaults");
        check(Arrays.equals(settings.bindings(),ButtonBindings.defaults()),"fresh settings use the current default bindings");
        check(values.isEmpty(),"reading settings does not write defaults to storage");
        check(settings.adjustSensitivity(JoyInput.OFF,20)==0&&values.isEmpty(),"off ignores sensitivity buttons");
        check(settings.adjustSensitivity(JoyInput.GYRO,20)==320&&settings.gainFor(1)==6.4f
            &&values.size()==1,"gyro changes by displayed points and preserves the multiplier");
        check(settings.adjustSensitivity(JoyInput.OPTICAL,-20)==2&&settings.gyroPercent()==320,"optical changes independently");
        check(settings.adjustSensitivity(JoyInput.OPTICAL,-20)==0,"no announcement at optical minimum");
        settings.saveSensitivities(193,993,120);
        check(settings.adjustSensitivity(JoyInput.OPTICAL,20)==200&&settings.adjustSensitivity(JoyInput.GYRO,20)==1000,
            "partial steps stop at each maximum");
        check(settings.adjustSensitivity(JoyInput.GYRO,20)==0&&settings.adjustSensitivity(JoyInput.OPTICAL,20)==0,
            "no announcement at maximum");
        settings.saveSensitivities(37,109,120);
        check(settings.adjustSensitivity(JoyInput.GYRO,-20)==100&&settings.adjustSensitivity(JoyInput.GYRO,-20)==0,
            "gyro lower bound");
        check(new HomeMouseSettings(prefs).gyroPercent()==100&&settings.opticalPercent()==37&&settings.scrollPercent()==120,
            "steps persist without touching other sliders");
        HomeMouseSettings.Preview preview=new HomeMouseSettings.Preview();
        preview.update(100,460,180);
        check(preview.gainFor(settings,JoyInput.OPTICAL)==1f&&preview.scrollPercent(settings)==180,
            "a settings reload keeps the live preview");
        preview.save(settings);
        check(settings.adjustSensitivity(JoyInput.OPTICAL,20)==120,"increase starts at dragged optical value");
        preview.save(settings);
        check(settings.opticalPercent()==120&&settings.scrollPercent()==180,
            "releasing the slider cannot overwrite the step or reset scroll");
        preview.update(120,550,180);
        preview.save(settings);
        check(settings.adjustSensitivity(JoyInput.GYRO,-20)==530&&preview.percent(settings,JoyInput.GYRO)==530,
            "gyro decrease and feedback use the latest value");
        values.clear();
        values.put("gain",67);
        values.put("gainGyro",22);
        check(settings.opticalPercent()==HomeMouseSettings.OPTICAL_DEFAULT&&settings.gyroPercent()==100&&values.get("gainGyro").equals(22),
            "reading a stored gyro setting below the new minimum does not rewrite it");
        settings.saveAdvancedOptions(999,-100,true,true,true,false,false);
        check(settings.mode()==0&&settings.axes()==2&&settings.smoothing()==0,"advanced options normalize tuning values without changing mode");
        check(settings.gainFor(0)==.22f&&settings.gainFor(1)==2f&&values.get("gainGyro").equals(22),
            "advanced options do not write sensitivities");
        check(!values.containsKey("mode")&&!values.containsKey("gainOptical")&&!values.containsKey("gainScroll"),
            "advanced options leave missing mode and sensitivity keys untouched");
        check(settings.invertX()&&settings.invertY()&&settings.swapButtons()&&!settings.fastBle()&&!settings.preferHands(),"flags round trip");
        settings.setMode(1);
        check(settings.mode()==1&&settings.gyroPercent()==100&&settings.invertX(),"controller mode change cannot overwrite the rest of the profile");
        settings.saveSensitivities(51,22,999);
        check(settings.gainFor(0)==.51f&&settings.gainFor(1)==2f&&values.get("gainGyro").equals(100)
            &&settings.scrollPercent()==WheelRepeat.MAX_PERCENT,"saving bounds gyro and scroll sensitivities");
        settings.saveSensitivities(51,1500,120);
        check(settings.gyroPercent()==1000&&values.get("gainGyro").equals(1000)&&settings.gainFor(1)==20f,
            "the gyro maximum displays 1000 percent and applies 2000 percent movement");
        settings.saveSensitivities(99,144,120);
        check(settings.opticalPercent()==99&&settings.gyroPercent()==144&&settings.scrollPercent()==120,
            "three sensitivity values round trip");
        check(settings.mode()==1&&settings.invertX()&&settings.smoothing()==0,"sensitivity edits keep other options");
        settings.setMode(JoyInput.OFF);
        check(new HomeMouseSettings(prefs).mode()==JoyInput.OFF,"off survives a settings reload");
        values.put("mode",99);
        check(settings.mode()==JoyInput.OPTICAL,"unknown stored mode falls back to optical");
        int[] map=settings.bindings();
        map[ButtonBindings.STICK_PRESS]=ButtonBindings.CALIBRATE;
        map[ButtonBindings.COUNT+ButtonBindings.STICK_PRESS]=ButtonBindings.NONE;
        map[ButtonBindings.HOME_OR_CAPTURE]=ButtonBindings.NONE;
        map[ButtonBindings.STICK_UP]=ButtonBindings.NONE;
        map[3]=ButtonBindings.SENSITIVITY_UP;
        map[ButtonBindings.COUNT+3]=ButtonBindings.SENSITIVITY_DOWN;
        map[ButtonBindings.COUNT+4]=ButtonBindings.OFF_MODE;
        settings.saveBindings(map);
        check(settings.bindings()[ButtonBindings.STICK_PRESS]==ButtonBindings.CALIBRATE,"explicit short-press assignment is retained");
        check(settings.bindings()[ButtonBindings.COUNT+ButtonBindings.STICK_PRESS]==ButtonBindings.NONE,"new disabled long press persists");
        check(Arrays.equals(settings.bindings(),map),"saved bindings, including disabled defaults, survive reload");
        for(String key:values.keySet()){
            if(!key.equals("gain"))check(HomeMouseSettings.affectsInput(key),"reload input after changing "+key);
        }
        check(HomeMouseSettings.isSensitivityKey("gainOptical")&&HomeMouseSettings.isSensitivityKey("gainGyro")
            &&HomeMouseSettings.isSensitivityKey("gainScroll"),"only sensitivity changes use immediate tuning");
        check(!HomeMouseSettings.isSensitivityKey(null)&&!HomeMouseSettings.isSensitivityKey("mode")
            &&!HomeMouseSettings.isSensitivityKey("binding0"),"clear, mode and bindings require full reload");
        check(HomeMouseSettings.affectsInput(null),"clearing preferences reloads the input defaults");
        check(!HomeMouseSettings.affectsInput(HomeMouseSettings.LANGUAGE)
            &&!HomeMouseSettings.affectsInput(HomeMouseSettings.NEARBY_SETTINGS)
            &&!HomeMouseSettings.affectsInput(HomeMouseSettings.NOTIFICATIONS_PROMPTED),
            "UI language and permission prompts do not reload mouse input");
        values.put("binding4",3);
        values.put("holdBinding4",19);
        check(settings.bindings()[4]==ButtonBindings.NONE&&settings.bindings()[ButtonBindings.COUNT+4]==ButtonBindings.NONE,
            "removed actions are unassigned");
        check(!JoyLinkState.IDLE.active()&&JoyLinkState.SCANNING.active()&&JoyLinkState.CONNECTING.active()&&JoyLinkState.READY.active(),
            "active lifecycle states");
        check(!JoyLinkState.RECONNECT_FAILED.active(),"failed reconnect remains actionable");

        JoyConRegistration registration=new JoyConRegistration(prefs);
        RememberedJoyCon controller=RememberedJoyCon.of("01:23:45:67:89:AB",JoyPacket.RIGHT,RememberedJoyCon.RANDOM);
        values.put("remembered",controller.encode());
        check(registration.controllers().size()==1,"a saved controller from the previous version is loaded");
        checkGyroCalibrationStorage(prefs,registration,controller);
        RememberedJoyCon second=RememberedJoyCon.of("01:23:45:67:89:AC",JoyPacket.RIGHT,RememberedJoyCon.PUBLIC);
        registration.remember(second);
        JoyConRegistration reopened=new JoyConRegistration(prefs);
        check(reopened.controllers().size()==2,"adding a controller retains the existing registration");
        check(JoyConRegistration.find(reopened.controllers(),controller.address,controller.variant)!=null&&
            JoyConRegistration.find(reopened.controllers(),second.address,second.variant)!=null,
            "either saved controller can be selected by its SYNC address");
        check(JoyConRegistration.find(reopened.controllers(),second.address,JoyPacket.LEFT)==null,
            "a matching address still requires the registered variant");
        check(reopened.gyroCalibration(second.address,second.variant,0)==null,
            "the new controller calibrates even when the first controller uses the same layout");
        reopened.saveGyroCalibration(second.address,second.variant,0,AirMouse.Calibration.of(41,52));
        check(reopened.gyroCalibration(controller.address,controller.variant,0).x==30&&
            reopened.gyroCalibration(second.address,second.variant,0).x==41,
            "the two registered controllers retain separate calibration values");
        registration.remember(second);
        check(registration.controllers().size()==2,"registering an existing controller does not add a duplicate");
        check(!registration.autoReconnectPaused(32),"a saved Joy-Con can reconnect");
        registration.pauseAutoReconnect(32);
        check(registration.controllers().size()==2,"disconnect keeps all registrations");
        check(registration.gyroCalibration(controller.address,controller.variant,0)!=null,"disconnect keeps the calibration");
        check(registration.autoReconnectPaused(32)&&!registration.autoReconnectPaused(33),
            "disconnect pauses automatic reconnect for this boot");
        registration.resumeAutoReconnect();
        check(!registration.autoReconnectPaused(32),"manual connect clears the pause");
        check(registration.forget(controller)&&registration.controllers().size()==1,"forget removes the selected controller");
        check(registration.gyroCalibration(controller.address,controller.variant,0)==null&&
            registration.gyroCalibration(controller.address,controller.variant,1)==null,"forget removes every layout's calibration");
        check(registration.gyroCalibration(second.address,second.variant,0).x==41,"forget keeps the other controller's calibration");
        check(registration.forget(second)&&registration.controllers().isEmpty(),"forgetting the last controller also removes the legacy entry");
        check(!JoyLinkState.BLUETOOTH_OFF.retryable()&&!JoyLinkState.BLUETOOTH_PERMISSION.retryable(),
            "Bluetooth off and revoked permission are not transient retries");
        System.out.println(assertions+" Home settings and link-contract assertions passed");
    }
}
