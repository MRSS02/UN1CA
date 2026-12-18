/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.antidoze;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/**
 * Anti Doze: global Doze off plus a per-app power allowlist.
 *
 * Doze itself is one device-wide switch. The per-app part uses the Android
 * power allowlist ("Unrestricted"), which also makes App Standby report the
 * app as EXEMPTED and makes Samsung Device Care skip it for deep sleep.
 *
 * Only packages this feature added are ever removed again; apps the user or
 * the system already allowlisted are left untouched.
 */
public final class AntiDoze {
    public static final String KEY_ENABLED = "unica_anti_doze";
    public static final String KEY_EXCLUDED = "unica_anti_doze_excluded";
    public static final String KEY_ADDED = "unica_anti_doze_added";
    public static final Object LOCK = new Object();

    private AntiDoze() {}

    // ---- stored state -------------------------------------------------------

    public static boolean isEnabled(Context context) {
        return "1".equals(Settings.Global.getString(context.getContentResolver(), KEY_ENABLED));
    }

    public static Set<String> read(Context context, String key) {
        Set<String> result = new TreeSet<>();
        String value = Settings.Global.getString(context.getContentResolver(), key);
        if (value == null) return result;
        for (String item : value.split(",")) if (validPackage(item.trim())) result.add(item.trim());
        return result;
    }

    static void write(Context context, String key, Set<String> value) {
        String encoded = value.isEmpty() ? null : String.join(",", new TreeSet<>(value));
        if (!Settings.Global.putString(context.getContentResolver(), key, encoded))
            throw new IllegalStateException("Android rejected " + key);
    }

    public static boolean validPackage(String name) {
        return name != null && !name.isEmpty() && name.length() <= 255
                && name.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
    }

    /** Apps shown in the list: user apps and system apps with a launcher icon. */
    public static boolean eligible(PackageManager pm, ApplicationInfo info) {
        if (info == null || "android".equals(info.packageName)) return false;
        if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) return false;
        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) == 0) return true;
        return pm.getLaunchIntentForPackage(info.packageName) != null;
    }

    // ---- framework access ---------------------------------------------------

    private static IBinder deviceIdle() throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "deviceidle");
        if (binder == null) throw new IllegalStateException("deviceidle service is unavailable");
        return binder;
    }

    private static Object idle(String method, Class<?>[] types, Object... args) throws Exception {
        Object manager = Class.forName("android.os.IDeviceIdleController$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, deviceIdle());
        return Class.forName("android.os.IDeviceIdleController").getMethod(method, types).invoke(manager, args);
    }

    static Set<String> list(String method) throws Exception {
        String[] values = (String[]) idle(method, new Class<?>[0]);
        return values == null ? new HashSet<>() : new HashSet<>(Arrays.asList(values));
    }

    static void allow(String pkg, boolean allowed) throws Exception {
        idle(allowed ? "addPowerSaveWhitelistApp" : "removePowerSaveWhitelistApp",
                new Class<?>[]{String.class}, pkg);
    }

    /**
     * Runs a deviceidle shell command over binder, the same path as
     * "cmd deviceidle". Settings runs as system with DEVICE_POWER, which is
     * what the enable/disable subcommands enforce; no exec or root is used.
     */
    static String shell(String... args) throws Exception {
        ParcelFileDescriptor[] out = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor in = ParcelFileDescriptor.open(new java.io.File("/dev/null"),
                ParcelFileDescriptor.MODE_READ_ONLY);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream stream = new ParcelFileDescriptor.AutoCloseInputStream(out[0])) {
                byte[] buffer = new byte[4096]; int n;
                while ((n = stream.read(buffer)) != -1) if (data.size() < 65536) data.write(buffer, 0, n);
            } catch (Exception ignored) {}
        });
        reader.start();
        try {
            Method method = IBinder.class.getMethod("shellCommand", FileDescriptor.class, FileDescriptor.class,
                    FileDescriptor.class, String[].class, Class.forName("android.os.ShellCallback"),
                    ResultReceiver.class);
            method.invoke(deviceIdle(), in.getFileDescriptor(), out[1].getFileDescriptor(),
                    out[1].getFileDescriptor(), args, null, new ResultReceiver(null));
        } finally {
            out[1].close();
            in.close();
        }
        reader.join(5000);
        return data.toString("UTF-8").trim();
    }

    /** True when both deep and light Doze are enabled in the framework. */
    public static boolean dozeEnabled() throws Exception {
        return !"0".equals(shell("enabled", "all"));
    }

    static void setDoze(boolean enabled) throws Exception {
        shell(enabled ? "enable" : "disable", "all");
        if (dozeEnabled() != enabled)
            throw new IllegalStateException("Doze did not turn " + (enabled ? "on" : "off"));
    }

    // ---- operations ---------------------------------------------------------

    /** Turns the feature on or off; call off the main thread. Returns a status line. */
    public static String apply(Context context, boolean on) throws Exception {
        synchronized (LOCK) {
            return on ? enable(context) : disable(context);
        }
    }

    private static String enable(Context context) throws Exception {
        if (!Settings.Global.putString(context.getContentResolver(), KEY_ENABLED, "1"))
            throw new IllegalStateException("Android rejected " + KEY_ENABLED);
        setDoze(false);
        PackageManager pm = context.getPackageManager();
        Set<String> excluded = read(context, KEY_EXCLUDED), added = read(context, KEY_ADDED);
        Set<String> allowed = list("getFullPowerWhitelist");
        int count = 0, failed = 0;
        for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
            if (!eligible(pm, info) || excluded.contains(info.packageName)) continue;
            if (allowed.contains(info.packageName) && !added.contains(info.packageName)) { count++; continue; }
            try { allow(info.packageName, true); added.add(info.packageName); count++; }
            catch (Exception error) { failed++; }
        }
        write(context, KEY_ADDED, added);
        return "Doze is off. " + count + " apps unrestricted" + (failed > 0 ? ", " + failed + " failed." : ".");
    }

    private static String disable(Context context) throws Exception {
        if (!Settings.Global.putString(context.getContentResolver(), KEY_ENABLED, "0"))
            throw new IllegalStateException("Android rejected " + KEY_ENABLED);
        Set<String> added = read(context, KEY_ADDED), kept = new TreeSet<>();
        Set<String> system = list("getSystemPowerWhitelist");
        for (String pkg : added) {
            if (system.contains(pkg)) continue;
            try { allow(pkg, false); } catch (Exception error) { kept.add(pkg); }
        }
        write(context, KEY_ADDED, kept);
        setDoze(true);
        return "Doze is back on. Battery settings restored" + (kept.isEmpty() ? "." : " except " + kept.size() + " apps.");
    }

    /** Applies one app's choice while the feature is on; call off the main thread. */
    public static void choose(Context context, String pkg, boolean include) throws Exception {
        synchronized (LOCK) {
            Set<String> excluded = read(context, KEY_EXCLUDED), added = read(context, KEY_ADDED);
            if (include) excluded.remove(pkg); else excluded.add(pkg);
            write(context, KEY_EXCLUDED, excluded);
            if (!isEnabled(context)) return;
            if (include) {
                if (!list("getFullPowerWhitelist").contains(pkg)) { allow(pkg, true); added.add(pkg); }
            } else if (added.remove(pkg)) {
                allow(pkg, false);
            }
            write(context, KEY_ADDED, added);
        }
    }

    /** Re-applies global Doze off after a reboot; the allowlist persists by itself. */
    public static void restore(Context context) throws Exception {
        synchronized (LOCK) {
            if (isEnabled(context) && dozeEnabled()) setDoze(false);
        }
    }

    /** A fresh install joins the list unless the user excluded it earlier. */
    public static void packageAdded(Context context, String pkg) throws Exception {
        synchronized (LOCK) {
            if (!isEnabled(context) || read(context, KEY_EXCLUDED).contains(pkg)) return;
            PackageManager pm = context.getPackageManager();
            if (!eligible(pm, pm.getApplicationInfo(pkg, 0))) return;
            if (list("getFullPowerWhitelist").contains(pkg)) return;
            allow(pkg, true);
            Set<String> added = read(context, KEY_ADDED); added.add(pkg); write(context, KEY_ADDED, added);
        }
    }

    public static void packageRemoved(Context context, String pkg) {
        synchronized (LOCK) {
            Set<String> added = read(context, KEY_ADDED), excluded = read(context, KEY_EXCLUDED);
            if (added.remove(pkg)) write(context, KEY_ADDED, added);
            if (excluded.remove(pkg)) write(context, KEY_EXCLUDED, excluded);
        }
    }
}
