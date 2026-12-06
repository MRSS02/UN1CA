# Copyright (c) 2026 UN1CA contributors
# SPDX-License-Identifier: GPL-3.0-or-later

# system/ (APK, /system/bin/unica-konabess, its .rc and the recovery restore
# binary) is staged by the default module copy with fs_config-system and
# file_context-system. This script adds the native libs, the helper SELinux
# policy and the Samsung preload allowlist entry.
[[ "$TARGET_CODENAME" == "dm3q" ]] \
    || ABORT "KonaBess Next helper supports dm3q only (vendor_boot sda28 / vbmeta sde20 layout)"
for _KONABESS_REQUIRED in system/bin/unica-konabess system/etc/unica/konabess/restore system/etc/init/unica_konabess.rc; do
    [[ -s "$WORK_DIR/system/$_KONABESS_REQUIRED" ]] \
        || ABORT "KonaBess Next is missing $_KONABESS_REQUIRED (run unica/mods/konabess/build.sh)"
done

# The helper only edits a vendor_boot it understands; refuse a build whose
# vendor_boot or GPU driver no longer matches (read-only check).
LOG "- Checking vendor_boot/msm_kgsl.ko compatibility for the KonaBess helper"
"$SRC_DIR/unica/mods/konabess/verify-firmware.sh" "$WORK_DIR/kernel/vendor_boot.img" \
    "$WORK_DIR/vendor_dlkm/lib/modules/msm_kgsl.ko" \
    || ABORT "KonaBess helper firmware preflight failed"

LOG "- Installing KonaBess helper SELinux policy"
python3 "$SRC_DIR/unica/mods/konabess/install-policy.py" "$WORK_DIR" \
    || ABORT "Failed to install KonaBess helper SELinux policy"

# The APK keeps its libs compressed (useLegacyPackaging) and the app executes
# libdtc.so/libmagiskboot.so from nativeLibraryDir, so a system preload needs
# them extracted to lib/arm64 by the ROM builder. They are labelled
# system_file: system_app may execute_no_trans system_file, not system_lib_file.
_KONABESS_APK="$WORK_DIR/system/system/app/KonaBessNext/KonaBessNext.apk"
[[ -f "$_KONABESS_APK" ]] || ABORT "KonaBess Next APK is missing (run unica/mods/konabess/build.sh)"
_KONABESS_STAGE=$(mktemp -d /tmp/unica-konabess-libs.XXXXXX) || return 1
REGISTER_TMP_CLEANUP "$_KONABESS_STAGE"
unzip -q "$_KONABESS_APK" 'lib/arm64-v8a/*.so' -d "$_KONABESS_STAGE/native" || return 1
for _KONABESS_REQUIRED in libdtc.so libmagiskboot.so; do
    [[ -s "$_KONABESS_STAGE/native/lib/arm64-v8a/$_KONABESS_REQUIRED" ]] \
        || ABORT "KonaBess Next is missing $_KONABESS_REQUIRED"
done
mkdir -p "$_KONABESS_STAGE/system/system/app/KonaBessNext/lib" || return 1
mv "$_KONABESS_STAGE/native/lib/arm64-v8a" \
    "$_KONABESS_STAGE/system/system/app/KonaBessNext/lib/arm64" || return 1
LOG "- Staging KonaBess Next ARM64 native libraries"
for _KONABESS_DIR in KonaBessNext KonaBessNext/lib KonaBessNext/lib/arm64; do
    SET_METADATA "system" "system/app/$_KONABESS_DIR" 0 0 755 "u:object_r:system_file:s0" || return 1
done
# libdtc.so/libmagiskboot.so are executables, not libraries: KonaBess only uses
# them from nativeLibraryDir when canExecute() is true; otherwise it looks in
# its files dir, which it never fills when the libs exist ("magiskboot binary
# not found"). PackageManager gives extracted libs 0755, so match that here.
for _KONABESS_LIB in "$_KONABESS_STAGE/system/system/app/KonaBessNext/lib/arm64/"*.so; do
    ADD_TO_WORK_DIR "$_KONABESS_STAGE" "system" \
        "system/app/KonaBessNext/lib/arm64/${_KONABESS_LIB##*/}" \
        0 0 755 "u:object_r:system_file:s0" || return 1
done

# Samsung filters preinstalled packages through this allowlist.
_KONABESS_ALLOWLIST="$WORK_DIR/system/system/etc/sysconfig/allowed-system-preload-apps.xml"
[[ -f "$_KONABESS_ALLOWLIST" && "$(grep -c '^[[:space:]]*</config>[[:space:]]*$' "$_KONABESS_ALLOWLIST")" == 1 ]] \
    || ABORT "Missing or invalid Samsung preload allowlist"
if ! grep -q 'package="com.ireddragonicy.konabessnext"' "$_KONABESS_ALLOWLIST"; then
    LOG "- Allow KonaBess Next as a Samsung system preload"
    sed -i '/^[[:space:]]*<\/config>[[:space:]]*$/i\    <allowed-system-preload package="com.ireddragonicy.konabessnext"/>' "$_KONABESS_ALLOWLIST" || return 1
fi
unset _KONABESS_ALLOWLIST _KONABESS_APK _KONABESS_STAGE _KONABESS_REQUIRED _KONABESS_DIR _KONABESS_LIB
