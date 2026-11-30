#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
. tools/build-env.sh
C="$aura_ndk/toolchains/llvm/prebuilt/$aura_ndk_host/bin/aarch64-linux-android34-clang"
test -x "$C" || { echo "Install NDK 27.2.12479018 or set ANDROID_NDK_HOME to an NDK with the arm64 compiler." >&2; exit 1; }
mkdir -p Builds
"$C" -Wall -Wextra -Werror -std=c11 -D_GNU_SOURCE -O2 -Wl,-z,max-page-size=16384 tools/mouse-helper.c -o Builds/joydeck-mouse-arm64
