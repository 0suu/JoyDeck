package com.suu.joydeck;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import static com.suu.joydeck.Monochrome.*;

/** Shared styles for the home pages and setup dialogs. */
final class HomeViews {
    private static final int TWO_COLUMN_MIN_DP = 550;
    private final Context context;
    final boolean japanese;

    HomeViews(Context context) {
        this.context = context;
        japanese = UiLanguage.japanese(context);
    }

    String tr(String ja, String en) { return japanese ? ja : en; }

    String[] translations(String... pairs) {
        String[] values = new String[pairs.length / 2];
        for (int i = 0; i < values.length; i++) values[i] = pairs[2 * i + (japanese ? 0 : 1)];
        return values;
    }

    void decorateChoice(Button button, boolean active) {
        button.setSelected(active);
        button.setTextColor(active ? CONTROL : INK);
        setButtonBackground(button, active ? SELECTED : Color.WHITE, active ? EMPHASIS_STROKE : LINE);
    }

    void showText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    int dp(int size) {
        return Math.round(context.getResources().getDisplayMetrics().density * size);
    }

    GradientDrawable panel(int fill, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        if (stroke != 0) background.setStroke(dp(1), stroke);
        background.setCornerRadius(dp(radius));
        return background;
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    TextView text(LinearLayout parent, String value, int size, int color) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        label.setPadding(0, dp(6), 0, dp(6));
        parent.addView(label);
        return label;
    }

    void heading(LinearLayout parent, String value, int size) {
        text(parent, value, size, INK).setTypeface(null, Typeface.BOLD);
    }

    void divider(LinearLayout parent) {
        View separator = new View(context);
        separator.setBackgroundColor(LINE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMargins(0, dp(12), 0, dp(8));
        parent.addView(separator, params);
    }
    void setButtonBackground(Button b,int fill,int stroke){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},panel(DISABLED,LINE,12));
        states.addState(new int[]{android.R.attr.state_pressed},panel(PRESSED,CONTROL,12,2));
        states.addState(new int[]{android.R.attr.state_hovered},panel(HOVER,CONTROL,12,2));
        states.addState(new int[]{android.R.attr.state_focused},panel(HOVER,CONTROL,12,2));
        states.addState(new int[]{},panel(fill,stroke,10));
        b.setBackground(states);
    }
    void primaryButton(Button b){
        primaryButton(b,CONTROL,0xff454545,INK);
    }
    void primaryButton(Button b,int fill,int activeFill,int activeStroke){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},panel(activeFill,activeStroke,10,2));
        states.addState(new int[]{android.R.attr.state_hovered},panel(activeFill,activeStroke,10,2));
        states.addState(new int[]{android.R.attr.state_focused},panel(activeFill,activeStroke,10,2));
        states.addState(new int[]{},panel(fill,fill,10));
        b.setBackground(states);b.setTextColor(Color.WHITE);
    }
    GradientDrawable panel(int fill,int stroke,int radius,int width){
        GradientDrawable d=panel(fill,stroke,radius);d.setStroke(dp(width),stroke);return d;
    }
    Button makeButton(String value,Runnable run){
        Button b=new Button(context);b.setText(value);b.setAllCaps(false);b.setTextSize(15);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{MUTED,INK}));
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(60));b.setMinWidth(dp(56));b.setPadding(dp(10),dp(7),dp(10),dp(7));
        b.setStateListAnimator(null);
        setButtonBackground(b,Color.WHITE,LINE);b.setOnClickListener(v->run.run());return b;
    }
    Button button(LinearLayout parent,String value,Runnable run){
        Button b=makeButton(value,run);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(6),0,dp(6));parent.addView(b,lp);
        return b;
    }
    LinearLayout capped(LinearLayout parent,int maxWidth){
        LinearLayout inner=new LinearLayout(context){
            @Override protected void onMeasure(int w,int h){
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(w),dp(maxWidth)),MeasureSpec.EXACTLY),h);
            }
        };
        inner.setOrientation(LinearLayout.VERTICAL);parent.addView(inner,new LinearLayout.LayoutParams(-1,-2));return inner;
    }
    void gapRow(LinearLayout parent,View... children){
        LinearLayout row=new LinearLayout(context);parent.addView(row);
        for(View child:children){
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
            if(row.getChildCount()>0)params.setMarginStart(dp(12));
            row.addView(child,params);
        }
    }
    Switch toggle(LinearLayout column,String label,boolean checked,Runnable onChange){
        Switch view=new Switch(context);view.setText(label);view.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{CONTROL,0xffb3b3b3}));
        view.setTrackTintList(ColorStateList.valueOf(0xffdedede));view.setMinHeight(dp(56));view.setPadding(dp(6),0,dp(6),0);view.setChecked(checked);column.addView(view);
        view.setOnCheckedChangeListener((button,value)->onChange.run());return view;
    }
    Button settingsButton(LinearLayout parent,String title,Runnable run,boolean chooser){
        Button b=button(parent,title,run);
        b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        b.setPaddingRelative(dp(16),dp(8),dp(14),dp(8));
        if(chooser){
            b.setCompoundDrawablesRelativeWithIntrinsicBounds(null,null,new NavigationIcon(4,dp(17)),null);
            b.setCompoundDrawablePadding(dp(8));
        }
        return b;
    }
    void chooseSetting(LinearLayout parent,String label,int selected,String[] values,java.util.function.IntConsumer save){
        TextView caption=text(parent,label,14,MUTED);
        caption.setPaddingRelative(dp(16),dp(5),0,0);
        Button b=settingsButton(parent,values[selected],()->{},true);
        int[] checked={selected};
        b.setContentDescription(label+": "+values[selected]);
        b.setOnClickListener(v->new AlertDialog.Builder(context).setTitle(label)
            .setSingleChoiceItems(new ArrayAdapter<String>(context,android.R.layout.select_dialog_singlechoice,values){
                @Override public View getView(int position,View old,android.view.ViewGroup list){
                    View row=super.getView(position,old,list);row.setMinimumHeight(dp(56));return row;
                }
            },checked[0],(dialog,which)->{
                checked[0]=which;b.setText(values[which]);b.setContentDescription(label+": "+values[which]);
                save.accept(which);dialog.dismiss();
            }).setNegativeButton(tr("キャンセル","Cancel"),null).show());
    }
    LinearLayout card(){
        LinearLayout card=column();card.setPadding(dp(14),dp(9),dp(14),dp(12));
        card.setBackground(panel(Color.WHITE,LINE,8));
        return card;
    }

    void pairPanes(LinearLayout row, LinearLayout left, LinearLayout right) {
        row.addView(left);
        row.addView(right);
        arrangePanes(row, left, right);
        row.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if ((r - l >= dp(TWO_COLUMN_MIN_DP)) != (row.getOrientation() == LinearLayout.HORIZONTAL)) {
                row.post(() -> arrangePanes(row, left, right));
            }
        });
    }

    private void arrangePanes(LinearLayout row, LinearLayout left, LinearLayout right) {
        boolean wide = row.getWidth() >= dp(TWO_COLUMN_MIN_DP);
        row.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        left.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams rightParams = wide ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        if (wide) rightParams.setMarginStart(dp(12));
        else rightParams.topMargin = dp(12);
        right.setLayoutParams(rightParams);
    }
}
