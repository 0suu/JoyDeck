package com.suu.joydeck;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

public final class BootDebuggingSettingsTest {
    private static int assertions;

    private static void check(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
        assertions++;
    }

    private static final class Fixture implements BootDebuggingSettings.DeviceSettings {
        final Map<String,Object> values=new HashMap<>();
        final SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(
            BootDebuggingSettingsTest.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(proxy,method,args)->{
                switch(method.getName()){
                    case "contains": return values.containsKey(args[0]);
                    case "getBoolean":
                    case "getInt": return values.getOrDefault(args[0],args[1]);
                    case "edit": return editor();
                    default: throw new AssertionError(method.getName());
                }
            });
        int boot=100;
        int writes;
        boolean permission=true;
        boolean developers=true;
        boolean wireless;
        boolean persist=true;

        Fixture(){values.put("enabled",true);}

        private Object editor(){
            Map<String,Object> pending=new HashMap<>();
            return Proxy.newProxyInstance(BootDebuggingSettingsTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class},(proxy,method,args)->{
                    switch(method.getName()){
                        case "putBoolean":
                        case "putInt": pending.put((String)args[0],args[1]);return proxy;
                        case "apply": values.putAll(pending);return null;
                        case "commit":
                            if(persist)values.putAll(pending);
                            return persist;
                        default: throw new AssertionError(method.getName());
                    }
                });
        }

        @Override public boolean canWrite(){return permission;}
        @Override public int bootCount(){return boot;}
        @Override public boolean needsWirelessDebugging(){return developers&&!wireless;}
        @Override public void enableWirelessDebugging(){
            check(values.get("last_debug_boot").equals(boot),"boot must be persisted before changing Android settings");
            wireless=true;
            writes++;
        }

        boolean consent(){return BootDebuggingSettings.setEnabled(prefs,this,true);}
        void setAutoRecover(boolean enable){BootDebuggingSettings.setAutoRecoverAtBoot(prefs.edit(),enable);}
        void restore(boolean atBoot,boolean current){BootDebuggingSettings.restore(prefs,this,atBoot,current);}
    }

    private static void testAutoRecoverChoice(){
        Fixture f=new Fixture();
        check(!BootDebuggingSettings.bootChoiceMade(f.prefs)&&!BootDebuggingSettings.autoRecoverAtBoot(f.prefs),
            "existing paired users are still unanswered and automatic recovery is off");
        check(!f.consent()&&!BootDebuggingSettings.bootChoiceMade(f.prefs),
            "enabling privileged recovery cannot bypass or answer the basic choice");

        f.permission=false;
        f.values.put("enabled",false);
        f.setAutoRecover(false);
        f.values.put("enabled",true);
        check(BootDebuggingSettings.bootChoiceMade(f.prefs)&&!BootDebuggingSettings.autoRecoverAtBoot(f.prefs),
            "an explicit no needs no permissions and remains answered after manual pairing");
        check(!f.consent(),"manual pairing after a no cannot enable privileged recovery");
        f.setAutoRecover(true);
        check(BootDebuggingSettings.bootChoiceMade(f.prefs)&&BootDebuggingSettings.autoRecoverAtBoot(f.prefs)
            &&!BootDebuggingSettings.enabled(f.prefs),"the yes answer persists without enabling the separate privileged choice");
        f.permission=true;
        f.persist=false;
        check(!f.consent()&&BootDebuggingSettings.autoRecoverAtBoot(f.prefs),
            "failure to persist privileged recovery leaves the basic choice on");
        f.persist=true;
        check(f.consent(),"the separate privileged choice can be enabled after a yes");
        f.permission=false;
        f.setAutoRecover(false);
        check(BootDebuggingSettings.bootChoiceMade(f.prefs)&&!BootDebuggingSettings.autoRecoverAtBoot(f.prefs)
            &&!BootDebuggingSettings.enabled(f.prefs),"turning basic recovery off also clears privileged recovery without permission");
        f.setAutoRecover(true);
        check(BootDebuggingSettings.bootChoiceMade(f.prefs)&&!BootDebuggingSettings.enabled(f.prefs),
            "turning basic recovery back on keeps the privileged choice off and the first-run question answered");

        f.permission=true;
        check(f.consent(),"privileged recovery can be turned on again explicitly");
        BootDebuggingSettings.setAutoRecoverAtBoot(f.prefs.edit().putBoolean("enabled",false),false);
        check(!f.prefs.getBoolean("enabled",true)&&BootDebuggingSettings.bootChoiceMade(f.prefs)
            &&!BootDebuggingSettings.autoRecoverAtBoot(f.prefs)&&!BootDebuggingSettings.enabled(f.prefs),
            "stopping local recovery records the no answer and disables both boot choices");
    }

    public static void main(String[] args){
        testAutoRecoverChoice();
        Fixture f=new Fixture();
        check(!BootDebuggingSettings.enabled(f.prefs),"existing local mouse users default to no boot consent");
        f.restore(true,true);
        check(f.writes==0&&f.values.size()==1,"no consent leaves both Android and stored boot unchanged");

        f.setAutoRecover(true);
        f.permission=false;
        check(!f.consent()&&!BootDebuggingSettings.enabled(f.prefs),"a missing permission prevents opt-in");
        f.permission=true;
        f.boot=-1;
        check(!f.consent(),"an unavailable boot count prevents opt-in");
        f.boot=100;
        check(f.consent()&&BootDebuggingSettings.enabled(f.prefs),"explicit consent persists");
        f.restore(true,true);
        check(f.writes==0,"opt-in cannot write during the boot it was enabled in");

        f.boot++;
        f.restore(false,true);
        check(f.writes==0,"manual recovery cannot change Android settings");
        f.permission=false;
        f.restore(true,true);
        check(f.writes==0,"revoked permission prevents the OS write");
        f.permission=true;
        f.restore(true,false);
        check(f.writes==0,"a queued recovery from before stopping cannot write");
        f.persist=false;
        f.restore(true,true);
        check(f.writes==0,"a failed boot record commit prevents the OS write");
        f.persist=true;
        f.restore(true,true);
        check(f.writes==1&&f.wireless,"an eligible boot enables wireless debugging once");
        f.wireless=false;
        f.restore(true,true);
        check(f.writes==1&&!f.wireless,"manual switch-off wins against a second attempt on the same boot");

        f.boot++;
        f.developers=false;
        f.restore(true,true);
        check(f.writes==1,"developer options being off prevents the OS write");
        f.developers=true;
        f.restore(true,true);
        check(f.writes==1,"developer options being enabled later cannot unconsume this boot");

        f.boot++;
        f.values.put("enabled",false);
        f.restore(true,true);
        check(f.writes==1,"disabling local mouse recovery prevents the OS write even with stored consent");
        f.values.put("enabled",true);
        check(BootDebuggingSettings.setEnabled(f.prefs,f,false),"opt-out persists");
        f.restore(true,true);
        check(f.writes==1&&!BootDebuggingSettings.enabled(f.prefs),"opt-out prevents future OS writes");
        System.out.println(assertions+" boot debugging assertions passed");
    }
}
