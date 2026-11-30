# Shared toolchain resolution. Explicit environment overrides take precedence.
case "$(uname -s)" in
    Darwin) aura_default_sdk="$HOME/Library/Android/sdk"; aura_ndk_host=darwin-x86_64; aura_aapt2_host=osx ;;
    Linux)  aura_default_sdk="$HOME/Android/Sdk"; aura_ndk_host=linux-x86_64; aura_aapt2_host=linux ;;
    *) echo 'Use macOS or Linux for the Android toolchain.' >&2; exit 2 ;;
esac
aura_sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$aura_default_sdk}}"
aura_java="${JAVA_HOME:+$JAVA_HOME/bin/}"
aura_ndk="${ANDROID_NDK_HOME:-$aura_sdk/ndk/27.2.12479018}"
aura_bundletool_version=1.18.3
aura_aapt2_version=8.7.3-12006047
