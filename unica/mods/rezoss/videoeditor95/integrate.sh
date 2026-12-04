# SPDX-License-Identifier: GPL-3.0-or-later
# The same Samsung-signed APK and package XMLs used in the dm3q Shorts test.
if [[ -f "$MODPATH/videoeditor95/disable" || "${UNICA_ENABLE_VIDEOEDITOR95:-true}" != "true" ]]; then
    LOG "- One UI 9.5 Video Editor disabled"
    return 0
fi
[[ "$TARGET_CODENAME" == "dm3q" ]] || return 0

_REZOSS_INTEGRATE_VIDEOEDITOR95()
{
    local root="$MODPATH/videoeditor95" rel="system/app/VideoEditorLite_Dream_N" apk hash f
    apk="$root/payload/system/$rel/VideoEditorLite_Dream_N.apk"
    [[ -f "$apk.00" && -f "$apk.01" && ! -e "$apk" && ! -e "$apk.02" ]] || {
        LOGE "Video Editor 9.5 payload must contain exactly the two verified APK chunks"; return 1;
    }
    hash=$(cat "$apk.00" "$apk.01" | sha256sum | cut -d ' ' -f 1) || return 1
    [[ "$hash" == 1bce77c49adc4fcdb21ef04c1e7813a2dd261a34d0f47e76d6dc37c59f5a23d8 ]] || {
        LOGE "Video Editor 9.5 APK hash mismatch"; return 1;
    }
    python3 "$root/merge-config.py" "$WORK_DIR" "$root/signature-permissions.xml" || return 1
    LOG "- Adding tested One UI 9.5 Video Editor for Gallery Shorts"
    for f in oat VideoEditorLite_Dream_N.apk.prof VideoEditorLite_Dream_N.apk.fsv_meta; do
        if [[ -e "$WORK_DIR/system/$rel/$f" ]]; then
            DELETE_FROM_WORK_DIR system "$rel/$f" || return 1
        fi
    done
    ADD_TO_WORK_DIR "$root/payload" system "$rel/VideoEditorLite_Dream_N.apk" 0 0 644 "u:object_r:system_file:s0" || return 1
    for f in \
        default-permissions/default-permissions-com.sec.android.app.vepreload.xml \
        sysconfig/preinstalled-packages-com.sec.android.app.vepreload.xml; do
        ADD_TO_WORK_DIR "$root/payload" system "system/etc/$f" 0 0 644 "u:object_r:system_file:s0" || return 1
    done
}
_REZOSS_INTEGRATE_VIDEOEDITOR95 || return 1
unset -f _REZOSS_INTEGRATE_VIDEOEDITOR95
