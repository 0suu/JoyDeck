package com.suu.joydeck;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

public final class LocalMouseStartup extends Service {
    private static final String CHANNEL="local_mouse_startup";
    private static final int NOTIFICATION=23;
    private final Handler main=new Handler(Looper.getMainLooper());
    private long bluetoothDeadline;
    private int finishedStart;
    private final Runnable retryBluetooth=this::reconnectBluetooth;

    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent i){
            if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())||!LocalMouseRecovery.autoRecoverAtBoot(c)||!LocalMouseRecovery.enabled(c)
                ||JoyService.autoReconnectPaused(c)||!JoyService.hasRememberedJoyCon(c)
                ||c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return;
            try {
                Log.i("JoyDeckLocalMouse","AURA boot completed; starting mouse recovery");
                c.startForegroundService(new Intent(c,LocalMouseStartup.class).setAction(Intent.ACTION_BOOT_COMPLETED));
            } catch(SecurityException|IllegalStateException e){
                Log.w("JoyDeckLocalMouse","Startup preparation could not begin");
            }
        }
    }

    @Override public IBinder onBind(Intent intent){return null;}

    @Override public int onStartCommand(Intent intent,int flags,int id){
        try{
            promote();
        }catch(SecurityException|IllegalStateException e){
            Log.w("JoyDeckLocalMouse","Startup preparation could not enter the foreground",e);
            stopSelf(id);
            return START_NOT_STICKY;
        }
        if(intent==null||!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            stopSelf(id);
            return START_NOT_STICKY;
        }
        if(bluetoothDeadline==0){
            bluetoothDeadline=SystemClock.elapsedRealtime()+40_000;
            reconnectBluetooth();
        }
        if(!LocalMouseRecovery.prepareAtBoot(this,result->finishStart(id)))finishStart(id);
        return START_NOT_STICKY;
    }

    private void promote(){
        String label=UiLanguage.text(this,"カーソル操作を準備中","Preparing cursor control");
        NotificationManager notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,label,NotificationManager.IMPORTANCE_LOW));
        Notification notice=new Notification.Builder(this,CHANNEL).setContentTitle("JoyDeck")
            .setContentText(label).setSmallIcon(R.drawable.ic_notification).build();
        startForeground(NOTIFICATION,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
    }

    private void reconnectBluetooth(){
        if(LocalMouseRecovery.autoRecoverAtBoot(this)&&LocalMouseRecovery.enabled(this)&&!JoyService.autoReconnectPaused(this)
            &&JoyService.hasRememberedJoyCon(this)
            &&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
            &&checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED){
            BluetoothManager manager=getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            try{
                int state=adapter==null?BluetoothAdapter.STATE_OFF:adapter.getState();
                if(state==BluetoothAdapter.STATE_ON)JoyService.tryAutoReconnect(this);
                else if(state==BluetoothAdapter.STATE_TURNING_ON&&SystemClock.elapsedRealtime()<bluetoothDeadline){
                    main.postDelayed(retryBluetooth,500);
                    return;
                }
            }catch(SecurityException e){Log.w("JoyDeckLocalMouse","Bluetooth permission changed during startup");}
        }
        bluetoothDeadline=0;
        if(finishedStart!=0)stopSelf(finishedStart);
    }

    private void finishStart(int id){
        finishedStart=Math.max(finishedStart,id);
        if(bluetoothDeadline==0)stopSelf(id);
    }

    @Override public void onDestroy(){
        main.removeCallbacks(retryBluetooth);
        super.onDestroy();
    }
}
