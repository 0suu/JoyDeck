#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/build-env.sh
SDK="$aura_sdk"
ANDROID="$SDK/platforms/android-35/android.jar"
classes="$(mktemp -d)"
trap 'rm -rf "$classes"' EXIT
core=(
    app/src/com/suu/joydeck/{AirMouse,BootDebuggingSettings,ButtonBindings,CenterGesture,GlobalMouse,HandIdlePolicy}.java
    app/src/com/suu/joydeck/{HomeMouseSettings,HomeMouseStatus,InputDiagnostics,InputSilence,JoyConRegistration,JoyHaptics}.java
    app/src/com/suu/joydeck/{JoyInput,JoyLinkState,JoyPacket,MouseMotion,MouseOutputRetry,ReconnectBudget,RememberedJoyCon,WheelRepeat}.java
    app/src/com/suu/joydeck/{ConnectionStarts,GattSetup,JoyFeedback,LocalMouseRecoveryHandoff,MouseDispatcher}.java
)
"${aura_java}javac" --release 11 -classpath "$ANDROID" -d "$classes" "${core[@]}" Tests/*.java
for test in TransportTest HomeMouseSettingsTest GlobalMouseTest BootDebuggingSettingsTest \
    ConnectionStartsTest JoyFeedbackTest LocalMouseRecoveryHandoffTest GattSetupTest MouseDispatcherTest; do
    "${aura_java}java" -cp "$classes:$ANDROID" "com.suu.joydeck.$test"
done
tools/build.sh "$@"
tools/test-prepare-mouse.sh
git diff --check
