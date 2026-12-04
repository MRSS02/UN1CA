/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan;
import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
public final class VulkanPolicyTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        Context context = new Context();
        Settings.Secure.values.put(0,"com.example.app");
        Settings.Secure.values.put(10,"com.example.other");
        check(VulkanPolicy.getOverride(context,"com.example.app",10123)==-1);
        SystemProperties.renderer="skiavk";
        check(VulkanPolicy.getOverride(context,"com.example.app",10123)==0);
        check(Settings.Secure.readUser==0);
        check(VulkanPolicy.getOverride(context,"com.example.app2",10123)==-1);
        check(VulkanPolicy.getOverride(context,"com.example.app",1010123)==-1);
        check(Settings.Secure.readUser==10);
        check(VulkanPolicy.getOverride(context,"com.example.other",1010123)==0);
        check(VulkanPolicy.getOverride(context,"com.example.newapp",10123)==-1);
        check(VulkanPolicy.getOverride(null,"com.example.app",10123)==-1);
        check(VulkanPolicy.getOverride(context,"com.example.app",-1)==-1);
        check(VulkanPolicy.getOverride(context,"bad\nname",10123)==-1);
        Settings.Secure.fail=true;
        check(VulkanPolicy.getOverride(context,"com.example.app",10123)==-1);
        Settings.Secure.fail=false;
        SystemProperties.renderer="skiagl";
        check(VulkanPolicy.getOverride(context,"com.example.app",10123)==-1);
        System.out.println("VulkanPolicy: active-global gating, per-user UID isolation, exact exclusions, new apps and provider failure passed");
    }
}
