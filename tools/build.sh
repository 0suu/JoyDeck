#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/build-env.sh

bundle=false
if [[ "${1:-}" == --bundle ]]; then
    bundle=true
    shift
fi
version_name="${1:-}"
version_code="${2:-}"
if [[ "$#" -ne 0 ]]; then
    if [[ "$#" -ne 2 || ! "$version_name" =~ ^[A-Za-z0-9][A-Za-z0-9._+-]{0,63}$ || ! "$version_code" =~ ^[0-9]{1,10}$ ]]; then
        echo "Usage: $0 [--bundle] [versionName versionCode]" >&2
        echo 'Version must be [A-Za-z0-9][A-Za-z0-9._+-]{0,63} and versionCode a positive integer.' >&2
        exit 2
    fi
    normalized_code=$((10#$version_code))
    if (( normalized_code < 1 || normalized_code > 2100000000 )); then
        echo 'versionCode must be between 1 and 2100000000.' >&2
        exit 2
    fi
    version_code="$normalized_code"
fi

if [[ "$bundle" == true && -z "${JOYDECK_KEYSTORE:-}" ]]; then
    echo 'Set JOYDECK_KEYSTORE to the Google Play upload keystore for an Android App Bundle.' >&2
    exit 1
fi
if [[ -n "${JOYDECK_KEYSTORE:-}" && ! -f "$JOYDECK_KEYSTORE" ]]; then
    echo "JOYDECK_KEYSTORE does not exist: $JOYDECK_KEYSTORE" >&2
    exit 1
fi

SDK="$aura_sdk"
BT="$SDK/build-tools/35.0.0"
ANDROID="$SDK/platforms/android-35/android.jar"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
[[ -x "$BT/aapt2" && -f "$ANDROID" ]] || {
    echo "Install Android SDK platform 35 and build-tools 35.0.0 in $SDK." >&2
    exit 1
}
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/apkroot/assets" "$WORK/apkroot/lib/arm64-v8a" Builds
DEPS_DIR="${JOYDECK_DEPS_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/joydeck/deps}"
if [[ "$bundle" == true ]]; then
    JOYDECK_DEPS_CACHE="$DEPS_DIR" tools/fetch-deps.sh --bundle >/dev/null
else
    JOYDECK_DEPS_CACHE="$DEPS_DIR" tools/fetch-deps.sh >/dev/null
fi
LIBADB_AAR="$DEPS_DIR/libadb-android-3.1.1.aar"
SPAKE2_AAR="${JOYDECK_SPAKE2_AAR:-$DEPS_DIR/spake2-android-2.2.1.aar}"
BCPROV_JAR="$DEPS_DIR/bcprov-jdk15to18-1.81.jar"
CONSCRYPT_AAR="$DEPS_DIR/conscrypt-android-2.5.3.aar"
for required in "$LIBADB_AAR" "$SPAKE2_AAR" "$BCPROV_JAR" "$CONSCRYPT_AAR"; do
    [[ -f "$required" ]] || { echo "Required dependency not found: $required" >&2; exit 1; }
done
unzip -p "$LIBADB_AAR" classes.jar > "$WORK/libadb.jar"
unzip -p "$SPAKE2_AAR" classes.jar > "$WORK/spake2.jar"
unzip -p "$CONSCRYPT_AAR" classes.jar > "$WORK/conscrypt.jar"
CLASSPATH="$ANDROID:$WORK/libadb.jar:$WORK/conscrypt.jar:$WORK/spake2.jar:$BCPROV_JAR"
LICENSES="$DEPS_DIR/licenses"
[[ -d "$LICENSES" ]] || { echo "Third-party license directory not found: $LICENSES" >&2; exit 1; }
cp app/assets/privacy-{ja,en}.txt app/assets/start-mouse-helper.sh "$WORK/apkroot/assets/"
cp -R "$LICENSES" "$WORK/apkroot/assets/third_party_licenses"
cp LICENSE "$WORK/apkroot/assets/third_party_licenses/JoyDeck-LICENSE.txt"
cat > "$WORK/apkroot/assets/third_party_licenses/NOTICE.txt" <<'NOTICE'
SPAKE2 is licensed under LGPL-3.0. The pinned Java and C source archives are included in this directory.
JoyDeck tagged sources and relinking instructions: https://github.com/0suu/JoyDeck
NOTICE

# Always compile the arm64 helper from the current C source before packaging.
tools/build-helper.sh
cp Builds/joydeck-mouse-arm64 "$WORK/apkroot/assets/joydeck-mouse-arm64"
for aar in "$SPAKE2_AAR" "$CONSCRYPT_AAR"; do
    unzip -qq "$aar" 'jni/arm64-v8a/*.so' -d "$WORK/native"
done
cp "$WORK/native/jni/arm64-v8a/"*.so "$WORK/apkroot/lib/arm64-v8a/"

if [[ -n "$version_name" ]]; then
    set -- --replace-version --version-name "$version_name" --version-code "$version_code"
fi

AAPT2="$BT/aapt2"
manifest=app/AndroidManifest.xml
if [[ "$bundle" == true ]]; then
    . tools/build-bundle.sh
    AAPT2="$WORK/aapt2"
    manifest="$WORK/AndroidManifest.xml"
    prepare_bundle_resources
    set -- --proto-format "$@"
fi

"$AAPT2" compile --dir app/res -o "$WORK/compiled-resources.zip"
"$AAPT2" link -I "$ANDROID" --manifest "$manifest" "$@" --custom-package com.suu.joydeck --java "$WORK/generated-java" \
    -o "$WORK/resources.apk" "$WORK/compiled-resources.zip"

"${aura_java}javac" -encoding UTF-8 --release 8 -classpath "$CLASSPATH" -d "$WORK/classes" \
    "$WORK/generated-java/com/suu/joydeck/R.java" app/src/com/suu/joydeck/*.java
"${aura_java}jar" cf "$WORK/classes.jar" -C "$WORK/classes" .
"$BT/d8" --release --min-api 34 --lib "$ANDROID" --output "$WORK/dex" \
    "$WORK/classes.jar" "$WORK/libadb.jar" "$WORK/spake2.jar" "$BCPROV_JAR" "$WORK/conscrypt.jar"

if [[ -n "${JOYDECK_KEYSTORE:-}" ]]; then
    KEYSTORE="$JOYDECK_KEYSTORE"
    KEY_ALIAS="${JOYDECK_KEY_ALIAS:-joydeck}"
    STORE_PASSWORD="${JOYDECK_STORE_PASSWORD:?Set JOYDECK_STORE_PASSWORD for the release keystore.}"
    KEY_PASSWORD="${JOYDECK_KEY_PASSWORD:-$STORE_PASSWORD}"
else
    KEYSTORE="$HOME/.android/debug.keystore"
    KEY_ALIAS=androiddebugkey
    STORE_PASSWORD=android
    KEY_PASSWORD=android
    if [[ ! -f "$KEYSTORE" ]]; then
        mkdir -p "$(dirname "$KEYSTORE")"
        "${aura_java}keytool" -genkeypair -keystore "$KEYSTORE" -storepass android \
            -alias "$KEY_ALIAS" -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
            -dname 'CN=Android Debug,O=Android,C=US' >/dev/null
    fi
fi

if [[ "$bundle" == true ]]; then
    build_bundle
    exit
fi

(cd "$WORK/dex"; zip -q "$WORK/resources.apk" classes*.dex)
(cd "$WORK/apkroot"; zip -q -D -r "$WORK/resources.apk" assets; zip -q -D -0 -r "$WORK/resources.apk" lib)
"$BT/zipalign" -f -P 16 4 "$WORK/resources.apk" "$WORK/aligned.apk"

JOYDECK_STORE_PASSWORD="$STORE_PASSWORD" JOYDECK_KEY_PASSWORD="$KEY_PASSWORD" \
    "$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass env:JOYDECK_STORE_PASSWORD --key-pass env:JOYDECK_KEY_PASSWORD \
    --out Builds/JoyDeck.apk "$WORK/aligned.apk"
rm -f Builds/JoyDeck.apk.idsig
"$BT/apksigner" verify Builds/JoyDeck.apk
"$BT/zipalign" -c -P 16 4 Builds/JoyDeck.apk
