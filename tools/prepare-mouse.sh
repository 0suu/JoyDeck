#!/usr/bin/env bash
# Starts the packaged bridge on one explicitly selected AURA.
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/build-env.sh
ADB="${ADB:-$aura_sdk/platform-tools/adb}"
[[ "$#" -ge 1 && "$#" -le 2 ]] || { echo "Usage: $0 SERIAL [APK]" >&2; exit 2; }
a(){ "$ADB" -P "${ADB_PORT:-5037}" -s "$serial" "${@:1}"; }
serial="$1"
apk="${2:-Builds/JoyDeck.apk}"
[[ -f "$apk" ]] || { echo "APK not found: $apk" >&2; exit 1; }
test "$(a get-state)" = device
[[ "$(a shell getprop ro.product.device | tr -d '\r')" == axrpuck ]] || {
    echo 'JoyDeckのマウス補助はAURA専用です。' >&2
    exit 2
}
work="$(mktemp -d)"
target=
cleanup(){
    if [[ -n "$target" ]]; then
        a shell rm -f "$target" >/dev/null 2>&1 || true
    fi
    rm -rf "$work"
}
trap cleanup EXIT
unzip -p "$apk" assets/joydeck-mouse-arm64 > "$work/joydeck-mouse-arm64"
test -s "$work/joydeck-mouse-arm64" || { echo 'APK does not contain assets/joydeck-mouse-arm64.' >&2; exit 1; }
# The helper accepts only a generated 32-hex token and listens on device loopback.
token="$(openssl rand -hex 16)"
remote_file="$(a shell mktemp /data/local/tmp/joydeck-pack.XXXXXXXX | tr -d '\r')"
[[ "$remote_file" =~ ^/data/local/tmp/joydeck-pack\.[A-Za-z0-9]{8}$ ]]
target="$remote_file"
a push "$work/joydeck-mouse-arm64" "$target" >/dev/null
rc=0
reply="$(a shell -T /system/bin/sh -s -- "$target" "$token" --publish < app/assets/start-mouse-helper.sh)" || rc=$?
if [[ "$rc" = 4 ]]; then
    echo 'APKが接続コードを受け付けませんでした。' >&2; exit 4
fi
if [[ "$rc" != 0 || ! "$reply" =~ ^JOYDECK_HELPER_READY\ [1-9][0-9]*\ ([12])$ ]]; then
    echo 'マウス出力を起動できませんでした。' >&2; exit 3
fi
result="${BASH_REMATCH[1]}"
pkg=jp.suu.joydeck
a shell am start -W -n "$pkg/com.suu.joydeck.HomeActivity" >/dev/null
if [[ "$result" = 2 ]]; then
    printf '%s\n' 'Joy-Con接続を保ったまま、マウス出力の復旧を開始しました。'
else
    printf '%s\n' 'デバイスにJoyDeckのマウス出力を準備しました。'
fi
