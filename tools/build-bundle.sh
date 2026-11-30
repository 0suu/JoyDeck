# shellcheck shell=bash
# Toolchain variables are provided by build-env.sh in the calling build.sh.
# shellcheck disable=SC2154
bundle_xr_feature=android.software.xr.api.spatial

prepare_bundle_resources() {
    unzip -p "$DEPS_DIR/aapt2-$aura_aapt2_version-$aura_aapt2_host.jar" aapt2 > "$AAPT2"
    chmod +x "$AAPT2"
    # Scope the device filter to the Play distribution.
    sed '/^[[:space:]]*<\/manifest>[[:space:]]*$/i\
  <uses-feature android:name="'"$bundle_xr_feature"'" android:required="true"/>
' app/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
}

build_bundle() {
    local bundletool="$DEPS_DIR/bundletool-all-$aura_bundletool_version.jar"
    local aab="$WORK/JoyDeck.aab"
    local base="$WORK/base"
    local elf loads alignment apk abi_apk library
    local readelf="$aura_ndk/toolchains/llvm/prebuilt/$aura_ndk_host/bin/llvm-readelf"
    local -a bundletool_cmd=("${aura_java}java" -jar "$bundletool")

    # Google Play requires 16 KB compatibility for native code targeting API 35.
    for elf in "$WORK/apkroot/assets/joydeck-mouse-arm64" "$WORK/apkroot/lib/arm64-v8a/"*.so; do
        loads=$("$readelf" -lW "$elf" | awk '$1 == "LOAD" {print $NF}')
        [[ -n "$loads" ]] || { echo "No ELF LOAD segments: $elf" >&2; return 1; }
        while IFS= read -r alignment; do
            if (( alignment < 16384 )); then
                echo "ELF LOAD segment lacks 16 KB alignment: $elf" >&2
                return 1
            fi
        done <<< "$loads"
    done

    mkdir -p "$base/manifest"
    unzip -q "$WORK/resources.apk" -d "$base"
    mv "$base/AndroidManifest.xml" "$base/manifest/"
    cp -R "$WORK/dex" "$WORK/apkroot/assets" "$WORK/apkroot/lib" "$base/"
    (cd "$base" && zip -q -D -r "$WORK/base.zip" .)

    cat > "$WORK/BundleConfig.json" <<'JSON'
{
  "optimizations": {
    "uncompressNativeLibraries": { "enabled": true, "alignment": "PAGE_ALIGNMENT_16K" }
  }
}
JSON
    "${bundletool_cmd[@]}" build-bundle --modules="$WORK/base.zip" --config="$WORK/BundleConfig.json" \
        --output="$aab"
    JOYDECK_STORE_PASSWORD="$STORE_PASSWORD" JOYDECK_KEY_PASSWORD="$KEY_PASSWORD" \
        "${aura_java}jarsigner" -keystore "$KEYSTORE" -storepass:env JOYDECK_STORE_PASSWORD \
        -keypass:env JOYDECK_KEY_PASSWORD "$aab" "$KEY_ALIAS"
    JOYDECK_STORE_PASSWORD="$STORE_PASSWORD" \
        "${aura_java}jarsigner" -verify -strict -keystore "$KEYSTORE" \
        -storepass:env JOYDECK_STORE_PASSWORD "$aab" "$KEY_ALIAS"
    "${bundletool_cmd[@]}" validate --bundle="$aab"
    if [[ $("${bundletool_cmd[@]}" dump manifest --bundle="$aab" \
        --xpath="/manifest/uses-feature[@android:name='$bundle_xr_feature']/@android:required") != true ]]; then
        echo "The Play bundle must require $bundle_xr_feature." >&2
        return 1
    fi
    "${bundletool_cmd[@]}" dump config --bundle="$aab" > "$WORK/bundle-config.json"
    grep -F 'PAGE_ALIGNMENT_16K' "$WORK/bundle-config.json" >/dev/null

    # Exercise the ABI split that Play generates for an Android 14 arm64 device.
    cat > "$WORK/arm64-api34.json" <<JSON
{
  "supportedAbis": ["arm64-v8a"],
  "supportedLocales": ["en"],
  "screenDensity": 320,
  "sdkVersion": 34,
  "deviceFeatures": ["$bundle_xr_feature", "android.hardware.bluetooth_le"]
}
JSON
    "${bundletool_cmd[@]}" build-apks --bundle="$aab" --aapt2="$AAPT2" \
        --device-spec="$WORK/arm64-api34.json" --output="$WORK/arm64.apks"
    unzip -q "$WORK/arm64.apks" 'splits/*.apk' -d "$WORK/generated"
    abi_apk="$WORK/generated/splits/base-arm64_v8a.apk"
    for library in libspake2.so libconscrypt_jni.so; do
        if ! unzip -lv "$abi_apk" "lib/arm64-v8a/$library" |
            awk '$2 == "Stored" { found = 1 } END { exit !found }'; then
            echo "Expected an uncompressed arm64 library in the generated APK: $library" >&2
            return 1
        fi
    done
    for apk in "$WORK/generated/splits/"*.apk; do
        "$BT/zipalign" -c -P 16 4 "$apk"
    done
    mv "$aab" Builds/JoyDeck.aab
}
