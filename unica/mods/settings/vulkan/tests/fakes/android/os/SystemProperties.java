/* SPDX-License-Identifier: GPL-3.0-or-later */
package android.os;
public final class SystemProperties {
    public static String renderer = "";
    public static String get(String key) {
        if (!"debug.hwui.renderer".equals(key)) throw new AssertionError(key);
        return renderer;
    }
}
