// SPDX-License-Identifier: GPL-3.0-or-later
package io.mesalabs.unica.dashboard;

import android.content.Context;
import android.content.SharedPreferences;
import io.mesalabs.unica.keybox.DashboardKeybox;

/** Builds the {value, note, color} text for each status tile. Never throws. */
final class Status {
    static final String OK = "unica_dash_st_ok", BAD = "unica_dash_st_bad",
            OFF = "unica_dash_st_off", INFO = "unica_dash_st_info";

    private Status() {}

    private static String clean(String value) {
        return value == null || value.isEmpty() || "null".equals(value) ? null : value;
    }

    static String[] pif(Context c, boolean detailed) {
        if ("false".equals(Dash.prop("persist.sys.unica.pif", "true")))
            return new String[] {Dash.str(c, "unica_dash_pif_off", "PIF off"), "", OFF};
        String model = clean(Dash.prop("persist.sys.pif.model", ""));
        String device = clean(Dash.prop("persist.sys.pif.device", ""));
        if (model == null)
            return new String[] {Dash.str(c, "unica_dash_pif_none", "No profile"),
                    Dash.str(c, "unica_dash_pif_hint", "Update fingerprint"), BAD};
        String value = device == null ? model : model + " · " + device;
        String patch = clean(Dash.prop("persist.sys.pif.security_patch", ""));
        // Landing tile: the profile's security patch date (e.g. "Patch 2026-11-05").
        String note = patch != null ? Dash.str(c, "unica_dash_pif_patch_short", "Patch %1$s", patch)
                : Dash.str(c, "unica_dash_pif_loaded", "Fingerprint loaded");
        if (detailed) {
            String id = clean(Dash.prop("persist.sys.pif.id", ""));
            if (patch != null) note = Dash.str(c, "unica_dash_pif_patch", "Security patch %1$s", patch)
                    + (id == null ? "" : " · " + id);
        }
        return new String[] {value, note, OK};
    }

    private static boolean keyboxSpoofEnabled() {
        try {
            return (Boolean) Class.forName("io.mesalabs.unica.settings.keybox.KeyboxUtils")
                    .getMethod("isKeyboxSpoofEnabled").invoke(null);
        } catch (Throwable unknown) {
            return true;
        }
    }

    /** {name, note, color}; detailed uses the longer Integrity page wording. */
    static String[] keybox(Context c, boolean detailed) {
        String[] active = DashboardKeybox.active(c);
        if (active == null) return new String[] {Dash.str(c, "unica_dash_keybox_none", "No keybox"), "", BAD};
        if (!keyboxSpoofEnabled())
            return new String[] {active[0], Dash.str(c, "unica_dash_keybox_off", "Spoofing off"), OFF};
        if (Checks.keyboxChecking)
            return new String[] {active[0], Dash.str(c, "unica_dash_ota_checking", "Checking…"), OFF};
        SharedPreferences p = Dash.prefs(c);
        String sha = DashboardKeybox.sha(active[1]);
        String state = sha != null && sha.equals(p.getString("kb_sha", null)) ? p.getString("kb_state", "") : "";
        if ("valid".equals(state)) {
            if (detailed)
                return new String[] {active[0],
                        Dash.str(c, "unica_dash_keybox_valid_long", "Signed by Google · not revoked"), OK};
            // Landing tile: not revoked, so show how long the keybox stays valid (earliest
            // certificate expiry); an expired keybox is reported as such.
            long until = DashboardKeybox.expiry(active[1]);
            if (until <= 0)
                return new String[] {active[0], Dash.str(c, "unica_dash_keybox_valid", "Not revoked"), OK};
            String date = new java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale.US).format(new java.util.Date(until));
            if (until < System.currentTimeMillis())
                return new String[] {active[0], Dash.str(c, "unica_dash_keybox_expired", "Expired %1$s", date), BAD};
            return new String[] {active[0], Dash.str(c, "unica_dash_keybox_valid_until", "Valid until %1$s", date), OK};
        }
        if ("revoked".equals(state))
            return new String[] {active[0], detailed
                    ? Dash.str(c, "unica_dash_keybox_revoked_long", "Revoked by Google · Play Integrity rejects it")
                    : Dash.str(c, "unica_dash_keybox_revoked", "Revoked by Google"), BAD};
        if (sha != null && sha.equals(p.getString("kb_failed_sha", null)))
            return new String[] {active[0], Dash.str(c, "unica_dash_keybox_failed", "Couldn't check"), OFF};
        return new String[] {active[0], detailed
                ? Dash.str(c, "unica_dash_keybox_unchecked_long", "Revocation not checked yet")
                : Dash.str(c, "unica_dash_keybox_unchecked", "Not checked yet"), OFF};
    }

    static String[] ota(Context c) {
        if (Checks.otaChecking)
            return new String[] {Dash.str(c, "unica_dash_ota_checking", "Checking…"),
                    Dash.str(c, "unica_dash_ota_looking", "Looking for this build"), OFF};
        SharedPreferences p = Dash.prefs(c);
        String state = p.getString("ota_state", null);
        long checked = p.getLong("ota_checked", 0);
        String when = checked == 0 ? "" : Dash.str(c, "unica_dash_ota_checked", "Checked %1$s · daily", Dash.time(c, checked));
        if ("available".equals(state))
            return new String[] {Dash.str(c, "unica_dash_ota_available", "Update available"),
                    Dash.str(c, "unica_dash_ota_match", "Matches this ROM's commit"), INFO};
        if ("none".equals(state))
            return new String[] {Dash.str(c, "unica_dash_ota_none", "Up to date"), when, OK};
        if ("error".equals(state))
            return new String[] {Dash.str(c, "unica_dash_ota_error", "Couldn't check"), when, OFF};
        return new String[] {Dash.str(c, "unica_dash_ota_unknown", "Not checked"),
                Dash.str(c, "unica_dash_ota_tap", "Tap refresh to check"), OFF};
    }

    static boolean otaAvailable(Context c) {
        return !Checks.otaChecking && "available".equals(Dash.prefs(c).getString("ota_state", null));
    }

    static String[] modules(Context c) {
        int conflicts = Dash.prefs(c).getInt("modules_conflicts", -1);
        if (conflicts < 0)
            return new String[] {Dash.str(c, "unica_dash_modules_unscanned", "Not scanned"),
                    Dash.str(c, "unica_dash_modules_scan", "Tap to scan"), OFF};
        if (conflicts == 0)
            return new String[] {Dash.str(c, "unica_dash_modules_none", "No conflicts"),
                    Dash.str(c, "unica_dash_modules_review", "Tap to review"), OK};
        return new String[] {Dash.str(c, "unica_dash_modules_some", "%1$d conflict(s)", conflicts),
                Dash.str(c, "unica_dash_modules_review", "Tap to review"), BAD};
    }
}
