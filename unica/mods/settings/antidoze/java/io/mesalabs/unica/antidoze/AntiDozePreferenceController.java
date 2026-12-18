/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.antidoze;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.widget.Toast;
import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import com.android.settings.core.TogglePreferenceController;

/** Master switch; the row itself opens the per-app list. */
public final class AntiDozePreferenceController extends TogglePreferenceController {
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Preference preference;
    private boolean busy;

    public AntiDozePreferenceController(Context context, String key) {
        super(context, key);
        this.context = context;
    }

    @Override public int getAvailabilityStatus() { return Process.myUid() == 1000 ? 0 : 3; }

    @Override public void displayPreference(PreferenceScreen screen) {
        super.displayPreference(screen);
        // SecSwitchPreferenceScreen: keep the generic type (see Vulkan cast fix).
        preference = screen.findPreference("unica_anti_doze");
        if (preference != null) preference.setPersistent(false);
        render(null);
    }

    @Override public void updateState(Preference pref) {
        super.updateState(pref);
        render(null);
    }

    @Override public boolean isChecked() { return AntiDoze.isEnabled(context); }

    @Override public boolean setChecked(boolean checked) {
        if (busy) return false;
        busy = true;
        render(checked ? "Turning Doze off and unrestricting apps…" : "Restoring Doze and battery settings…");
        new Thread(() -> {
            String message;
            try { message = AntiDoze.apply(context, checked); }
            catch (Exception error) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                message = "Anti Doze failed: " + cause.getMessage();
            }
            final String result = message;
            main.post(() -> {
                busy = false;
                render(null);
                Toast.makeText(context, result, Toast.LENGTH_LONG).show();
            });
        }, "unica-anti-doze").start();
        return true;
    }

    @Override public int getSliceHighlightMenuRes() { return 0; }

    private void render(String override) {
        if (preference == null) return;
        preference.setEnabled(!busy);
        preference.setSummary(override != null ? override : AntiDoze.isEnabled(context)
                ? "On · Doze off, notifications arrive right away. Tap to choose apps."
                : "Off · Android and Samsung battery management are normal.");
    }
}
