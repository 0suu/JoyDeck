package com.suu.joydeck;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static com.suu.joydeck.Monochrome.*;

/** Edits the assignments for the physical controller and stick. */
final class HomeBindingsPage extends LinearLayout {
    private final HomeViews ui;
    private final HomeMouseSettings mouseSettings;
    private final ScrollView scroll;
    private int[] bindingValues;
    private int selectedBinding;
    private boolean rightHand=true;
    private Button leftDiagram,rightDiagram,bindingAction,holdBindingAction;
    private TextView bindingTitle,bindingHelp;
    private LinearLayout stickChoices;
    private final Button[] stickChoicesButtons=new Button[5];
    private static final int[] STICK_SLOTS={ButtonBindings.STICK_PRESS,ButtonBindings.STICK_UP,ButtonBindings.STICK_DOWN,ButtonBindings.STICK_LEFT,ButtonBindings.STICK_RIGHT};
    private BindingDiagram bindingDiagram;
    private final String[] stickNames;

    HomeBindingsPage(HomeViews ui, HomeMouseSettings mouseSettings, ScrollView scroll){
        super(scroll.getContext());
        this.ui = ui;
        this.mouseSettings = mouseSettings;
        this.scroll = scroll;
        setOrientation(VERTICAL);
        stickNames=ui.translations("押し込み","Press","上に倒す","Tilt up","下に倒す","Tilt down","左に倒す","Tilt left","右に倒す","Tilt right");
        bindingValues=mouseSettings.bindings();

        ui.heading(this,ui.tr("ボタン割り当て","Button mapping"),24);
        ui.divider(this);

        LinearLayout hands=new LinearLayout(getContext());addView(hands,new LinearLayout.LayoutParams(-2,-2));
        leftDiagram=ui.makeButton(ui.tr("左 Joy-Con","Left Joy-Con"),()->chooseBindingSide(false));
        rightDiagram=ui.makeButton(ui.tr("右 Joy-Con","Right Joy-Con"),()->chooseBindingSide(true));
        LinearLayout.LayoutParams leftParams=new LinearLayout.LayoutParams(ui.dp(128),ui.dp(60));leftParams.setMarginEnd(ui.dp(8));
        hands.addView(leftDiagram,leftParams);hands.addView(rightDiagram,new LinearLayout.LayoutParams(ui.dp(128),ui.dp(60)));
        View gap=new View(getContext());addView(gap,new LinearLayout.LayoutParams(-1,ui.dp(12)));

        LinearLayout work=new LinearLayout(getContext());work.setOrientation(LinearLayout.VERTICAL);addView(work);
        LinearLayout diagramPane=ui.column();diagramPane.setGravity(Gravity.CENTER_HORIZONTAL);
        diagramPane.setBackground(ui.panel(BG,LINE,8));diagramPane.setPadding(ui.dp(6),0,ui.dp(6),0);
        bindingDiagram=new BindingDiagram(getContext(),i->{
            selectedBinding=i;refreshBindingEditor();
            bindingAction.post(this::revealBindingAction);
        });
        diagramPane.addView(bindingDiagram,new LinearLayout.LayoutParams(-1,ui.dp(346)));

        LinearLayout editor=ui.column();editor.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(12));editor.setBackground(ui.panel(Color.WHITE,LINE,8));
        ui.text(editor,ui.tr("選択中のボタン","Selected button"),13,CONTROL);
        bindingTitle=ui.text(editor,"",22,INK);bindingTitle.setTypeface(null,Typeface.BOLD);
        bindingTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        stickChoices=ui.column();editor.addView(stickChoices);
        addStickChoiceRow(new int[]{-1,1,-1});
        addStickChoiceRow(new int[]{3,0,4});
        addStickChoiceRow(new int[]{-1,2,-1});
        ui.text(editor,ui.tr("短押し","Short press"),13,MUTED);
        bindingAction=gestureButton(editor,false);
        ui.text(editor,ui.tr("長押し（0.5秒）","Long press (0.5 s)"),13,MUTED);
        holdBindingAction=gestureButton(editor,true);
        bindingHelp=ui.text(editor,"",14,MUTED);
        ui.pairPanes(work, diagramPane, editor);

        LinearLayout footer=new LinearLayout(getContext());footer.setGravity(Gravity.END);addView(footer);
        Button reset=ui.makeButton(ui.tr("初期値に戻す","Restore defaults"),this::confirmBindingsReset);
        reset.setTextSize(14);footer.addView(reset,new LinearLayout.LayoutParams(-2,ui.dp(60)));
        LinearLayout.LayoutParams rp=(LinearLayout.LayoutParams)reset.getLayoutParams();rp.topMargin=ui.dp(12);reset.setLayoutParams(rp);
        chooseBindingSide(true);
    }
    private Button gestureButton(LinearLayout editor,boolean hold){
        Button b=ui.button(ui.capped(editor,286),"",()->chooseBindingAction(hold));
        b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        b.setPadding(ui.dp(12),ui.dp(7),ui.dp(12),ui.dp(7));
        return b;
    }
    private void addStickChoiceRow(int[] indices){
        LinearLayout row=new LinearLayout(getContext());stickChoices.addView(row);
        String[] symbols={ui.tr("押し込み","Press"),"↑","↓","←","→"};
        for(int i:indices){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,ui.dp(60),1);
            lp.setMarginEnd(ui.dp(10));lp.bottomMargin=ui.dp(8);
            if(i<0){row.addView(new View(getContext()),lp);continue;}
            Button choice=ui.makeButton(symbols[i],()->{
                selectedBinding=STICK_SLOTS[i];refreshBindingEditor();
                bindingAction.post(this::revealBindingAction);
            });
            choice.setPadding(ui.dp(4),0,ui.dp(4),0);
            choice.setTextSize(i==0?14:19);
            row.addView(choice,lp);stickChoicesButtons[i]=choice;
        }
    }
    private int stickChoice(){
        for(int i=0;i<STICK_SLOTS.length;i++)if(selectedBinding==STICK_SLOTS[i])return i;
        return -1;
    }
    private String selectedBindingName(){
        int i=stickChoice();
        return i<0?BindingDiagram.name(ui.japanese,rightHand,selectedBinding):
            (ui.japanese?"スティック"+(i==0?"押し込み":"："+stickNames[i]):"Stick: "+stickNames[i]);
    }
    private void revealBindingAction(){
        int[] field=new int[2], viewport=new int[2];
        holdBindingAction.getLocationOnScreen(field);scroll.getLocationOnScreen(viewport);
        int bottom=viewport[1]+scroll.getHeight()-scroll.getPaddingBottom();
        int hidden=field[1]+holdBindingAction.getHeight()+ui.dp(12)-bottom;
        if(hidden>0)scroll.smoothScrollBy(0,hidden);
    }
    private void chooseBindingSide(boolean right){
        rightHand = right;
        if (!right && selectedBinding == ButtonBindings.C) selectedBinding = ButtonBindings.HOME_OR_CAPTURE;
        ui.decorateChoice(leftDiagram,!right);ui.decorateChoice(rightDiagram,right);
        refreshBindingEditor();
    }
    private void refreshBindingEditor(){
        int stick=stickChoice();
        String name=selectedBindingName();
        int action=bindingValues[selectedBinding],hold=bindingValues[ButtonBindings.COUNT+selectedBinding];
        bindingDiagram.update(rightHand,stick<0?selectedBinding:ButtonBindings.STICK_PRESS,bindingValues);
        stickChoices.setVisibility(stick<0?View.GONE:View.VISIBLE);
        for(int i=0;i<STICK_SLOTS.length;i++){
            Button choice=stickChoicesButtons[i];
            ui.decorateChoice(choice,i==stick);
            choice.setContentDescription(stickNames[i]);
            int index=STICK_SLOTS[i],longAction=bindingValues[ButtonBindings.COUNT+index];
            String shortLabel=ButtonBindings.actionLabel(bindingValues[index],ui.japanese);
            choice.setStateDescription(longAction==ButtonBindings.NONE?shortLabel:
                ui.tr("短押し：","Short press: ")+shortLabel+ui.tr("、長押し：",", long press: ")+
                    ButtonBindings.actionLabel(longAction,ui.japanese));
        }
        bindingTitle.setText(stick<0?name:ui.tr("スティック","Stick"));
        showGestureBinding(bindingAction,name,action,false);
        showGestureBinding(holdBindingAction,name,hold,true);
        bindingHelp.setText(hold!=ButtonBindings.NONE&&action!=ButtonBindings.NONE?
            ui.tr("短押しはボタンを離したときに実行します。","Short press runs on release."):
            action==ButtonBindings.CALIBRATE||hold==ButtonBindings.CALIBRATE?ui.tr("再校正はJoy-Conを約1秒静止。","To recalibrate, hold the Joy-Con still for about one second."):
            action==ButtonBindings.TOGGLE_MODE||hold==ButtonBindings.TOGGLE_MODE?ui.tr("光学 → ジャイロ → オフ → 光学の順に切り替えます。","Cycles from Optical to Gyro to Off, then back to Optical."):
            action==ButtonBindings.SCROLL_UP||action==ButtonBindings.SCROLL_DOWN?
                ui.tr("入力中だけスクロールします。","Hold to scroll."):"");
        bindingHelp.setVisibility(bindingHelp.length()==0?View.GONE:View.VISIBLE);
    }
    private void showGestureBinding(Button button,String name,int action,boolean hold){
        String kind=hold?ui.tr("長押し","Long press"):ui.tr("短押し","Short press");
        String value=ButtonBindings.actionLabel(action,ui.japanese);
        button.setText(value+"  ▾");
        button.setContentDescription(ui.tr(name+"の"+kind+"："+value+"。選択肢を開く",name+", "+kind+": "+value+". Choose an action"));
    }
    private void chooseBindingAction(boolean hold){
        int index=selectedBinding+(hold?ButtonBindings.COUNT:0);
        String gesture=hold?ui.tr("長押し","Long press"):ui.tr("短押し","Short press");
        int[] actionOrder=ButtonBindings.selectableActionIds();
        String[] labels = new String[actionOrder.length];
        int selectedRow = 0;
        for (int row = 0; row < labels.length; row++) {
            int action = actionOrder[row];
            labels[row] = ButtonBindings.actionLabel(action,ui.japanese);
            if (action == bindingValues[index]) selectedRow = row;
        }
        AlertDialog chooser=new AlertDialog.Builder(getContext()).setTitle(ui.tr(selectedBindingName()+"の"+gesture,selectedBindingName()+": "+gesture))
            .setSingleChoiceItems(labels,selectedRow,(dialog,which)->{
                bindingValues[index]=actionOrder[which];mouseSettings.saveBindings(bindingValues);refreshBindingEditor();dialog.dismiss();
            }).setNegativeButton(ui.tr("キャンセル","Cancel"),null).show();
        // An already checked action further down must not hide the first row on open.
        chooser.getListView().setSelectionFromTop(0,0);
    }
    private void confirmBindingsReset(){
        new AlertDialog.Builder(getContext()).setTitle(ui.tr("割り当てを初期値に戻す？","Restore default bindings?"))
            .setMessage(ui.tr("感度など、ボタン割り当て以外の設定は変わりません。","Sensitivity and other settings stay unchanged."))
            .setNegativeButton(ui.tr("キャンセル","Cancel"),null).setPositiveButton(ui.tr("戻す","Restore"),(dialog,which)->{
                bindingValues=ButtonBindings.defaults();mouseSettings.saveBindings(bindingValues);refreshBindingEditor();
            }).show();
    }
}
