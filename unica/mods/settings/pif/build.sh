#!/usr/bin/env bash
# Copyright (c) 2026 Rezoss
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail
SOURCE_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-37.0/android.jar}"
D8="${D8:-$SDK/build-tools/37.0.0/d8}"
WORK=$(mktemp -d /tmp/unica-pif-settings.XXXXXX)
mkdir -p "$WORK/classes" "$WORK/dex"
# No built-in PIF profile: Settings starts empty until Autopif/GitHub/manual values are applied.
mapfile -t SOURCES < <(find "$SOURCE_DIR/java" -type f -name '*.java' | sort)
# M3E kit: compile-only (shipped by patch 0020), never packaged into this patch.
mkdir -p "$WORK/m3e"
mapfile -t KIT < <(find "$SOURCE_DIR/../m3e/java" -type f -name '*.java' | sort)
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -classpath "$ANDROID_JAR" -d "$WORK/m3e" "${KIT[@]}"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -classpath "$ANDROID_JAR:$WORK/m3e" -d "$WORK/classes" "${SOURCES[@]}"
javac -encoding UTF-8 -classpath "$WORK/classes" -d "$WORK/tests" "$SOURCE_DIR/tests/ProfileTest.java"
java -classpath "$WORK/tests:$WORK/classes" io.mesalabs.unica.pif.ProfileTest
jar cf "$WORK/classes.jar" -C "$WORK/classes" .
jar cf "$WORK/m3e.jar" -C "$WORK/m3e" .
"$D8" --min-api 35 --lib "$ANDROID_JAR" --classpath "$WORK/m3e.jar" --output "$WORK/dex" "$WORK/classes.jar"
baksmali disassemble --api 35 "$WORK/dex/classes.dex" -o "$WORK/smali"
smali assemble --api 35 "$WORK/smali" -o "$WORK/verified.dex"
python3 "$SOURCE_DIR/generate-patch.py" "$WORK/smali"
echo "Compiler output retained at $WORK"
