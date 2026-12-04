#!/usr/bin/env bash
# Copyright (c) 2026 Rezoss
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$HERE/../../../.." && pwd)
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-37.0/android.jar}"
D8="${D8:-$SDK/build-tools/37.0.0/d8}"
FRAMEWORK_DECODE="${FRAMEWORK_DECODE:-$ROOT/out/target/dm3q/apktool/system/framework/framework.jar}"
HWUI_ROOT="${HWUI_ROOT:-$ROOT/out/target/dm3q/work_dir}"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/28.2.13676358}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
python3 "$HERE/verify-native-input.py" "$HWUI_ROOT"
WORK=$(mktemp -d /tmp/unica-vulkan-build.XXXXXX)
mkdir -p "$WORK"/{stubs,framework,ui,m3e,tests,dex-framework,dex-ui}
JDK_INCLUDE="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include"
"${CXX:-c++}" -std=c++17 -Wall -Wextra -Werror -I"$JDK_INCLUDE" -I"$JDK_INCLUDE/linux" \
    "$HERE/tests/native-policy-test.cpp" -o "$WORK/native-policy-test"
"$WORK/native-policy-test"
JAVAC=(javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options)
mapfile -t STUBS < <(find "$HERE/stubs" -name '*.java' -type f | sort)
mapfile -t FRAMEWORK < <(find "$HERE/java/io/mesalabs/unica/vulkan" -maxdepth 1 -name '*.java' -type f | sort)
mapfile -t UI < <(find "$HERE/java/io/mesalabs/unica/vulkan/ui" -name '*.java' -type f | sort)
mapfile -t KIT < <(find "$HERE/../m3e/java" -name '*.java' -type f | sort)
"${JAVAC[@]}" -cp "$ANDROID_JAR" -d "$WORK/stubs" "${STUBS[@]}"
"${JAVAC[@]}" -cp "$WORK/stubs:$ANDROID_JAR" -d "$WORK/framework" "${FRAMEWORK[@]}"
"${JAVAC[@]}" -cp "$ANDROID_JAR" -d "$WORK/m3e" "${KIT[@]}"
"${JAVAC[@]}" -cp "$WORK/framework:$WORK/m3e:$ANDROID_JAR" -d "$WORK/ui" "${UI[@]}"
"${JAVAC[@]}" -cp "$WORK/framework:$ANDROID_JAR" -d "$WORK/tests" "$HERE/tests/VulkanRulesTest.java"
java -cp "$WORK/tests:$WORK/framework" io.mesalabs.unica.vulkan.VulkanRulesTest
mapfile -t FAKES < <(find "$HERE/tests/fakes" -name '*.java' -type f | sort)
"${JAVAC[@]}" -cp "$WORK/framework" -d "$WORK/tests" "${FAKES[@]}" "$HERE/tests/VulkanPolicyTest.java"
java -cp "$WORK/tests:$WORK/framework" io.mesalabs.unica.vulkan.VulkanPolicyTest
for name in framework ui stubs m3e; do jar cf "$WORK/$name.jar" -C "$WORK/$name" .; done
"$D8" --min-api 35 --lib "$ANDROID_JAR" --classpath "$WORK/stubs.jar" --output "$WORK/dex-framework" "$WORK/framework.jar"
"$D8" --min-api 35 --lib "$ANDROID_JAR" --classpath "$WORK/framework.jar" --classpath "$WORK/m3e.jar" --output "$WORK/dex-ui" "$WORK/ui.jar"
for name in framework ui; do
    baksmali disassemble --api 35 "$WORK/dex-$name/classes.dex" -o "$WORK/smali-$name"
    smali assemble --api 35 "$WORK/smali-$name" -o "$WORK/verified-$name.dex"
done
for abi in arm64 arm; do
    COMPILER="$TOOLCHAIN/aarch64-linux-android35-clang++"
    DEST="$HERE/payload/system/lib64/libunica_vulkan.so"
    if [[ "$abi" == arm ]]; then
        COMPILER="$TOOLCHAIN/armv7a-linux-androideabi35-clang++"
        DEST="$HERE/payload/system/lib/libunica_vulkan.so"
    fi
    "$COMPILER" -std=c++17 -Os -shared -fPIC -fvisibility=hidden -fno-exceptions -fno-rtti -nostdlib++ \
        -Wall -Wextra -Werror -Wl,-z,relro,-z,now,-z,noexecstack,-z,max-page-size=16384 \
        -Wl,--build-id=sha1,--strip-all,-soname,libunica_vulkan.so "$HERE/native/policy.cpp" -ldl -o "$WORK/native-$abi.so"
    mkdir -p "$(dirname "$DEST")"
    if [[ -f "$DEST" ]] && ! cmp -s "$DEST" "$WORK/native-$abi.so"; then
        cp -p "$DEST" "$DEST.bak.$(date +%Y%m%d_%H%M%S)"
    fi
    install -m 0644 "$WORK/native-$abi.so" "$DEST"
done
python3 "$HERE/generate-patches.py" "$WORK/smali-framework" "$WORK/smali-ui" "$FRAMEWORK_DECODE"
echo "Compiler output retained at $WORK"
