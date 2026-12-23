package com.asoft.ios;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * iOS 27 for the hosted XNU mode (HostedService), made on this phone from Apple's servers: the image set
 * (HostedImage) in files/hosted27/image. The same pattern as PhoneSetup26: a table of steps, one marker file per
 * finished step (files/hosted27/setup/phone/STEP.done) so a run that stopped goes on at its step, and the work itself
 * in a class with no Android in it (HostedSetupCore) that a PC JVM can run too. What it fetches and pins is
 * assets/setup/hosted27.json (HostedSetupPlan).
 *
 *   fetch    the 13 members of Apple's iPhone18,2 27.0.1 IPSW (IpswFetch), their SHA-384 checked, the trust files, the
 *            AppOS image and the kernel inputs put in place
 *   decrypt  the two AEA images (OS, SystemOS) decrypted into os.img and systemos.img (Unpack), freeing the
 *            encrypted bytes as it goes
 *   hashes   the chunk hash lists of the three images (HostedHashList), their whole-file SHA-256 checked
 *   verify   every file made so far against the pins
 *   kit      OneiOS's text files and signed iOS binaries, as one tar from a release of this app's repository (HostedKit)
 *   seed     the Data seed and the overlay, made in the helper VM from os.img and the kit (HostedSeedJob)
 *   kernel   the kernel collection: a kernel built on a PC and brought in import/ (it wins), else made here from Apple's
 *            kernelcache and the kernel kit in the helper VM (HostedKernelJob), else the setup says what would bring one
 *            (HostedSetupCore.kernel)
 *   manifest manifest.json written from the pins and everything made, then the whole set checked (HostedManifest)
 *
 * The step table is what the screens, SetupService, the space check and the records read; nothing else lists steps.
 *
 * A finished set is not finished for good: a later build of the app may pin another kernel kit or another seed job. updateState
 * says whether the set on the phone is the one this build would make (HostedCurrency) and update() makes what is not, beside
 * the set, and puts it in place in one go (HostedUpdate), with no step marker touched: the set stays finished throughout, so a
 * Cancel or a failure of an update leaves it as it was. startRefusal is what both starts ask before iOS 27 runs.
 */
final class PhoneSetupHosted {
    private PhoneSetupHosted() {}

    /** The step ids' group, as in "hosted27:fetch" (PhoneSetup26's "ios26:fetch"). */
    static final String GROUP = "hosted27";

    /** The steps, in order, and what the screen calls them. */
    static final String[][] STEPS = {
            {"fetch", "iOS 27.0.1 from Apple, about 11.4 GB"},
            {"decrypt", "Decrypt the OS and SystemOS images"},
            {"hashes", "Chunk hashes of the three images"},
            {"verify", "Check every file against Apple's pins"},
            {"kit", "OneiOS's helper files, about 37 MB"},
            {"seed", "Make iOS's Data seed"},
            {"kernel", "Make iOS's kernel collection"},
            {"manifest", "Write the manifest and check the whole set"},
    };

    static File root(Context c) {
        return root(c, HostedSystem.IOS27);
    }

    /** files/hosted27 or files/hostedmac. */
    static File root(Context c, HostedSystem s) {
        return HostedRun.root(c, s);
    }

    static File work(Context c) {
        return work(c, HostedSystem.IOS27);
    }

    static File work(Context c, HostedSystem s) {
        return new File(root(c, s), "setup");
    }

    private static File mark(File work, String step) {
        return new File(work, "phone/" + step + ".done");
    }

    static boolean done(Context c, String step) {
        return done(c, HostedSystem.IOS27, step);
    }

    static boolean done(Context c, HostedSystem s, String step) {
        return mark(work(c, s), step).isFile();
    }

    private static void setDone(Context c, HostedSystem s, String step) throws IOException {
        File m = mark(work(c, s), step);
        m.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(m)) {
            o.write(String.valueOf(System.currentTimeMillis()).getBytes(StandardCharsets.US_ASCII));
        }
    }

    private static void clearDone(Context c, HostedSystem s, String step) {
        mark(work(c, s), step).delete();
    }

    /** Every step is done: the image set is made. */
    static boolean installed(Context c) {
        return installed(c, HostedSystem.IOS27);
    }

    static boolean installed(Context c, HostedSystem s) {
        return allDone(c, s) && HostedImage.dir(root(c, s)).isDirectory();
    }

    /** The first step that is not done (its id, "kernel"), or null when all are: what Resume would run next. */
    static String next(Context c) {
        return next(c, HostedSystem.IOS27);
    }

    static String next(Context c, HostedSystem sys) {
        // (the system's own table: only iOS 27's has a kit step)
        for (String[] s : HostedSetupWords.steps(sys, null)) {
            if (!done(c, sys, s[0])) {
                return s[0];
            }
        }
        return null;
    }

    private static boolean allDone(Context c, HostedSystem sys) {
        for (String[] s : HostedSetupWords.steps(sys, null)) {
            if (!done(c, sys, s[0])) {
                return false;
            }
        }
        return true;
    }

    /** A setup was begun here (its work folder or a marker is there) and has not finished: Set up offers Resume. */
    static boolean started(Context c) {
        return started(c, HostedSystem.IOS27);
    }

    static boolean started(Context c, HostedSystem s) {
        File w = work(c, s);
        return resumable(w.isDirectory(), allDone(c, s), w.isDirectory() && filesThere(c, s));
    }

    /**
     * Whether a setup is left to resume: its work folder is there, the steps are not all done, and the files it made are still
     * there. Markers alone (the set was deleted, the step files with it) are not a setup to resume: they are stale.
     */
    static boolean resumable(boolean workDir, boolean allDone, boolean filesThere) {
        return workDir && !allDone && filesThere;
    }

    /** Any file of a setup of @s is on the phone: what a Cancel would delete, bar the work folder's step markers. */
    static boolean filesThere(Context c, HostedSystem s) {
        File w = work(c, s);
        if (workHoldsMore(w)) {
            return true;
        }
        for (File f : own(c, s)) {
            if (!f.equals(w) && f.exists()) {
                return true;
            }
        }
        return false;
    }

    /** The work folder holds something besides the step markers (phone/STEP.done): the kit, a seed job, parts of a download. */
    static boolean workHoldsMore(File work) {
        File[] kids = work.listFiles();
        if (kids == null) {
            return false;
        }
        for (File k : kids) {
            if (!k.getName().equals("phone")) {
                return true;
            }
            File[] marks = k.listFiles();
            if (marks != null) {
                for (File m : marks) {
                    if (!m.getName().endsWith(".done")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * What a Cancel deletes: the work folder (the kit, the seed job, the markers), the kernel inputs and the files of the
     * set that these steps make (the plan's list, the seed, the overlay and the manifest, with the decrypt's .progress and
     * .part beside them). Not the whole image folder, and not the kernel: a kernel.kc the user brought or a set that was
     * copied in by hand sits there too, and the next Set up takes the kernel as it is. Not import/ either, which is the
     * user's own.
     */
    static List<File> own(Context c) {
        return own(c, HostedSystem.IOS27);
    }

    static List<File> own(Context c, HostedSystem system) {
        List<File> out = new ArrayList<>();
        File root = root(c, system);
        out.add(work(c, system));
        out.add(HostedSetupCore.inputs(root));
        File image = HostedRun.image(root);
        if (system.ios7()) {
            // (the tool's files are not pinned by the plan)
            out.addAll(HostedIos7.own(root));
        }
        for (String n : new String[] {"data.seed", HostedImage.MANIFEST}) {
            for (String suffix : new String[] {"", ".progress", ".part"}) {
                out.add(new File(image, n + suffix));
            }
        }
        out.add(new File(image, "overlay"));
        // what a kernel taken in half way leaves (the kernel itself stays)
        out.add(new File(image, HostedKernelImport.KERNEL + ".part"));
        out.add(new File(image, HostedKernelImport.HASHES + ".part"));
        try {
            for (HostedSetupPlan.FileSpec f : plan(c, system).files) {
                for (String suffix : new String[] {"", ".progress", ".part"}) {
                    out.add(new File(image, f.path + suffix));
                    if (f.hashes != null) {
                        out.add(new File(image, f.hashes.path + suffix));
                    }
                }
            }
        } catch (IOException e) {
            AppLog.note(c, "setup-hosted: cancel leaves the image's own files as they are (" + e.getMessage() + ")");
        }
        if (system.duo()) {
            for (File f : HostedDuoPlan.made(root)) {
                out.add(f);
                out.add(new File(f.getPath() + ".part"));
            }
        }
        return out;
    }

    /**
     * visionOS: a finished set that lost its GPU plug-in (HostedAddonVision.lost) is not finished: the manifest step's marker goes,
     * so that the panel offers Resume, which gets the plug-in again. Hashes the plug-in: not on the UI thread.
     */
    static void reopenIfPlugInLost(Context c, HostedSystem system) {
        if (!system.vision() || SetupService.busy() || !installed(c, system)) {
            return;
        }
        HostedSetupPlan plan = planOnce(c, system);
        if (HostedAddonVision.lost(HostedRun.image(root(c, system)), plan)) {
            clearDone(c, system, "manifest");
            AppLog.note(c, "setup-hosted: visionOS's GPU plug-in is not in its set as listed: Resume gets it again");
        }
    }

    /** A finished visionOS set whose setup was opened again (reopenIfPlugInLost): the manifest is there, its step is not done. */
    private static boolean reopened(Context c, HostedSystem system) {
        return system.vision() && done(c, system, "kernel") && !done(c, system, "manifest")
                && new File(HostedRun.image(root(c, system)), HostedImage.MANIFEST).isFile();
    }

    /** Cancel: what the setup fetched and made so far goes, the work folder with it. A finished set stays. */
    static void cancel(Context c) {
        cancel(c, HostedSystem.IOS27);
    }

    /**
     * As above for @system. macOS's set may also have come whole from a PC (no markers): that one is never touched by a Cancel. The
     * account that was written for the setup goes with it unless a seed was placed or a Data store is there (HostedMacAccount.cancel).
     */
    static void cancel(Context c, HostedSystem system) {
        if (installed(c, system) || reopened(c, system) || !system.ios27() && HostedImage.check(HostedRun.image(root(c, system)), system).ok) {
            return;
        }
        for (File f : own(c, system)) {
            FileTrees.deleteTree(f);
        }
        if (system.mac()) {
            HostedMacAccount.cancel(root(c, system));
        }
        if (system.ios7()) {
            // the app's copy of a picked IPSW goes too (1.5 GB); what else is in import/ is the user's
            for (String n : new String[] {HostedIos7.PICKED, HostedIos7.PICKED + ".part"}) {
                new File(HostedKernelImport.importDir(root(c, system)), n).delete();
            }
        }
    }

    /**
     * Remove: the whole set goes, the kernel with it, and the kernel files that were brought in but not taken yet (the user
     * confirmed it). The guest's Data store of earlier runs (run/) stays, and so does the record of the seed it was started
     * from (HostedStoreSeed): only the same seed takes the store again, and a set made after this one may have another, which
     * the next start asks about before iOS 27 erases the store.
     */
    static void remove(Context c) {
        remove(c, HostedSystem.IOS27);
    }

    /** As above for @system; macOS's also forgets the kernel this phone made, and its account goes unless a Data store needs it. */
    static void remove(Context c, HostedSystem system) {
        File root = root(c, system);
        FileTrees.deleteTree(work(c, system));
        FileTrees.deleteTree(HostedSetupCore.inputs(root));
        FileTrees.deleteTree(HostedRun.image(root));
        FileTrees.deleteTree(HostedKernelImport.importDir(root));
        FileTrees.deleteTree(HostedAddonVision.licences(root));
        HostedSetupCore.ownKernelFile(root).delete();
        if (!system.ios27()) {
            HostedSetupCore.madeKernelFile(root).delete();
            if (system.mac()) {
                HostedMacAccount.remove(root);
            }
            if (system.duo()) {
                // (cfg/ holds files beside the set; one the setup does not make stays)
                for (File f : HostedDuoPlan.made(root)) {
                    f.delete();
                }
            }
        }
        setUnfinished(system, null);
        waived.remove(system);
        // the set is gone: an old "setup stopped at ..." record of this system has nothing left to resume
        CrashReport.setupDone(c, system.name);
    }

    // -- a finished set and this build's pins -------------------------------------------------------------------

    /**
     * What the home panel and the two starts read about a finished set: whether it is the one this build would make
     * (HostedCurrency) and what an update would do about it (HostedUpdate.decide).
     */
    static final class UpdateState {
        /** Null for a set the setup did not finish here (none, a half-made one, one copied in by hand): not compared, not updated. */
        final HostedUpdate.Action action;
        /** This build's plan, for the words (null when it cannot be read). */
        final HostedSetupPlan plan;
        /** Why the last try of an update did not finish, in this run of the app; null when none failed or was cancelled. */
        final String unfinished;
        /** The user chose to start without the update that @action names. */
        final boolean waived;
        /**
         * The update would download the kernel kit: it makes the kernel again and this build does not carry the kit (kernelKitAsset), nor
         * has import/ a copy (localKernelKit). The words name the download only then.
         */
        final boolean fetches;
        /** The update would download Apple's kernelcache of this many bytes (HostedUpdate.inputFetchBytes); 0: inputs/ has it. */
        final long inputBytes;

        UpdateState(HostedUpdate.Action action, HostedSetupPlan plan, String unfinished, boolean waived) {
            this(action, plan, unfinished, waived, false);
        }

        UpdateState(HostedUpdate.Action action, HostedSetupPlan plan, String unfinished, boolean waived, boolean fetches) {
            this(action, plan, unfinished, waived, fetches, 0);
        }

        UpdateState(HostedUpdate.Action action, HostedSetupPlan plan, String unfinished, boolean waived, boolean fetches, long inputBytes) {
            this.inputBytes = inputBytes;
            this.action = action;
            this.plan = plan;
            this.unfinished = unfinished;
            this.waived = waived;
            this.fetches = fetches;
        }

        /** An update is to run before a start. */
        boolean needed() {
            return action != null && action.needed();
        }
    }

    /** Why the last update did not finish (a failure's words, or HostedUpdate.CANCELLED), per system; kept for this run of the app only. */
    private static final java.util.Map<HostedSystem, String> unfinished = new java.util.concurrent.ConcurrentHashMap<>();
    /** The finding (HostedUpdate.Action.key) the user chose to start without updating, per system, or none; this run of the app only. */
    private static final java.util.Map<HostedSystem, String> waived = new java.util.concurrent.ConcurrentHashMap<>();

    private static void setUnfinished(HostedSystem s, String why) {
        if (why == null) {
            unfinished.remove(s);
        } else {
            unfinished.put(s, why);
        }
    }

    /** The plan and the seed job's recipe do not change while the app runs: read once, per system. */
    private static final java.util.Map<HostedSystem, HostedSetupPlan> planOnce = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<HostedSystem, String> recipeOnce = new java.util.concurrent.ConcurrentHashMap<>();

    private static HostedSetupPlan planOnce(Context c, HostedSystem s) {
        HostedSetupPlan p = planOnce.get(s);
        if (p == null) {
            try {
                p = plan(c, s);
                planOnce.put(s, p);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
        return p;
    }

    /** The recipe of this build's seed job (HostedSeedJob.recipe), or null when the build's script or plan cannot be read. */
    private static String recipeNow(Context c, HostedSetupPlan plan) {
        String r = plan == null ? null : recipeOnce.get(plan.system);
        if (r == null && plan != null) {
            try (InputStream s = c.getAssets().open("setup/phone/jobs/" + HostedSeedJob.job(plan) + ".sh")) {
                r = HostedSeedJob.recipe(new String(Io.readAll(s), StandardCharsets.UTF_8).replace("\r\n", "\n"), plan);
                recipeOnce.put(plan.system, r);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
        return r;
    }

    /**
     * Finishes what a kill left of an update (HostedUpdate.settle), before the set is read. Not while a setup or an update
     * runs: that one settles for itself. Reads and renames a few files: not on the UI thread.
     */
    static void settle(Context c) {
        settle(c, HostedSystem.IOS27);
    }

    static void settle(Context c, HostedSystem system) {
        if (SetupService.busy()) {
            return;
        }
        try {
            String did = HostedUpdate.settle(root(c, system));
            if (did != null) {
                AppLog.note(c, "setup-hosted: " + did);
            }
        } catch (IOException | RuntimeException e) {
            AppLog.note(c, "setup-hosted: an interrupted update could not be finished: " + e);
        }
    }

    /**
     * The set against this build, and what an update would do. Settles first. It reads the set's manifest (10 KB) and two
     * one-line records: not on the UI thread.
     */
    static UpdateState updateState(Context c) {
        return updateState(c, HostedSystem.IOS27);
    }

    static UpdateState updateState(Context c, HostedSystem system) {
        settle(c, system);
        HostedSetupPlan plan = planOnce(c, system);
        if (!installed(c, system) && system.ios27()) {
            return new UpdateState(null, plan, null, false);
        }
        File root = root(c, system);
        HostedCurrency.SetFacts set = HostedCurrency.read(HostedRun.image(root));
        if (system.ios16() || system.watch() || system.ios7()) {
            // iOS 16's and the watch's rule is iOS 27's (HostedCurrency.kernel): a kernel that is not the pinned one and not the user's own (kernel.own)
            // is old, whoever made it (the phone, or a PC that put the set there). A folder with no readable set has nothing to update.
            if (plan == null || set.problem != null || set.kernel == null) {
                return new UpdateState(null, plan, null, false);
            }
        } else if (!system.ios27()) {
            // macOS's set, the iPhone Duo's and visionOS's may have come whole from a PC, whatever the step markers say: only a set whose kernel is the one this phone
            // made (kernel.made) is compared and updated
            if (plan == null || !HostedSetupHome.madeHere(HostedSetupCore.madeKernel(root), set)) {
                return new UpdateState(null, plan, null, false);
            }
        }
        if (system.ios7()) {
            // (its kernel, and the kit the rest of the set was made with)
            return updateState(c, root, plan, Ios7Update.decide(HostedRun.image(root), set, plan, HostedSetupCore.ownKernel(root)));
        }
        String madeRecipe = HostedSeedJob.madeRecipe(HostedSeedJob.keep(root));
        HostedCurrency.Result found = HostedCurrency.check(set, plan, HostedSetupCore.ownKernel(root),
                system.ios27() || system.ios16() || system.watch() ? null : HostedSetupCore.madeKernel(root), madeRecipe, recipeNow(c, plan));
        if (system.duo() || system.vision()) {
            String beside;
            try {
                beside = system.duo() ? plan.needDuo().problem(root) : HostedCurrency.placedProblem(set, plan);
            } catch (IOException e) {
                beside = "the files beside the kernel could not be read: " + e.getMessage();
            }
            found = HostedCurrency.beside(found, beside);
        }
        if ((system.ios16() || system.watch()) && madeRecipe == null) {
            // a set from a PC: its seed has no record to compare with, and the user's Data store is made from it; only the kernel is updated
            found = HostedCurrency.kernelOnly(found, "not compared: no record that this phone made the seed");
        }
        return updateState(c, root, plan, HostedUpdate.decide(found, plan, HostedData.exists(HostedRun.data(root)), system));
    }

    private static UpdateState updateState(Context c, File root, HostedSetupPlan plan, HostedUpdate.Action a) {
        HostedSystem system = a.system;
        String w = waived.get(system);
        boolean fetches = a.kernel && plan.kernelKit != null && !kernelKitCarried(c, plan) && localKernelKit(root, plan) == null;
        return new UpdateState(a, plan, a.needed() ? unfinished.get(system) : null, w != null && w.equals(a.key()), fetches,
                HostedUpdate.inputFetchBytes(root, plan, a));
    }

    /** Whether this build carries the kernel kit (kernelKitAsset), asked once per system: the assets do not change while the app runs. */
    private static final java.util.Map<HostedSystem, Boolean> kernelKitCarried = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean kernelKitCarried(Context c, HostedSetupPlan plan) {
        Boolean b = kernelKitCarried.get(plan.system);
        if (b == null) {
            b = kernelKitAsset(c, plan) != null;
            kernelKitCarried.put(plan.system, b);
        }
        return b;
    }

    /**
     * Why iOS 27 must not start from the set as it is, for both starts (HostedService, RootedJob); null when it may. A set
     * that needs its update does not start until it ran, unless the user chose to (waive), which the menu offers once a try
     * did not finish.
     */
    static String startRefusal(Context c) {
        UpdateState u = updateState(c);
        String no = HostedUpdate.startRefusal(u.action, u.waived);
        // the app's log says at every start what the set is, so that a report shows which kernel and seed ran
        AppLog.note(c, "hosted: the set against this version: " + (u.action == null ? "not compared (not made by Set up here)"
                : u.action.found.line() + (u.action.seedHeld ? "; the seed is held (a Data store is there)" : ""))
                + (no != null ? "; the start waits for the update" : u.needed() ? "; started without the update, by the user's choice" : ""));
        if (no != null) {
            return no;
        }
        // the Data store against the set's seed: the guest's kernel erases a store that was started from another one, so a start
        // that would is the user's to decide (HostedSeedAsk asks on the screens; an adb-driven start and a stale screen meet this)
        HostedStoreSeed.Finding f = HostedStoreSeed.check(root(c));
        AppLog.note(c, "hosted: the Data store against the set's seed: " + f.line());
        return f.passes() ? null : HostedStoreSeed.refusal(f);
    }

    /**
     * Why iOS 16 or the watch cannot use the phone's GPU from the set as it is, in words (the "update the kernel" line), or null: the set waits for
     * its kernel update. The Metal path needs this version's kernel (patch 0164 lifts the app's cover), so the start draws on the CPU
     * with the warning of CPU drawing until it is updated (HostedAddon16.draw); a waived update does not change that.
     */
    static String metalNeedsKernel(Context c, HostedSystem system) {
        UpdateState u = updateState(c, system);
        AppLog.note(c, "hosted: " + system.name + "'s set against this version: " + (u.action == null ? "not compared"
                : u.action.found.line()));
        return u.needed() ? c.getString(system.watch() ? R.string.watch_metal_needs_kernel : R.string.ios16_metal_needs_kernel, system.name,
                HostedUpdate.menuUpdate(system)) : null;
    }

    /**
     * As above for @system, for both starts. Every system has iOS 27's rule: a set whose kernel or seed is not this build's
     * (updateState) waits for its update unless the user chose to start without it; a macOS set that came from a PC is not compared.
     * iOS 16 and the watch started without the update draw on the CPU with its warning (metalNeedsKernel).
     */
    static String startRefusal(Context c, HostedSystem system) {
        if (system.ios27()) {
            return startRefusal(c);
        }
        if (system.mac() || hasPlan(c, system)) {
            UpdateState u = updateState(c, system);
            String no = HostedUpdate.startRefusal(u.action, u.waived);
            AppLog.note(c, "hosted: " + system.name + "'s set against this version: " + (u.action == null ? "not compared (not made by Set up here)"
                    : u.action.found.line()) + (no != null ? "; the start waits for the update" : u.needed() ? "; started without the update, by the user's choice" : ""));
            if (no != null) {
                return no;
            }
        }
        return HostedStoreSeed.startRefusal(root(c, system), system);
    }

    /** The user's "Start without the update" for what @u found: it holds until the set or the build is another, or the app is started anew. */
    static void waive(Context c, UpdateState u) {
        if (u != null && u.needed()) {
            waived.put(u.action.system, u.action.key());
            AppLog.note(c, "hosted: the user starts without the update: " + u.action.found.line());
        }
    }

    /** A Cancel of a running update: the set stays (HostedUpdate drops its stage), and the panel may offer the start without it. */
    static void updateCancelled(Context c) {
        updateCancelled(c, HostedSystem.IOS27);
    }

    static void updateCancelled(Context c, HostedSystem system) {
        setUnfinished(system, HostedUpdate.CANCELLED);
        settle(c, system);
    }

    /** Bytes the update needs free: the most any of its steps does (addGB and the margin) and Apple's kernelcache it would fetch; 0 when none is needed. */
    static long updateNeedBytes(Context c) {
        UpdateState u = updateState(c);
        return updateNeedBytes(u.action, u.inputBytes);
    }

    static long updateNeedBytes(Context c, HostedSystem system) {
        UpdateState u = updateState(c, system);
        return updateNeedBytes(u.action, u.inputBytes);
    }

    /** As updateNeedBytes(Action), plus @inputBytes the update downloads into inputs/ (HostedUpdate.inputFetchBytes, any size). */
    static long updateNeedBytes(HostedUpdate.Action a, long inputBytes) {
        long steps = updateNeedBytes(a);
        return steps == 0 ? 0 : steps + Math.max(0, inputBytes);
    }

    static long updateNeedBytes(HostedUpdate.Action a) {
        double most = 0;
        if (a != null) {
            for (String s : a.steps()) {
                most = Math.max(most, HostedSetupWords.addGB(a.system, null, s));
            }
        }
        return most == 0 ? 0 : (long) ((most + 1.5) * 1e9);
    }

    /** The update would go to the network: for the kernel kit, or for this build's helper kit when the seed is made again. */
    static boolean updateDownloadLeft(Context c) {
        return updateDownloadLeft(c, HostedSystem.IOS27);
    }

    static boolean updateDownloadLeft(Context c, HostedSystem system) {
        UpdateState u = updateState(c, system);
        if (!u.needed() || u.plan == null) {
            return false;
        }
        File root = root(c, system);
        HostedSetupPlan plan = u.plan;
        if (u.action.kernel && localKernelKit(root, plan) == null && kernelKitAsset(c, plan) == null
                && !new File(HostedKernelJob.made(root), HostedKernelImport.KERNEL).isFile()) {
            try {
                if (HostedKit.problem(HostedKit.kernelDir(root), plan.kernelKit.kit, null) != null) {
                    return true;
                }
            } catch (IOException e) {
                return true;
            }
        }
        if (u.action.kernel && plan.gpuAddon() != null && HostedAddonVision.localPackage(root, plan) == null && gpuAddonAsset(c, plan) == null) {
            return true;
        }
        if (u.inputBytes > 0) {
            return true;
        }
        if (u.action.seed && kitFetched(plan) && localKit(root, plan) == null && kitAsset(c, plan) == null) {
            try {
                return HostedKit.problem(HostedKit.dir(root), plan.needKit(), null) != null;
            } catch (IOException e) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs the update of a finished set (HostedUpdate.run): what is not this build's is made again beside the set and put in
     * place in one go. @cpus is the helper VM's. Nothing is asked of the step markers: the set stays finished throughout, so a
     * Cancel or a failure leaves it as it was.
     */
    static void update(Context c, int cpus, SetupProgress p, BooleanSupplier cancelled, IpswFetch[] current) throws IOException {
        update(c, HostedSystem.IOS27, cpus, p, cancelled, current);
    }

    static void update(Context c, HostedSystem system, int cpus, SetupProgress p, BooleanSupplier cancelled, IpswFetch[] current)
            throws IOException {
        try {
            String why = HostedDevice.problem(c, system);
            if (why != null) {
                throw new IOException(why);
            }
            File root = root(c, system);
            String did = HostedUpdate.settle(root);
            if (did != null) {
                AppLog.note(c, "setup-hosted: " + did);
            }
            if (system.ios27() && !installed(c, system)) {
                throw new IOException("iOS 27 is not set up on this phone: Set up makes it.");
            }
            HostedImage.Check whole = HostedImage.check(HostedRun.image(root), system);
            if (!whole.ok) {
                throw new IOException(HostedSetupText.notWhole(whole.problem));
            }
            HostedSetupPlan plan = plan(c, system);
            UpdateState u = updateState(c, system);
            HostedUpdate.Action a = u.action;
            AppLog.note(c, "setup-hosted: update: " + (a == null ? "nothing to compare" : a.found.line() + "; steps " + a.steps()
                    + (a.seedHeld ? "; the seed is held (a Data store is there)" : "")));
            if (a == null || !a.needed()) {
                setUnfinished(system, null);
                p.step(HostedSetupCore.step(plan, "manifest"), 100, HostedUpdate.done(system));
                return;
            }
            long need = updateNeedBytes(a, u.inputBytes), free = c.getFilesDir().getUsableSpace();
            if (free < need) {
                throw new IOException(OwnAnswer.noRoom(free, need));
            }
            // (no step marker is cleared: a step that finds a file gone says so and the update stops, the set as it was)
            HostedSetupCore.Env env = env(c, plan, cpus, p, cancelled, current, step -> { });
            env.seedJob = (e, toImage, toKeep) -> HostedSeedJob.run(c, e, cpus, toImage, toKeep);
            env.deviceJob = (e, to) -> HostedDuoSetup.run(e, HostedDuoSetup.reader(c), to);
            long t0 = System.currentTimeMillis();
            p.step(HostedSetupCore.step(plan, a.steps().get(0)), 0, "Updating " + system.name);
            HostedUpdate.run(env, a, () -> HostedData.exists(HostedRun.data(root)));
            setUnfinished(system, null);
            waived.remove(system);
            AppLog.note(c, String.format(Locale.ROOT, "setup-hosted: update done in %d s (%s), %.1f GB free",
                    (System.currentTimeMillis() - t0) / 1000, String.join(", ", a.steps()), c.getFilesDir().getUsableSpace() / 1e9));
        } catch (IOException e) {
            // (a stop is a Pause, a wait for the network or a Cancel: the service says which; a Cancel sets its own word)
            if (!"stopped".equals(e.getMessage())) {
                setUnfinished(system, e.getMessage());
            }
            throw e;
        }
    }

    // -- the plan -----------------------------------------------------------------------------------------

    static HostedSetupPlan plan(Context c) throws IOException {
        return plan(c, HostedSystem.IOS27);
    }

    /** The plan of @system (assets/setup/<HostedSystem.planFile>), which must be for that system. */
    static HostedSetupPlan plan(Context c, HostedSystem system) throws IOException {
        String name = planAsset(system);
        HostedSetupPlan plan;
        try (InputStream s = c.getAssets().open(name)) {
            plan = HostedSetupPlan.parse(new String(Io.readAll(s), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IOException("this build has no " + name + " (pull-setup.sh): " + e.getMessage());
        }
        if (plan.system != system) {
            throw new IOException(name + " is a plan for " + plan.system.name + ", not " + system.name);
        }
        return plan;
    }

    // -- space ------------------------------------------------------------------------------------------

    /**
     * GB (10^9) each step adds on top of what is there, at most. The fetch brings 11.37 GB (the two AEA files and
     * the AppOS image); the decrypt writes 16.5 GB of images while it frees the AEA bytes behind it, so it adds 5.2 GB
     * net (and peaks about 5 GB above the fetch's end for the OS image's own 10.4 GB while 4 GB of AEA bytes are still
     * there); the lists and the check are kilobytes. The kit is a 37 MB tar and its unpacked files. The seed job peaks with
     * its scratch disk (the copy of /private/var 1.2 GB, the seed 1.3 GB and the binaries: 2.6 GB, a sparse file), the out
     * disk (the seed as a tar, 1.3 GB) and then, once the scratch disk is deleted, the unpacked answer (1.3 GB): 5.5 GB at
     * most. The kernel: the kernel kit's 40 MB tar and the 40 MB of its unpacked files (the tar goes when it is unpacked), the job's
     * in.tar (the kit and the 23 MB kernelcache, 65 MB), its scratch disk (a sparse file, 0.4 GB used) and out tar (94 MB), then the
     * unpacked collection (94 MB), its taking in (94 MB again, the .part file): 0.6 GB at most. The manifest 10 KB.
     */
    static double addGB(String step) {
        switch (step) {
            case "fetch": return 11.4;
            case "decrypt": return 5.6;
            case "seed": return 5.5;
            case "kit": return 0.1;
            case "kernel": return 0.6;
            case "manifest": return 0.05;
            default: return 0.1;
        }
    }

    /** Bytes the next step needs free (its addGB and 1.5 GB of margin), for the screen and the check; 0 when all are done. */
    static long needBytes(Context c) {
        return needBytes(step -> done(c, step));
    }

    /**
     * As above for @system (macOS's: every step still to run, HostedSetupWords.needBytes), less what a download that was paused or broken
     * off has on the disk.
     */
    static long needBytes(Context c, HostedSystem system) {
        HostedSetupPlan plan = planOnce(c, system);
        long need = HostedSetupWords.needBytes(system, plan, step -> done(c, system, step));
        return lessOnDisk(c, system, plan, need, done(c, system, "fetch") ? done(c, system, "decrypt") ? "" : "decrypt" : "fetch");
    }

    /** @need, asked before @step, less what the steps up to the decrypted images have on the disk (HostedSetupWords.lessOnDisk, lessMade). */
    private static long lessOnDisk(Context c, HostedSystem system, HostedSetupPlan plan, long need, String step) {
        File root = root(c, system);
        if (!system.duo() || plan == null) {
            return "fetch".equals(step) ? HostedSetupWords.lessOnDisk(system, plan, need, fetchedBytes(root)) : need;
        }
        long images = 0;
        for (HostedSetupPlan.Member m : plan.members) {
            if (m.aea) {
                images += FileTrees.allocated(new File(HostedSetupCore.image(root), m.to));
            }
        }
        return HostedSetupWords.lessMade(plan, need, step, fetchedBytes(root), images);
    }

    /** The blocks the download's files hold (they are sparse until every chunk is in). */
    private static long fetchedBytes(File root) {
        long n = 0;
        File[] there = HostedSetupCore.ipsw(root).listFiles();
        for (File f : there == null ? new File[0] : there) {
            n += FileTrees.allocated(f);
        }
        return n;
    }

    /** As above for a given set of finished steps (the tests'). */
    static long needBytes(java.util.function.Predicate<String> done) {
        for (String[] s : STEPS) {
            if (!done.test(s[0])) {
                return (long) ((addGB(s[0]) + 1.5) * 1e9);
            }
        }
        return 0;
    }

    /**
     * The fetch, the kit step or the kernel step is not done yet and has to go to the network (a kit in import/ needs none, nor a
     * kernel brought there, nor one already in the image folder).
     */
    static boolean downloadLeft(Context c) {
        return downloadLeft(c, HostedSystem.IOS27);
    }

    static boolean downloadLeft(Context c, HostedSystem system) {
        try {
            HostedSetupPlan plan = plan(c, system);
            File root = root(c, system);
            // the fetch step not marked done is no download left by itself: with every member in place or downloaded and checked
            // (its .ok marker), the step only checks them and touches no network
            if (!done(c, system, "fetch") && membersLeft(root, plan)) {
                return true;
            }
            if (kitFetched(plan) && !done(c, system, "kit") && localKit(root, plan) == null && kitAsset(c, plan) == null) {
                return true;
            }
            if (!done(c, system, "kernel") && HostedAddonVision.downloadLeft(root, plan) && gpuAddonAsset(c, plan) == null) {
                return true;
            }
            return !done(c, system, "kernel") && kernelDownloadLeft(root, plan) && kernelKitAsset(c, plan) == null;
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * A member of the plan is neither in its place nor downloaded whole and checked (the size and the .ok marker IpswFetch leaves): the fetch step
     * would go to the network for it. Reads only file names and sizes, no hash: SetupService asks it every second while it waits for Wi-Fi.
     */
    static boolean membersLeft(File root, HostedSetupPlan plan) {
        for (HostedSetupPlan.Member m : plan.system.ios7() ? HostedIos7.wanted(root, plan) : plan.members) {
            File place = m.to != null ? new File(HostedSetupCore.image(root), m.to) : new File(HostedSetupCore.inputs(root), m.leaf());
            boolean inPlace;
            if (m.converted()) {
                // an image made from the member: whole at the pinned size and no conversion half way through it
                HostedSetupPlan.FileSpec spec = plan.file(m.to);
                inPlace = spec != null && place.isFile() && !new File(place.getPath() + ".progress").isFile() && place.length() == spec.size;
            } else {
                inPlace = place.isFile() && place.length() == m.bytes;
            }
            if (inPlace) {
                continue;
            }
            File got = new File(HostedSetupCore.ipsw(root), m.leaf());
            if (got.isFile() && got.length() == m.bytes
                    && IpswFetch.okFile(new IpswFetch.Item(m.name, got, IpswFetch.Kind.FILE, m.bytes)).isFile()) {
                continue;
            }
            return true;
        }
        return false;
    }

    /**
     * The kernel step would go to the network: the plan has a kernel kit, no kernel is in the image folder or in import/, and the kit's
     * tar is not in import/ either (a kernel made once leaves the kit folder, so the folder alone is no reason to stay offline).
     */
    static boolean kernelDownloadLeft(File root, HostedSetupPlan plan) {
        if (plan.kernelKit == null) {
            return false;
        }
        File brought = new File(HostedKernelImport.importDir(root), HostedKernelImport.KERNEL);
        return !new File(HostedRun.image(root), HostedKernelImport.KERNEL).isFile() && !brought.isFile() && localKernelKit(root, plan) == null
                && !HostedKit.kernelDir(root).isDirectory() && !new File(HostedKernelJob.made(root), HostedKernelImport.KERNEL).isFile();
    }

    /**
     * The kernel kit's tar when it is already on the phone: a file in import/ under the name the release gives it
     * (hosted27-kernel-kit-24A446.tar) is taken instead of the download, checked against the pins all the same (HostedKit). Null when
     * there is none.
     */
    static String localKernelKit(File root, HostedSetupPlan plan) {
        if (plan.kernelKit == null) {
            return null;
        }
        String url = plan.kernelKit.kit.url;
        File f = new File(HostedKernelImport.importDir(root), url.substring(url.lastIndexOf('/') + 1));
        return f.isFile() ? f.getPath() : null;
    }

    /** The plan's helper kit is one the setup gets (HostedSetupPlan.Kit.fetched); false also for a plan without one. */
    static boolean kitFetched(HostedSetupPlan plan) {
        return plan != null && plan.kit != null && plan.kit.fetched();
    }

    /**
     * The helper files' tar when it is already on the phone: a file in import/ under the name the release gives it
     * (hosted27-kit-24A446.tar) is taken instead of the download. Its size and SHA-256 are checked against the pins all the
     * same (HostedKit), so nothing unchecked gets in; it is how the kit gets here before it is published, or without a
     * network. Null when there is none.
     */
    static String localKit(File root, HostedSetupPlan plan) {
        try {
            String url = plan.needKit().url;
            if (url == null) {
                return null;
            }
            File f = new File(HostedKernelImport.importDir(root), url.substring(url.lastIndexOf('/') + 1));
            return f.isFile() ? f.getPath() : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The helper files' tar when this build carries it: the asset hosted/<the release's file name> (pull-hosted-kit.sh puts
     * it into a debug build's assets; a release downloads it). Checked against the pins like the download. Null when the build
     * has none.
     */
    static String kitAsset(Context c, HostedSetupPlan plan) {
        try {
            String url = plan.needKit().url;
            return url == null ? null : assetNamed(c, url);
        } catch (IOException e) {
            return null;
        }
    }

    /** The kernel kit's tar when this build carries it, as kitAsset: hosted/<the release's file name>. Null when it has none. */
    static String kernelKitAsset(Context c, HostedSetupPlan plan) {
        return plan.kernelKit == null ? null : assetNamed(c, plan.kernelKit.kit.url);
    }

    /** visionOS's plug-in package when this build carries it, as kitAsset; null when it has none or the plan has no plug-in. */
    static String gpuAddonAsset(Context c, HostedSetupPlan plan) {
        return plan.gpuAddon() == null ? null : assetNamed(c, plan.gpuAddon().pack.url);
    }

    /** hosted/<the last part of @url> when the build's assets have it, else null. */
    private static String assetNamed(Context c, String url) {
        String name = assetName(url);
        try (InputStream in = c.getAssets().open(name)) {
            return name;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The asset a kit of @url is carried as: hosted/<the last part of @url>, and for a .gz (a .tar.gz kit) that name with ".asset" after it,
     * because the build tools unpack an asset whose name ends in .gz and drop the .gz: the APK would hold the bare tar under another name,
     * which the pins (the .gz's size and SHA-256) refuse. pull-hosted-kit.sh copies the kit under the same name.
     */
    static String assetName(String url) {
        String base = url.substring(url.lastIndexOf('/') + 1);
        return "hosted/" + (base.endsWith(".gz") ? base + ".asset" : base);
    }

    /** The lowest free space seen since the run started, for the log's "peak" line. */
    static volatile long startFree = -1, lowestFree = -1;

    // -- the run ----------------------------------------------------------------------------------------

    /**
     * Runs the steps that are not done. @cpus is the helper VM's (the seed, the kernel). A Refetch from a step (a file it could not go on
     * from was dropped and the step that makes it cleared) goes back to the first step, once.
     */
    static void run(Context c, int cpus, SetupProgress p, BooleanSupplier cancelled, IpswFetch[] current) throws IOException {
        run(c, HostedSystem.IOS27, cpus, p, cancelled, current);
    }

    /**
     * As above for @system. macOS asks its questions first, and each of them changes nothing (HostedSetupStart.runRefusal): a whole set
     * is never started over; the account must be there (the form wrote it) or be refused; the kits must be published (HostedKit.preflight,
     * before the download); the room is the whole setup's.
     */
    static void run(Context c, HostedSystem system, int cpus, SetupProgress p, BooleanSupplier cancelled, IpswFetch[] current)
            throws IOException {
        String why = HostedDevice.problem(c, system);
        if (why != null) {
            throw new IOException(why);
        }
        if (!hasPlan(c, system)) {
            throw new IOException(HostedSetupWords.noSetup(system));
        }
        HostedSetupPlan plan = plan(c, system);
        File root = root(c, system);
        if (!system.ios27()) {
            // (the Mac's account is the user's; watchOS and iOS 16 have none)
            String no = HostedSetupStart.runRefusal(system, whole(root, system) && !done(c, system, "kernel"), !done(c, system, "seed"),
                    system.mac() ? HostedMacAccount.decide(root, plan) : null);
            if (no != null) {
                throw new IOException(no);
            }
            no = done(c, system, "seed") ? null : seedRefusal(root, plan);
            if (no != null) {
                throw new IOException(no);
            }
            if (!done(c, system, "fetch")) {
                HostedKit.preflight(env(c, plan, cpus, p, cancelled, current, step -> { }, true));
            }
        }
        if (system.ios7() && !done(c, system, "root") && !HostedIos7.rootFs(root).isFile() && !Ios7Key.there(root)) {
            // (before the download: without the key it would end half way)
            throw new IOException(Ios7Key.MISSING);
        }
        work(c, system).mkdirs();
        HostedSetupCore.Env env = env(c, plan, cpus, p, cancelled, current, step -> clearDone(c, system, step));
        startFree = c.getFilesDir().getUsableSpace();
        lowestFree = startFree;
        Thread sampler = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                lowestFree = Math.min(lowestFree, c.getFilesDir().getUsableSpace());
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "setup-hosted-space");
        sampler.setDaemon(true);
        sampler.start();
        try {
            boolean refetched = false;
            String[][] table = HostedSetupWords.steps(system, plan);
            for (int i = 0; i < table.length; i++) {
                String[] s = table[i];
                if (done(c, system, s[0])) {
                    continue;
                }
                p.between();
                if (cancelled.getAsBoolean()) {
                    throw new IOException("stopped");
                }
                long need = HostedSetupWords.needFrom(system, plan, i), free = c.getFilesDir().getUsableSpace();
                need = lessOnDisk(c, system, plan, need, s[0]);
                if (free < need) {
                    throw new IOException(OwnAnswer.noRoom(free, need));
                }
                long t0 = System.currentTimeMillis();
                p.step(HostedSetupCore.step(plan, s[0]), 0, s[1]);
                try {
                    step(c, env, s[0], cpus);
                } catch (HostedSetupCore.Refetch r) {
                    // the step dropped a file it could not go on from and cleared the steps before it: back to the first, once
                    if (refetched) {
                        throw r;
                    }
                    refetched = true;
                    AppLog.note(c, "setup-hosted: " + r.getMessage());
                    i = -1;
                    continue;
                }
                setDone(c, system, s[0]);
                AppLog.note(c, String.format(Locale.ROOT, "setup-hosted: %s done in %d s, %.1f GB free (lowest %.1f)", s[0],
                        (System.currentTimeMillis() - t0) / 1000, c.getFilesDir().getUsableSpace() / 1e9, lowestFree / 1e9));
            }
        } finally {
            sampler.interrupt();
            lowestFree = Math.min(lowestFree, c.getFilesDir().getUsableSpace());
        }
        AppLog.note(c, String.format(Locale.ROOT, "setup-hosted: peak use %.1f GB (%.1f GB free at the start, %.1f at the lowest)",
                (startFree - lowestFree) / 1e9, startFree / 1e9, lowestFree / 1e9));
    }

    /**
     * Why the seed this setup makes would not be put in place over the iPhone Duo's data that is on the phone (HostedSeedJob.resultRefusal),
     * asked before anything is fetched: the seed is the same on every phone, so the plan's pin answers it. Null: go on.
     */
    static String seedRefusal(File root, HostedSetupPlan plan) {
        HostedSetupPlan.Expect made = plan.system.duo() ? plan.seed.expectFor(plan.seed.roottweakArgs) : null;
        return made == null ? null : HostedSeedJob.resultRefusal(root, plan, made.seedSha256);
    }

    /** A whole image set is in @root's image folder. */
    private static boolean whole(File root, HostedSystem system) {
        return HostedImage.check(HostedRun.image(root), system).ok;
    }

    /** The asset the system's plan is read from (the one place that builds the name). */
    static String planAsset(HostedSystem system) {
        return "setup/" + system.planFile();
    }

    /** Whether Set up must ask for an account before it starts: only macOS has one to make, and only until its seed is made. */
    static boolean accountNeeded(HostedSystem system, boolean seedDone) {
        return system.mac() && !seedDone;
    }

    /** This build carries the system's plan (assets/setup/<HostedSystem.planFile>: hosted-watch.json for watchOS). */
    static boolean hasPlan(Context c, HostedSystem system) {
        try (InputStream s = c.getAssets().open(planAsset(system))) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * What the account form's Set up asks before it opens (HostedSetupStart.check): the phone's gate, the account decision, the kits and
     * the room, in that order, nothing changed. Reads files and may touch the network (a HEAD): not on the UI thread.
     */
    static HostedSetupStart.Outcome prestart(Context c, HostedSystem system) {
        if (!hasPlan(c, system)) {
            return new HostedSetupStart.Outcome(HostedSetupStart.Kind.STOP, HostedSetupWords.noSetup(system));
        }
        HostedSetupPlan plan;
        try {
            plan = plan(c, system);
        } catch (IOException e) {
            return new HostedSetupStart.Outcome(HostedSetupStart.Kind.STOP, String.valueOf(e.getMessage()));
        }
        File root = root(c, system);
        if (whole(root, system) && !done(c, system, "kernel")) {
            return new HostedSetupStart.Outcome(HostedSetupStart.Kind.STOP,
                    HostedSetupStart.runRefusal(system, true, false, null));
        }
        String no = done(c, system, "seed") ? null : seedRefusal(root, plan);
        if (no != null) {
            return new HostedSetupStart.Outcome(HostedSetupStart.Kind.STOP, no);
        }
        boolean fetched = done(c, system, "fetch");
        boolean accountNeeded = accountNeeded(system, done(c, system, "seed"));
        HostedSetupStart.Outcome o = HostedSetupStart.check(() -> HostedDevice.problem(c, system),
                () -> accountNeeded ? HostedMacAccount.decide(root, plan) : new HostedMacAccount.Decision(HostedMacAccount.Kind.KEPT, null, null),
                () -> {
                    if (!fetched) {
                        HostedKit.preflight(env(c, plan, 1, new SetupProgress() {
                            @Override
                            public void step(String step, int pct, String text) {
                            }

                            @Override
                            public void fetch(List<IpswFetch.Item> items, IpswFetch f) {
                            }

                            @Override
                            public void log(String line) {
                            }
                        }, () -> false, new IpswFetch[1], step -> { }, true));
                    }
                }, () -> c.getFilesDir().getUsableSpace(), () -> needBytes(c, system), system);
        return o;
    }

    /**
     * What the steps work with on this phone, for the setup and for an update alike: the folder, the plan, where the two kits
     * come from (a file in import/, the build's own copy, else the download), the kernel job and the hold for heat and battery.
     * @clearDone: what a step's "the step before me must run again" does to the markers (the setup forgets it; an update leaves
     * the finished set's markers alone).
     */
    private static HostedSetupCore.Env env(Context c, HostedSetupPlan plan, int cpus, SetupProgress p, BooleanSupplier cancelled,
            IpswFetch[] current, java.util.function.Consumer<String> clearDone) throws IOException {
        return env(c, plan, cpus, p, cancelled, current, clearDone, false);
    }

    /** @light: only where the kits come from (HostedKit.preflight asks no more): no key list is read and no folder is made. */
    private static HostedSetupCore.Env env(Context c, HostedSetupPlan plan, int cpus, SetupProgress p, BooleanSupplier cancelled,
            IpswFetch[] current, java.util.function.Consumer<String> clearDone, boolean light) throws IOException {
        HostedSetupCore.Env env = new HostedSetupCore.Env(root(c, plan.system), plan, p, cancelled, current, light ? null : keys(c, plan.system, p),
                Unpack::punchHole, clearDone, source(root(c, plan.system), plan));
        env.tool = (args, dir, l, stop) -> NativeTool.run(NativeTool.path(c), args, dir, l, stop);
        env.hold = () -> holdWhileHot(c, p, cancelled);
        env.kitUrl = localKit(env.root, plan);
        env.kernelKitUrl = localKernelKit(env.root, plan);
        if (plan.kernelKit != null) {
            env.kernelJob = (e, kitDir, to) -> HostedKernelJob.run(c, e, kitDir, to);
        }
        String asset = kitAsset(c, plan);
        if (asset != null) {
            env.kitStream = () -> c.getAssets().open(asset);
        }
        // (also when import/ holds a file under the kit's name: an older kit left there is refused by its pins, and the kit step
        // then goes on to this copy; without it a build that carried the kit went to the network for it and stopped at a 404)
        String kernelAsset = kernelKitAsset(c, plan);
        if (kernelAsset != null) {
            env.kernelKitStream = () -> c.getAssets().open(kernelAsset);
        }
        if (plan.gpuAddon() != null) {
            env.gpuAddonUrl = HostedAddonVision.localPackage(env.root, plan);
            String addonAsset = gpuAddonAsset(c, plan);
            if (addonAsset != null) {
                env.gpuAddonStream = () -> c.getAssets().open(addonAsset);
            }
        }
        return env;
    }

    /** Where the plan's members come from: Apple's address, or for iOS 7 an IPSW of the user's in import/ (HostedIos7.localIpsw). */
    private static String source(File root, HostedSetupPlan plan) {
        File local = plan.system.ios7() ? HostedIos7.localIpsw(root, plan) : null;
        return local != null ? local.getPath() : plan.url;
    }

    private static void step(Context c, HostedSetupCore.Env env, String step, int cpus) throws IOException {
        switch (step) {
            case "fetch":
                if (env.plan.system.ios7()) {
                    HostedIos7.fetch(env);
                } else {
                    HostedSetupCore.fetch(env);
                }
                break;
            case "root": HostedIos7.root(env); break;
            case "image": HostedIos7.image(env); break;
            case "decrypt": HostedSetupCore.decrypt(env); break;
            case "hashes": HostedSetupCore.hashes(env); break;
            case "verify": HostedSetupCore.verify(env); break;
            case "kit": HostedKit.run(env); break;
            case "seed": HostedSeedJob.run(c, env, cpus); break;
            case HostedDuoSetup.MARK: HostedDuoSetup.run(env, HostedDuoSetup.reader(c)); break;
            case "kernel": HostedSetupCore.kernel(env); break;
            case "manifest":
                if (env.plan.system.ios7()) {
                    HostedIos7.manifest(env);
                } else {
                    HostedSetupCore.manifest(env);
                }
                break;
            default: throw new IOException("no step " + step);
        }
    }

    /** The rule for the decrypt and the hashing: hold at severe heat or a low battery off the charger, with no time limit (HoldRule). */
    private static final HoldRule gate = new HoldRule(false);

    /**
     * Waits between pieces of work (a decrypt's clusters, the hashing's reports) while the phone is too hot or its battery
     * too low, and says why on the screens and the notification, as the iOS 26 setup's decrypt does.
     */
    private static void holdWhileHot(Context c, SetupProgress p, BooleanSupplier cancelled) {
        HoldRule.waitOut(() -> gate.decide(SetupHost.holdThermal(c), SetupHost.lowBattery(c), android.os.SystemClock.elapsedRealtime()),
                cancelled, ms -> {
                    try {
                        Thread.sleep(ms);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }, android.os.SystemClock::elapsedRealtime, new HoldRule.Listener() {
                    @Override
                    public void held(HoldRule.Hold h) {
                        AppLog.note(c, "setup-hosted: waits: " + h.log());
                        p.hold(h.note());
                    }

                    @Override
                    public void over(long heldMs) {
                        p.hold(null);
                        AppLog.note(c, "setup-hosted: goes on after " + heldMs / 1000 + " s held");
                    }
                });
    }

    /** Apple's key service first, then the key list the iOS 26 setup pins too (asoft-setup.json shared.files.fcsKeys). */
    private static Unpack.KeySource keys(Context c, HostedSystem system, SetupProgress p) throws IOException {
        JSONObject f;
        try {
            f = SetupHost.manifest(c).getJSONObject("shared").getJSONObject("files").getJSONObject("fcsKeys");
        } catch (JSONException e) {
            throw new IOException("asoft-setup.json: shared.files.fcsKeys");
        }
        File cache = new File(work(c, system), "keys");
        cache.mkdirs();
        return Unpack.keySource(cache, f.optString("url"), f.optString("sha256"), p::log);
    }
}
