#!/usr/bin/env bash
# Exercise the real device launcher with a local helper and mocked ADB/Activity Manager.
set -euo pipefail
cd "$(dirname "$0")/.."
export JOYDECK_TEST_READY_LINE='JoyDeck: waiting for reusable app sessions on device loopback.'
check_ready_line(){
    grep -Fq -- "$2" "$1" || { echo "Helper readiness message differs in $1" >&2; exit 1; }
}
check_ready_line tools/mouse-helper.c "\"$JOYDECK_TEST_READY_LINE\""
check_ready_line app/assets/start-mouse-helper.sh "'$JOYDECK_TEST_READY_LINE'"
check_ready_line tools/test-helper-emulator.py "\"$JOYDECK_TEST_READY_LINE\""
check_ready_line docs/mouse-bridge.md "\`$JOYDECK_TEST_READY_LINE\`"

dir="$(mktemp -d)"
export JOYDECK_SIM_DIR=
cleanup(){
    if [[ -n "$JOYDECK_SIM_DIR" && -f "$JOYDECK_SIM_DIR/pid" ]]; then
        kill -TERM "$(<"$JOYDECK_SIM_DIR/pid")" 2>/dev/null || true
    fi
    rm -rf "$dir"
}
trap cleanup EXIT
mkdir -p "$dir/bin" "$dir/apk/assets"
cat > "$dir/apk/assets/joydeck-mouse-arm64" <<'HELPER'
#!/usr/bin/env bash
set -eu
printf '%s\n' "$$" >"$JOYDECK_SIM_DIR/pid"
printf '%s\n' "$1" >"$JOYDECK_SIM_DIR/token"
case "$JOYDECK_SIM_CASE" in
    bind_error) exit 4 ;;
    late)
        # Wait inside this process so the test can check whether timeout actually stops it.
        exec 3<>"$JOYDECK_SIM_DIR/wakeup"
        read -r -u 3 -t 10 _ || :
        ;;
esac
if [[ "$JOYDECK_SIM_CASE" = substring ]]; then
    echo "$JOYDECK_TEST_READY_LINE (not ready)"
else
    echo "$JOYDECK_TEST_READY_LINE"
fi
exec sleep 60
HELPER
# The PC path must also work with a supplied older APK containing just the binary.
(cd "$dir/apk" && zip -q -r "$dir/old.apk" assets)

cat > "$dir/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -eu
shift 4
target=/data/local/tmp/joydeck-pack.Test1234
copy="$JOYDECK_SIM_DIR/device/joydeck-pack.Test1234"
case "$1" in
    get-state) echo device ;;
    push) [[ "$3" = "$target" ]]; cp "$2" "$copy" ;;
    shell)
        shift
        case "$1" in
            getprop) if [[ "$JOYDECK_SIM_CASE" = other_device ]]; then echo other; else echo axrpuck; fi ;;
            mktemp) : >"$copy"; echo "$target" ;;
            -T)
                [[ "$2" = /system/bin/sh && "$3" = -s && "$4" = -- && "$5" = "$target" && "$7" = --publish ]]
                exec /bin/sh -s -- "$copy" "$6" --publish
                ;;
            am) [[ "$2" = start ]]; echo start >>"$JOYDECK_SIM_DIR/events" ;;
            rm) [[ "$2" = -f && "$3" = "$target" ]]; rm -f "$copy" ;;
            *) exit 20 ;;
        esac ;;
    *) exit 20 ;;
esac
ADB
cat > "$dir/bin/am" <<'AM'
#!/usr/bin/env bash
set -eu
if [[ "$JOYDECK_SIM_CASE" = app* ]]; then
    action=SAVE_BRIDGE_CREDENTIAL
    user="$JOYDECK_TEST_USER"
    event=save
else
    action=PREPARE_BRIDGE
    user=current
    event=publish
fi
[[ "$1 $2 $3 $4 $5 $6 $7 $8 $9" = "broadcast --user $user -n jp.suu.joydeck/com.suu.joydeck.BridgeSetup -a jp.suu.joydeck.$action --es code" ]]
[[ "${10}" = "$(<"$JOYDECK_SIM_DIR/token")" ]]
echo "$event" >>"$JOYDECK_SIM_DIR/events"
case "$JOYDECK_SIM_CASE" in
    receiver_error|app_rejected) echo 'Broadcast completed: result=12' ;;
    app_am_failed) exit 1 ;;
    repaired) echo 'Broadcast completed: result=2, data="connected"' ;;
    *) echo "${10}" >"$JOYDECK_SIM_DIR/saved"; echo 'Broadcast completed: result=1' ;;
esac
AM
cat > "$dir/bin/pm" <<'PM'
#!/usr/bin/env bash
set -eu
[[ "$*" = "list packages --user $JOYDECK_TEST_USER -U jp.suu.joydeck" ]]
echo "package:jp.suu.joydeck uid:$JOYDECK_TEST_UID"
PM
chmod 700 "$dir/bin/adb" "$dir/bin/am" "$dir/bin/pm"
export ADB="$dir/bin/adb" PATH="$dir/bin:$PATH"

begin_case(){
    export JOYDECK_SIM_CASE="$1" JOYDECK_SIM_DIR="$dir/$1"
    mkdir -p "$JOYDECK_SIM_DIR/device"
    mkfifo "$JOYDECK_SIM_DIR/wakeup"
    : >"$JOYDECK_SIM_DIR/events"
}
check_cleanup(){
    local expected="$1" pid
    local files=("$JOYDECK_SIM_DIR/device/"*)
    [[ ! -e "${files[0]}" ]] || { echo "Temporary helper file left: ${files[0]}" >&2; exit 1; }
    if [[ "$expected" = absent ]]; then
        [[ ! -e "$JOYDECK_SIM_DIR/pid" ]]
        return
    fi
    if [[ -f "$JOYDECK_SIM_DIR/pid" ]]; then
        pid="$(<"$JOYDECK_SIM_DIR/pid")"
        if [[ "$expected" = alive ]]; then
            kill -0 "$pid"
            kill -TERM "$pid"
        else
            ! kill -0 "$pid" 2>/dev/null || { echo "Unpublished helper still running: $pid" >&2; exit 1; }
        fi
        rm -f "$JOYDECK_SIM_DIR/pid"
    else
        echo 'Helper did not start in the fixture' >&2; exit 1
    fi
}
pc_case(){
    local name="$1" expected_status="$2" events="$3" process="$4" rc=0
    begin_case "$name"
    tools/prepare-mouse.sh mock "$dir/old.apk" >"$JOYDECK_SIM_DIR/output" 2>&1 || rc=$?
    if [[ "$rc" != "$expected_status" || "$(<"$JOYDECK_SIM_DIR/events")" != "$events" ]]; then
        echo "Unexpected $name result (exit $rc)" >&2
        cat "$JOYDECK_SIM_DIR/output" >&2
        exit 1
    fi
    check_cleanup "$process"
}
pc_case other_device 2 '' absent
pc_case bind_error 3 '' stopped
pc_case substring 3 '' stopped
pc_case late 3 '' stopped
pc_case receiver_error 4 publish stopped
pc_case ready 0 $'publish\nstart' alive
pc_case repaired 0 $'publish\nstart' alive
grep -Fq '復旧を開始しました。' "$JOYDECK_SIM_DIR/output"

cp app/assets/start-mouse-helper.sh "$dir/apk/assets/"
(cd "$dir/apk" && zip -q -r "$dir/app.apk" assets)
token=0123456789abcdef0123456789abcdef
app_launch(){
    local file="$JOYDECK_SIM_DIR/device/joydeck-pack.Test1234"
    unzip -p "$dir/app.apk" assets/joydeck-mouse-arm64 >"$file"
    unzip -p "$dir/app.apk" assets/start-mouse-helper.sh | /bin/sh -s -- "$file" "$token" "$JOYDECK_TEST_USER" "$1"
}
export JOYDECK_TEST_USER=0 JOYDECK_TEST_UID=10123
begin_case app
reply="$(app_launch "$JOYDECK_TEST_UID")"
[[ "$reply" = "JOYDECK_HELPER_READY $(<"$JOYDECK_SIM_DIR/pid")" && "$(<"$JOYDECK_SIM_DIR/events")" = save ]]
[[ "$(<"$JOYDECK_SIM_DIR/saved")" = "$token" ]]
check_cleanup alive
# The originating profile receives the credential even if the caller never reads the reply.
export JOYDECK_TEST_USER=10 JOYDECK_TEST_UID=1010123
begin_case app_lost_reply
app_launch "$JOYDECK_TEST_UID" >/dev/null
[[ "$(<"$JOYDECK_SIM_DIR/events")" = save && "$(<"$JOYDECK_SIM_DIR/saved")" = "$token" ]]
check_cleanup alive
for name in app_rejected app_am_failed; do
    begin_case "$name"
    rc=0; reply="$(app_launch "$JOYDECK_TEST_UID")" || rc=$?
    [[ "$rc" = 4 && "$reply" = JOYDECK_CREDENTIAL_SAVE_FAILED && ! -e "$JOYDECK_SIM_DIR/saved" ]]
    check_cleanup stopped
done
begin_case app_wrong_uid
rc=0; app_launch 10123 >/dev/null || rc=$?
[[ "$rc" = 2 && ! -s "$JOYDECK_SIM_DIR/events" ]]
check_cleanup absent
echo 'PASS: exact helper readiness, timeout cleanup, token publication, and both launch paths.'
