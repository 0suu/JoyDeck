package com.suu.joydeck;

/** Connection states shown in the UI. */
enum JoyLinkState {
    IDLE, SCANNING, CONNECTING, READY, TIMED_OUT,
    BLUETOOTH_PERMISSION, BLUETOOTH_OFF, SETUP_ERROR, LOST, RECONNECT_FAILED;

    boolean active() { return this==SCANNING||this==CONNECTING||this==READY; }
    boolean retryable() { return this==TIMED_OUT||this==SETUP_ERROR||this==LOST; }
}
