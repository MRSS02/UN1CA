/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan;
import android.util.Log;

/** Process-local HWUI selection, guarded against unknown firmware layouts. */
public final class NativeVulkan {
    private static boolean attempted, loaded, warned;
    private NativeVulkan() {}
    private static synchronized boolean load() {
        if (!attempted) {
            attempted = true;
            try { System.loadLibrary("unica_vulkan"); loaded = true; }
            catch (UnsatisfiedLinkError | SecurityException error) {
                Log.w("UnicaVulkan", "Per-app renderer helper unavailable", error);
            }
        }
        return loaded;
    }
    public static boolean isSupported() { return load() && nSupported(); }
    public static void setRendererAsGl(boolean forceGl) {
        if (!forceGl || !load()) return;
        int result = nForceOpenGl();
        if (result != 0 && !warned) {
            warned = true;
            Log.w("UnicaVulkan", result < 0 ? "Unknown HWUI layout; renderer left unchanged"
                    : "HWUI already initialized; app restart required for OpenGL");
        }
    }
    private static native boolean nSupported();
    private static native int nForceOpenGl();
}
