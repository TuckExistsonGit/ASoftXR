package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * The record of a setup that stopped on an error (CrashReport's "setup" kind): before 0.1.5 a failure left one
 * red line on the screen ("building the iOS disk failed (progress 2 unpacking the iOS images (7137 MB))") and
 * nothing a user could send. Now SetupService writes, at the failure: which system and step, the error, every
 * helper VM run of that step that failed (how QEMU ended, native or TCG, its RAM, the lowest memory the phone
 * had meanwhile, the ends of its console and of QEMU's stderr, which Helper read before the job folder went), a
 * setup boot's console and stderr when the step was a boot, the phone's memory, space, heat and battery, and the
 * run's app log. Not for a Cancel or a Pause.
 */
final class SetupRecord {
    private SetupRecord() {}

    /** What the screen calls step @step of PhoneSetupHosted ("hosted27:decrypt", "hostedmac:seed"), in the words of @system. */
    private static String labelHosted(HostedSystem system, String step) {
        for (String[] s : HostedSetupWords.steps(system, null)) {
            if ((system.id + ":" + s[0]).equals(step)) {
                return s[1];
            }
        }
        return step.isEmpty() ? "its start" : step;
    }

    /** The step's name for the screens. @target is "hosted27" or "hostedmac" (SetupService.State.target). */
    static String label(String target, String step) {
        HostedSystem h = SetupService.hostedTarget(target);
        return labelHosted(h != null ? h : HostedSystem.IOS27, step);
    }

    /** What the record calls the system a run of @target made: "iOS 27" or "macOS". */
    static String system(String target, String step) {
        HostedSystem h = SetupService.hostedTarget(target);
        return (h != null ? h : HostedSystem.IOS27).name;
    }

    /**
     * The header's "os" of a run of @target: 27, iOS 27's own version (also GuestOs.WATCH's: CrashReport reads a record's os
     * for guest records only (latestFor, pendingFor), and a setup record has the kind "setup").
     */
    static int osValue(String target, String step) {
        return 27;
    }

    /**
     * Writes the record of a setup that stopped at @step (@pct, @text: its last progress) with @error (what the
     * screen says) from @e; @logAt: where the run's lines start in the app's log; @stepSince: when the step
     * started (its helper runs since then are the ones that failed in it); @runSince: when the run started.
     * Returns the record's id, null when none could be written.
     */
    static String write(Context c, String target, String step, int pct, String text, Throwable e, String error, long logAt,
            long stepSince, long runSince) {
        try {
            return writeNow(c, target, step, pct, text, e, error, logAt, stepSince, runSince);
        } catch (RuntimeException x) {
            AppLog.note(c, "setup record not written: " + x);
            return null;
        }
    }

    private static String writeNow(Context c, String target, String step, int pct, String text, Throwable e, String error,
            long logAt, long stepSince, long runSince) {
        long now = System.currentTimeMillis();
        String system = system(target, step);
        String label = label(target, step);
        LinkedHashMap<String, String> h = new LinkedHashMap<>();
        h.put("os", String.valueOf(osValue(target, step)));
        h.put("guest", system);
        h.put("what", system + " setup stopped at " + label);
        h.put("cause", error == null ? String.valueOf(e) : error);
        h.put("crash", "yes");
        h.put("step", step + " (" + label + ")" + (pct >= 0 ? ", " + pct + " %" : "") + (text == null || text.isEmpty() ? "" : ": " + text));
        if (e != null && !String.valueOf(e.getMessage()).equals(error)) {
            h.put("error", e.toString());
        }
        List<Helper.Result> runs = Helper.failuresSince(stepSince);
        for (int i = 0; i < runs.size(); i++) {
            Helper.Result r = runs.get(i);
            h.put("helper " + (i + 1), String.format(Locale.ROOT, "%s job, %s: %s after %s; QEMU %s; lowest MemAvailable %s;"
                    + " QEMU's RSS up to %s", r.job, r.how(), r.failure(), CrashReport.duration(r.endedMs - r.startedMs),
                    CrashText.describeStatus(r.status), mb(r.lowestAvailKb), mb(r.peakRssKb)));
        }
        hostedFacts(c, h, SetupService.hostedTarget(target) != null ? SetupService.hostedTarget(target) : HostedSystem.IOS27);
        h.put("engine", NativeCpu.missing().isEmpty()
                ? "native EL0 possible" + (Helper.useNative(c) ? "" : " (turned off)") : "TCG only (the CPU lacks " + NativeCpu.missing() + ")");
        h.put("helper RAM", String.format(Locale.ROOT, "%d MiB for the setup's helper VM jobs (the phone has %.1f GB)",
                Helper.ramMiB(c, Helper.FLOOR_WORK_IN_RAM), Helper.phoneRam(c) / 1e9));
        h.put("app", CrashReport.appVersion(c));
        h.put("phone", CrashReport.phone());
        h.put("network", NetFacts.describe(c));
        h.put("memory", CrashReport.memInfo() + "; " + CrashReport.memory(c));
        h.put("free space", CrashReport.freeSpace(c));
        h.put("thermal", CrashReport.thermal(c));
        h.put("power", charging(c) ? "charging" : "on battery" + (SetupHost.lowBattery(c) ? ", low" : ""));
        h.put("setup ran", CrashReport.duration(now - runSince) + " (this step " + CrashReport.duration(now - stepSince) + ")");

        LinkedHashMap<String, List<String>> s = new LinkedHashMap<>();
        for (int i = 0; i < runs.size(); i++) {
            Helper.Result r = runs.get(i);
            String n = "helper run " + (i + 1) + " (" + r.how() + ")";
            s.put(n + ": console (serial.txt)", r.console);
            s.put(n + ": QEMU stderr", r.stderr);
            s.put(n + ": command line", Collections.singletonList(r.cmdline));
        }
        if (e != null && !(e instanceof java.io.IOException)) {
            s.put("java stack trace", stack(e));
        }
        s.put(CrashText.RUN_APPLOG, CrashReport.appLog(c, logAt, -1, 150));
        String id = CrashReport.write(c, CrashReport.SETUP, "setup", now, h, s, "last-setup-failure.txt", true);
        if (id != null) {
            AppLog.note(c, "setup record " + id + " (" + runs.size() + " failed helper runs)");
        }
        return id;
    }

    private static boolean charging(Context c) {
        android.content.Intent b = c.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        return b != null && b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    /** The hosted setup's own facts: the pinned build, which steps are done, the lowest free space of the run. */
    private static void hostedFacts(Context c, LinkedHashMap<String, String> h, HostedSystem system) {
        try {
            h.put("build", PhoneSetupHosted.plan(c, system).title());
        } catch (java.io.IOException | RuntimeException x) {
            h.put("build", "not read: " + x.getMessage());
        }
        StringBuilder done = new StringBuilder();
        for (String[] st : PhoneSetupHosted.STEPS) {
            done.append(done.length() == 0 ? "" : ", ").append(st[0]).append(PhoneSetupHosted.done(c, system, st[0]) ? " yes" : " no");
        }
        h.put("steps done", done.toString());
        if (PhoneSetupHosted.startFree > 0) {
            h.put("space this run", String.format(Locale.ROOT, "%.1f GB free at the start, %.1f at the lowest", PhoneSetupHosted.startFree / 1e9,
                    PhoneSetupHosted.lowestFree / 1e9));
        }
    }

    /** The record of an import (Set up's file from the PC) that failed with @error; @logAt as above. */
    static String writeImport(Context c, String error, Throwable e, long total, long logAt, long since) {
        try {
            long now = System.currentTimeMillis();
            LinkedHashMap<String, String> h = new LinkedHashMap<>();
            h.put("os", "0");
            h.put("guest", "Import");
            h.put("what", "The import of a bundle from the PC stopped");
            h.put("cause", error);
            h.put("crash", "yes");
            // (not the file's name: a user may have named it after themselves)
            h.put("file", total > 0 ? String.format(Locale.ROOT, "%.2f GB", total / 1e9) : "size unknown");
            if (e != null) {
                h.put("error", e.toString());
            }
            h.put("app", CrashReport.appVersion(c));
            h.put("phone", CrashReport.phone());
            h.put("memory", CrashReport.memInfo());
            h.put("free space", CrashReport.freeSpace(c));
            h.put("import ran", CrashReport.duration(now - since));
            LinkedHashMap<String, List<String>> s = new LinkedHashMap<>();
            if (e != null && !(e instanceof java.io.IOException)) {
                s.put("java stack trace", stack(e));
            }
            s.put(CrashText.RUN_APPLOG, CrashReport.appLog(c, logAt, -1, 150));
            return CrashReport.write(c, CrashReport.SETUP, "import", now, h, s, "last-setup-failure.txt", true);
        } catch (RuntimeException x) {
            AppLog.note(c, "import record not written: " + x);
            return null;
        }
    }

    private static String mb(long kb) {
        return kb < 0 ? "not read" : kb / 1024 + " MB";
    }

    /** @e's stack trace with its causes, as lines. */
    static List<String> stack(Throwable e) {
        java.io.StringWriter w = new java.io.StringWriter();
        e.printStackTrace(new java.io.PrintWriter(w));
        List<String> out = new ArrayList<>();
        for (String l : w.toString().split("\n")) {
            out.add(l.replace("\r", ""));
            if (out.size() >= 300) {
                out.add("…");
                break;
            }
        }
        return out;
    }
}
