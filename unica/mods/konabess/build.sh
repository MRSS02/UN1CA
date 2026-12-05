#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds KonaBess Next from the pinned upstream commit with the UN1CA system-app
# patch (app-patches/), signs it with the platform key (android.uid.system ->
# system_app, served by the ROM root helper instead of su), and builds the
# static helper + recovery restore binaries. Requires network (git + Gradle),
# Android SDK + NDK and a JDK.
#   SKIP_APP=1     only rebuild the native helper binaries
#   SKIP_NATIVE=1  only rebuild the APK
set -euo pipefail
HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
NDK=${ANDROID_NDK_HOME:-$SDK/ndk/28.2.13676358}
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
AVB="$ROOT/external/android-tools/vendor/avb/libavb"
REPO=https://github.com/KonaBess-Next/KonaBess-Next.git
COMMIT=baacd362548d5a6aaf02128ff2c8739a79b28b5e
OUT="$HERE/system/app/KonaBessNext/KonaBessNext.apk"

WORK=$(mktemp -d /tmp/unica-konabess.XXXXXX)

# Keep a .bak of a changed output, then install it.
install_output()
{
    local SRC="$1" DEST="$2" MODE="$3"
    mkdir -p "$(dirname "$DEST")"
    if [[ -f "$DEST" ]] && ! cmp -s "$SRC" "$DEST"; then
        cp -a "$DEST" "$DEST.bak.$(date +%Y%m%d_%H%M%S)"
    fi
    install -m "$MODE" "$SRC" "$DEST"
}

if [[ "${SKIP_APP:-0}" != 1 ]]; then
    git -C "$WORK" init -q src
    git -C "$WORK/src" fetch -q --depth 1 "$REPO" "$COMMIT"
    git -C "$WORK/src" checkout -q FETCH_HEAD
    for PATCH in "$HERE"/app-patches/*.patch; do
        git -C "$WORK/src" apply --whitespace=nowarn "$PATCH"
    done
    VER_CODE=$(git -C "$WORK/src" log -1 --format=%ct)
    VER_NAME="git-${COMMIT:0:7}"
    echo "sdk.dir=$SDK" > "$WORK/src/local.properties"
    (
        cd "$WORK/src"
        ANDROID_HOME="$SDK" ./gradlew :app:assembleRelease --console=plain \
            -PciVersionCode="$VER_CODE" -PciVersionName="$VER_NAME"
    )
    "$SDK/build-tools/37.0.0/zipalign" -p -f 4 \
        "$WORK/src/app/build/outputs/apk/release/KonaBess-Next-arm64-v8a-release.apk" "$WORK/aligned.apk"
    # Platform key: required by android:sharedUserId="android.uid.system".
    "$SDK/build-tools/37.0.0/apksigner" sign \
        --key "$ROOT/security/aosp_platform.pk8" --cert "$ROOT/security/aosp_platform.x509.pem" \
        --out "$WORK/KonaBessNext.apk" "$WORK/aligned.apk"
    "$SDK/build-tools/37.0.0/apksigner" verify "$WORK/KonaBessNext.apk"
    install_output "$WORK/KonaBessNext.apk" "$OUT" 0644
    sha256sum "$OUT"
fi

if [[ "${SKIP_NATIVE:-0}" != 1 ]]; then
    "$HERE/verify-firmware.sh" "${KONABESS_VENDOR_BOOT:-$ROOT/out/fw/SM-S918B_EUX/kernel/vendor_boot.img}" \
        "${KONABESS_DRIVER:-$ROOT/out/fw/SM-S918B_EUX/vendor_dlkm/lib/modules/msm_kgsl.ko}"
    "$TOOLCHAIN/aarch64-linux-android35-clang" -Os -DAVB_COMPILATION -I"$AVB" -I"$AVB/crypto" \
        -c "$AVB/crypto/sha256_impl.c" -o "$WORK/sha.o"
    for VARIANT in helper recovery; do
        EXTRA=()
        DEST="$HERE/system/bin/unica-konabess"
        if [[ "$VARIANT" == recovery ]]; then
            EXTRA=(-DKONABESS_RECOVERY)
            DEST="$HERE/system/etc/unica/konabess/restore"
        fi
        "$TOOLCHAIN/aarch64-linux-android35-clang++" -std=c++17 -Os -static -DAVB_COMPILATION \
            -I"$AVB" -I"$AVB/crypto" -Wall -Wextra -Werror -Wno-unused-function \
            -Wl,-z,relro,-z,now -Wl,--strip-all "${EXTRA[@]}" \
            "$HERE/native/worker.cpp" "$WORK/sha.o" -o "$WORK/$VARIANT"
        install_output "$WORK/$VARIANT" "$DEST" 0755
    done
    install_output "$HERE/native/NOTICE.txt" "$HERE/system/etc/unica/konabess/NOTICE.txt" 0644
    sha256sum "$HERE/system/bin/unica-konabess" "$HERE/system/etc/unica/konabess/restore"
fi
echo "Build tree retained at $WORK"
