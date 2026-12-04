/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;

/** Called after GraphicsStatsService validates the calling UID's package. */
public final class VulkanPolicy {
    private VulkanPolicy() {}
    /** -1 preserves Samsung policy; 0 requests Samsung's OpenGL override. */
    public static int getOverride(Context context, String packageName, int callerUid) {
        if (context == null || callerUid < 0 || !VulkanRules.validPackage(packageName)) return -1;
        try {
            // Follow the active renderer, including the existing master switch's
            // pending reboot behavior. Never change the global property here.
            if (!"skiavk".equals(SystemProperties.get("debug.hwui.renderer"))) return -1;
            String saved = Settings.Secure.getStringForUser(context.getContentResolver(),
                    VulkanRules.KEY, callerUid / 100000);
            return VulkanRules.enabled(saved, packageName) ? -1 : 0;
        } catch (RuntimeException error) {
            Log.w("UnicaVulkan", "Cannot read app renderer preference; keeping Samsung policy", error);
            return -1;
        }
    }
}
