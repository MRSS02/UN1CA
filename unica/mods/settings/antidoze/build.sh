#!/usr/bin/env bash
# Copyright (c) 2026 Rezoss
# SPDX-License-Identifier: GPL-3.0-or-later
# Developer-only: regenerates the checked-in SecSettings patch for Anti Doze.
set -euo pipefail
HERE=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-37.0/android.jar}"
D8="${D8:-$SDK/build-tools/37.0.0/d8}"
WORK=$(mktemp -d /tmp/unica-antidoze-build.XXXXXX)
mkdir -p "$WORK"/{stubs,m3e,classes,dex}
JAVAC=(javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options)
# Compile-only stubs for Settings classes; they are never shipped.
STUBS=(
    "$HERE/../thermal/stubs/androidx/preference/Preference.java"
    "$HERE/../thermal/stubs/androidx/preference/PreferenceGroup.java"
    "$HERE/../thermal/stubs/androidx/preference/PreferenceScreen.java"
    "$HERE/../thermal/stubs/com/android/settings/core/TogglePreferenceController.java"
)
mapfile -t KIT < <(find "$HERE/../m3e/java" -name '*.java' -type f | sort)
mapfile -t SOURCES < <(find "$HERE/java" -name '*.java' -type f | sort)
"${JAVAC[@]}" -cp "$ANDROID_JAR" -d "$WORK/stubs" "${STUBS[@]}"
"${JAVAC[@]}" -cp "$ANDROID_JAR" -d "$WORK/m3e" "${KIT[@]}"
"${JAVAC[@]}" -cp "$WORK/stubs:$WORK/m3e:$ANDROID_JAR" -d "$WORK/classes" "${SOURCES[@]}"
for name in stubs m3e classes; do jar cf "$WORK/$name.jar" -C "$WORK/$name" .; done
"$D8" --min-api 35 --lib "$ANDROID_JAR" --classpath "$WORK/stubs.jar" --classpath "$WORK/m3e.jar" \
    --output "$WORK/dex" "$WORK/classes.jar"
baksmali disassemble --api 35 "$WORK/dex/classes.dex" -o "$WORK/smali"
smali assemble --api 35 "$WORK/smali" -o "$WORK/verified.dex"
python3 "$HERE/generate-patches.py" "$WORK/smali"
echo "Compiler output retained at $WORK"
