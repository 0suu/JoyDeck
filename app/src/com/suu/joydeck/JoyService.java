package com.suu.joydeck;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;
import java.util.*;
import static com.suu.joydeck.JoyPacket.*;

public final class JoyService extends Service {
    private static final int NID=21, MANUFACTURER=0x0553;
    private static final String CHANNEL="joydeck_controller", CONNECT="connect", RECONNECT="reconnect";
    private static final String START_GENERATION="startGeneration";
    private static final long RESCAN_DELAY_MS=800, SCAN_THROTTLE_RETRY_MS=30_000, SYNC_CONNECT_MS=8_000, REPORT_CHECK_MS=200;
    private static final UUID INPUT_SERVICE=UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd0");
    private static final UUID INPUT_REPORT=UUID.fromString("ab7de9be-89fe-49ad-828f-118f09df7fd2");
    private static final UUID RUMBLE_L=UUID.fromString("289326cb-a471-485d-a8f4-240c14f18241");
    private static final UUID RUMBLE_R=UUID.fromString("fa19b0fb-cd1f-46a7-84a1-bbb09e00c149");
    private static final UUID COMMAND_CHARACTERISTIC=UUID.fromString("649d4ac9-8eb7-4e6c-af44-1ea54fe5f005");
    private static final UUID CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final byte[] ENABLE_INPUT={12,(byte)145,1,2,0,4,0,0,(byte)255,0,0,0};
    private static final byte[] CONFIGURE_INPUT={12,(byte)145,1,4,0,4,0,0,(byte)255,0,0,0};
    private static final Object lock=new Object();
    private static JoyLinkState status=JoyLinkState.IDLE;
    private static volatile JoyService running;
    private static final ConnectionStarts starts=new ConnectionStarts();
    private long sessionGeneration;
    private int lastStartId;
    private static final InputDiagnostics DIAGNOSTICS=new InputDiagnostics();
    static void diagnosticMode(int mode){
        if(!DIAGNOSTICS.setMode(mode))return;
        JoyService s=running;
        if(s!=null)s.mouse.rearmOutput();
    }
    static void resumeDiagnosticMouse(){
        JoyService s=running;
        if(s!=null&&s.mouse.handPaused())s.resumeHandMouse();
    }
    static InputDiagnostics.Sample diagnosticSample(){return DIAGNOSTICS.sample(SystemClock.elapsedRealtime());}
    static long diagnosticHistoryRevision(){return DIAGNOSTICS.revision();}
    static InputDiagnostics.Press[] diagnosticHistory(){return DIAGNOSTICS.history();}
    private final Handler main=new Handler(Looper.getMainLooper());
    private final GlobalMouse global=new GlobalMouse();
    private final MouseDispatcher mouse=new MouseDispatcher(global,DIAGNOSTICS);
    private final JoyFeedback<BluetoothGatt> feedback=new JoyFeedback<>(new JoyFeedback.Scheduler(){
        @Override public long now(){return SystemClock.elapsedRealtime();}
        @Override public void postDelayed(Runnable action,long delayMs){main.postDelayed(action,delayMs);}
    },new JoyFeedback.Output<BluetoothGatt>(){
        @Override public boolean isStreaming(BluetoothGatt connection){
            return setup.owns(connection)&&setup.streaming()&&!stopRequested;
        }
        @Override public boolean hasRumble(BluetoothGatt connection){
            return setup.owns(connection)&&setup.streaming()&&rumble!=null;
        }
        @Override public boolean rumble(BluetoothGatt connection,int sequence,boolean active){
            return writeFeedbackRumble(connection,sequence,active);
        }
        @Override public boolean command(BluetoothGatt connection,byte[] data){
            return writeFeedbackCommand(connection,data);
        }
        @Override public void pulseQueued(){logStatus("Joy-Con feedback pulse queued");}
        @Override public void playerLedsQueued(int player){logStatus("Joy-Con player "+player+" LED pattern queued");}
    });
    private final Handler settingsChanges=new Handler(Looper.getMainLooper());
    private final Runnable reloadSettings=this::applySettings;
    private final SharedPreferences.OnSharedPreferenceChangeListener settingsListener=(prefs,key)->{
        if(!HomeMouseSettings.affectsInput(key))return;
        settingsChanges.removeCallbacks(reloadSettings);
        // A queued input report must see the UI mode when resolving simultaneous shortcuts.
        if(HomeMouseSettings.isModeKey(key))applySettings();
        else settingsChanges.post(reloadSettings);
    };
    private HomeMouseSettings settings;
    private static final HomeMouseSettings.Preview sensitivityPreview=new HomeMouseSettings.Preview();
    private Toast sensitivityToast;
    private int pendingMode=JoyInput.OFF;
    private final Runnable announceSensitivity=this::showSensitivity;
    private JoyConRegistration registration;
    private BluetoothLeScanner scanner;
    private ScanCallback scan;
    private BluetoothGattCharacteristic write,rumble;
    private final GattSetup<BluetoothGatt> setup=new GattSetup<>(new GattSetup.Operations<BluetoothGatt>(){
        public boolean requestMtu(BluetoothGatt g,int mtu){return g.requestMtu(mtu);}
        public boolean discoverServices(BluetoothGatt g){return g.discoverServices();}
        public boolean subscribe(BluetoothGatt g){return subscribeToReports(g);}
        public boolean enableInput(BluetoothGatt g){return send(g,ENABLE_INPUT);}
        public boolean configureInput(BluetoothGatt g){return send(g,CONFIGURE_INPUT);}
        public void after(BluetoothGatt g,long delayMs,Runnable action){postGatt(g,delayMs,action);}
        public void fail(JoyLinkState reason){JoyService.this.fail(reason);}
    });
    private enum ConnectionAttempt {
        NONE, PAIRING, SEARCHING_SAVED, RECOVERING_LINK, SYNC_WAKE;
        boolean reconnecting(){return this!=NONE&&this!=PAIRING;}
    }
    private volatile ConnectionAttempt connectionAttempt=ConnectionAttempt.NONE;
    private int currentModel;
    private final InputSilence silence=new InputSilence();
    private boolean fast, preferHands;
    private volatile boolean stopRequested;
    private List<RememberedJoyCon> reconnectProfiles=Collections.emptyList();
    private long syncAdvertisementNanos;
    private final ReconnectBudget reconnectBudget=new ReconnectBudget();
    private final Runnable resumeRememberedScan=this::waitForRemembered;
    private final BroadcastReceiver waitConditions=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(addingController()){
                int bluetoothState=intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,BluetoothAdapter.STATE_ON);
                if(!interactive()||bluetoothState==BluetoothAdapter.STATE_OFF)resumeSavedWait();
                return;
            }
            waitForRemembered();
        }
    };
    private final MouseOutputRetry outputRetry=new MouseOutputRetry(this::connectSavedMouse,this::prepareMouseOutput);
    private volatile long outputGeneration;
    private volatile boolean gyroReady;
    private boolean rumbleWhenGyroReady;
    private final MouseDispatcher.Host mouseHost=new MouseDispatcher.Host(){
        @Override public void log(String message){logStatus(message);}
        @Override public void onModeRequested(int mode){switchModeFromButton(mode);}
        @Override public void onFrameMapped(JoyInput.Frame frame){
            updateGyroCalibration(frame);
            if(frame.triggers(ButtonBindings.SENSITIVITY_UP)||frame.triggers(ButtonBindings.SENSITIVITY_DOWN))
                adjustSensitivity(frame.sensitivityStep());
        }
        @Override public void onHandPauseStarting(){outputGeneration++;}
        @Override public boolean mayResumeHandOutput(){return setup.streaming()&&!stopRequested;}
        @Override public void onHandOutputResumed(long now){prepareMouseAfterResume(now);}
    };
    private void logStatus(String message){
        Log.i("JoyDeckStatus",message);
    }

    static boolean startForMouse(Context context){
        return enqueueStart(context,CONNECT,true);
    }
    static boolean reconnectForMouse(Context context){
        return hasRememberedJoyCon(context)&&enqueueStart(context,RECONNECT,true);
    }
    static boolean tryAutoReconnect(Context context){
        return hasRememberedJoyCon(context)&&enqueueStart(context,RECONNECT,false);
    }
    private static boolean enqueueStart(Context context,String action,boolean manual){
        if(!LocalMouseRecovery.supported()||!blePermissions(context)||(!manual&&autoReconnectPaused(context)))return false;
        long generation=starts.request();
        if(generation==0)return false;
        Intent intent=new Intent(context,JoyService.class).setAction(action).putExtra(START_GENERATION,generation);
        try {
            context.startForegroundService(intent);
        } catch(SecurityException|IllegalStateException e){
            starts.finish(generation);
            return false;
        }
        if(manual)new JoyConRegistration(context).resumeAutoReconnect();
        return true;
    }
    private static int bootCount(Context context){
        return Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
    }
    static boolean autoReconnectPaused(Context context){
        return new JoyConRegistration(context).autoReconnectPaused(bootCount(context));
    }
    public static boolean hasRememberedJoyCon(Context context){return !new JoyConRegistration(context).controllers().isEmpty();}
    static boolean connectionRequested(){return starts.hasRequest();}
    static boolean canAddJoyCon(){
        JoyService service=running;
        return service!=null&&service.waitingForSavedControllers();
    }
    static boolean addingJoyCon(){
        JoyService service=running;
        return service!=null&&service.addingController();
    }
    static void toggleAddingJoyCon(){
        JoyService service=running;
        if(service==null||service.stopRequested||!starts.isCurrent(service.sessionGeneration))return;
        if(service.addingController())service.resumeSavedWait();
        else if(service.waitingForSavedControllers()){
            service.clearLink();
            service.beginPairing();
        }
    }
    private boolean addingController(){return connectionAttempt==ConnectionAttempt.PAIRING&&!reconnectProfiles.isEmpty();}
    private boolean waitingForSavedControllers(){return !addingController()&&!reconnectProfiles.isEmpty()&&link()==JoyLinkState.SCANNING;}
    private void resumeSavedWait(){
        clearLink();
        waitForRemembered();
    }
    private static boolean blePermissions(Context context){
        return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED&&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED;
    }
    static void forgetJoyCon(Context context,RememberedJoyCon controller){
        JoyConRegistration saved=new JoyConRegistration(context);
        if(!saved.forget(controller))return;
        List<RememberedJoyCon> remaining=saved.controllers();
        if(remaining.isEmpty()){
            disconnect(context);
            return;
        }
        JoyService service=running;
        if(service==null||service.stopRequested||!starts.isCurrent(service.sessionGeneration)){
            tryAutoReconnect(context);
            return;
        }
        BluetoothGatt connection=service.setup.connection();
        if(!service.reconnectProfiles.isEmpty()||
           (connection!=null&&controller.matches(connection.getDevice().getAddress(),service.currentModel))){
            service.clear();
            service.reconnectProfiles=remaining;
            service.waitForRemembered();
        }
    }
    static void disconnect(Context context){
        new JoyConRegistration(context).pauseAutoReconnect(bootCount(context));
        boolean stopNow=starts.cancel();
        JoyService service=running;
        if(service!=null){
            service.stopRequested=true;
            service.outputGeneration++;
            service.global.close();
            if(stopNow)service.stopSelf(service.lastStartId);
        }
        publishReset(JoyLinkState.IDLE);
    }

    public static final class DisconnectReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context context,Intent intent){
            if(starts.isCurrent(intent.getLongExtra(START_GENERATION,0)))disconnect(context);
        }
    }

    static void saveSensitivityPreview(HomeMouseSettings settings){
        sensitivityPreview.save(settings);
    }

    static void previewSensitivity(int opticalPercent,int gyroPercent,int scrollPercent){
        sensitivityPreview.update(opticalPercent,gyroPercent,scrollPercent);
        JoyService service=running;
        if(service==null||service.stopRequested)return;
        int mode=service.mouse.input().mode();
        service.global.tune(mode,HomeMouseSettings.modeGain(mode,opticalPercent,gyroPercent),!service.settings.invertX());
        service.mouse.input().tuneScroll(scrollPercent);
    }
    public static boolean handMousePaused(){
        JoyService service=running;
        return service!=null&&service.mouse.handPaused();
    }
    private void resumeHandMouse(){
        if(!setup.streaming()||stopRequested)return;
        long now=SystemClock.elapsedRealtime();
        mouse.resumeHandOutput(now);
        prepareMouseAfterResume(now);
    }
    private void prepareMouseAfterResume(long now){
        if(!setup.streaming()||stopRequested)return;
        outputRetry.reset();
        checkMouseOutput(now);
        logStatus("Mouse output resumed after hand-input pause");
    }
    public static boolean gyroReady(){
        JoyService service=running;
        return service!=null&&service.gyroReady;
    }
    static void calibrateGyro(){
        JoyService service=running;
        if(service!=null&&!service.stopRequested&&service.mouse.input().gyroMode()){
            service.mouse.input().calibrateGyro();
            service.gyroReady=false;
            service.rumbleWhenGyroReady=true;
        }
    }
    static void centerPointer(){
        JoyService service=running;
        if(service==null||service.stopRequested||!DIAGNOSTICS.permitsSystemActions())return;
        if(service.mouse.handPaused()){
            service.resumeHandMouse();
            service.mouse.deferCenterPointer();
        }else service.mouse.sendCenterPointer(service.mouseHost);
    }
    public static boolean inputPaused(){
        JoyService service=running;
        return service!=null&&service.silence.waiting();
    }
    private void applySettings(){
        if(stopRequested)return;
        JoyInput input=mouse.input();
        if(input.setBindings(settings.bindings()))mouse.rearmOutput();
        int mode=settings.mode();
        boolean modeChanged=input.setMode(mode);
        boolean axesChanged=input.setAxes(settings.axes());
        if(modeChanged){
            mouse.resetHandActivitySums();
            gyroReady=false;
            mouse.rearmPointerOutput();
            boolean streaming=setup.streaming();
            // A live switch already plays the mode cue. A saved gyro mode still signals when ready.
            rumbleWhenGyroReady=!streaming;
            if(streaming)feedback.playMode(setup.connection(),mode);
        }
        if(input.gyroMode()&&setup.streaming()&&(modeChanged||axesChanged))restoreGyroCalibration(setup.connection());
        input.tuneScroll(sensitivityPreview.scrollPercent(settings));
        global.options(settings.invertY(),settings.swapButtons(),settings.smoothing());
        global.tune(mode,sensitivityPreview.gainFor(settings,mode),!settings.invertX());

        boolean newFast=settings.fastBle();
        if(fast!=newFast){
            fast=newFast;
            if(setup.connection()!=null)requestRate(setup.connection());
        }
        boolean newPreferHands=settings.preferHands();
        if(preferHands!=newPreferHands){
            preferHands=newPreferHands;
            if(!preferHands&&mouse.handPaused()&&DIAGNOSTICS.permitsMouse())resumeHandMouse();
            else if(!mouse.handPaused())mouse.resetHandActivity(SystemClock.elapsedRealtime());
        }
    }
    private void adjustSensitivity(int step){
        int mode=settings.mode();
        if(mode==JoyInput.OFF)return;
        if(step!=0){
            sensitivityPreview.save(settings);
            if(settings.adjustSensitivity(mode,step)!=0){
                global.tune(mode,settings.gainFor(mode),!settings.invertX());
                pendingMode=mode;
            }
        }
        // A further press at the limit still postpones the previous change's confirmation.
        if(pendingMode!=JoyInput.OFF){
            settingsChanges.removeCallbacks(announceSensitivity);
            settingsChanges.postDelayed(announceSensitivity,400);
        }
    }

    private void showSensitivity(){
        int mode=pendingMode;
        pendingMode=JoyInput.OFF;
        if(stopRequested||mode==JoyInput.OFF)return;
        int percent=sensitivityPreview.percent(settings,mode);
        String message=mode==JoyInput.GYRO
            ?tr("ジャイロ感度を"+percent+"%にしました","Gyro sensitivity set to "+percent+"%")
            :tr("光学マウス感度を"+percent+"%にしました","Optical sensitivity set to "+percent+"%");
        if(sensitivityToast!=null)sensitivityToast.cancel();
        sensitivityToast=Toast.makeText(this,message,Toast.LENGTH_SHORT);
        sensitivityToast.show();
    }

    private void switchModeFromButton(int mode){
        settings.setMode(mode); // The main-thread preference listener applies the mode synchronously.
        if(mouse.handPaused())resumeHandMouse();
        else mouse.resetHandActivity(SystemClock.elapsedRealtime());
        String name=mode==JoyInput.OPTICAL?"optical":mode==JoyInput.GYRO?"gyro":"off";
        logStatus("Mode changed by button: "+name);
    }
    private void requestRate(BluetoothGatt connection){
        try{connection.requestConnectionPriority(fast?BluetoothGatt.CONNECTION_PRIORITY_HIGH:BluetoothGatt.CONNECTION_PRIORITY_BALANCED);}
        catch(SecurityException|IllegalStateException ignored){}
    }
    static boolean refreshBridge(){
        JoyService service=running;
        if(service==null||service.stopRequested||service.global.outputState()==GlobalMouse.State.READY)return false;
        long generation=service.outputGeneration;
        service.main.post(()->{
            if(running!=service||generation!=service.outputGeneration||!service.wantsMouseOutput()||
                service.global.outputState()==GlobalMouse.State.READY)return;
            service.outputRetry.bridgeAvailable(SystemClock.elapsedRealtime());
        });
        return true;
    }
    private boolean wantsMouseOutput(){
        return setup.streaming()&&!stopRequested&&!mouse.handPaused();
    }
    static void retryMouseOutput(){
        JoyService service=running;
        if(service==null||!service.wantsMouseOutput())return;
        service.outputRetry.retryNow(SystemClock.elapsedRealtime(),service.global.outputState(),
            LocalMouseRecovery.state()==LocalMouseRecovery.Result.STARTING);
    }
    private boolean connectSavedMouse(){
        String credential=BridgeSetup.current(this);
        if(credential==null)return false;
        mouse.outputStarting();
        global.configure(credential);
        logStatus("Connecting the system mouse output");
        return true;
    }
    private boolean prepareMouseOutput(){
        long generation=outputGeneration;
        return LocalMouseRecovery.prepareWhileNeeded(this,()->running==this&&outputGeneration==generation);
    }
    private void checkMouseOutput(long now){
        if(!wantsMouseOutput())return;
        outputRetry.check(now,global.outputState(),LocalMouseRecovery.state()==LocalMouseRecovery.Result.STARTING);
    }
    static GlobalMouse.State output() {
        JoyService s=running;
        return s==null?GlobalMouse.State.OFF:s.global.outputState();
    }
    static GlobalMouse.Failure outputFailure(){
        JoyService s=running;
        return s==null?GlobalMouse.Failure.NONE:s.global.failure();
    }
    static JoyLinkState link() {synchronized(lock){return status;}}
    @Override public IBinder onBind(Intent i) {return null;}
    @Override public void onCreate(){
        super.onCreate();
        settings=new HomeMouseSettings(this);
        registration=new JoyConRegistration(this);
        settings.listen(settingsListener);
        IntentFilter conditions=new IntentFilter(Intent.ACTION_SCREEN_ON);
        conditions.addAction(Intent.ACTION_SCREEN_OFF);
        conditions.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        // These protected broadcasts include Bluetooth events from the system Bluetooth app.
        registerReceiver(waitConditions,conditions,Context.RECEIVER_EXPORTED);
        running=this;
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        lastStartId=id;
        String action=intent==null?null:intent.getAction();
        long generation=intent==null?0:intent.getLongExtra(START_GENERATION,0);
        if(intent==null&&hasRememberedJoyCon(this)&&!autoReconnectPaused(this)){
            action=RECONNECT;
            generation=starts.request();
        }
        boolean reconnect=RECONNECT.equals(action);
        try{
            long notificationGeneration=generation;
            switch(starts.deliver(generation,sessionGeneration,()->startForeground(NID,
                    notification(tr("Joy-Conに接続中","Connecting to Joy-Con"),notificationGeneration),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE))){
                case STOP:
                    // A newer queued request on this service has a different Android startId.
                    stopSelf(id);
                    return START_NOT_STICKY;
                case KEEP_RUNNING: return START_STICKY;
                case START_BLE: break;
            }
        }catch(SecurityException e){
            endStart(generation,id,JoyLinkState.BLUETOOTH_PERMISSION);
            return START_NOT_STICKY;
        }catch(IllegalArgumentException|IllegalStateException e){
            endStart(generation,id,reconnect?JoyLinkState.RECONNECT_FAILED:JoyLinkState.SETUP_ERROR);
            return START_NOT_STICKY;
        }
        sessionGeneration=generation;
        List<RememberedJoyCon> saved=reconnect?registration.controllers():Collections.emptyList();
        if(!LocalMouseRecovery.supported()||autoReconnectPaused(this)||
            (reconnect?saved.isEmpty():!CONNECT.equals(action))){
            endStart(generation,id,JoyLinkState.IDLE);
            return START_NOT_STICKY;
        }
        try {
            if(!blePermissions(this)){fail(JoyLinkState.BLUETOOTH_PERMISSION);return START_NOT_STICKY;}
            clear();
            stopRequested=false;
            reconnectBudget.reset();
            applySettings();
            if(reconnect){
                reconnectProfiles=saved;
                publishReset(JoyLinkState.CONNECTING);
                waitForRemembered();
            }else beginPairing();
        } catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
        catch(IllegalArgumentException|IllegalStateException e){fail(reconnect?JoyLinkState.RECONNECT_FAILED:JoyLinkState.SETUP_ERROR);}
        // Android can restore the wait after reclaiming the service process.
        return START_STICKY;
    }
    private void endStart(long generation,int id,JoyLinkState state){
        if(starts.finish(generation))publishReset(state);
        stopSelf(id);
    }
    private String tr(String ja,String en){return UiLanguage.text(this,ja,en);}
    private Notification notification(String message,long generation) {
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,tr("Joy-Con 2 接続","Joy-Con 2 connection"),NotificationManager.IMPORTANCE_LOW));
        Intent disconnect=new Intent(this,DisconnectReceiver.class).setIdentifier(Long.toString(generation))
            .putExtra(START_GENERATION,generation);
        PendingIntent stop=PendingIntent.getBroadcast(this,0,disconnect,PendingIntent.FLAG_IMMUTABLE);
        Intent launch=getPackageManager().getLaunchIntentForPackage(getPackageName());
        Notification.Builder b=new Notification.Builder(this,CHANNEL)
            .setContentTitle("JoyDeck").setContentText(message).setOngoing(true)
            .setSmallIcon(R.drawable.ic_notification).setOnlyAlertOnce(true).addAction(
                new Notification.Action.Builder(null,tr("切断","Disconnect"),stop).build());
        if(launch!=null) b.setContentIntent(PendingIntent.getActivity(this,0,launch,PendingIntent.FLAG_IMMUTABLE));
        return b.build();
    }
    private void label(String message) {getSystemService(NotificationManager.class).notify(NID,notification(message,sessionGeneration));}
    private BluetoothAdapter bluetoothAdapter(){
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        return manager==null?null:manager.getAdapter();
    }
    private boolean interactive(){return getSystemService(PowerManager.class).isInteractive();}
    private void beginPairing(){
        connectionAttempt=ConnectionAttempt.PAIRING;
        try{
            if(addingController()&&!interactive()){resumeSavedWait();return;}
            BluetoothAdapter adapter=bluetoothAdapter();
            BluetoothLeScanner available=adapter!=null&&adapter.isEnabled()?adapter.getBluetoothLeScanner():null;
            if(available==null)fail(JoyLinkState.BLUETOOTH_OFF);
            else scanForSync(available,true);
        }catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
        catch(IllegalArgumentException|IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
    }
    private void scanForSync(BluetoothLeScanner bleScanner,boolean pairing) {
        List<RememberedJoyCon> profiles=reconnectProfiles;
        scanner=bleScanner;
        publishReset(JoyLinkState.SCANNING);
        label(UiLanguage.holdSync(this));
        scan=new ScanCallback() {
            @Override public void onScanResult(int type,ScanResult r) {main.post(()->{
                if(scan!=this||stopRequested)return;
                try{
                    if(!r.isConnectable()||r.getScanRecord()==null)return;
                    int model=advertisedModel(r.getScanRecord().getManufacturerSpecificData(MANUFACTURER));
                    if(model==0)return;
                    BluetoothDevice device=r.getDevice();
                    boolean registered=JoyConRegistration.find(profiles,device.getAddress(),model)!=null;
                    if(pairing){
                        if(registered)return;
                        if(!profiles.isEmpty()&&!interactive()){resumeSavedWait();return;}
                    }else{
                        if(!registered)return;
                        if(!interactive()){waitForRemembered();return;}
                        connectionAttempt=ConnectionAttempt.SYNC_WAKE;
                        syncAdvertisementNanos=r.getTimestampNanos();
                        logStatus("Joy-Con remembered SYNC advertisement found ("+r.getRssi()+" dBm)");
                    }
                    stopScan();
                    connectDevice(device,model);
                }catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
                catch(IllegalArgumentException|IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
            });}
            @Override public void onScanFailed(int code) {main.post(()->{if(scan==this&&!stopRequested)onScanError(code);});}
        };
        List<ScanFilter> filters=new ArrayList<>();
        if(pairing)filters.add(new ScanFilter.Builder().setManufacturerData(MANUFACTURER,new byte[0]).build());
        else for(RememberedJoyCon profile:profiles)
            filters.add(new ScanFilter.Builder().setManufacturerData(MANUFACTURER,new byte[0]).setDeviceAddress(profile.address).build());
        int mode=pairing?ScanSettings.SCAN_MODE_LOW_LATENCY:ScanSettings.SCAN_MODE_LOW_POWER;
        scanner.startScan(filters,new ScanSettings.Builder().setScanMode(mode).build(),scan);
        if(!pairing){
            logStatus("Joy-Con low-power SYNC scan started");
        }else{
            if(addingController())logStatus("Joy-Con additional registration scan started");
            ScanCallback attempt=scan;
            main.postDelayed(()->{if(scan==attempt)fail(JoyLinkState.TIMED_OUT);},30_000);
        }
    }
    private void onScanError(int code) {
        logStatus("Android BLE scan error "+code);
        try{
            BluetoothAdapter adapter=bluetoothAdapter();
            if(connectionAttempt==ConnectionAttempt.SEARCHING_SAVED){
                stopScan();
                if(adapter==null||!adapter.isEnabled()||!interactive()){waitForRemembered();return;}
                if(code==ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY){
                    main.postDelayed(resumeRememberedScan,SCAN_THROTTLE_RETRY_MS);
                    return;
                }
            }
            fail(adapter==null||!adapter.isEnabled()?JoyLinkState.BLUETOOTH_OFF:JoyLinkState.SETUP_ERROR);
        }catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
        catch(IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
    }
    private void waitForRemembered(){
        waitForRemembered(null,0);
    }
    private void waitForRemembered(BluetoothDevice droppedDevice,int droppedModel){
        if(stopRequested||reconnectProfiles.isEmpty()||connectionAttempt==ConnectionAttempt.PAIRING)return;
        try{
            if(!blePermissions(this)){fail(JoyLinkState.BLUETOOTH_PERMISSION);return;}
            BluetoothAdapter adapter=bluetoothAdapter();
            BluetoothLeScanner available=adapter!=null&&adapter.isEnabled()?adapter.getBluetoothLeScanner():null;
            boolean bluetoothOn=available!=null;
            if(!interactive()||!bluetoothOn){
                clearLink();global.close();
                JoyLinkState paused=bluetoothOn?JoyLinkState.IDLE:JoyLinkState.BLUETOOTH_OFF;
                if(link()!=paused){
                    publishReset(paused);
                    label(bluetoothOn?tr("スリープ中は待ち受けを休止","Waiting paused during sleep")
                        :tr("Bluetoothがオフです","Bluetooth is off"));
                    logStatus(bluetoothOn?"Joy-Con SYNC wait paused: device not interactive":"Joy-Con SYNC wait paused: Bluetooth off");
                }
                return;
            }
            if(scan!=null||setup.connection()!=null)return;
            main.removeCallbacks(resumeRememberedScan);
            if(droppedDevice!=null&&reconnectBudget.recover(SystemClock.elapsedRealtime())){
                connectionAttempt=ConnectionAttempt.RECOVERING_LINK;
                logStatus("Joy-Con brief recovery of an existing link");
                connectDevice(droppedDevice,droppedModel);
            }else{
                // An idle mouse socket would still wake the process for heartbeats.
                global.close();
                connectionAttempt=ConnectionAttempt.SEARCHING_SAVED;
                scanForSync(available,false);
            }
        }catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
        catch(IllegalArgumentException|IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
    }
    private boolean retryRemembered(JoyLinkState status){
        if(stopRequested||!status.retryable()||
           (connectionAttempt!=ConnectionAttempt.RECOVERING_LINK&&connectionAttempt!=ConnectionAttempt.SYNC_WAKE))return false;
        clearLink();global.rearm();
        publishReset(JoyLinkState.SCANNING);
        label(UiLanguage.holdSync(this));
        main.postDelayed(resumeRememberedScan,RESCAN_DELAY_MS);
        return true;
    }
    private void connectDevice(BluetoothDevice device,int variant){
        if(stopRequested)return;
        currentModel=variant;
        boolean reconnect=connectionAttempt.reconnecting();
        long timeout=connectionAttempt==ConnectionAttempt.RECOVERING_LINK?ReconnectBudget.QUICK_RECOVERY_MS:SYNC_CONNECT_MS;
        publishReset(JoyLinkState.CONNECTING);
        label(tr("Joy-Conに接続中","Connecting to Joy-Con"));
        try {
            BluetoothGatt attempt=device.connectGatt(this,false,callbacks,BluetoothDevice.TRANSPORT_LE);
            if(attempt==null){fail(JoyLinkState.SETUP_ERROR);return;}
            setup.begin(attempt,reconnect,reconnect?timeout:14_000);
        } catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
        catch(IllegalArgumentException|IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
    }
    private void rememberSuccessfulPair(BluetoothDevice device){
        int type=Build.VERSION.SDK_INT>=35?device.getAddressType():RememberedJoyCon.UNKNOWN;
        RememberedJoyCon controller=RememberedJoyCon.of(device.getAddress(),currentModel,type);
        if(controller!=null)registration.remember(controller);
    }
    private boolean subscribeToReports(BluetoothGatt g){
        BluetoothGattService inputService=g.getService(INPUT_SERVICE);
        BluetoothGattCharacteristic reports=inputService==null?null:inputService.getCharacteristic(INPUT_REPORT);
        BluetoothGattDescriptor ccc=reports==null?null:reports.getDescriptor(CCC);
        if(ccc==null)return false;
        write=inputService.getCharacteristic(COMMAND_CHARACTERISTIC);
        UUID rumbleId=currentModel==LEFT?RUMBLE_L:RUMBLE_R;
        // The command and rumble characteristics may belong to different services.
        for(BluetoothGattService service:g.getServices()){
            if(write==null)write=service.getCharacteristic(COMMAND_CHARACTERISTIC);
            BluetoothGattCharacteristic c=service.getCharacteristic(rumbleId);
            if(rumble==null&&c!=null&&(c.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0)rumble=c;
        }
        if(write==null||!g.setCharacteristicNotification(reports,true))return false;
        return g.writeDescriptor(ccc,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==BluetoothStatusCodes.SUCCESS;
    }
    private final BluetoothGattCallback callbacks=new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g,int st,int state) {
            postGatt(g,0,()->{
                if(st!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED)linkLost("GATT "+st+" at phase "+setup.phase());
                else if(state==BluetoothProfile.STATE_CONNECTED)setup.connected(g);
            });
        }
        @Override public void onMtuChanged(BluetoothGatt g,int mtu,int st) {
            postGatt(g,0,()->setup.mtuChanged(g,mtu,st==BluetoothGatt.GATT_SUCCESS));
        }
        @Override public void onServicesDiscovered(BluetoothGatt g,int st) {
            postGatt(g,0,()->setup.servicesDiscovered(g,st==BluetoothGatt.GATT_SUCCESS));
        }
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int st) {
            if(CCC.equals(d.getUuid())&&INPUT_REPORT.equals(d.getCharacteristic().getUuid()))
                postGatt(g,0,()->setup.subscribed(g,st==BluetoothGatt.GATT_SUCCESS));
        }
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int st){
            if(COMMAND_CHARACTERISTIC.equals(c.getUuid()))
                postGatt(g,0,()->setup.commandWritten(g,st==BluetoothGatt.GATT_SUCCESS));
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data) {
            if(INPUT_REPORT.equals(c.getUuid())){byte[] copy=data.clone();postGatt(g,0,()->report(g,copy));}
        }
    };
    private void postGatt(BluetoothGatt g,long delayMs,Runnable action){
        main.postDelayed(()->{
            if(stopRequested||!setup.owns(g))return;
            try{action.run();}
            catch(SecurityException e){fail(JoyLinkState.BLUETOOTH_PERMISSION);}
            catch(IllegalArgumentException|IllegalStateException e){fail(JoyLinkState.SETUP_ERROR);}
        },delayMs);
    }
    private boolean send(BluetoothGatt g,byte[] data){return send(g,write,data);}
    private static boolean send(BluetoothGatt g,BluetoothGattCharacteristic channel,byte[] data){
        return g.writeCharacteristic(channel,data,BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)==BluetoothStatusCodes.SUCCESS;
    }
    private boolean writeFeedbackRumble(BluetoothGatt connection,int sequence,boolean active){
        if(!setup.owns(connection)||!setup.streaming()||rumble==null)return false;
        try{return send(connection,rumble,JoyHaptics.frame(sequence,active));}
        catch(SecurityException|IllegalStateException ignored){return false;}
    }
    private boolean writeFeedbackCommand(BluetoothGatt connection,byte[] data){
        if(!setup.owns(connection)||!setup.streaming()||write==null||stopRequested)return false;
        try{return send(connection,data);}
        catch(SecurityException|IllegalStateException ignored){return false;}
    }
    private void report(BluetoothGatt connection,byte[] bytes){
        if(!setup.acceptsReports())return;
        JoyPacket packet=parse(bytes,currentModel);
        if(packet==null)return;
        long now=SystemClock.elapsedRealtime();
        if(silence.releaseDue(now))mouse.neutralize();
        if(!mouse.accept(packet))return;
        silence.accepted(now,SystemClock.uptimeMillis());
        if(setup.firstReport(connection))beginStreaming(connection,now);
        mouse.processAcceptedReport(packet,currentModel,now,feedback.ignoresGyro(now),preferHands,mouseHost);
    }

    private void beginStreaming(BluetoothGatt connection,long now){
        if(connectionAttempt==ConnectionAttempt.PAIRING)rememberSuccessfulPair(connection.getDevice());
        else if(connectionAttempt.reconnecting())logStatus("Joy-Con reconnected via "+connectionAttempt);
        if(connectionAttempt==ConnectionAttempt.SYNC_WAKE&&syncAdvertisementNanos>0){
            long elapsed=(SystemClock.elapsedRealtimeNanos()-syncAdvertisementNanos)/1_000_000;
            logStatus("Joy-Con SYNC advertisement to first input report: "+elapsed+" ms");
        }
        connectionAttempt=ConnectionAttempt.NONE;
        reconnectProfiles=Collections.emptyList();
        if(mouse.input().gyroMode())restoreGyroCalibration(connection);
        mouse.resetHandActivity(now);
        logStatus("Joy-Con input reports received");
        feedback.startPlayerLeds(connection,1);
        requestRate(connection);
        checkMouseOutput(now);
        publishReset(JoyLinkState.READY);
        label(tr("接続中","Connected"));
        main.postDelayed(()->watchReports(connection),REPORT_CHECK_MS);
    }
    private void watchReports(BluetoothGatt connection){
        if(!setup.owns(connection)||!setup.streaming()||stopRequested)return;
        long now=SystemClock.elapsedRealtime();
        if(silence.releaseDue(now))mouse.neutralize();
        if(silence.linkExpired(SystemClock.uptimeMillis())){
            linkLost("report watchdog");
            return;
        }
        checkMouseOutput(now);
        main.postDelayed(()->watchReports(connection),REPORT_CHECK_MS);
    }
    private void restoreGyroCalibration(BluetoothGatt connection){
        JoyInput input=mouse.input();
        AirMouse.Calibration saved=registration.gyroCalibration(connection.getDevice().getAddress(),currentModel,input.gyroAxes());
        gyroReady=input.restoreGyroCalibration(saved);
        if(gyroReady)logStatus("Restored saved gyro calibration");
    }
    private void updateGyroCalibration(JoyInput.Frame frame){
        JoyInput input=mouse.input();
        if(!input.gyroMode())return;
        if(frame.calibrate){
            gyroReady=false;
            rumbleWhenGyroReady=true;
            logStatus("Gyro recalibration triggered by binding");
        }
        if(frame.pointerReady&&!gyroReady){
            BluetoothDevice device=setup.connection().getDevice();
            registration.saveGyroCalibration(device.getAddress(),currentModel,input.gyroAxes(),input.gyroCalibration());
            logStatus("Gyro calibration finished");
            if(rumbleWhenGyroReady)feedback.playMode(setup.connection(),JoyInput.GYRO);
        }
        gyroReady=frame.pointerReady;
    }
    private void linkLost(String reason){
        logStatus("Joy-Con link ended: "+reason);
        if(stopRequested)return;
        if(setup.streaming()){
            BluetoothDevice device=setup.connection().getDevice();
            List<RememberedJoyCon> saved=registration.controllers();
            int model=currentModel;
            if(JoyConRegistration.find(saved,device.getAddress(),model)!=null){
                clearLink();global.rearm();
                reconnectProfiles=saved;
                waitForRemembered(device,model);
                return;
            }
        }
        fail(JoyLinkState.LOST);
    }
    private void stopScan(){
        ScanCallback s=scan; scan=null;
        if(s!=null && scanner!=null) try{scanner.stopScan(s);}catch(SecurityException|IllegalStateException ignored){}
        scanner=null;
        if(s!=null&&!reconnectProfiles.isEmpty()&&connectionAttempt!=ConnectionAttempt.PAIRING)
            logStatus("Joy-Con low-power SYNC scan stopped");
    }
    private void clearLink(){
        main.removeCallbacksAndMessages(null);
        stopScan();
        BluetoothGatt connection=setup.connection();
        feedback.clear(connection);
        setup.clear();
        write=rumble=null;
        connectionAttempt=ConnectionAttempt.NONE;
        currentModel=0;
        syncAdvertisementNanos=0;
        silence.clear();
        mouse.resetForLink(SystemClock.elapsedRealtime());
        outputGeneration++;
        outputRetry.reset();
        gyroReady=false;
        rumbleWhenGyroReady=true;
        DIAGNOSTICS.resetBaseline();
        if(connection!=null){
            try{connection.disconnect();}
            catch(RuntimeException ignored){}
            finally{try{connection.close();}catch(RuntimeException ignored){}}
        }
    }
    private void clear(){
        settingsChanges.removeCallbacks(announceSensitivity);
        pendingMode=JoyInput.OFF;
        clearLink();
        reconnectProfiles=Collections.emptyList();
        global.close();
    }
    private static void publishReset(JoyLinkState state){
        synchronized(lock){status=state;}
    }
    private void fail(JoyLinkState st){
        if(!starts.isCurrent(sessionGeneration))return;
        if(addingController()&&st!=JoyLinkState.BLUETOOTH_PERMISSION){
            logStatus("Joy-Con additional registration ended with status "+st);
            resumeSavedWait();
            return;
        }
        if(retryRemembered(st))return;
        JoyLinkState result=connectionAttempt.reconnecting()&&st.retryable()?JoyLinkState.RECONNECT_FAILED:st;
        logStatus("Joy-Con connection stopped with status "+result);
        stopRequested=true;
        clear();
        endStart(sessionGeneration,lastStartId,result);
    }
    @Override public void onDestroy(){
        unregisterReceiver(waitConditions);
        if(sensitivityToast!=null)sensitivityToast.cancel();
        settings.stopListening(settingsListener);
        settingsChanges.removeCallbacks(reloadSettings);
        starts.finish(sessionGeneration);
        if(running==this)running=null;
        clear();
        synchronized(lock){if(running==null&&!starts.hasRequest()&&status.active())status=JoyLinkState.IDLE;}
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
