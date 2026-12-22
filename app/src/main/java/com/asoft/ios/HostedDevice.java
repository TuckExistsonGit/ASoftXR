package com.asoft.ios;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

/**
 * The phone gate of the hosted XNU mode (iOS 27 or macOS, without root): what this phone can be asked to run. OneiOS's engine is
 * MIT (its LICENSE of 2026-11-29; the notice is in CREDITS.md). What decides is capabilities,
 * not a model name: 64-bit ARM, an Android the screen can draw on, the engine's own --selftest of the CPU and the kernel
 * (once per app version and engine, kept), an Adreno GPU whose driver takes the engine's memory (the engine's own probe, the kernel number when it is missing), and memory. The decisions
 * and their words are HostedGate (pure, tested); this class reads the facts off the phone. A phone that passes everything but is
 * not the S25 Ultra, the one it ran on, still starts, with a visible "not tested on this phone model yet" note.
 * <p>
 * Blocking (the first call runs the engine and reads 12 MB for its SHA-256): never on the main thread. The main thread gets
 * the last answer ({@link #problem}); the panel asks off the main thread ({@link #check}).
 */
final class HostedDevice {
    private HostedDevice() {}

    /** The kept answer's keys, in the shared file (HostedShared): it is the phone's, whichever system asks. */
    static final String SELFTEST_KEY = "selftest-key", SELFTEST_OUT = "selftest-out", SELFTEST_STATUS = "selftest-status";
    private static final long SELFTEST_TIMEOUT_MS = 15_000;
    /** A selftest that did not settle (timed out, was killed ...) is not asked again for this long. */
    private static final long UNSETTLED_MS = 60_000;
    /** A build without the engine (one made without pull-xnuhost.sh's files: app/build.gradle), as @s's screens say it. */
    static String noEngine(HostedSystem s) {
        return "This build does not carry " + s.name + " (its engine, " + HostedRun.ENGINE + ", is not in it)";
    }

    /**
     * What the phone showed at the last {@link #check} in this process; null before the first. The facts are the phone's, so
     * they are kept once and each system's verdict (its own words) is made from them.
     */
    private static volatile HostedGate.Facts last;
    /** The same for iPhone Duo, which has its own dev-gate.txt (see {@link #facts(Context, HostedSystem)}). */
    private static volatile HostedGate.Facts lastDuo;

    private static HostedGate.Facts last(HostedSystem s) {
        return s == HostedSystem.DUO ? lastDuo : last;
    }
    private static HostedSelftest.Result memo;
    private static String memoKey = "";
    private static long memoAt;
    private static String shaPath = "";
    private static long shaSize, shaTime;
    private static String sha = "";

    /** The phone the mode ran on: the Galaxy S25 Ultra (SM-S938B, -S938U ...). */
    static boolean modelOk(String model) {
        return HostedGate.modelOk(model);
    }

    static boolean debuggable(Context c) {
        return (c.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    /** The build carries the hosted engine (HostedRun.engineFile): every build made with pull-xnuhost.sh's files, debug or release. */
    static boolean carried(Context c) {
        return HostedRun.engineFile(c).isFile();
    }

    /**
     * The home screen's panel and the Set up section: every build that carries the engine, debug or release (a phone that fails
     * the gate says why on the panel).
     */
    /** The GPU's family as the app tells it by its device node: "Adreno", "Mali" or "" (nothing the app knows). */
    static String gpuFamily() {
        return adreno() ? "Adreno" : new File("/dev/mali0").exists() ? "Mali" : "";
    }

    /** An Adreno GPU (Qualcomm's KGSL device). */
    static boolean adreno() {
        return new File("/dev/kgsl-3d0").exists();
    }

    /** This phone's memory in bytes. */
    static long ramBytes(Context c) {
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        c.getSystemService(android.app.ActivityManager.class).getMemoryInfo(mi);
        return mi.totalMem;
    }

    static boolean panelShown(Context c) {
        return carried(c);
    }

    /**
     * Why the mode is not offered on this phone (null: it is), in words for the screen, a line for each check that failed. Off
     * the main thread this runs the checks; on it, it gives the last answer (or says the check is still to come), so a screen
     * that asks on every poll cannot block.
     */
    static String problem(Context c) {
        return problem(c, HostedSystem.IOS27);
    }

    /** As above, in the words of @s. */
    static String problem(Context c, HostedSystem s) {
        if (!carried(c)) {
            return noEngine(s);
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            HostedGate.Facts f = last(s);
            return f == null ? "Checking this phone…" : HostedGate.decide(f, s).problem();
        }
        return check(c, s).problem();
    }

    /** The last check says iOS 27 will be drawn by the CPU only (HostedGate.Verdict.cpuDraw); false when there was no check yet. */
    static boolean cpuDraw() {
        return cpuDraw(HostedSystem.IOS27);
    }

    /** The same for @s (every system but macOS: HostedGate.MAC_CPU_DRAW). */
    static boolean cpuDraw(HostedSystem s) {
        HostedGate.Facts f = last(s);
        return f != null && HostedGate.decide(f, s).cpuDraw;
    }

    /** The last check says @s is drawn through the phone's Vulkan driver (HostedGate.Verdict.vulkanDraw); false when there was no check yet. */
    static boolean vulkanDraw(HostedSystem s) {
        HostedGate.Facts f = last(s);
        return f != null && HostedGate.decide(f, s).vulkanDraw;
    }

    /** Where the failure of the Vulkan way is kept (the shared file, HostedShared: it is the phone's, whichever system asks). */
    static final String VULKAN_FAILED_KEY = "vulkan-failed-key", VULKAN_FAILED_WHY = "vulkan-failed-why";

    /**
     * Why drawing through the phone's Vulkan driver failed at an earlier start, or null: kept for the app version, the engine and the
     * OS build it failed with (the selftest's key), so an update of any of them tries it again.
     */
    static String vulkanFailed(Context c) {
        SharedPreferences p = HostedShared.prefs(c);
        String why = p.getString(VULKAN_FAILED_WHY, null);
        return why != null && vulkanKey(c).equals(p.getString(VULKAN_FAILED_KEY, "")) ? why : null;
    }

    /** Keeps @why (a run's GPU process failed): from now on the checks say CPU drawing, until an update (see {@link #vulkanFailed}). */
    static void setVulkanFailed(Context c, String why) {
        HostedShared.prefs(c).edit().putString(VULKAN_FAILED_KEY, vulkanKey(c)).putString(VULKAN_FAILED_WHY, why).commit();
        HostedGate.Facts f = last;
        if (f != null) {
            f.vulkanFailed = why;              // what the panel shows before its next check says so already
        }
    }

    private static String vulkanKey(Context c) {
        File engine = HostedRun.engineFile(c);
        return HostedSelftest.cacheKey(appVersion(c), engine.isFile() ? engineSha(engine) : "", Build.FINGERPRINT, kernelRelease());
    }

    /** The highest Vulkan version the phone reports (PackageManager's FEATURE_VULKAN_HARDWARE_VERSION); 0 when it reports none. */
    static int vulkanVersion(Context c) {
        int best = 0;
        android.content.pm.FeatureInfo[] all = c.getPackageManager().getSystemAvailableFeatures();
        if (all != null) {
            for (android.content.pm.FeatureInfo fi : all) {
                if (fi != null && PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(fi.name)) {
                    best = Math.max(best, fi.version);
                }
            }
        }
        return best;
    }

    /**
     * Why the rooted mode cannot start @s on this phone, or null: it draws on the GPU only, and the check says this phone's GPU
     * cannot be used (CPU drawing is the mode without root). Blocking like {@link #check}.
     */
    static String rootedRefusal(Context c, HostedSystem s) {
        return carried(c) && check(c, s).gpuUnusable ? HostedGate.rootedRefusal(s) : null;
    }

    /** The visible caution of the last check (a phone that passes but was not tried), or null. */
    static String note() {
        return note(HostedSystem.IOS27);
    }

    static String note(HostedSystem s) {
        HostedGate.Facts f = last(s);
        return f == null ? null : HostedGate.decide(f, s).note;
    }

    /** Runs the checks (blocking) and remembers the answer. */
    static HostedGate.Verdict check(Context c) {
        return check(c, HostedSystem.IOS27);
    }

    /** As above, with the verdict in the words of @s. */
    static HostedGate.Verdict check(Context c, HostedSystem s) {
        if (!carried(c)) {
            HostedGate.Verdict v = new HostedGate.Verdict();
            v.reasons.add(noEngine(s));
            return v;
        }
        HostedGate.Facts f = facts(c, s);
        if (s == HostedSystem.DUO) {
            lastDuo = f;
        } else {
            last = f;
        }
        return HostedGate.decide(f, s);
    }

    /** What the phone shows, for HostedGate. The engine's self-check runs only when the CPU and Android could pass. */
    static HostedGate.Facts facts(Context c) {
        return facts(c, HostedSystem.IOS27);
    }

    /** The facts for {@code s}: iPhone Duo has its own dev-gate.txt, the others share iOS 27's. */
    static HostedGate.Facts facts(Context c, HostedSystem s) {
        HostedGate.Facts f = new HostedGate.Facts();
        f.abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
        f.sdk = Build.VERSION.SDK_INT;
        f.release = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE;
        f.gpu = adreno() ? HostedGate.GPU_ADRENO : new File("/dev/mali0").exists() ? HostedGate.GPU_MALI : HostedGate.GPU_OTHER;
        f.kernelRelease = kernelRelease();
        f.totalRamBytes = ramBytes(c);
        f.model = Build.MODEL == null ? "" : Build.MODEL;
        boolean dev = debuggable(c);
        File gate = new File(HostedRun.root(c, s == HostedSystem.DUO ? s : HostedSystem.IOS27), HostedGate.DEV_FILE);
        f.skip = dev ? HostedGate.skipsOf(gate) : new HashSet<>();
        f.devCpuDraw = dev && HostedGate.devNames(gate, HostedGate.DEV_CPU_DRAW);
        f.devVulkanDraw = dev && HostedGate.devNames(gate, HostedGate.DEV_VULKAN_DRAW);
        String runtime = HostedRun.runtimeJson(c);
        f.vulkanCarried = HostedRun.vulkanCarried(HostedRun.engineFile(c), runtime);
        f.vulkanMin = HostedRun.vulkanMin(runtime);
        f.vulkanVersion = vulkanVersion(c);
        f.vulkanFailed = vulkanFailed(c);
        if ("arm64-v8a".equals(f.abi) && f.sdk >= HostedGate.MIN_SDK) {
            f.selftest = selftest(c);
            // a CPU without PAC runs iOS 27 only with a code map made for this build's set and plug-in (HostedDepac)
            if (f.selftest != null && f.selftest.runsWithoutPac()) {
                f.depacMapProblem = HostedDepac.mismatchForSetup(c);
            }
        }
        return f;
    }

    /** uname's release ("6.6.30-android15-8-g..."); "" when it cannot be read. */
    static String kernelRelease() {
        try {
            String r = android.system.Os.uname().release;
            if (r != null && !r.isEmpty()) {
                return r;
            }
        } catch (RuntimeException e) {
            // fall through to the property
        }
        String p = System.getProperty("os.version");
        return p == null ? "" : p;
    }

    // -- the engine's self-check

    /** The engine's SHA-256, read once per file (size and time): the self-check's answer is kept for this engine. */
    private static synchronized String engineSha(File engine) {
        if (!engine.getPath().equals(shaPath) || engine.length() != shaSize || engine.lastModified() != shaTime || sha.isEmpty()) {
            String s = HostedRun.sha256(engine);
            sha = s == null ? "" : s;
            shaPath = engine.getPath();
            shaSize = engine.length();
            shaTime = engine.lastModified();
        }
        return sha;
    }

    private static String appVersion(Context c) {
        try {
            return String.valueOf(c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode());
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    /**
     * {@code libxnuhost.so --selftest} in a process of the app (what the service's run will be: the app's uid, its seccomp
     * filter), parsed. The answer is kept per app version and engine SHA-256 (like GpuCheck's pass) when the engine ran to its
     * verdict, whichever it was; a run that did not settle (timeout, a signal, no start) is not kept and is not repeated within a
     * minute. Null when the engine is not in this build. Blocking.
     */
    static synchronized HostedSelftest.Result selftest(Context c) {
        HostedSelftest.Result r = selftestRun(c);
        if (r != null && r.runsWithoutPac()) {
            r.depacMap = HostedDepac.fact(c);
        }
        return r;
    }

    private static HostedSelftest.Result selftestRun(Context c) {
        File engine = HostedRun.engineFile(c);
        if (!engine.isFile()) {
            return null;
        }
        String sha = engineSha(engine);
        // app version + engine + the OS build + the kernel: after an OS update (a new kernel, a changed seccomp policy) the answer
        // of the phone before it is no answer
        String key = HostedSelftest.cacheKey(appVersion(c), sha, Build.FINGERPRINT, kernelRelease());
        SharedPreferences p = HostedShared.prefs(c);
        if (!sha.isEmpty() && key.equals(p.getString(SELFTEST_KEY, ""))) {
            return HostedSelftest.parse(p.getString(SELFTEST_OUT, ""), p.getInt(SELFTEST_STATUS, -1), false);
        }
        if (memo != null && key.equals(memoKey) && SystemClock.elapsedRealtime() - memoAt < UNSETTLED_MS) {
            return memo;
        }
        File root = HostedRun.root(c);
        File log = new File(HostedRun.out(root), "selftest.log");
        log.getParentFile().mkdirs();
        long t0 = SystemClock.elapsedRealtime();
        int status = -1;
        boolean timedOut = false;
        int pid = Render.spawn(new String[] {engine.getPath(), "--selftest"}, HostedRun.environment(System.getenv(), c.getFilesDir()), log.getPath(),
                c.getFilesDir().getPath(), false);
        if (pid > 0) {
            long killedAt = 0;
            boolean ended = false;
            try {
                while (!ended) {
                    ended = !Render.alive(pid);
                    if (ended) {
                        break;
                    }
                    long now = SystemClock.elapsedRealtime();
                    if (!timedOut && now - t0 > SELFTEST_TIMEOUT_MS) {
                        timedOut = true;
                        killedAt = now;
                        Render.forceKill(pid);
                    } else if (timedOut && now - killedAt > 3000) {
                        break;
                    }
                    Thread.sleep(20);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            status = ended ? Render.endStatus(pid) : -1;
        }
        // only the lines the parser reads are kept (the verdict is the last line: a cut at the first N characters would lose it)
        String out = HostedSelftest.digest(readCapped(log));
        HostedSelftest.Result r = HostedSelftest.parse(out, status, timedOut);
        AppLog.note(c, "hosted: selftest: " + r.summary() + " (" + (SystemClock.elapsedRealtime() - t0) + " ms)");
        if (r.settled() && !sha.isEmpty()) {
            p.edit().putString(SELFTEST_KEY, key).putString(SELFTEST_OUT, out).putInt(SELFTEST_STATUS, status).apply();
        }
        memo = r;
        memoKey = key;
        memoAt = SystemClock.elapsedRealtime();
        return r;
    }

    /** The engine's output, all of it up to 4 MB (past that the first and the last 2 MB: the host line and the verdict). */
    private static String readCapped(File log) {
        final int cap = 4 << 20;
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(log, "r")) {
            long len = f.length();
            byte[] b;
            if (len <= cap) {
                b = new byte[(int) len];
                f.readFully(b);
            } else {
                b = new byte[cap];
                f.readFully(b, 0, cap / 2);
                f.seek(len - cap / 2);
                f.readFully(b, cap / 2, cap / 2);
            }
            return new String(b, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";      // an empty answer reads as "did not start"
        }
    }

    /**
     * Forgets what was kept of the engine's check and runs the checks again (blocking): the way out for a phone that was refused
     * (after an update the key changes by itself; this is for the rest, a toggled setting, a flaky first run).
     */
    static synchronized HostedGate.Verdict recheck(Context c) {
        return recheck(c, HostedSystem.IOS27);
    }

    static synchronized HostedGate.Verdict recheck(Context c, HostedSystem s) {
        HostedShared.prefs(c).edit().remove(SELFTEST_KEY).apply();
        memo = null;
        memoKey = "";
        return check(c, s);
    }
}
