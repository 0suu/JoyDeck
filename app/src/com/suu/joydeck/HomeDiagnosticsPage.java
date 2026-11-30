package com.suu.joydeck;

import android.content.Context;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.suu.joydeck.InputDiagnostics.OutputTest;

import static com.suu.joydeck.Monochrome.*;

/** Input monitoring and the explicitly armed cursor test share one page lifecycle. */
final class HomeDiagnosticsPage extends LinearLayout {
    private final HomeViews ui;
    private final Handler handler;
    private boolean active;
    private TextView testLink,testRaw,testOutputStatus,testPreStartHint,testCounts;
    private Button testArm;
    private InputHistoryView testHistory;
    private long renderedHistoryRevision=-1;
    private MouseTestSurface testSurface;
    private OutputTest outputTest=OutputTest.STOPPED;

    HomeDiagnosticsPage(HomeViews ui, Context context, Handler handler){
        super(context);
        this.ui = ui;
        this.handler = handler;
        setOrientation(VERTICAL);
        ui.heading(this,ui.tr("入力テスト","Input test"),24);
        ui.divider(this);

        LinearLayout panes=ui.column();addView(panes);
        LinearLayout input=ui.card(),output=ui.card();
        ui.heading(input,ui.tr("1  Joy-Conの受信","1  Joy-Con input"),17);
        testLink=ui.text(input,"",15,CONTROL);testLink.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ui.heading(input,ui.tr("入力履歴","Input history"),15);
        testHistory=new InputHistoryView(context);
        input.addView(testHistory,new LinearLayout.LayoutParams(-1,-2));
        ui.divider(input);
        testRaw=ui.text(input,"",14,MUTED);testRaw.setLineSpacing(ui.dp(3),1f);
        ui.heading(output,ui.tr("2  AURAのマウス出力","2  AURA mouse output"),17);
        testOutputStatus=ui.text(output,"",14,MUTED);
        testOutputStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        testPreStartHint=ui.text(output,ui.tr("テスト開始までは手かタッチパッドで操作。","Use your hand or touchpad until the test starts."),13,MUTED);
        testArm=ui.button(ui.capped(output,236),ui.tr("出力をテストする","Start output test"),()->{
            outputTest=outputTest==OutputTest.STOPPED&&active&&hasWindowFocus()
                ?OutputTest.start(JoyService.link(),JoyService.output(),JoyService.handMousePaused())
                :OutputTest.STOPPED;
            if(outputTest!=OutputTest.STOPPED)testSurface.reset();
            if(outputTest==OutputTest.STARTING)JoyService.resumeDiagnosticMouse();
            refresh();
        });
        testSurface=new MouseTestSurface(context);
        testSurface.setGravity(Gravity.CENTER);testSurface.setTextColor(INK);testSurface.setTextSize(16);
        testSurface.setMinHeight(ui.dp(120));testSurface.setPadding(ui.dp(12),ui.dp(12),ui.dp(12),ui.dp(12));
        testSurface.setBackground(ui.panel(BG,LINE,7));
        output.addView(testSurface,new LinearLayout.LayoutParams(-1,-2));
        testCounts=ui.text(output,testSurface.counters(),15,INK);
        ui.text(output,ui.tr("出力テストは移動・クリック・スクロールのみ。","Output tests cover movement, clicks and scrolling."),13,MUTED);
        ui.pairPanes(panes, input, output);
    }
    private final Runnable refreshHistory=new Runnable(){@Override public void run(){
        updateInputHistory();
        handler.postDelayed(this,60);
    }};
    private void updateInputHistory(){
        long revision=JoyService.diagnosticHistoryRevision();
        if(renderedHistoryRevision==revision)return;
        renderedHistoryRevision=revision;
        testHistory.render(JoyService.diagnosticHistory());
    }

    void reset(boolean clearSurface) {
        outputTest = OutputTest.STOPPED;
        if (clearSurface) testSurface.reset();
    }

    void setActive(boolean active) {
        this.active = active;
        refresh();
        handler.removeCallbacks(refreshHistory);
        updateInputHistory();
        if (active) handler.postDelayed(refreshHistory, 60);
    }
    void refresh(){
        JoyLinkState link=JoyService.link();
        GlobalMouse.State output=JoyService.output();
        updateOutputTest(link,output,JoyService.handMousePaused());
        InputDiagnostics.Sample sample=JoyService.diagnosticSample();
        String side=sample.model==JoyPacket.LEFT?ui.tr("左 Joy-Con","Left Joy-Con"):ui.tr("右 Joy-Con","Right Joy-Con");
        ui.showText(testLink,link!=JoyLinkState.READY?ui.tr("Joy-Con未接続","Joy-Con disconnected"):!sample.present?ui.tr("入力を待っています","Waiting for input"):
            sample.age>500?ui.tr("入力が一時停止中","Input paused"):side+ui.tr("・受信中"," · Receiving"));
        if(!sample.present)ui.showText(testRaw,ui.tr("受信 0 件","0 reports"));
        else ui.showText(testRaw,ui.tr("受信 "+sample.samples+" 件",sample.samples+" reports")+
            ui.tr("\nスティック  X ","\nStick  X ")+(sample.x-2048)+" / Y "+(sample.y-2048)+
            ui.tr("\n光学  ","\nOptical  ")+(sample.contact?ui.tr("接地","On surface"):ui.tr("浮いています","Lifted"))+"  "+sample.dx+" / "+sample.dy+
            ui.tr("\nジャイロ  ","\nGyro  ")+sample.gx+" / "+sample.gy+" / "+sample.gz);
        ui.showText(testCounts,testSurface.counters());
    }
    private void updateOutputTest(JoyLinkState link,GlobalMouse.State output,boolean handPaused){
        boolean interactive=active&&hasWindowFocus();
        boolean preparing=LocalMouseRecovery.state()==LocalMouseRecovery.Result.STARTING;
        GlobalMouse.State testOutput=outputTest==OutputTest.STARTING&&preparing&&output!=GlobalMouse.State.READY
            ?GlobalMouse.State.STARTING:output;
        outputTest=interactive?outputTest.update(link,testOutput):OutputTest.STOPPED;
        boolean testActive=outputTest!=OutputTest.STOPPED;
        boolean running=outputTest==OutputTest.RUNNING;
        JoyService.diagnosticMode(running?InputDiagnostics.MOUSE_TEST:active?InputDiagnostics.MONITOR:InputDiagnostics.OFF);
        if(testSurface.arm(running))testSurface.setBackground(ui.panel(running?SELECTED:BG,running?EMPHASIS_STROKE:LINE,7));
        testArm.setEnabled(interactive&&(testActive||OutputTest.start(link,output,handPaused)!=OutputTest.STOPPED));
        ui.showText(testArm,testActive?ui.tr("出力テストを停止","Stop output test"):ui.tr("出力をテストする","Start output test"));
        testPreStartHint.setVisibility(testActive?View.GONE:View.VISIBLE);

        String message;
        if(link!=JoyLinkState.READY)message=ui.tr("Joy-Conを接続してください。","Connect your Joy-Con.");
        else if(outputTest==OutputTest.STARTING||output==GlobalMouse.State.STARTING)
            message=ui.tr("カーソル操作を準備中です。","Getting cursor control ready.");
        else if(output==GlobalMouse.State.READY)message=ui.tr("枠内での操作を数えます。","Counts actions inside the box.");
        else if(output==GlobalMouse.State.OFF&&handPaused)
            message=ui.tr("テストを始めるとカーソル操作が再開します。","Starting the test resumes cursor control.");
        else message=ui.tr("カーソル操作が未接続です。「操作」で確認。","Cursor control is disconnected. Check the Controls page.");
        ui.showText(testOutputStatus,message);
    }
}
