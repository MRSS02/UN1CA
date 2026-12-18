/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.antidoze;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Re-applies Doze off after boot and keeps the app list in step with installs. */
public final class AntiDozeReceiver extends BroadcastReceiver {
    private static final String TAG = "UnicaAntiDoze";

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                    AntiDoze.restore(app);
                } else if (intent.getData() != null && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                    String pkg = intent.getData().getSchemeSpecificPart();
                    if (!AntiDoze.validPackage(pkg)) return;
                    if (Intent.ACTION_PACKAGE_ADDED.equals(action)) AntiDoze.packageAdded(app, pkg);
                    else if (Intent.ACTION_PACKAGE_FULLY_REMOVED.equals(action)) AntiDoze.packageRemoved(app, pkg);
                }
            } catch (Exception error) {
                Log.w(TAG, "Failed to handle " + action, error);
            } finally {
                pending.finish();
            }
        }, "unica-anti-doze-receiver").start();
    }
}
