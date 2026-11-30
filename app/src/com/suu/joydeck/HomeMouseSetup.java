package com.suu.joydeck;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.Consumer;

import static com.suu.joydeck.Monochrome.*;

/** Coordinates setup controls and their dialogs for the current Activity. */
final class HomeMouseSetup {
    private final Activity activity;
    private final HomeViews ui;
    private final Runnable onChange;
    private final Consumer<Intent> openSettings;
    private TextView bridgeHelp;
    private Button stopMouseRecovery, bootRecovery, bootDebugging;
    private TextView bootRecoveryHelp;
    private long nextBootAccessCheck;
    private boolean bootAdmin,bootPermission;
    private AlertDialog bootRecoveryChoice;
    private enum SetupStep { NONE, DEBUGGING, PAIRING }
    private SetupStep onboardingStep=SetupStep.NONE;
    private boolean restoreSetup;
    private boolean restoreManualPairing;
    private boolean restoreManualBootDebugging;
    private boolean bootDebuggingRequestShown;
    private AlertDialog pairingDialog;
    private AlertDialog bootDebuggingDialog;

    HomeMouseSetup(Activity activity, HomeViews ui, Runnable onChange, Consumer<Intent> openSettings) {
        this.activity = activity;
        this.ui = ui;
        this.onChange = onChange;
        this.openSettings = openSettings;
    }

    void addControls(LinearLayout actions){
        bridgeHelp=ui.text(actions,"",13,MUTED);
        bridgeHelp.setVisibility(View.GONE);
        ui.settingsButton(actions,mouseSetupTitle(),this::showLocalMouseSetup,false);
        bootRecovery=ui.settingsButton(actions,bootRecoveryLabel(),()->{
            if(LocalMouseRecovery.autoRecoverAtBoot(activity))setBootRecovery(false);
            else showBootRecoveryChoice(false);
        },false);
        bootRecoveryHelp=ui.text(actions,"",13,MUTED);
        bootRecoveryHelp.setVisibility(View.GONE);
        bootDebugging=ui.settingsButton(actions,bootDebuggingLabel(),this::showBootDebuggingSetup,false);
        bootDebugging.setVisibility(View.GONE);
        nextBootAccessCheck=0;
        stopMouseRecovery=ui.settingsButton(actions,ui.tr("自動準備を停止","Turn off automatic recovery"),()->{
            LocalMouseRecovery.disable(activity);
            onChange.run();
        },false);
        stopMouseRecovery.setVisibility(mouseRecoveryEnabled()?View.VISIBLE:View.GONE);
    }

    void updateControls(boolean visible, boolean needsSetup, String setupMessage){
        bridgeHelp.setVisibility(needsSetup ? View.VISIBLE : View.GONE);
        if (needsSetup) ui.showText(bridgeHelp, setupMessage);
        stopMouseRecovery.setVisibility(mouseRecoveryEnabled() ? View.VISIBLE : View.GONE);
        if (visible) updateBootSettings();
    }

    void invalidateBootAccess() { nextBootAccessCheck = 0; }

    void restoreOnboarding(Bundle saved){
        if (saved == null) return;
        if (saved.getBoolean("onboardingDebugging")) onboardingStep = SetupStep.DEBUGGING;
        else if (saved.getBoolean("onboardingMouseSetup")) onboardingStep = SetupStep.PAIRING;
        restoreSetup = onboardingStep != SetupStep.NONE;
        restoreManualPairing = saved.getBoolean("manualPairingDialog");
        restoreManualBootDebugging = saved.getBoolean("manualBootDebuggingDialog");
        bootDebuggingRequestShown = saved.getBoolean("bootDebuggingRequestShown");
    }

    void saveOnboarding(Bundle out){
        out.putBoolean("onboardingMouseSetup", onboardingStep == SetupStep.PAIRING);
        out.putBoolean("onboardingDebugging", onboardingStep == SetupStep.DEBUGGING);
        out.putBoolean("manualPairingDialog", pairingDialog != null && onboardingStep != SetupStep.PAIRING);
        out.putBoolean("manualBootDebuggingDialog", bootDebuggingDialog != null && onboardingStep == SetupStep.NONE);
        out.putBoolean("bootDebuggingRequestShown", bootDebuggingDialog != null && bootDebuggingRequestShown);
    }

    void resumeOnboarding(){
        if (restoreManualPairing) {
            restoreManualPairing = false;
            showLocalMouseSetup();
        } else if (restoreManualBootDebugging) {
            restoreManualBootDebugging = false;
            if (bootDebuggingRequestShown && LocalMouseRecovery.bootDebuggingEnabled(activity)) onChange.run();
            else showBootDebuggingSetup(false,bootDebuggingRequestShown);
        } else if (restoreSetup) {
            restoreSetup = false;
            SetupStep step = onboardingStep;
            onboardingStep = SetupStep.NONE;
            if (!LocalMouseRecovery.autoRecoverAtBoot(activity)) return;
            if (step == SetupStep.DEBUGGING && LocalMouseRecovery.mayManageBootDebugging(activity)
                    && !LocalMouseRecovery.bootDebuggingEnabled(activity)) showBootDebuggingSetup(true,bootDebuggingRequestShown);
            else continueMouseSetup();
        } else if (pairingDialog==null&&LocalMouseRecovery.enabled(activity)
                &&!LocalMouseRecovery.bootChoiceMade(activity)) showBootRecoveryChoice(true);
    }

    void dismissDialogs(){
        if (pairingDialog != null) pairingDialog.dismiss();
        if (bootDebuggingDialog != null) bootDebuggingDialog.dismiss();
        if (bootRecoveryChoice != null) bootRecoveryChoice.dismiss();
    }

    String mouseSetupTitle(){return ui.tr("カーソル操作を設定","Set up cursor control");}

    String mouseRecoveryAction(LocalMouseRecovery.Result result){
        if(!LocalMouseRecovery.enabled(activity)||result==LocalMouseRecovery.Result.PAIRING||result==LocalMouseRecovery.Result.PAIRING_SERVICE_MISSING)return mouseSetupTitle();
        if(result==LocalMouseRecovery.Result.WIFI)return ui.tr("Wi-Fi設定を開く","Open Wi-Fi settings");
        if(result==LocalMouseRecovery.Result.WIRELESS_DEBUGGING||result==LocalMouseRecovery.Result.DEBUGGING_OFF)return ui.tr("開発者向けオプション","Developer options");
        return ui.tr("もう一度試す","Try again");
    }
    void recoverMouseFromControls(){
        LocalMouseRecovery.Result result=LocalMouseRecovery.state();
        if(!LocalMouseRecovery.enabled(activity)||result==LocalMouseRecovery.Result.PAIRING||result==LocalMouseRecovery.Result.PAIRING_SERVICE_MISSING)showLocalMouseSetup();
        else if(result==LocalMouseRecovery.Result.WIFI)openSettings.accept(new Intent(Settings.ACTION_WIFI_SETTINGS));
        else if(result==LocalMouseRecovery.Result.WIRELESS_DEBUGGING||result==LocalMouseRecovery.Result.DEBUGGING_OFF)openDeveloperOptions();
        else JoyService.retryMouseOutput();
        onChange.run();
    }

    private boolean mouseRecoveryEnabled(){
        return LocalMouseRecovery.enabled(activity)||LocalMouseRecovery.autoRecoverAtBoot(activity)
            ||LocalMouseRecovery.bootDebuggingEnabled(activity);
    }

    private void updateBootSettings(){
        ui.showText(bootRecovery,bootRecoveryLabel());
        boolean active=LocalMouseRecovery.autoRecoverAtBoot(activity);
        String help="";
        boolean restore=LocalMouseRecovery.bootDebuggingEnabled(activity);
        if(active){
            long now=SystemClock.elapsedRealtime();
            if(now>=nextBootAccessCheck){
                bootAdmin=LocalMouseRecovery.mayManageBootDebugging(activity);
                bootPermission=activity.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS)==PackageManager.PERMISSION_GRANTED;
                nextBootAccessCheck=now+5000;
            }
            if(!JoyService.hasRememberedJoyCon(activity))
                help=ui.tr("先にJoy-Conを接続してください。","Connect your Joy-Con once.");
            if(!LocalMouseRecovery.enabled(activity))
                help+=(help.isEmpty()?"":"\n")+ui.tr("「カーソル操作を設定」でペアリングしてください。",
                    "Pair in Set up cursor control.");
            if(restore&&(!bootAdmin||!bootPermission))
                help+=(help.isEmpty()?"":"\n")+(bootAdmin
                    ?ui.tr("「起動時のデバッグ復帰」で設定変更権限を付与し直してください。",
                        "Grant the settings permission again in Restore debugging at boot.")
                    :bootPolicyMessage());
            if(help.isEmpty()){
                help=restore
                    ?ui.tr("再起動後の準備には、開発者向けオプションと許可済みのWi-Fiが必要です。",
                        "Setup after restart needs Developer options and approved Wi-Fi.")
                    :ui.tr("再起動後の準備には、許可済みのWi-Fiとワイヤレスデバッグが必要です。",
                        "Setup after restart needs approved Wi-Fi and Wireless debugging.");
            }
        }
        ui.showText(bootRecoveryHelp,help);
        bootRecoveryHelp.setVisibility(help.isEmpty()?View.GONE:View.VISIBLE);
        ui.showText(bootDebugging,bootDebuggingLabel());
        bootDebugging.setVisibility(active&&(bootAdmin||restore)?View.VISIBLE:View.GONE);
    }

    private String bootPolicyMessage(){
        return ui.tr("端末の権限設定により、デバッグの自動復帰は使えません。",
            "This device’s permissions block automatic debugging recovery.");
    }

    private String bootRecoveryLabel(){
        return LocalMouseRecovery.autoRecoverAtBoot(activity)
            ?ui.tr("再起動後の自動復旧・オン","Automatic recovery after restart · On")
            :ui.tr("再起動後の自動復旧・オフ","Automatic recovery after restart · Off");
    }

    private void setBootRecovery(boolean enabled){
        LocalMouseRecovery.setAutoRecoverAtBoot(activity,enabled);
        onChange.run();
    }

    private void showBootRecoveryChoice(boolean initial){
        if(bootRecoveryChoice!=null)return;
        LinearLayout body=ui.column();
        body.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        ui.text(body,ui.tr("再起動後、登録済みのJoy-Conを自動で探します。検索中にそのJoy-ConのSYNCボタンを長押ししてください。カーソル操作の準備時だけ、許可済みのWi-Fiとワイヤレスデバッグが必要です。",
            "After a restart, JoyDeck looks for your saved Joy-Con. Hold its SYNC button during the search. Approved Wi-Fi and Wireless debugging are only needed to set up cursor control."),14,INK);
        boolean canOfferDebugging=LocalMouseRecovery.enabled(activity)&&LocalMouseRecovery.mayManageBootDebugging(activity);
        if(canOfferDebugging){
            ui.text(body,ui.tr("ワイヤレスデバッグも復帰する場合、JoyDeck に設定変更権限を付与します。",
                "Restoring Wireless debugging also grants JoyDeck permission to change device settings."),14,INK);
        }
        ui.text(body,ui.tr("「接続・設定」で変更できます。","Change this in Connection & settings."),14,MUTED);
        if(canOfferDebugging){
            Button restoreDebugging=ui.button(body,ui.tr("ワイヤレスデバッグも復帰する","Restore Wireless debugging too"),
                ()->chooseBootRecovery(true));
            ui.primaryButton(restoreDebugging,0xff176848,0xff0f5138,0xff0b3d2b);
            restoreDebugging.setTypeface(null,Typeface.BOLD);
        }
        ui.button(body,canOfferDebugging?ui.tr("デバッグがオンのときだけ復旧","Only if debugging is on"):ui.tr("自動復旧をオンにする","Turn on automatic recovery"),
            ()->chooseBootRecovery(false));
        ScrollView content=new ScrollView(activity);
        content.addView(body);
        AlertDialog.Builder builder=new AlertDialog.Builder(activity)
            .setTitle(ui.tr("再起動後もJoy-Conで操作しますか？","Use your Joy-Con after a restart?"))
            .setView(content)
            .setNegativeButton(ui.tr("今はしない","Not now"),(dialog,which)->{
                if(initial)setBootRecovery(false);
            })
            .setOnCancelListener(dialog->{if(initial)setBootRecovery(false);});
        bootRecoveryChoice=builder.create();
        bootRecoveryChoice.setOnDismissListener(dialog->bootRecoveryChoice=null);
        bootRecoveryChoice.show();
        bootRecoveryChoice.setCanceledOnTouchOutside(false);
    }

    private void chooseBootRecovery(boolean restoreDebugging){
        bootRecoveryChoice.dismiss();
        setBootRecovery(true);
        if(restoreDebugging){
            if(!LocalMouseRecovery.setBootDebuggingEnabled(activity,true)){
                showBootDebuggingSetup(true,false);
                return;
            }
            onChange.run();
        }
        continueMouseSetup();
    }

    private void continueMouseSetup(){
        if(!LocalMouseRecovery.enabled(activity))showLocalMouseSetup(true);
    }

    private String bootDebuggingLabel(){
        return LocalMouseRecovery.bootDebuggingEnabled(activity)
            ?ui.tr("起動時のデバッグ復帰・オン","Restore debugging at boot · On")
            :ui.tr("起動時のデバッグ復帰・オフ","Restore debugging at boot · Off");
    }

    private void showBootDebuggingSetup(){showBootDebuggingSetup(false,false);}

    private void showBootDebuggingSetup(boolean onboarding,boolean restoreResult){
        if(bootDebuggingDialog != null || !LocalMouseRecovery.autoRecoverAtBoot(activity))return;
        bootDebuggingRequestShown=false;
        boolean enabled=LocalMouseRecovery.bootDebuggingEnabled(activity);
        boolean canManage=LocalMouseRecovery.mayManageBootDebugging(activity);
        LinearLayout body=ui.column();
        body.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        if(!canManage){
            ui.text(body,bootPolicyMessage(),14,CONTROL);
        }else{
            ui.text(body,ui.tr("ワイヤレス デバッグを許可済みのWi-Fiに接続していると、起動時に自動でオンになります。手動でオフにすると、次の起動までは自動でオンになりません。",
                "Wireless debugging turns on at startup on a Wi-Fi network you’ve approved. If you turn it off yourself, JoyDeck waits until the next startup to restore it."),14,INK);
            ui.text(body,ui.tr("オンの間は、ほかの許可済みADBクライアントも接続できます。",
                "Other authorized ADB clients can connect while it’s on."),14,INK);
        }
        boolean hasPermission=LocalMouseRecovery.canEnableBootDebugging(activity);
        boolean turningOff=enabled&&(!canManage||hasPermission);
        boolean mustPair=canManage&&!hasPermission&&!LocalMouseRecovery.enabled(activity);
        if(canManage&&!hasPermission){
            ui.text(body,mustPair
                ?ui.tr("権限を付与するには、先にJoyDeckとペアリングしてください。",
                    "Pair with JoyDeck before granting permission.")
                :ui.tr("ペアリング済みの接続を使って、JoyDeck に設定変更権限を付与します。",
                    "JoyDeck uses its paired connection to grant itself permission to change device settings."),14,INK);
        }
        TextView status=ui.text(body,"",14,CONTROL);
        status.setVisibility(View.GONE);
        ScrollView content=new ScrollView(activity);
        content.addView(body);
        String turnOff=ui.tr("オフにする","Turn off");
        String turnOn=hasPermission?ui.tr("オンにする","Turn on"):ui.tr("権限を付与してオン","Grant permission and turn on");
        AlertDialog.Builder builder=new AlertDialog.Builder(activity)
            .setTitle(ui.tr("起動時のデバッグ復帰","Restore debugging at boot"))
            .setView(content)
            .setNegativeButton(onboarding?ui.tr("デバッグ復帰なしで続ける","Continue without restoring debugging"):ui.tr("閉じる","Close"),
                (d,which)->{if(onboarding)continueMouseSetup();})
            .setPositiveButton(turningOff?turnOff:mustPair?ui.tr("ペアリングへ","Go to pairing"):turnOn,null);
        if(enabled&&!turningOff)builder.setNeutralButton(turnOff,(d,which)->turnOffBootDebugging());
        AlertDialog dialog=builder.create();
        Consumer<LocalMouseRecovery.BootDebuggingResult> observer=result->{
            if(activity.isDestroyed()||!dialog.isShowing())return;
            bootDebuggingRequestShown=true;
            switch(result){
                case STARTING:
                    status.setVisibility(View.VISIBLE);
                    ui.showText(status,ui.tr("設定を確認しています…","Checking the setting…"));
                    setBootDebuggingRequestPending(dialog,true,onboarding);
                    break;
                case ENABLED:
                    onChange.run();
                    Toast.makeText(activity,bootDebuggingLabel(),Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                    if(onboarding)continueMouseSetup();
                    break;
                case CANCELLED:
                    dialog.dismiss();
                    break;
                default:
                    status.setVisibility(View.VISIBLE);
                    ui.showText(status,bootDebuggingFailure(result));
                    setBootDebuggingRequestPending(dialog,false,onboarding);
            }
        };
        if(onboarding){
            onboardingStep=SetupStep.DEBUGGING;
            dialog.setOnCancelListener(ignored->continueMouseSetup());
            dialog.setCanceledOnTouchOutside(false);
        }
        dialog.setOnDismissListener(ignored->{
            LocalMouseRecovery.stopObservingBootDebugging(observer);
            bootDebuggingRequestShown=false;
            bootDebuggingDialog = null;
            if(onboarding && onboardingStep==SetupStep.DEBUGGING)onboardingStep=SetupStep.NONE;
        });
        bootDebuggingDialog = dialog;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(turningOff){
                if(turnOffBootDebugging())dialog.dismiss();
                return;
            }
            if(!LocalMouseRecovery.autoRecoverAtBoot(activity)){
                dialog.dismiss();
                return;
            }
            if(!LocalMouseRecovery.mayManageBootDebugging(activity)){
                Toast.makeText(activity,bootPolicyMessage(),Toast.LENGTH_SHORT).show();
                return;
            }
            if(!LocalMouseRecovery.canEnableBootDebugging(activity)&&!LocalMouseRecovery.enabled(activity)){
                dialog.dismiss();
                showLocalMouseSetup(onboarding);
                return;
            }
            LocalMouseRecovery.enableBootDebugging(activity);
        });
        LocalMouseRecovery.observeBootDebugging(observer,restoreResult);
    }

    private void setBootDebuggingRequestPending(AlertDialog dialog,boolean pending,boolean onboarding){
        for(int buttonId:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
            Button button=dialog.getButton(buttonId);
            if(button!=null)button.setEnabled(!pending);
        }
        dialog.setCancelable(!pending);
        dialog.setCanceledOnTouchOutside(!pending&&!onboarding);
    }

    private boolean turnOffBootDebugging(){
        if(!LocalMouseRecovery.setBootDebuggingEnabled(activity,false)){
            Toast.makeText(activity,bootDebuggingFailure(LocalMouseRecovery.BootDebuggingResult.SAVE_FAILED),Toast.LENGTH_LONG).show();
            return false;
        }
        onChange.run();
        return true;
    }

    private String bootDebuggingFailure(LocalMouseRecovery.BootDebuggingResult result){
        switch(result){
            case WIFI: return ui.tr("Wi-Fiに接続して、もう一度試してください。",
                "Connect to Wi-Fi and try again.");
            case DEBUGGING: return ui.tr("ワイヤレスデバッグに接続できませんでした。オンにして、もう一度試してください。",
                "Couldn’t connect to Wireless debugging. Turn it on and try again.");
            case PAIRING: return ui.tr("「カーソル操作を設定」でペアリングし直してください。",
                "Pair again in Set up cursor control.");
            case PERMISSION: return ui.tr("設定変更権限を付与できませんでした。もう一度試してください。",
                "Couldn’t grant permission to change device settings. Try again.");
            case SAVE_FAILED: return ui.tr("設定を保存できませんでした。","Could not save the setting.");
            default: throw new AssertionError(result);
        }
    }

    String localMouseMessage(LocalMouseRecovery.Result result){
        switch(result){
            case READY: return ui.tr("カーソル操作の準備ができました。","Cursor control is set up.");
            case LISTENER_FOUND: return ui.tr("カーソルの接続先が見つかりました。Joy-Conを接続して動作を確認してください。",
                "JoyDeck found a local connection for cursor control. Connect a Joy-Con to verify it.");
            case STARTING: return ui.tr("AURAでカーソル操作を準備しています。","Setting up cursor control on AURA.");
            case WIFI: return ui.tr("準備に使えるWi-Fiがありません。許可済みのWi-Fiにつないでください。",
                "No Wi-Fi available for setup. Connect to an approved network.");
            case DEBUGGING_OFF: return ui.tr("カーソル操作の準備時にワイヤレス デバッグがオフでした。「開発者向けオプション」でオンにしてください。\n"
                    +"初めて使うWi-Fiなどで確認画面が出たら「許可」を選んでください。",
                "Wireless debugging was off during cursor setup. Turn it on in Developer options.\n"
                    +"If a Wi-Fi confirmation appears, choose Allow.");
            case WIRELESS_DEBUGGING: return ui.tr("前回はワイヤレスデバッグの接続先が見つかりませんでした。開発者向けオプションを確認してください。",
                "JoyDeck couldn’t find a Wireless debugging connection last time. Check Developer options.");
            case PAIRING_SERVICE_MISSING: return ui.tr("ペア設定画面が見つかりません。「ペア設定コードによるデバイスのペア設定」を開いたまま、6桁を入力してください。",
                "Pairing screen not found. Keep Pair device with pairing code open while entering the six digits.");
            case PAIRING: return ui.tr("ペアリングを確認できませんでした。新しい6桁のコードでもう一度試してください。",
                "Couldn’t verify pairing. Try again with a new six-digit code.");
            case HELPER_START_FAILED: return ui.tr("接続できましたが、カーソル操作用プログラムの起動を確認できませんでした。もう一度試してください。",
                "Connected, but the cursor program did not confirm it had started. Try again.");
            case CREDENTIAL_SAVE_FAILED: return ui.tr("カーソル操作用の接続コードを保存できませんでした。もう一度試してください。",
                "Couldn’t save the cursor connection code. Try again.");
            case UNAVAILABLE: return ui.tr("カーソルの準備に失敗しました。原因は不明です。ワイヤレスデバッグを確認してください。",
                "Cursor setup failed for an unknown reason. Check Wireless debugging.");
            default: return ui.tr("「カーソル操作を設定」から始めてください。","Select Set up cursor control to get started.");
        }
    }

    private void openDeveloperOptions(){
        openSettings.accept(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void showLocalMouseSetup(){showLocalMouseSetup(false);}

    private void showLocalMouseSetup(boolean afterBootChoice){
        if (pairingDialog != null) return;
        LinearLayout body=ui.column();
        body.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(8));
        LinearLayout input=ui.column();
        body.addView(input);
        ui.text(input,ui.tr("Wi-Fiは準備時だけ必要です。","Wi-Fi is only needed for setup."),14,INK);
        ui.settingsButton(input,ui.tr("開発者メニューを開く","Open developer options"),this::openDeveloperOptions,false);
        ui.text(input,ui.tr("「ワイヤレス デバッグ」をオンにし、ペア設定コードを表示します。開いたまま、JoyDeckに6桁を入力します。",
            "Turn on Wireless debugging and show the pairing code. Keep it open while entering the six digits in JoyDeck."),14,INK);
        EditText code=new EditText(activity);
        code.setSingleLine(true);code.setInputType(InputType.TYPE_CLASS_NUMBER);
        code.setSaveEnabled(false);code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        code.setHint(ui.tr("6桁のペア設定コード","Six-digit pairing code"));
        input.addView(code);
        LocalMouseRecovery.Result current=LocalMouseRecovery.state();
        TextView resultText=ui.text(body,current==LocalMouseRecovery.Result.OFF?"":localMouseMessage(current),14,CONTROL);
        resultText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(afterBootChoice){
            ui.text(body,ui.tr("ペアリング後、「操作」からJoy-Conに接続してください。","After pairing, connect your Joy-Con from Controls."),14,MUTED);
        }
        ScrollView content=new ScrollView(activity);
        content.addView(body);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(mouseSetupTitle()).setView(content)
            .setPositiveButton(ui.tr("ペアリング","Pair"),null)
            .setNegativeButton(ui.tr("閉じる","Close"),null).create();
        Consumer<LocalMouseRecovery.Result> resultObserver=result->{
            if(activity.isDestroyed()||!dialog.isShowing())return;
            ui.showText(resultText,localMouseMessage(result));
            int inputVisibility=(result==LocalMouseRecovery.Result.READY||result==LocalMouseRecovery.Result.LISTENER_FOUND)
                ?View.GONE:View.VISIBLE;
            if(inputVisibility==View.GONE&&!LocalMouseRecovery.bootChoiceMade(activity)){
                dialog.dismiss();
                showBootRecoveryChoice(true);
                return;
            }
            input.setVisibility(inputVisibility);
            Button pairButton=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            pairButton.setVisibility(inputVisibility);
            pairButton.setEnabled(true);
        };
        if(afterBootChoice)onboardingStep=SetupStep.PAIRING;
        dialog.setOnDismissListener(ignored->{
            if(afterBootChoice)onboardingStep=SetupStep.NONE;
            LocalMouseRecovery.stopObservingPairing(resultObserver);
            pairingDialog = null;
        });
        dialog.setOnShowListener(ignored->{
            LocalMouseRecovery.observePairing(resultObserver);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                LocalMouseRecovery.Result access=LocalMouseRecovery.pairingAccess(activity);
                if(access!=LocalMouseRecovery.Result.READY){
                    ui.showText(resultText,localMouseMessage(access));
                    return;
                }
                String entered=code.getText().toString();
                if(!entered.matches("[0-9]{6}")){
                    code.setError(ui.tr("6桁を入力してください","Enter six digits"));
                    return;
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                ui.showText(resultText,ui.tr("ペアリング中です。","Pairing…"));
                code.setText("");
                LocalMouseRecovery.pair(activity,entered);
            });
        });
        pairingDialog = dialog;
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
    }
}
