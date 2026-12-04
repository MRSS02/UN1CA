/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import io.mesalabs.unica.vulkan.VulkanRules;
import java.util.Set;

/** A fresh installation starts enabled, while an ordinary update keeps its choice. */
public final class PackageReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ((!Intent.ACTION_PACKAGE_ADDED.equals(action)
                && !Intent.ACTION_PACKAGE_FULLY_REMOVED.equals(action))
                || intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) || intent.getData() == null) return;
        String pkg = intent.getData().getSchemeSpecificPart();
        if (!VulkanRules.validPackage(pkg)) return;
        synchronized (VulkanRules.class) {
            Set<String> excluded = VulkanRules.parse(Settings.Secure.getString(
                    context.getContentResolver(), VulkanRules.KEY));
            if (excluded.remove(pkg)) Settings.Secure.putString(context.getContentResolver(),
                    VulkanRules.KEY, VulkanRules.encode(excluded));
        }
    }
}
