/* Copyright (c) 2026 Rezoss
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.mesalabs.unica.vulkan.ui;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Process;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Uses Settings' existing system UID; no root shell and no force-stop state. */
final class AppRestarter {
    static String apply(Context context, ApplicationInfo app) throws Exception {
        if (Process.myUid() % 100000 != 1000)
            throw new SecurityException("Settings does not have the system UID");
        if ("android".equals(app.packageName))
            return "Saved. Android system processes use this choice after their next restart.";
        ActivityManager am = context.getSystemService(ActivityManager.class);
        List<ActivityManager.RunningAppProcessInfo> running = am.getRunningAppProcesses();
        if (running == null) throw new IllegalStateException("Running app processes are unavailable");
        List<ActivityManager.RunningAppProcessInfo> targets = new ArrayList<>();
        Set<Integer> oldPids = new HashSet<>();
        for (ActivityManager.RunningAppProcessInfo process : running) {
            if (process.uid != app.uid || process.pid <= 1 || process.pkgList == null) continue;
            if ("system".equals(process.processName) || "system_server".equals(process.processName)
                    || "android".equals(process.processName)) continue;
            for (String pkg : process.pkgList) if (app.packageName.equals(pkg)) {
                if (oldPids.add(process.pid)) targets.add(process);
                break;
            }
        }
        if (targets.isEmpty()) return "Saved. This choice applies when the app next opens.";
        Object service = ActivityManager.class.getMethod("getService").invoke(null);
        Method kill = Class.forName("android.app.IActivityManager")
                .getMethod("killApplicationProcess", String.class, int.class);
        for (ActivityManager.RunningAppProcessInfo process : targets)
            kill.invoke(service, process.processName, process.uid);
        // The Binder call schedules a process exit; it is not proof of an exit.
        long deadline = SystemClock.uptimeMillis() + 3000;
        while (SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100);
            running = am.getRunningAppProcesses();
            if (running == null) break;
            boolean remains = false;
            for (ActivityManager.RunningAppProcessInfo process : running)
                if (oldPids.contains(process.pid)) { remains = true; break; }
            if (!remains) return "Saved. Running app processes were closed; the next launch uses this choice.";
        }
        return "Saved. The app has not closed yet; this choice applies after it restarts.";
    }
}
