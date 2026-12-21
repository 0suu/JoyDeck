package com.suu.joydeck;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import static com.suu.joydeck.Monochrome.*;

/** The pointer controls and their advanced settings share one saved configuration. */
final class HomeInputControls {
    private final HomeViews ui;
    private final HomeMouseSettings settings;
    private Button opticalMode, gyroMode, offMode, centerPointer;
    private Switch flip, flipY, swapButtons, fast, autoHand;
    private SeekBar opticalGain, gyroGain, scrollGain;
    private TextView opticalSensitivity, gyroSensitivity, scrollSensitivity;
    private int smoothIndex, axisIndex;
    private boolean pendingSensitivity;
    private static boolean editingOptical,editingGyro;
    static boolean editingSensitivity(int mode){return mode==JoyInput.GYRO?editingGyro:editingOptical;}

    HomeInputControls(HomeViews ui, HomeMouseSettings settings){
        this.ui = ui;
        this.settings = settings;
        smoothIndex = settings.smoothing();
        axisIndex = settings.axes();
    }

    void addMainControls(LinearLayout primary){
        ui.divider(primary);
        ui.heading(primary,ui.tr("操作モード","Pointer mode"),16);
        opticalMode = ui.makeButton(ui.tr("光学マウス","Optical"), () -> settings.setMode(JoyInput.OPTICAL));
        gyroMode = ui.makeButton(ui.tr("ジャイロ","Gyro"), () -> settings.setMode(JoyInput.GYRO));
        offMode = ui.makeButton(ui.tr("オフ","Off"), () -> settings.setMode(JoyInput.OFF));
        ui.gapRow(ui.capped(primary,515),opticalMode,gyroMode,offMode);

        ui.divider(primary);
        ui.heading(primary,ui.tr("感度","Sensitivity"),17);
        LinearLayout gains=ui.capped(primary,515);
        opticalSensitivity=ui.text(gains,ui.tr("光学マウス感度","Optical sensitivity"),16,INK);
        opticalGain=slider(gains,ui.tr("光学マウス感度","Optical sensitivity"),settings.opticalPercent(),HomeMouseSettings.OPTICAL_MAX);
        gyroSensitivity=ui.text(gains,ui.tr("ジャイロ感度","Gyro sensitivity"),16,INK);
        gyroGain=slider(gains,ui.tr("ジャイロ感度","Gyro sensitivity"),
            settings.gyroPercent(),HomeMouseSettings.GYRO_MIN,HomeMouseSettings.GYRO_MAX);
        scrollSensitivity=ui.text(gains,ui.tr("スクロール感度","Scroll sensitivity"),16,INK);
        scrollGain=slider(gains,ui.tr("スクロール感度","Scroll sensitivity"),
            settings.scrollPercent(),WheelRepeat.MIN_PERCENT,WheelRepeat.MAX_PERCENT);
        centerPointer = ui.button(ui.capped(primary,216), ui.tr("カーソルを中央に戻す","Center pointer"), JoyService::centerPointer);
        updateSensitivityLabels();
        updateModeDisplay();
    }

    void addAdvancedControls(LinearLayout adjust){
        ui.heading(adjust,ui.tr("入力の調整","Input tuning"),17);
        LinearLayout presets=ui.capped(adjust,260);
        ui.chooseSetting(presets,ui.tr("滑らかさ","Smoothing"),smoothIndex,
            ui.translations("切（入力そのまま）","Off","弱","Low","標準","Standard","強","High"),value->{smoothIndex=value;saveInputOptions();});
        ui.chooseSetting(presets,ui.tr("ジャイロ軸","Gyro axes"),axisIndex,
            ui.translations("標準（水平Z・垂直X）","Standard (Z / X)","横持ち（水平Y・垂直Z）","Sideways (Y / Z)","別向き（水平X・垂直Y）","Alternate (X / Y)"),value->{axisIndex=value;saveInputOptions();});
        ui.settingsButton(presets,ui.tr("ジャイロを再校正","Recalibrate gyro"),JoyService::calibrateGyro,false);
        ui.divider(adjust);
        autoHand=ui.toggle(ui.capped(adjust,320),ui.tr("放置中は手の操作を優先","Prefer hand input when idle"),settings.preferHands(),this::saveInputOptions);
        ui.text(adjust,ui.tr("6秒操作しないとマウスを休止。動かすかボタンを押して復帰します。",
            "Pauses mouse output after 6 seconds. Move or press a button to resume."),13,MUTED);
        ui.divider(adjust);
        LinearLayout advanced=ui.capped(adjust,320);
        Button expand=ui.settingsButton(ui.capped(advanced,260),ui.tr("高度な設定を開く","Advanced settings"),()->{},true);
        LinearLayout toggles=ui.column();advanced.addView(toggles);toggles.setVisibility(View.GONE);
        expand.setOnClickListener(v->{
            boolean open=toggles.getVisibility()!=View.VISIBLE;
            toggles.setVisibility(open?View.VISIBLE:View.GONE);
            expand.setText(open?ui.tr("高度な設定を閉じる","Hide advanced settings"):ui.tr("高度な設定を開く","Advanced settings"));
        });
        flip=ui.toggle(toggles,ui.tr("X方向を反転","Invert X"),settings.invertX(),this::saveInputOptions);
        flipY=ui.toggle(toggles,ui.tr("Y方向を反転","Invert Y"),settings.invertY(),this::saveInputOptions);
        swapButtons=ui.toggle(toggles,ui.tr("左右クリック出力を反転","Swap left and right click"),settings.swapButtons(),this::saveInputOptions);
        fast=ui.toggle(toggles,ui.tr("高速BLE更新（電池消費増）","Faster BLE updates (uses more battery)"),settings.fastBle(),this::saveInputOptions);
    }

    void updateModeDisplay(){
        int mode = settings.mode();
        ui.decorateChoice(opticalMode, mode == JoyInput.OPTICAL);
        ui.decorateChoice(gyroMode, mode == JoyInput.GYRO);
        ui.decorateChoice(offMode, mode == JoyInput.OFF);
    }

    void setCenterEnabled(boolean enabled){
        centerPointer.setEnabled(enabled);
    }

    private SeekBar slider(LinearLayout column,String label,int value,int max){
        return slider(column,label,value,2,max);
    }
    private SeekBar slider(LinearLayout column,String label,int value,int min,int max){
        SeekBar bar=new AimSeekBar(column.getContext());
        bar.setMin(min);bar.setMax(max);bar.setProgress(Math.max(min,Math.min(max,value)));
        bar.setContentDescription(label);
        bar.setProgressTintList(ColorStateList.valueOf(CONTROL));
        bar.setThumbTintList(ColorStateList.valueOf(CONTROL));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xffb8b8b8));
        bar.setPadding(ui.dp(22),0,ui.dp(22),0);
        StateListDrawable background=new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_pressed},ui.panel(HOVER,CONTROL,10,2));
        background.addState(new int[]{android.R.attr.state_hovered},ui.panel(HOVER,CONTROL,10,2));
        background.addState(new int[]{android.R.attr.state_focused},ui.panel(HOVER,CONTROL,10,2));
        background.addState(new int[]{},ui.panel(Color.TRANSPARENT,0,10));
        bar.setBackground(background);
        column.addView(bar,new LinearLayout.LayoutParams(-1,ui.dp(60)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            private boolean tracking;

            @Override public void onProgressChanged(SeekBar view, int progress, boolean fromUser){
                if (!fromUser) return;
                updateSensitivityLabels();
                if (tracking) {
                    pendingSensitivity = true;
                    JoyService.previewSensitivity(gain(opticalGain),gain(gyroGain),gain(scrollGain));
                } else saveSensitivities();
            }

            @Override public void onStartTrackingTouch(SeekBar view){
                tracking = true;
                if(view==opticalGain)editingOptical=true;
                if(view==gyroGain)editingGyro=true;
            }

            @Override public void onStopTrackingTouch(SeekBar view){
                tracking = false;
                if(view==opticalGain)editingOptical=false;
                if(view==gyroGain)editingGyro=false;
                if(pendingSensitivity)saveSensitivities();
            }
        });
        return bar;
    }
    private static int gain(SeekBar bar){return bar.getProgress();}
    private void updateSensitivityLabels(){
        opticalSensitivity.setText(ui.tr("光学マウス感度：","Optical sensitivity: ")+gain(opticalGain)+"%");
        int gyroPercent=gain(gyroGain);
        gyroSensitivity.setText(ui.tr("ジャイロ感度：","Gyro sensitivity: ")+gyroPercent+"%");
        gyroGain.setStateDescription(gyroPercent+"%");
        int scrollPercent=gain(scrollGain);
        scrollSensitivity.setText(ui.tr("スクロール感度：","Scroll sensitivity: ")+scrollPercent+"%");
        scrollGain.setStateDescription(scrollPercent+"%");
    }

    void syncSensitivity(String key){
        if(key==null||HomeMouseSettings.isOpticalGainKey(key))opticalGain.setProgress(settings.opticalPercent());
        if(key==null||HomeMouseSettings.isGyroGainKey(key))gyroGain.setProgress(settings.gyroPercent());
        if(key==null)scrollGain.setProgress(settings.scrollPercent());
        if(key==null||HomeMouseSettings.isSensitivityKey(key))updateSensitivityLabels();
    }

    void savePendingSensitivity() {
        editingOptical=editingGyro=false;
        if (pendingSensitivity) saveSensitivities();
    }

    private void saveSensitivities() {
        settings.saveSensitivities(gain(opticalGain), gain(gyroGain), gain(scrollGain));
        pendingSensitivity = false;
    }

    private void saveInputOptions() {
        settings.saveAdvancedOptions(axisIndex, smoothIndex,
            flip.isChecked(), flipY.isChecked(), swapButtons.isChecked(), fast.isChecked(), autoHand.isChecked());
    }
}
