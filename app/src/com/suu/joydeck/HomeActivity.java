package com.suu.joydeck;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.os.SystemClock;
import android.content.SharedPreferences;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.Drawable;
import static com.suu.joydeck.HomeMouseSettings.NEARBY_SETTINGS;
import static com.suu.joydeck.HomeMouseSettings.NOTIFICATIONS_PROMPTED;
import static com.suu.joydeck.Monochrome.*;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.*;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class HomeActivity extends Activity {
    private static final int REQUEST_BLUETOOTH = 1;
    private static final int REQUEST_NOTIFICATIONS = 2;
    private static final int EXPLAIN_NOTIFICATIONS = 3;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private SharedPreferences settings;
    private HomeMouseSettings mouseSettings;
    private enum ConnectionRequest { SYNC, REMEMBERED }
    private ConnectionRequest pendingConnection;
    private int permissionStep;
    private AlertDialog notificationExplanation;
    private TextView status, linkDetail;
    private LinearLayout daily,details,shell,rail,navBody,navFirstRow;
    private LinearLayout[] pages;
    private final Button[] navButtons=new Button[3];
    private static final int[] NAV_PAGES={0,1,3};
    private boolean sideRail;
    private int pageIndex;
    private TextView railBrand;
    private static final int RAIL_MIN_DP=770;
    private boolean resumed;
    private ScrollView scroll;
    private Button connectionAction, addJoyConAction, mouseSetupAction;
    private HomeInputControls inputControls;
    private HomeViews ui;
    private HomeMouseSetup mouseSetup;
    private HomeDiagnosticsPage diagnostics;
    private String[] pageNames;
    private HomeMouseStatus.Bluetooth bluetooth=HomeMouseStatus.Bluetooth.UNKNOWN;
    private long nextBluetoothCheck;
    private TextView bluetoothNotice;
    private Button manualConnect;
    private Button connectionStop, forgetController;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsWatch=(p,key)->{
        if(HomeMouseSettings.isModeKey(key))syncMode();
        else inputControls.syncSensitivity(key);
    };
    private void syncMode(){
        inputControls.updateModeDisplay();
        updateConnection();
    }

    private HomeMouseStatus.Bluetooth bluetoothAvailability(){
        long now=SystemClock.elapsedRealtime();
        if(now<nextBluetoothCheck)return bluetooth;
        nextBluetoothCheck=now+1000;
        if(!getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE))
            return bluetooth=HomeMouseStatus.Bluetooth.UNSUPPORTED;
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED
            ||checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED)
            return bluetooth=HomeMouseStatus.Bluetooth.MISSING_PERMISSION;
        if(settings.getBoolean(NEARBY_SETTINGS,false))settings.edit().remove(NEARBY_SETTINGS).apply();
        try{
            BluetoothManager manager=getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
            if(adapter==null)return bluetooth=HomeMouseStatus.Bluetooth.UNSUPPORTED;
            bluetooth=adapter.isEnabled()?HomeMouseStatus.Bluetooth.ON:HomeMouseStatus.Bluetooth.OFF;
        }catch(SecurityException|IllegalStateException ignored){bluetooth=HomeMouseStatus.Bluetooth.UNKNOWN;}
        return bluetooth;
    }
    private String mouseHeadline(HomeMouseStatus state){
        switch(state){
            case PERMISSION: return ui.tr("Joy-Conへの接続が許可されていません","JoyDeck needs permission to connect to your Joy-Con");
            case NO_BLUETOOTH: return ui.tr("この端末にはJoy-Conを接続できません","This device cannot connect to a Joy-Con");
            case BLUETOOTH_OFF: return ui.tr("Bluetoothがオフです","Bluetooth is off");
            case DISCONNECTED: return ui.tr("Joy-Conが接続されていません","No Joy-Con connected");
            case SCANNING: return JoyService.addingJoyCon()
                ?ui.tr("新しいJoy-Conを探しています","Searching for a new Joy-Con")
                :ui.tr("Joy-Conを探しています","Searching for a Joy-Con");
            case CONNECTING: return ui.tr("Joy-Conに接続しています","Connecting to your Joy-Con");
            case TIMED_OUT: return ui.tr("時間内にJoy-Conに接続できませんでした","The Joy-Con connection timed out");
            case LOST: return ui.tr("Joy-Conとの接続が切れました","Your Joy-Con disconnected");
            case RECONNECT_FAILED:
            case CONNECTION_ERROR: return ui.tr("Joy-Conに接続できませんでした","Could not connect to the Joy-Con");
            case OUTPUT_OFF:
            case OUTPUT_FAILED:
                if(mouseSettings.mode()==JoyInput.OFF)return ui.tr("Joy-Conは接続済みですが、ボタン操作を出力できません","Joy-Con connected, but button output is unavailable");
                return ui.tr("Joy-Conは接続済みですが、カーソルを動かせません","Joy-Con connected, but it cannot move the cursor");
            case OUTPUT_STARTING: return ui.tr("Joy-Conは接続済みです。カーソルを準備しています","Joy-Con connected. Getting the cursor ready");
            case HAND_PAUSED: return ui.tr("手で操作できるよう、カーソルを休止しています","The cursor is paused for hand input");
            case INPUT_PAUSED: return ui.tr("Joy-Conからの入力が途切れています","Joy-Con input has stopped");
            case CALIBRATING: return ui.tr("Joy-Conのジャイロを校正しています","Calibrating the Joy-Con gyro");
            case READY:
                if(mouseSettings.mode()==JoyInput.OFF)return ui.tr("Joy-Conは接続中です。カーソル移動はオフです","Joy-Con connected. Pointer movement is off");
                return ui.tr("Joy-Conでカーソルを動かせます","You can move the cursor with your Joy-Con");
            default: throw new AssertionError(state);
        }
    }
    private String mouseHint(HomeMouseStatus state,LocalMouseRecovery.Result recovery,boolean remembered){
        switch(state){
            case PERMISSION: return settings.getBoolean(NEARBY_SETTINGS,false)
                ?ui.tr("アプリの設定で「権限」を開き、「付近のデバイス」を許可してください。",
                    "Open Permissions in the app settings and allow Nearby devices.")
                :ui.tr("「付近のデバイス」を許可すると、Joy-Conを探せます。",
                    "Allow Nearby devices so JoyDeck can find your Joy-Con.");
            case NO_BLUETOOTH: return ui.tr("Joy-Conとの接続に必要なBluetooth LEを利用できません。",
                "Bluetooth LE is required to connect a Joy-Con.");
            case BLUETOOTH_OFF: return ui.tr("端末のBluetooth設定を開いてオンにしてください。",
                "Turn it on in Bluetooth settings.");
            case DISCONNECTED:
            case TIMED_OUT:
            case LOST:
            case RECONNECT_FAILED:
            case CONNECTION_ERROR: return idleConnectionInstruction(remembered);
            case SCANNING: return JoyService.addingJoyCon()
                ?ui.tr("追加するJoy-ConのSYNCボタンを長押ししてください。","Hold SYNC on the Joy-Con you want to add.")
                :UiLanguage.holdSync(this);
            case CONNECTING: return "";
            case OUTPUT_OFF:
            case OUTPUT_FAILED:
                return cursorUnavailableMessage(state,recovery);
            case HAND_PAUSED:
                if(mouseSettings.mode()==JoyInput.OFF)return ui.tr("ボタンを押すと操作を再開します。","Press a button to resume.");
                return ui.tr("Joy-Conを動かすか、ボタンを押すと再開します。","Move the Joy-Con or press a button to resume.");
            case INPUT_PAUSED: return ui.tr("「Joy-Conを探しています」と表示されたら、SYNCボタンを長押ししてください。",
                "If JoyDeck starts searching for your Joy-Con, hold its SYNC button.");
            case CALIBRATING: return ui.tr("Joy-Conを1秒ほど静止してください。","Hold the Joy-Con still for about one second.");
            case OUTPUT_STARTING: return "";
            case READY: return mouseSettings.mode()==JoyInput.OFF
                ?ui.tr("クリックやスクロールなどのボタン割り当ては使えます。","Button assignments still work, including clicks and scrolling."):"";
            default: throw new AssertionError(state);
        }
    }
    private String cursorUnavailableMessage(HomeMouseStatus state,LocalMouseRecovery.Result recovery){
        String failure="";
        if(state==HomeMouseStatus.OUTPUT_FAILED){
            switch(JoyService.outputFailure()){
                case CREDENTIAL: failure=ui.tr("カーソル操作に必要な接続情報が無効です。","The connection credentials for cursor control are invalid.");break;
                case CONNECT: failure=ui.tr("カーソル操作用プログラムに接続できませんでした。",
                    "Could not connect to the cursor program.");break;
                case HANDSHAKE: failure=ui.tr("カーソル操作用プログラムから開始の応答がありませんでした。",
                    "The cursor program did not confirm that it was ready.");break;
                case DISCONNECTED: failure=ui.tr("カーソル操作用プログラムとの接続が切れました。",
                    "Lost the connection to the cursor program.");break;
                case QUEUE_FULL: failure=ui.tr("Joy-Conの入力処理が追いつかず、操作が止まりました。",
                    "The device could not keep up with Joy-Con input.");break;
                case NONE: break;
            }
        }
        switch(recovery){
            case WIFI:
            case DEBUGGING_OFF:
            case WIRELESS_DEBUGGING:
            case PAIRING_SERVICE_MISSING:
            case PAIRING:
            case HELPER_START_FAILED:
            case CREDENTIAL_SAVE_FAILED: return mouseSetup.localMouseMessage(recovery);
            case UNAVAILABLE:
                if(failure.isEmpty())return mouseSetup.localMouseMessage(recovery);
                break;
            default: break;
        }
        boolean paired=LocalMouseRecovery.enabled(this);
        if(failure.isEmpty()){
            if(state==HomeMouseStatus.OUTPUT_FAILED)failure=ui.tr("カーソル操作の接続に失敗しました。原因は不明です。",
                "The cursor connection failed. The cause is unknown.");
            else if(LocalMouseRecovery.setupWasStopped(this))failure=ui.tr("カーソル操作の自動準備がオフです。",
                "Automatic cursor setup is off.");
            else if(!paired)failure=ui.tr("ワイヤレスデバッグのペアリングが必要です。",
                "Pairing with Wireless debugging is required.");
            else failure=ui.tr("カーソル操作の接続が始まっていません。",
                "The cursor connection has not started.");
        }
        return failure+"\n"+(paired?ui.tr("「もう一度試す」を押してください。","Select Try again.")
            :ui.tr("「カーソル操作を設定」でペアリングしてください。","Pair in Set up cursor control."));
    }
    private void updateConnection(){
        JoyLinkState link=JoyService.link();
        GlobalMouse.State out=JoyService.output();
        LocalMouseRecovery.Result recovery=LocalMouseRecovery.state();
        HomeMouseStatus state=HomeMouseStatus.resolve(bluetoothAvailability(),link,out,recovery==LocalMouseRecovery.Result.STARTING,
            JoyService.handMousePaused(),JoyService.inputPaused(),mouseSettings.mode()==JoyInput.GYRO&&!JoyService.gyroReady());
        boolean remembered=JoyService.hasRememberedJoyCon(this);
        boolean paused=remembered&&JoyService.autoReconnectPaused(this);
        boolean outputReady=link==JoyLinkState.READY&&out==GlobalMouse.State.READY;
        String headline=mouseHeadline(state);
        ui.showText(status,headline);
        String hint=mouseHint(state,recovery,remembered);
        ui.showText(linkDetail,hint);
        linkDetail.setVisibility(hint.isEmpty()?View.GONE:View.VISIBLE);
        boolean permission=state==HomeMouseStatus.PERMISSION;
        boolean bluetoothOff=state==HomeMouseStatus.BLUETOOTH_OFF;
        boolean unsupported=state==HomeMouseStatus.NO_BLUETOOTH;
        boolean adding=JoyService.addingJoyCon();
        boolean showAdd=(state==HomeMouseStatus.SCANNING&&(adding||JoyService.canAddJoyCon()))
            ||(state==HomeMouseStatus.CONNECTING&&adding);
        addJoyConAction.setVisibility(showAdd?View.VISIBLE:View.GONE);
        if(showAdd)ui.showText(addJoyConAction,adding?ui.tr("追加をキャンセル","Cancel adding"):addJoyConLabel());
        boolean showConnectionAction=!unsupported&&(bluetoothOff||permission||paused||(!remembered&&!link.active()));
        connectionAction.setVisibility(showConnectionAction?View.VISIBLE:View.GONE);
        if(showConnectionAction){
            String action;
            if(bluetoothOff)action=ui.tr("Bluetooth設定を開く","Open Bluetooth settings");
            else if(permission)action=settings.getBoolean(NEARBY_SETTINGS,false)
                ?ui.tr("アプリの設定を開く","Open app settings"):ui.tr("付近のデバイスを許可","Allow Nearby devices");
            else action=paused?ui.tr("待ち受けを再開","Resume waiting"):ui.tr("Joy-Conに接続","Connect Joy-Con");
            ui.showText(connectionAction,action);
        }
        connectionStop.setEnabled(JoyService.connectionRequested());
        forgetController.setEnabled(remembered);
        boolean mouseNeedsSetup=state==HomeMouseStatus.OUTPUT_OFF||state==HomeMouseStatus.OUTPUT_FAILED;
        mouseSetupAction.setVisibility(mouseNeedsSetup?View.VISIBLE:View.GONE);
        if (mouseNeedsSetup) ui.showText(mouseSetupAction, mouseSetup.mouseRecoveryAction(recovery));
        mouseSetup.updateControls(details.getVisibility() == View.VISIBLE, mouseNeedsSetup, mouseNeedsSetup ? headline + "\n" + hint : "");
        if(bluetoothNotice!=null){
            bluetoothNotice.setVisibility(bluetoothOff||unsupported||permission?View.VISIBLE:View.GONE);
            if(bluetoothOff||unsupported||permission)ui.showText(bluetoothNotice,headline+"\n"+hint);
        }
        if(manualConnect!=null){
            manualConnect.setVisibility(remembered?View.GONE:View.VISIBLE);
            manualConnect.setEnabled(!bluetoothOff&&!unsupported);
        }
        inputControls.setCenterEnabled(outputReady || state == HomeMouseStatus.HAND_PAUSED);
    }
    private String idleConnectionInstruction(boolean remembered){
        if(!remembered)return ui.tr("「Joy-Conに接続」を押してから、SYNCボタンを長押ししてください",
            "Select Connect Joy-Con, then hold the SYNC button");
        if(JoyService.autoReconnectPaused(this))return ui.tr("待ち受けは停止中です。再開してからSYNCボタンを長押ししてください。",
            "Waiting is paused. Resume it, then hold the SYNC button.");
        if(JoyService.link()==JoyLinkState.RECONNECT_FAILED)return ui.tr("JoyDeckを開き直してから、SYNCボタンを長押ししてください。",
            "Reopen JoyDeck, then hold the SYNC button.");
        return UiLanguage.holdSync(this);
    }
    private final Runnable refresh=new Runnable(){@Override public void run(){
        updateConnection();
        if(resumed&&diagnostics.getVisibility()==View.VISIBLE)diagnostics.refresh();
        handler.postDelayed(this,300);
    }};
    private void decorateNav(Button button,boolean selected){
        button.setSelected(selected);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},navBackground(PRESSED,CONTROL,selected));
        states.addState(new int[]{android.R.attr.state_hovered},navBackground(HOVER,CONTROL,selected));
        states.addState(new int[]{android.R.attr.state_focused},navBackground(HOVER,CONTROL,selected));
        states.addState(new int[]{},navBackground(selected?0xffdcdcdc:Color.TRANSPARENT,0,selected));
        button.setBackground(states);
    }
    private Drawable navBackground(int fill,int stroke,boolean selected){
        GradientDrawable base=ui.panel(fill,stroke,10);
        if(!selected)return base;
        LayerDrawable layers=new LayerDrawable(new Drawable[]{base,ui.panel(CONTROL,0,1)});
        layers.setLayerWidth(1,ui.dp(2));layers.setLayerHeight(1,ui.dp(34));
        layers.setLayerGravity(1,Gravity.START|Gravity.CENTER_VERTICAL);
        return layers;
    }
    private void showPage(LinearLayout page){
        for(int i=0;i<pages.length;i++){
            boolean visible=pages[i]==page;
            pages[i].setVisibility(visible?View.VISIBLE:View.GONE);
            if(visible)pageIndex=i;
        }
        for(int i=0;i<navButtons.length;i++)decorateNav(navButtons[i],NAV_PAGES[i]==(pageIndex==2?3:pageIndex));
        diagnostics.reset(page == diagnostics);
        diagnostics.setActive(resumed && page == diagnostics);
        scroll.post(()->scroll.scrollTo(0,0));
    }
    private void buildNavigation(){
        rail=ui.column();rail.setPadding(ui.dp(12),ui.dp(8),ui.dp(12),ui.dp(8));rail.setBackgroundColor(RAIL);
        railBrand=ui.text(rail,"JoyDeck",22,INK);railBrand.setTypeface(null,Typeface.BOLD);railBrand.setGravity(Gravity.START);
        railBrand.setPadding(ui.dp(8),ui.dp(8),0,ui.dp(12));
        railBrand.setCompoundDrawablePadding(ui.dp(8));railBrand.setCompoundDrawablesRelativeWithIntrinsicBounds(new NavigationIcon(1,ui.dp(23)),null,null,null);
        navBody=ui.column();rail.addView(navBody);
        navFirstRow=new LinearLayout(this);
        for(int i=0;i<navButtons.length;i++){
            final int index=NAV_PAGES[i];
            Button b=ui.makeButton(pageNames[index],()->{if(pageIndex!=index)showPage(pages[index]);});
            b.setCompoundDrawablePadding(ui.dp(7));
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(new NavigationIcon(index,ui.dp(18)),null,null,null);
            b.setMinHeight(ui.dp(64));b.setContentDescription(ui.tr("ページ：","Page: ")+pageNames[index]);navButtons[i]=b;
        }
        arrangeNavigation(false);
        shell.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
            boolean wide=r-l>=ui.dp(RAIL_MIN_DP);
            if(wide!=sideRail)shell.post(()->arrangeNavigation(shell.getWidth()>=ui.dp(RAIL_MIN_DP)));
        });
    }
    private void arrangeNavigation(boolean wide){
        sideRail=wide;shell.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        rail.setLayoutParams(wide?new LinearLayout.LayoutParams(ui.dp(182),-1):new LinearLayout.LayoutParams(-1,-2));
        scroll.setLayoutParams(wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        railBrand.setVisibility(wide?View.VISIBLE:View.GONE);
        for(Button b:navButtons)if(b.getParent()!=null)((LinearLayout)b.getParent()).removeView(b);
        navBody.removeAllViews();
        if(!wide)navBody.addView(navFirstRow);
        for(int i=0;i<navButtons.length;i++){
            LinearLayout parent=wide?navBody:navFirstRow;
            Button nav=navButtons[i];
            nav.setText(!wide&&i==1?ui.tr("割り当て","Bindings"):pageNames[NAV_PAGES[i]]);
            nav.setTextSize(wide?15:14);
            nav.setPadding(ui.dp(wide?10:6),ui.dp(7),ui.dp(wide?10:6),ui.dp(7));
            nav.setGravity(wide?Gravity.START|Gravity.CENTER_VERTICAL:Gravity.CENTER);
            LinearLayout.LayoutParams lp=wide?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1);
            if(wide)lp.bottomMargin=ui.dp(8);
            if(!wide&&i<navButtons.length-1)lp.setMarginEnd(ui.dp(8));
            parent.addView(navButtons[i],lp);
        }
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        ui = new HomeViews(this);
        if (!LocalMouseRecovery.supported()) {
            showUnsupportedDevice();
            return;
        }
        settings=getSharedPreferences(HomeMouseSettings.FILE,MODE_PRIVATE);
        pageNames = ui.translations("操作","Controls","ボタン割り当て","Button mapping","入力テスト","Input test","接続・設定","Settings");
        mouseSettings=new HomeMouseSettings(settings);
        mouseSetup = new HomeMouseSetup(this, ui, this::updateConnection, this::openConnectionSettings);
        mouseSetup.restoreOnboarding(saved);
        if(saved!=null&&saved.containsKey("pendingReconnect")){
            pendingConnection=saved.getBoolean("pendingReconnect")?ConnectionRequest.REMEMBERED:ConnectionRequest.SYNC;
            permissionStep=saved.getInt("permissionStep");
        }
        inputControls = new HomeInputControls(ui, mouseSettings);
        shell=ui.column();shell.setBackgroundColor(BG);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        buildNavigation();shell.addView(rail);shell.addView(scroll);setContentView(shell);
        LinearLayout container=ui.column();container.setPadding(ui.dp(14),ui.dp(12),ui.dp(14),ui.dp(12));scroll.addView(container);
        applySystemBarInsets(shell);
        LinearLayout surface=ui.column();surface.setPadding(ui.dp(15),ui.dp(12),ui.dp(15),ui.dp(14));surface.setBackground(ui.panel(Color.WHITE,LINE,11));
        container.addView(surface,new LinearLayout.LayoutParams(-1,-2));
        daily=ui.column();details=ui.column();
        diagnostics = new HomeDiagnosticsPage(ui, this, handler);
        pages = new LinearLayout[]{daily, new HomeBindingsPage(ui, mouseSettings, scroll), diagnostics, details};
        for(LinearLayout page:pages)surface.addView(page);
        buildDaily();
        buildDetails();
        updateConnection();
        int page=saved==null?0:saved.getInt("page",0);
        showPage(pages[Math.max(0,Math.min(pages.length-1,page))]);
    }

    private void applySystemBarInsets(View windowContent){
        if (Build.VERSION.SDK_INT >= 35) {
            int appearance=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController controller=getWindow().getInsetsController();
            if(controller!=null)controller.setSystemBarsAppearance(appearance,appearance);
            windowContent.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return insets;
            });
            windowContent.requestApplyInsets();
        }
    }

    private void showUnsupportedDevice(){
        LinearLayout page = ui.column();
        page.setBackgroundColor(BG);
        LinearLayout message = ui.card();
        page.addView(message);
        ui.heading(message, "JoyDeck", 24);
        ui.text(message, ui.tr("JoyDeckはXREAL AURA専用です。",
            "JoyDeck is only available on XREAL AURA."), 17, INK);
        setContentView(page);
        applySystemBarInsets(page);
    }
    private void buildDaily(){
        LinearLayout primary=ui.capped(daily,620);
        ui.heading(primary,ui.tr("操作","Controls"),26);
        LinearLayout availability=ui.card();primary.addView(availability);
        availability.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout statusRow=new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        availability.addView(statusRow,new LinearLayout.LayoutParams(-1,-2));
        status=ui.text(statusRow,"",19,INK);status.setTypeface(null,Typeface.BOLD);
        status.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        addJoyConAction=ui.makeButton(addJoyConLabel(),()->{
            JoyService.toggleAddingJoyCon();
            updateConnection();
        });
        LinearLayout.LayoutParams addParams=new LinearLayout.LayoutParams(-2,-2);
        addParams.setMarginStart(ui.dp(8));
        statusRow.addView(addJoyConAction,addParams);
        addJoyConAction.setVisibility(View.GONE);
        linkDetail=ui.text(availability,"",15,INK);
        LinearLayout actions=ui.capped(primary,216);
        connectionAction=ui.button(actions,ui.tr("Joy-Conに接続","Connect Joy-Con"),this::connectFromControls);
        ui.primaryButton(connectionAction);
        mouseSetupAction=ui.button(actions,mouseSetup.mouseSetupTitle(),mouseSetup::recoverMouseFromControls);
        mouseSetupAction.setVisibility(View.GONE);
        inputControls.addMainControls(primary);
    }
    private String addJoyConLabel(){return ui.tr("新規Joy-Conを追加","Add a new Joy-Con");}
    private void buildDetails(){
        ui.heading(details,ui.tr("接続・設定","Connection & settings"),24);
        bluetoothNotice=ui.text(details,"",15,CONTROL);
        bluetoothNotice.setVisibility(View.GONE);
        LinearLayout panes=ui.column();details.addView(panes);
        LinearLayout connection=ui.card(),adjust=ui.card();
        ui.pairPanes(panes, connection, adjust);
        ui.heading(connection,ui.tr("Joy-Conとマウス出力","Joy-Con and mouse output"),17);
        LinearLayout actions=ui.capped(connection,260);
        manualConnect=ui.settingsButton(actions,ui.tr("SYNCで接続","Connect with SYNC"),this::connect,false);
        connectionStop=ui.settingsButton(actions,ui.tr("切断・出力を停止","Disconnect"),()->{
            JoyService.disconnect(this);
            updateConnection();
        },false);
        forgetController=ui.settingsButton(actions,ui.tr("Joy-Conの登録を解除","Forget Joy-Con"),this::chooseControllerToForget,false);
        ui.settingsButton(actions,ui.tr("通知の設定","Notification settings"),this::openNotificationSettings,true);
        mouseSetup.addControls(actions);
        ui.settingsButton(actions,ui.tr("入力テストを開く","Open input test"),()->showPage(diagnostics),true);

        inputControls.addAdvancedControls(adjust);
        ui.divider(actions);
        ui.chooseSetting(actions,ui.tr("言語","Language"),UiLanguage.selection(this),
            ui.translations("システムに合わせる","System default","日本語","日本語","English","English"),choice->{
                if(choice==UiLanguage.selection(this))return;
                settings.edit().putInt(HomeMouseSettings.LANGUAGE,choice).apply();
                recreate();
            });
        ui.settingsButton(actions,ui.tr("プライバシーポリシー","Privacy policy"),this::showPrivacyPolicy,true);
    }
    private void showPrivacyPolicy(){
        String file=ui.japanese?"privacy-ja.txt":"privacy-en.txt";
        StringBuilder policy=new StringBuilder();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open(file),StandardCharsets.UTF_8))){
            String line;
            while((line=reader.readLine())!=null)policy.append(line).append('\n');
        }catch(IOException e){
            Toast.makeText(this,ui.tr("プライバシーポリシーを開けませんでした。","Could not open the privacy policy."),Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(ui.tr("プライバシーポリシー","Privacy policy"))
            .setMessage(policy.toString().trim()).setPositiveButton(android.R.string.ok,null).show();
    }

    private void chooseControllerToForget(){
        List<RememberedJoyCon> controllers=new JoyConRegistration(this).controllers();
        if(controllers.isEmpty())return;
        if(controllers.size()==1){
            confirmForgetController(controllers.get(0));
            return;
        }
        String[] choices=new String[controllers.size()];
        for(int i=0;i<choices.length;i++)choices[i]=controllerLabel(controllers.get(i));
        new AlertDialog.Builder(this).setTitle(ui.tr("登録を解除するJoy-Con","Choose a Joy-Con to forget"))
            .setItems(choices,(dialog,which)->confirmForgetController(controllers.get(which)))
            .setNegativeButton(ui.tr("キャンセル","Cancel"),null).show();
    }

    private String controllerLabel(RememberedJoyCon controller){
        String model=controller.variant==JoyPacket.LEFT?ui.tr("左 Joy-Con 2","Left Joy-Con 2"):ui.tr("右 Joy-Con 2","Right Joy-Con 2");
        return model+"  "+controller.address;
    }

    private void confirmForgetController(RememberedJoyCon controller){
        new AlertDialog.Builder(this)
            .setTitle(ui.tr("Joy-Conの登録を解除しますか？", "Forget this Joy-Con?"))
            .setMessage(controllerLabel(controller)+"\n\n"+ui.tr(
                "次に使うときは、Joy-Conを登録し直してください。",
                "Register this Joy-Con again the next time you want to use it."))
            .setNegativeButton(ui.tr("キャンセル", "Cancel"), null)
            .setPositiveButton(ui.tr("登録解除", "Forget"), (dialog, which) -> {
                JoyService.forgetJoyCon(this,controller);
                updateConnection();
            }).show();
    }

    @Override protected void onResume(){
        super.onResume();
        if (pages == null) return;
        resumed = true;
        nextBluetoothCheck = 0;
        mouseSetup.invalidateBootAccess();
        diagnostics.setActive(diagnostics.getVisibility() == View.VISIBLE);
        LocalMouseRecovery.prepareOnResume(this);
        scroll.post(() -> {
            if(resumed&&pendingConnection==null)JoyService.tryAutoReconnect(this);
        });
    }

    @Override protected void onPostResume(){
        super.onPostResume();
        if (pages == null) return;
        scroll.post(() -> {
            if (!resumed || isFinishing() || isDestroyed()) return;
            if (permissionStep == EXPLAIN_NOTIFICATIONS) showNotificationExplanation();
            else if (pendingConnection == null) mouseSetup.resumeOnboarding();
        });
    }

    @Override protected void onPause(){
        resumed = false;
        if (diagnostics != null) diagnostics.setActive(false);
        if (inputControls != null) inputControls.savePendingSensitivity();
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if (diagnostics != null && diagnostics.getVisibility() == View.VISIBLE) diagnostics.refresh();
    }

    @Override protected void onDestroy(){
        if (notificationExplanation != null) notificationExplanation.dismiss();
        if (mouseSetup != null) mouseSetup.dismissDialogs();
        super.onDestroy();
    }

    @Override public void onBackPressed(){
        if (pages == null) {
            super.onBackPressed();
            return;
        }
        if(pageIndex==2)showPage(details);
        else if(daily!=null&&daily.getVisibility()!=View.VISIBLE)showPage(daily);else super.onBackPressed();
    }
    private String[] missingBluetoothPermissions(){
        ArrayList<String> needs=new ArrayList<>();
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED)needs.add(Manifest.permission.BLUETOOTH_SCAN);
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)needs.add(Manifest.permission.BLUETOOTH_CONNECT);
        return needs.toArray(new String[0]);
    }
    private void connectFromControls(){
        nextBluetoothCheck=0;
        HomeMouseStatus.Bluetooth current=bluetoothAvailability();
        if(current==HomeMouseStatus.Bluetooth.OFF||
            (current==HomeMouseStatus.Bluetooth.UNKNOWN&&JoyService.link()==JoyLinkState.BLUETOOTH_OFF)){
            openConnectionSettings(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        requestConnection(JoyService.hasRememberedJoyCon(this)?ConnectionRequest.REMEMBERED:ConnectionRequest.SYNC);
    }
    private void openConnectionSettings(Intent intent){
        try{startActivity(intent);}
        catch(ActivityNotFoundException|SecurityException e){
            Toast.makeText(this,ui.tr("端末の設定から開いてください。","Open it from device settings."),Toast.LENGTH_LONG).show();
        }
    }
    private void openNotificationSettings(){
        openConnectionSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }
    private void connect(){requestConnection(ConnectionRequest.SYNC);}
    private void requestConnection(ConnectionRequest request){
        if(pendingConnection!=null)return;
        String[] permissions=missingBluetoothPermissions();
        if(permissions.length>0){
            if(settings.getBoolean(NEARBY_SETTINGS,false)){
                openConnectionSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));
                return;
            }
            pendingConnection=request;
            permissionStep=REQUEST_BLUETOOTH;
            requestPermissions(permissions,REQUEST_BLUETOOTH);
            return;
        }
        continueConnection(request);
    }

    private void continueConnection(ConnectionRequest request){
        if(JoyService.link().active()){
            Toast.makeText(this,ui.tr("接続し直すには、先に切断してください。","Disconnect first to pair again."),Toast.LENGTH_SHORT).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !settings.getBoolean(NOTIFICATIONS_PROMPTED, false)) {
            pendingConnection = request;
            permissionStep = EXPLAIN_NOTIFICATIONS;
            showNotificationExplanation();
            return;
        }
        beginConnection(request);
    }

    private void showNotificationExplanation(){
        if (notificationExplanation != null) return;
        notificationExplanation = new AlertDialog.Builder(this)
            .setTitle(ui.tr("接続中の通知を表示しますか？", "Show a connection notification?"))
            .setMessage(ui.tr("通知からJoy-Conの状態を確認し、JoyDeckを開かずに切断できます。通知は「接続・設定」から変更できます。",
                "The notification shows your Joy-Con status and lets you disconnect from outside JoyDeck. You can change this in Connection & settings."))
            .setPositiveButton(ui.tr("通知を許可", "Allow notifications"), (dialog, which) -> {
                settings.edit().putBoolean(NOTIFICATIONS_PROMPTED, true).apply();
                permissionStep = REQUEST_NOTIFICATIONS;
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            })
            .setNegativeButton(ui.tr("今はしない", "Not now"), (dialog, which) -> skipNotificationPermission())
            .setOnCancelListener(dialog -> skipNotificationPermission())
            .create();
        notificationExplanation.setOnDismissListener(dialog -> notificationExplanation = null);
        notificationExplanation.show();
    }

    private void skipNotificationPermission(){
        settings.edit().putBoolean(NOTIFICATIONS_PROMPTED, true).apply();
        resumePendingConnection();
    }

    private void resumePendingConnection(){
        ConnectionRequest request = pendingConnection;
        pendingConnection = null;
        permissionStep = 0;
        if (request == null) return;
        if (missingBluetoothPermissions().length == 0) beginConnection(request);
        else showNearbyPermissionRequired();
    }

    private void beginConnection(ConnectionRequest request){
        boolean started=request==ConnectionRequest.REMEMBERED
            ?JoyService.reconnectForMouse(this)
            :JoyService.startForMouse(this);
        if(!started)Toast.makeText(this,ui.tr("接続を開始できませんでした。Bluetoothがオンか確認してください。",
            "Couldn't start the connection. Check that Bluetooth is on."),Toast.LENGTH_SHORT).show();
    }
    @Override public void onRequestPermissionsResult(int id,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(id,permissions,grants);
        if (pages == null || id != permissionStep) return;
        if (id == REQUEST_NOTIFICATIONS) {
            resumePendingConnection();
            return;
        }
        if (id != REQUEST_BLUETOOTH) return;
        nextBluetoothCheck=0;
        for(int i=0;i<grants.length && i<permissions.length;i++){
            String permission=permissions[i];
            if((Manifest.permission.BLUETOOTH_SCAN.equals(permission)||Manifest.permission.BLUETOOTH_CONNECT.equals(permission))
                &&grants[i]==PackageManager.PERMISSION_DENIED&&!shouldShowRequestPermissionRationale(permission)){
                settings.edit().putBoolean(NEARBY_SETTINGS,true).apply();
                break;
            }
        }
        updateConnection();
        ConnectionRequest request=pendingConnection;
        pendingConnection=null;
        permissionStep=0;
        if(request==null)return;
        if(missingBluetoothPermissions().length==0)continueConnection(request);
        else showNearbyPermissionRequired();
    }

    private void showNearbyPermissionRequired(){
        Toast.makeText(this,ui.tr("Joy-Con接続には付近のデバイスの許可が必要です。",
            "Connecting a Joy-Con requires Nearby devices permission."),Toast.LENGTH_LONG).show();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if (pages == null) return;
        mouseSetup.saveOnboarding(out);
        out.putInt("page",pageIndex);
        if(pendingConnection!=null){
            out.putBoolean("pendingReconnect",pendingConnection==ConnectionRequest.REMEMBERED);
            out.putInt("permissionStep", permissionStep);
        }
    }
    @Override protected void onStart(){
        super.onStart();
        if (pages == null) return;
        settings.registerOnSharedPreferenceChangeListener(prefsWatch);
        inputControls.syncSensitivity(null);
        syncMode();
        handler.post(refresh);
    }
    @Override protected void onStop(){handler.removeCallbacks(refresh);if (pages != null) settings.unregisterOnSharedPreferenceChangeListener(prefsWatch);super.onStop();}
}
