package com.suu.joydeck;

import java.util.Arrays;

final class ButtonBindings {
    static final int PHYSICAL_COUNT=12, STICK_PRESS=2, STICK_UP=12, STICK_DOWN=13, STICK_LEFT=14, STICK_RIGHT=15, COUNT=16, PROFILE_SIZE=COUNT*2;
    static final int PLUS_OR_MINUS=9, HOME_OR_CAPTURE=10, C=11;
    // These IDs are stored in user profiles. IDs 3 and 19 belong to retired actions.
    static final int NONE=0, PRIMARY=1, SECONDARY=2, BACK=4, VUP=5, VDOWN=6, MUTE=7, CALIBRATE=8, CENTER_POINTER=9, OPTICAL_MODE=10, GYRO_MODE=11, SCROLL_UP=12, SCROLL_DOWN=13, TOGGLE_MODE=14, APP_LIST=15, CENTER_VIEW=16, RECENTS=17, QUICK_SETTINGS=18, OFF_MODE=20;
    static final int SENSITIVITY_UP=21, SENSITIVITY_DOWN=22;
    static final int HOLD_MS=500, ACTION_BIT_LIMIT=28;
    private static final int WHEEL_UP=4,WHEEL_DOWN=8, PULSE_SHIFT=ACTION_BIT_LIMIT;
    private enum ActionType { NONE, MOUSE_BUTTON, WHEEL_UP, WHEEL_DOWN, CONSUMER_KEY, SYSTEM_ACTION }
    private static final class ActionDefinition {
        final int id,helperKey;
        final String japanese,english;
        final ActionType type;
        ActionDefinition(int id,String japanese,String english,ActionType type){this(id,japanese,english,type,-1);}
        ActionDefinition(int id,String japanese,String english,ActionType type,int helperKey){
            this.id=id;this.japanese=japanese;this.english=english;this.type=type;this.helperKey=helperKey;
        }
    }
    // This order is also the action picker order. IDs remain stable in saved bindings.
    private static final ActionDefinition[] ACTIONS={
        new ActionDefinition(NONE,"何もしない","No action",ActionType.NONE),
        new ActionDefinition(PRIMARY,"左クリック","Left click",ActionType.MOUSE_BUTTON),
        new ActionDefinition(SECONDARY,"右クリック","Right click",ActionType.MOUSE_BUTTON),
        new ActionDefinition(SCROLL_UP,"上にスクロール","Scroll up",ActionType.WHEEL_UP),
        new ActionDefinition(SCROLL_DOWN,"下にスクロール","Scroll down",ActionType.WHEEL_DOWN),
        new ActionDefinition(BACK,"戻る","Back",ActionType.CONSUMER_KEY,2),
        new ActionDefinition(APP_LIST,"アプリ一覧を開く","Open app list",ActionType.SYSTEM_ACTION),
        new ActionDefinition(RECENTS,"最近使ったアプリを開く","Open recent apps",ActionType.SYSTEM_ACTION),
        new ActionDefinition(QUICK_SETTINGS,"コントロールセンターを開く","Open Control Center",ActionType.SYSTEM_ACTION),
        new ActionDefinition(VUP,"音量＋","Volume up",ActionType.CONSUMER_KEY,3),
        new ActionDefinition(VDOWN,"音量−","Volume down",ActionType.CONSUMER_KEY,4),
        new ActionDefinition(MUTE,"消音","Mute",ActionType.CONSUMER_KEY,5),
        new ActionDefinition(TOGGLE_MODE,"光学 → ジャイロ → オフ","Cycle Optical → Gyro → Off",ActionType.SYSTEM_ACTION),
        new ActionDefinition(OPTICAL_MODE,"光学モードへ切り替え","Switch to Optical",ActionType.SYSTEM_ACTION),
        new ActionDefinition(GYRO_MODE,"ジャイロモードへ切り替え","Switch to Gyro",ActionType.SYSTEM_ACTION),
        new ActionDefinition(OFF_MODE,"オフモードへ切り替え","Switch to Off",ActionType.SYSTEM_ACTION),
        new ActionDefinition(SENSITIVITY_UP,"感度を上げる","Increase sensitivity",ActionType.SYSTEM_ACTION),
        new ActionDefinition(SENSITIVITY_DOWN,"感度を下げる","Decrease sensitivity",ActionType.SYSTEM_ACTION),
        new ActionDefinition(CENTER_POINTER,"カーソルを中央に戻す","Center pointer",ActionType.SYSTEM_ACTION),
        new ActionDefinition(CENTER_VIEW,"正面をリセット","Recenter view",ActionType.SYSTEM_ACTION),
        new ActionDefinition(CALIBRATE,"ジャイロ再校正","Recalibrate gyro",ActionType.SYSTEM_ACTION)
    };
    private static final ActionDefinition[] ACTIONS_BY_ID=new ActionDefinition[ACTION_BIT_LIMIT];
    static {
        for(ActionDefinition action:ACTIONS){
            if(action.id<0||action.id>=ACTION_BIT_LIMIT)
                throw new ExceptionInInitializerError("Action ID overlaps short-press bits: "+action.id);
            if(ACTIONS_BY_ID[action.id]!=null)
                throw new ExceptionInInitializerError("Duplicate action ID: "+action.id);
            ACTIONS_BY_ID[action.id]=action;
            if(action.type==ActionType.CONSUMER_KEY&&(action.helperKey<2||action.helperKey>5))
                throw new ExceptionInInitializerError("Invalid helper key for action ID: "+action.id);
        }
    }
    private final long[] pressedSince=new long[COUNT];
    private int longFired, suppressedShort;
    private int[] options=defaults();
    private final StickDirection stick=new StickDirection();
    private int prior;
    private boolean armed;
    static int[] defaults(){
        int[] result=new int[PROFILE_SIZE];
        result[0]=PRIMARY;
        result[1]=SECONDARY;
        result[PLUS_OR_MINUS]=TOGGLE_MODE;
        result[HOME_OR_CAPTURE]=APP_LIST;
        result[C]=RECENTS;
        result[STICK_PRESS]=CENTER_POINTER;
        result[COUNT+STICK_PRESS]=CALIBRATE;
        result[STICK_UP]=SCROLL_UP;
        result[STICK_DOWN]=SCROLL_DOWN;
        return result;
    }
    static int[] clean(int[] in){
        int[] o=defaults();
        if(in!=null)for(int i=0;i<Math.min(in.length,PROFILE_SIZE);i++){
            int action=in[i];
            o[i]=definition(action)!=null?action:NONE;
        }
        return o;
    }
    boolean set(int[] in){
        int[] n=clean(in);
        if(Arrays.equals(options,n))return false;
        options=n;reset();return true;
    }
    ButtonBindings sensitivityTracker(){
        for(int action:options){
            if(action==SENSITIVITY_UP||action==SENSITIVITY_DOWN){
                ButtonBindings tracker=new ButtonBindings();
                tracker.options=options; // set() replaces the whole sanitized profile.
                return tracker;
            }
        }
        return null;
    }
    void reset(){prior=0;longFired=0;suppressedShort=0;armed=false;stick.reset();}
    // A wake must not replay a short click. A physical hold that continues
    // through the mouse handshake can still deliberately activate its action.
    void resumeHeld(int physical,long since){
        if(physical==0)return;
        armed=true;prior=physical;suppressedShort=physical;
        for(int i=0;i<PHYSICAL_COUNT;i++)if((physical&(1<<i))!=0)pressedSince[i]=since;
    }
    boolean active(){return prior!=0;}
    /** Geometric stick detection independent of configured actions. */
    static final class StickDirection {
        private static final int CENTER=2048, ENGAGE=970, RELEASE=570, REARM=460, DIAGONAL_MARGIN=210;
        private int direction=-1;
        private boolean armed;
        void reset(){armed=false;direction=-1;}
        // Native 12-bit values increase right and up on both upright Joy-Con 2 variants.
        int update(int rawX,int rawY){
            int x=rawX-CENTER,y=rawY-CENTER;
            int ax=Math.abs(x),ay=Math.abs(y);
            if(!armed){
                if(Math.max(ax,ay)<=REARM)armed=true;
                return -1;
            }
            int strength=direction==STICK_UP?y:direction==STICK_DOWN?-y:
                         direction==STICK_LEFT?-x:direction==STICK_RIGHT?x:0;
            int primary=Math.max(ax,ay),secondary=Math.min(ax,ay);
            if(direction>=0&&strength>=RELEASE&&primary-strength<DIAGONAL_MARGIN)return direction;
            if(primary>=ENGAGE&&primary-secondary>=DIAGONAL_MARGIN)
                direction=ax>ay?(x<0?STICK_LEFT:STICK_RIGHT):(y<0?STICK_DOWN:STICK_UP);
            else if(strength<RELEASE)direction=-1;
            return direction;
        }
    }
    // Held mouse/wheel use bits 0–3, action edges use their action ID as the bit index,
    // and short mouse/wheel taps use bits 28–31.
    int apply(int physical,int rawX,int rawY,long now){
        int direction=stick.update(rawX,rawY);
        return apply(physical|(direction<0||(options[direction]==NONE&&options[COUNT+direction]==NONE)?0:1<<direction),now);
    }
    // The action bitset alone cannot distinguish two identical shortcuts in one report.
    private int sensitivityStep;
    int sensitivityStep(){return sensitivityStep;}

    int apply(int physical,long now){
        sensitivityStep=0;
        if(!armed){if(physical!=0)return 0;armed=true;}
        int edges=physical&~prior,released=prior&~physical;
        int out=0;
        for(int i=0;i<COUNT;i++){
            int bit=1<<i, action=options[i],hold=options[COUNT+i];
            boolean down=(physical&bit)!=0, changed=(edges&bit)!=0;
            if(hold==NONE){
                if(down&&(suppressedShort&bit)==0)out|=state(action,changed,false);
                continue;
            }
            if(changed)pressedSince[i]=now;
            if(down){
                if(now-pressedSince[i]>=HOLD_MS){
                    out|=state(hold,(longFired&bit)==0,false);
                    longFired|=bit;
                }
            }else if((released&bit)!=0&&(longFired&bit)==0){
                if(now-pressedSince[i]>=HOLD_MS)out|=state(hold,true,true);
                else if((suppressedShort&bit)==0)out|=state(action,true,true);
            }
        }
        prior=physical;longFired&=physical;suppressedShort&=physical;
        return out;
    }
    private int state(int action,boolean edge,boolean pulse){
        if(edge&&action==SENSITIVITY_UP)sensitivityStep+=20;
        if(edge&&action==SENSITIVITY_DOWN)sensitivityStep-=20;
        ActionDefinition definition=definition(action);
        if(definition==null)return 0;
        switch(definition.type){
            case NONE:return 0;
            case MOUSE_BUTTON:return pulse?action<<PULSE_SHIFT:action;
            case WHEEL_UP:return pulse?WHEEL_UP<<PULSE_SHIFT:WHEEL_UP;
            case WHEEL_DOWN:return pulse?WHEEL_DOWN<<PULSE_SHIFT:WHEEL_DOWN;
            default:return edge?1<<action:0;
        }
    }
    private static ActionDefinition definition(int action){
        return action>=0&&action<ACTIONS_BY_ID.length?ACTIONS_BY_ID[action]:null;
    }
    static String actionLabel(int action,boolean japanese){
        ActionDefinition definition=definition(action);
        return definition==null?"":(japanese?definition.japanese:definition.english);
    }
    static int[] selectableActionIds(){
        int[] result=new int[ACTIONS.length];
        for(int i=0;i<ACTIONS.length;i++)result[i]=ACTIONS[i].id;
        return result;
    }
    static int helperKey(int action){
        ActionDefinition definition=definition(action);
        return definition!=null&&definition.type==ActionType.CONSUMER_KEY?definition.helperKey:-1;
    }
    static int tapButtons(int state){return (state>>>PULSE_SHIFT)&3;}
    static int tapScroll(int state){return scrollDirection(state>>>PULSE_SHIFT);}
    static int scrollDirection(int state){return ((state&WHEEL_UP)!=0?1:0)-((state&WHEEL_DOWN)!=0?1:0);}
    static boolean triggered(int state,int action){return (state&(1<<action))!=0;}
    static int requestedMode(int actions,int currentMode){
        int direct=actions&((1<<OPTICAL_MODE)|(1<<GYRO_MODE)|(1<<OFF_MODE));
        switch(direct){
            case 1<<OPTICAL_MODE: return JoyInput.OPTICAL;
            case 1<<GYRO_MODE: return JoyInput.GYRO;
            case 1<<OFF_MODE: return JoyInput.OFF;
            case 0: return triggered(actions,TOGGLE_MODE)?JoyInput.nextMode(currentMode):-1;
            default: return -1; // Conflicting direct selections in one report.
        }
    }
    static int fromRaw(int raw,boolean left){
        // Shoulder, trigger, stick, SL, SR, the four physical face positions, +/-, home/capture, C.
        int[] masks=left?LEFT_MASKS:RIGHT_MASKS;
        int out=0;
        for(int i=0;i<PHYSICAL_COUNT;i++)if((raw&masks[i])!=0)out|=1<<i;
        return out;
    }
    private static final int[] LEFT_MASKS={0x40000000,0x80000000,0x00080000,0x20000000,0x10000000,0x01000000,0x08000000,0x02000000,0x04000000,0x00010000,0x00200000,0};
    private static final int[] RIGHT_MASKS={0x00004000,0x00008000,0x00040000,0x00002000,0x00001000,0x00000400,0x00000100,0x00000200,0x00000800,0x00020000,0x00100000,0x00400000};
}
