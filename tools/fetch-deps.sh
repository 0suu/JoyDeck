#!/usr/bin/env bash
set -euo pipefail
# shellcheck source=tools/build-env.sh
. "$(dirname "$0")/build-env.sh"

if [[ "$#" -gt 1 || ( "$#" -eq 1 && "$1" != --bundle ) ]]; then
    echo "Usage: $0 [--bundle]" >&2
    exit 2
fi

# Fetch the pinned Android runtime artifacts used by build.sh. Artifacts
# live outside the checkout so a clean build does not add vendored binaries.
cache="${JOYDECK_DEPS_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/joydeck/deps}"
mkdir -p "$cache/licenses"

fetch() {
    local name="$1" url="$2" digest="$3"
    local path="$cache/$name"
    if [[ ! -f "$path" ]] || [[ "$(shasum -a 256 "$path" | awk '{print $1}')" != "$digest" ]]; then
        local tmp
        tmp="$(mktemp "${path%/*}/.${path##*/}.XXXXXXXX")"
        if ! curl --fail --location --silent --show-error --retry 3 --connect-timeout 15 "$url" -o "$tmp"; then
            rm -f "$tmp"
            exit 1
        fi
        local actual
        actual="$(shasum -a 256 "$tmp" | awk '{print $1}')"
        if [[ "$actual" != "$digest" ]]; then
            rm -f "$tmp"
            echo "Checksum mismatch for $name: $actual" >&2
            exit 1
        fi
        mv "$tmp" "$path"
    fi
    printf '%s\n' "$path"
}

fetch libadb-android-3.1.1.aar \
    https://jitpack.io/com/github/MuntashirAkon/libadb-android/3.1.1/libadb-android-3.1.1.aar \
    e6fcb495a20a507ca4a125afc9c554e838a84b3a15fbcc29f7deafd0f88bbb58
if [[ -z ${JOYDECK_SPAKE2_AAR:-} ]]; then
    fetch spake2-android-2.2.1.aar \
        https://jitpack.io/com/github/MuntashirAkon/spake2-java/spake2-android/2.2.1/spake2-android-2.2.1.aar \
        8798fb6c04b5d53a6307ed9481e9afe563227abd4e8b9e917c8514fa850071bb
fi
fetch bcprov-jdk15to18-1.81.jar \
    https://repo.maven.apache.org/maven2/org/bouncycastle/bcprov-jdk15to18/1.81/bcprov-jdk15to18-1.81.jar \
    0ef9c4d9536719aaa1c92a7c694d87981fa9d4d64dd9479cc322a08aebbc651e
fetch conscrypt-android-2.5.3.aar \
    https://repo.maven.apache.org/maven2/org/conscrypt/conscrypt-android/2.5.3/conscrypt-android-2.5.3.aar \
    551ae4e301c571760d1791e647db6ed1dcb10d34dcae7aa12b67f220f2ce98d1
fetch licenses/libadb-COPYING.txt \
    https://raw.githubusercontent.com/MuntashirAkon/libadb-android/3.1.1/COPYING \
    dd5314a7504dc2c80aba35db43a8db2f9362bd5768af07e94539a3e2b6fc3275
fetch licenses/Apache-2.0.txt \
    https://raw.githubusercontent.com/MuntashirAkon/libadb-android/3.1.1/LICENSES/Apache-2.0 \
    4557de501c3a82094c239a4d74e2e29993c188f6ebb28b668fedf942938e44f1
fetch licenses/BSD-3-Clause.txt \
    https://raw.githubusercontent.com/MuntashirAkon/libadb-android/3.1.1/LICENSES/BSD-3-Clause \
    8a094def3661adcb92d2e9f462052fe2bd6365ecf659f229ae9703bd4c412024
fetch licenses/GPL-3.0-or-later.txt \
    https://raw.githubusercontent.com/MuntashirAkon/libadb-android/3.1.1/LICENSES/GPL-3.0-or-later \
    4cf69a0c7c6f0eea4f323a85554a11cd2e16fa2a92c97a2d5de1d2c696d8e597
fetch licenses/libadb-MIT.txt \
    https://raw.githubusercontent.com/MuntashirAkon/libadb-android/3.1.1/LICENSES/MIT \
    57a5669100695db12465be9fb3995322e87da6aa64d06cccdbccbb53b1839821
fetch licenses/spake2-LGPL-3.0.txt \
    https://raw.githubusercontent.com/MuntashirAkon/spake2-java/2.2.1/LICENSE \
    a5681bf9b05db14d86776930017c647ad9e6e56ff6bbcfdf21e5848288dfaf1b
fetch licenses/spake2-java-2.2.1-source.tar.gz \
    https://codeload.github.com/MuntashirAkon/spake2-java/tar.gz/7615ddd680b990e14513ebb66eac4cb0dbf82464 \
    003326438978b46316a22a8d742fbf3c0c5661b92106827198e0085473cdbcf3
fetch licenses/spake2-c-source.tar.gz \
    https://codeload.github.com/MuntashirAkon/spake2-c/tar.gz/0d15933e5ba3e662cb01245a7ac0dc9fca3eac31 \
    6be363cf9d746dc070dec14ed240adaeac8ef60285fcb633121d0a2cbd62700c
fetch licenses/bcprov-LICENSE.html \
    https://raw.githubusercontent.com/bcgit/bc-java/r1rv81/LICENSE.html \
    edbbb10380b1271998b867a2e36b1cbee226e03d438726e1a91f80c5dde11849
fetch licenses/conscrypt-LICENSE.txt \
    https://raw.githubusercontent.com/google/conscrypt/2.5.3/LICENSE \
    cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30
fetch licenses/conscrypt-NOTICE.txt \
    https://raw.githubusercontent.com/google/conscrypt/2.5.3/NOTICE \
    378a858f72823759ec0cff19b32e70b7d355dbf8f5810df484dc5e3d60ea8dbd
fetch licenses/boringssl-LICENSE.txt \
    https://raw.githubusercontent.com/google/boringssl/49f0329110a1d93a5febc2bceceedc655d995420/LICENSE \
    60bd7c54856bf9387221bde5ab55d516d7cea15870d0fed69406bcd1c8ec7c9d

if [[ "${1:-}" == --bundle ]]; then
    bundletool="bundletool-all-$aura_bundletool_version.jar"
    fetch "$bundletool" \
        "https://github.com/google/bundletool/releases/download/$aura_bundletool_version/$bundletool" \
        a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29

    aapt2="aapt2-$aura_aapt2_version-$aura_aapt2_host.jar"
    case "$aura_aapt2_host" in
        osx) aapt2_digest=8cfca8d3fcb8ad45cf46e3780cdd4a64cb38c70ca45b442655de9f3e7d19efc1 ;;
        linux) aapt2_digest=028916a040b58f34c9c89984e1bc48f8da6581662014f2b66391860def8b9c36 ;;
    esac
    fetch "$aapt2" \
        "https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/$aura_aapt2_version/$aapt2" \
        "$aapt2_digest"
fi
