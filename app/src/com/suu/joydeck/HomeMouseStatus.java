package com.suu.joydeck;

enum HomeMouseStatus {
    PERMISSION, NO_BLUETOOTH, BLUETOOTH_OFF, DISCONNECTED, SCANNING, CONNECTING,
    TIMED_OUT, LOST, RECONNECT_FAILED, CONNECTION_ERROR, OUTPUT_OFF, OUTPUT_FAILED,
    OUTPUT_STARTING, HAND_PAUSED, INPUT_PAUSED, CALIBRATING, READY;

    enum Bluetooth { ON, OFF, MISSING_PERMISSION, UNSUPPORTED, UNKNOWN }

    static HomeMouseStatus resolve(Bluetooth bluetooth,JoyLinkState link,GlobalMouse.State output,
                                   boolean recoveryStarting,boolean handPaused,boolean inputPaused,boolean calibrating){
        switch(bluetooth){
            case MISSING_PERMISSION: return PERMISSION;
            case UNSUPPORTED: return NO_BLUETOOTH;
            case OFF: return BLUETOOTH_OFF;
        }
        switch(link){
            case IDLE: return DISCONNECTED;
            case BLUETOOTH_PERMISSION: return bluetooth==Bluetooth.UNKNOWN?PERMISSION:DISCONNECTED;
            case BLUETOOTH_OFF: return bluetooth==Bluetooth.UNKNOWN?BLUETOOTH_OFF:DISCONNECTED;
            case SCANNING: return SCANNING;
            case CONNECTING: return CONNECTING;
            case TIMED_OUT: return TIMED_OUT;
            case LOST: return LOST;
            case RECONNECT_FAILED: return RECONNECT_FAILED;
            case SETUP_ERROR: return CONNECTION_ERROR;
            case READY: break;
            default: throw new AssertionError(link);
        }
        switch(output){
            case FAILED: return recoveryStarting?OUTPUT_STARTING:OUTPUT_FAILED;
            case STARTING: return OUTPUT_STARTING;
            case OFF:
                // Hand priority deliberately stops mouse output until the next Joy-Con input.
                if(!handPaused)return recoveryStarting?OUTPUT_STARTING:OUTPUT_OFF;
                break;
            case READY: break;
            default: throw new AssertionError(output);
        }
        if(inputPaused)return INPUT_PAUSED;
        if(handPaused)return HAND_PAUSED;
        return calibrating?CALIBRATING:READY;
    }
}
