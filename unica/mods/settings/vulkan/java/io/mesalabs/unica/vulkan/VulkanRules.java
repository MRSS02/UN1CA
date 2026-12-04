/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan;

import java.util.Set;
import java.util.TreeSet;

/** Only explicit exclusions are stored: every other package defaults to enabled. */
public final class VulkanRules {
    public static final String KEY = "unica_vulkan_excluded_apps";
    private VulkanRules() {}
    public static boolean validPackage(String name) {
        return name != null && name.length() <= 255
                && name.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*");
    }
    public static Set<String> parse(String value) {
        Set<String> result = new TreeSet<>();
        if (value != null) for (String name : value.split("\\n")) {
            if (validPackage(name)) result.add(name);
        }
        return result;
    }
    public static String encode(Set<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : new TreeSet<>(names)) {
            if (!validPackage(name)) continue;
            if (out.length() != 0) out.append('\n');
            out.append(name);
        }
        return out.toString();
    }
    public static boolean enabled(String value, String name) {
        return !parse(value).contains(name);
    }
}
