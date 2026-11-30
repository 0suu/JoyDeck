#!/system/bin/sh
# Invoked by both ADB launchers with their private, already extracted helper.
# Parse the entire launcher before running commands while sh reads its source from ADB stdin.
start_helper(){
    set -eu
    umask 077
    package=jp.suu.joydeck
    case $# in
        3) [ "$3" = --publish ] || exit 2; publish=true; user=current ;;
        4) publish=false; user=$3; uid=$4
           case "$user" in *[!0-9]*|'') exit 2 ;; esac
           case "$uid" in *[!0-9]*|'') exit 2 ;; esac ;;
        *) exit 2 ;;
    esac
    file=$1
    token=$2
    case "$file" in /*/joydeck-pack.????????) ;; *) exit 2 ;; esac
    case "${file##*.}" in *[!a-zA-Z0-9]*) exit 2 ;; esac
    case "$token" in *[!0-9a-f]*|'') exit 2 ;; esac
    [ "${#token}" -eq 32 ] && [ -f "$file" ] && [ ! -L "$file" ] || exit 2

    log=
    pid=
    keep=false
    cleanup(){
        if [ "$keep" = false ] && [ -n "$pid" ]; then
            # This child has not been handed to the app. Do not leave it holding the port.
            kill -KILL "$pid" 2>/dev/null || :
            wait "$pid" 2>/dev/null || :
        fi
        if [ -n "$log" ]; then rm -f "$log"; fi
        rm -f "$file"
    }
    trap cleanup EXIT
    trap 'exit 3' HUP INT TERM
    if [ "$publish" = false ]; then
        pm list packages --user "$user" -U "$package" | grep -Fxq "package:$package uid:$uid" || exit 2
    fi
    log=$(mktemp "$file.ready.XXXXXXXX")
    chmod 700 "$file"
    # exec keeps the child's PID stable. The running executable can be unlinked on Android.
    (trap '' HUP; exec "$file" "$token") </dev/null >"$log" 2>&1 &
    pid=$!
    attempt=0
    while [ "$attempt" -lt 20 ]; do
        if grep -Fxq 'JoyDeck: waiting for reusable app sessions on device loopback.' "$log" && kill -0 "$pid" 2>/dev/null; then
            action=SAVE_BRIDGE_CREDENTIAL
            if [ "$publish" = true ]; then action=PREPARE_BRIDGE; fi
            result_line='^Broadcast completed: result='
            if response=$(am broadcast --user "$user" -n "$package/com.suu.joydeck.BridgeSetup" \
                    -a "$package.$action" --es code "$token"); then
                if printf '%s\n' "$response" | grep -Eq "${result_line}1([,[:space:]]|$)"; then
                    keep=true; result=1
                elif [ "$publish" = true ] && printf '%s\n' "$response" | grep -Eq "${result_line}2([,[:space:]]|$)"; then
                    keep=true; result=2
                fi
            fi
            if [ "$keep" = false ]; then
                cleanup
                trap - EXIT
                printf '%s\n' JOYDECK_CREDENTIAL_SAVE_FAILED
                exit 4
            fi
            # The receiver committed the token; losing the reply now leaves a reusable helper.
            if [ "$publish" = true ]; then
                printf 'JOYDECK_HELPER_READY %s %s\n' "$pid" "$result"
            else
                printf 'JOYDECK_HELPER_READY %s\n' "$pid"
            fi
            exit 0
        fi
        kill -0 "$pid" 2>/dev/null || break
        attempt=$((attempt+1))
        sleep .1
    done
    exit 3
}
start_helper "$@" </dev/null
