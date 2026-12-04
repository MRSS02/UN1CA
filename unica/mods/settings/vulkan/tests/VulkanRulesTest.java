/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan;
import java.util.Set;
public final class VulkanRulesTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        check(VulkanRules.enabled(null,"com.example.newapp"));
        check(VulkanRules.enabled("", "android"));
        Set<String> excluded = VulkanRules.parse("com.example.app\ncom.example.app\ninvalid:value\ncom.other\n");
        check(excluded.size()==2);
        String saved = VulkanRules.encode(excluded);
        check(!VulkanRules.enabled(saved,"com.example.app"));
        check(VulkanRules.enabled(saved,"com.example.app2"));
        check(VulkanRules.enabled(saved,"com.example"));
        check(VulkanRules.enabled(saved,"com.example.newapp"));
        check(!VulkanRules.validPackage("com.bad\ninjected"));
        check(!VulkanRules.validPackage("com..bad"));
        check(!VulkanRules.validPackage(""));
        check(VulkanRules.parse(saved).equals(excluded));
        excluded.remove("com.example.app");
        check(VulkanRules.enabled(VulkanRules.encode(excluded),"com.example.app"));
        check(!VulkanRules.enabled(VulkanRules.encode(excluded),"com.other"));
        System.out.println("VulkanRules: defaults, exact package matching, persistence, invalid input and removal passed");
    }
}
