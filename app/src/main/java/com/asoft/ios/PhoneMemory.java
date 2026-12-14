package com.asoft.ios;

import android.content.Context;

/** What the phone's memory is now: MemAvailable and MemTotal (kept from the setup's helper VM, which read them to size itself). */
final class PhoneMemory {
    private PhoneMemory() {}

    /** MemAvailable in bytes (ActivityManager's availMem where /proc/meminfo cannot be read). */
    static long available(Context c) {
        long kb = CrashReport.memInfoKb("MemAvailable");
        if (kb > 0) {
            return kb * 1024;
        }
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        c.getSystemService(android.app.ActivityManager.class).getMemoryInfo(mi);
        return mi.availMem;
    }

    /** MemTotal in bytes. */
    static long phoneRam(Context c) {
        long kb = CrashReport.memInfoKb("MemTotal");
        if (kb > 0) {
            return kb * 1024;
        }
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        c.getSystemService(android.app.ActivityManager.class).getMemoryInfo(mi);
        return mi.totalMem;
    }
}
