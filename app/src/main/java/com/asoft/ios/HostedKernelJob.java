package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The kernel step's own work on the phone: the kernel collection (kernel.kc) and its chunk hash list, made by the setup's native
 * tool (NativeTool, "asoft-setup kernel") from Apple's kernelcache (the IPSW member the fetch step brought, still an IM4P) and the
 * kernel kit (HostedKit, the plan's "kernelKit"). What OneiOS's kernel/prelink/build.sh does with the hosted kernel and Apple's
 * kexts runs there as one job (tools/setup-native/src/kernel.rs, the port of setup/phone/jobs/hosted27-kernel.sh that ran in a
 * helper VM before 0.2.0): decode the IM4P, pair Apple's kernel with the hosted one, write the collection, audit every kext
 * import, hash it in 1 MiB chunks. No VM: the tool is one process of the app's own, and a stop ends it.
 *
 * Why this can be done here and the kernel of OneiOS's own build cannot: that kernel links Apple's corecrypto (a source
 * licence that forbids passing it on). The kit's kernel links a stand-in instead (a symbol and a 32-byte field); the
 * collection carries Apple's own com.apple.kec.corecrypto, which the kernel starts as the only crypto provider. The kit is
 * still never an asset of an APK: that was decided while OneiOS's hosted machine layer in xnu.macho had no licence file (it is MIT
 * since 2026-11-29), and the kit stays a download. The kit comes from import/ or the pinned download (HostedKit).
 *
 * The pure parts (the tool's arguments, the check of what the job hands back, the pins) are static and tested
 * without Android (HostedKernelJobTest); only run() needs the app. The job hands back, in kwork/: kernel.kc, kernel.kc.hashes,
 * kernel.kc.binds.summary (the audit's counts) and sums.txt (sha256sum of the three). The pins say what those bytes are.
 *
 * For a plan whose set has no kernel hash list (macOS, hostedmac-kernel.sh) the job hands back kernel.kc and sums.txt, and the hash list
 * and the audit line only when the plan's result pins them: the files are the plan's, not the iOS 27 three.
 */
final class HostedKernelJob {
    private HostedKernelJob() {}

    static final String STEP = HostedSetupCore.KERNEL;
    static final String JOB = "hosted27-kernel";

    /** The step id and the job's name of @plan's system ("hostedmac:kernel", "hostedmac-kernel"). */
    static String step(HostedSetupPlan plan) {
        return HostedSetupCore.step(plan, "kernel");
    }

    static String job(HostedSetupPlan plan) {
        return plan.system.id + "-kernel";
    }
    /** The folder the job works and answers in (the decoded kernelcache, the pairing maps and the collection: about 400 MB at most). */
    static final String KWORK = "kwork";
    static final String KERNEL = "kernel.kc", HASHES = "kernel.kc.hashes", SUMMARY = "kernel.kc.binds.summary", SUMS = "sums.txt";
    /** The script's exit codes that no second run can change (see HostedSeedJob). */
    static final int EXIT_NOT_SET_UP = HostedSeedJob.EXIT_NOT_SET_UP, EXIT_INPUT = HostedSeedJob.EXIT_INPUT;
    /** setup/kerneljob: the job's work folder and what it handed back, for the length of the step. */
    static File jobDir(File root) {
        return new File(root, "setup/kerneljob");
    }

    /** setup/kernelmade: the checked collection and its list, waiting to be taken into image/. */
    static File made(File root) {
        return new File(root, "setup/kernelmade");
    }

    // -- the step's progress windows (percent of the kernel step, in order, none overlapping): the kit 0-25 (HostedKit.kernel), the job 25-85,
    // -- unpacking its answer 86, checking it 87-89 (verifyOut), against the pins 90-94, taking it in 95-99, done 100

    static int pctJob(int p) {
        return 25 + p * 60 / 100;
    }

    static final int PCT_UNPACK = 86;

    static int pctVerify(int p) {
        return 87 + p * 2 / 100;
    }

    static int pctCheck(int p) {
        return 90 + p * 4 / 100;
    }

    static int pctTake(long done, long size) {
        return 95 + (int) Math.min(4, 5 * done / Math.max(1, size));
    }

    // -- the pure parts -------------------------------------------------------------------------------------

    /** What the job writes out for the host to read, as .job/out lists it. */
    static final String[] OUT = {KWORK + "/" + KERNEL, KWORK + "/" + HASHES, KWORK + "/" + SUMMARY, KWORK + "/" + SUMS};

    /** The files the job of @plan hands back, as paths under the job's folder: the kernel, the list and the audit when the plan pins them, sums.txt. */
    static List<String> out(HostedSetupPlan plan) throws IOException {
        HostedSetupPlan.KernelKit kk = plan.needKernelKit();
        List<String> out = new ArrayList<>();
        out.add(KWORK + "/" + KERNEL);
        if (kk.hashes != null) {
            out.add(KWORK + "/" + HASHES);
        }
        if (kk.summary != null) {
            out.add(KWORK + "/" + SUMMARY);
        }
        out.add(KWORK + "/" + SUMS);
        return out;
    }

    /** The kernel profile of @system's job, under the kernel kit (the watch and iOS 16 jobs run on iOS 27's profile, as their scripts did). */
    static String profile(HostedSetupPlan plan) {
        return "oneios/kernel/unixnu/profiles/os/" + (plan.system == HostedSystem.MACOS ? "macos-27.2.1-" : plan.system.duo() ? "ios-27.3-" : "ios-27.0.1-")
                + build(plan) + "/profile.toml";
    }

    /** The build the prelink works on: the plan's, or for watchOS and iOS 16 (linked against iOS 27.0.1's kernelcache) the kernel kit's. */
    static String build(HostedSetupPlan plan) {
        HostedSetupPlan.KernelKit kk = plan.kernelKit;
        return kk != null && kk.build != null ? kk.build : plan.build;
    }

    /** Our reviewed-records file under the kit's oneios/kernel/prelink. */
    static String reviewed(HostedSetupPlan plan) {
        return "reviewed-" + build(plan) + (plan.system == HostedSystem.MACOS ? "-vma2" : "-v54") + ".json";
    }

    /** The arguments of `asoft-setup kernel` for @plan: what the job script's placeholders and paths were. */
    static List<String> toolArgs(HostedSetupPlan plan, File kitDir, File kitSums, File kernelcache, File work) throws IOException {
        HostedSetupPlan.KernelKit kk = plan.needKernelKit();
        List<String> a = new ArrayList<>();
        a.add("kernel");
        a.add("--tag");
        a.add(plan.system.id);
        a.add("--build");
        a.add(build(plan));
        a.add("--kc-sha");
        a.add(kk.decodedSha256);
        a.add("--kit");
        a.add(kitDir.getPath());
        a.add("--kit-sums");
        a.add(kitSums.getPath());
        a.add("--im4p");
        a.add(kernelcache.getPath());
        a.add("--work");
        a.add(work.getPath());
        a.add("--profile");
        a.add(profile(plan));
        a.add("--reviewed");
        a.add(reviewed(plan));
        if (plan.system != HostedSystem.MACOS) {
            // the lead and user records of other agents that the iOS kits carry
            a.add("--reviewed-dirs");
            a.add("lead,user");
        }
        return a;
    }

    /**
     * What to tell the user about a failed job: the script's own line ("hosted27-fail STAGE: WHY") when it printed one, else
     * @fallback (the tool's last console lines). An input that is not what the pins say (exit 3) is said as that.
     */
    static String failureText(int rc, String failLine, String fallback) {
        return failureText(HostedSystem.IOS27, rc, failLine, fallback);
    }

    /** As above for @system's job: its lines start with "<id>-fail". */
    static String failureText(HostedSystem system, int rc, String failLine, String fallback) {
        if (failLine == null || failLine.isEmpty()) {
            return "the kernel job failed: " + fallback;
        }
        String head = system.id + "-fail ";
        String why = failLine.startsWith(head) ? failLine.substring(head.length()) : failLine;
        if (HostedSeedJob.kitDamaged(why)) {
            return HostedSeedJob.KIT_DAMAGED + " (" + why + ")";
        }
        if (rc == EXIT_INPUT) {
            return system.name + "'s files are not what this build expects (" + why + ")";
        }
        return "the kernel job failed (" + why + ")";
    }

    private static final Pattern SUM_LINE = Pattern.compile("^([0-9a-f]{64}) [ *](.+)$");

    private static IOException wrong(String why) {
        return new IOException("the kernel job's answer is not what it should be: " + why);
    }

    /** sums.txt's lines as path -> SHA-256; a line that is not "sha256  plain-path", or a path twice, is the answer being wrong. */
    static Map<String, String> parseSums(String text) throws IOException {
        Map<String, String> sums = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            Matcher m = SUM_LINE.matcher(line);
            if (!m.matches() || !HostedImage.safePath(m.group(2)) || sums.put(m.group(2), m.group(1)) != null) {
                throw wrong("a line of sums.txt is not \"sha256  path\" with a plain path, or names a path twice: " + line);
            }
        }
        return sums;
    }

    /** One file against its pin (size, SHA-256): null when it is that file, else the words. */
    private static String pinProblem(File f, HostedSetupPlan.KitFile pin, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        if (!f.isFile()) {
            return pin.path + " is missing";
        }
        if (f.length() != pin.size) {
            return pin.path + " is " + f.length() + " bytes, this build expects " + pin.size;
        }
        String got = sha(f, progress, cancelled);
        if (!got.equals(pin.sha256)) {
            return pin.path + " has SHA-256 " + got.substring(0, 16) + "..., this build expects " + pin.sha256.substring(0, 16) + "...";
        }
        return null;
    }

    private static String sha(File f, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        java.security.MessageDigest d;
        try {
            d = java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buf = new byte[1 << 20];
        long done = 0, total = Math.max(1, f.length());
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelled.getAsBoolean()) {
                    throw new IOException("stopped");
                }
                d.update(buf, 0, n);
                done += n;
                progress.accept((int) (100 * done / total));
            }
        }
        return HostedHashList.hex(d.digest());
    }

    /**
     * The collection and its list against the pins of the plan (the bytes this build was made for, reproduced on a PC). A file that
     * is not those bytes is not taken: another kernelcache, another kit or a damaged transfer would all show here.
     */
    static void checkPins(HostedSetupPlan plan, File kernel, File hashes, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        HostedSetupPlan.KernelKit kk = plan.needKernelKit();
        String why = pinProblem(kernel, kk.kernel, progress, cancelled);
        if (why == null && kk.hashes != null) {
            why = pinProblem(hashes, kk.hashes, p -> { }, cancelled);
        }
        if (why != null) {
            throw new IOException("the kernel made on this phone is not the one this build expects: " + why);
        }
    }

    /**
     * Checks what the job handed back (@dir holds the unpacked out tar, so @dir/kwork): the four files are there, sums.txt names
     * exactly the three and each has that SHA-256 in what was unpacked (the answer was not damaged on its way out), and the
     * collection, its list and the audit's counts are the pinned bytes. @progress gets 0-100 while the collection is hashed. Throws
     * an IOException that names the first thing wrong.
     */
    static void verifyOut(File dir, HostedSetupPlan plan, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        HostedSetupPlan.KernelKit kk = plan.needKernelKit();
        File kw = new File(dir, KWORK);
        if (!kw.isDirectory()) {
            throw wrong("it handed back no " + KWORK + " folder");
        }
        List<String> made = new ArrayList<>();
        for (String o : out(plan)) {
            made.add(o.substring(KWORK.length() + 1));
        }
        for (String n : made) {
            if (!new File(kw, n).isFile()) {
                throw wrong(n + " is missing");
            }
        }
        Map<String, String> sums = parseSums(new String(Files.readAllBytes(new File(kw, SUMS).toPath()), StandardCharsets.UTF_8));
        List<String> named = new ArrayList<>(sums.keySet());
        List<String> hashed = new ArrayList<>(made);
        hashed.remove(SUMS);
        if (named.size() != hashed.size() || !named.containsAll(hashed)) {
            throw wrong("sums.txt names " + named + ", not the " + (hashed.size() == 3 ? "three" : String.valueOf(hashed.size()))
                    + " files the job writes");
        }
        // the answer as it came out of the VM
        for (Map.Entry<String, String> e : sums.entrySet()) {
            String got = sha(new File(kw, e.getKey()), e.getKey().equals(KERNEL) ? progress : p -> { }, cancelled);
            if (!got.equals(e.getValue())) {
                throw wrong(e.getKey() + " has SHA-256 " + got.substring(0, 16) + "... where the job's sums.txt has " + e.getValue().substring(0, 16)
                        + "... (it was damaged on the way out of the job)");
            }
        }
        // and the bytes this build was made for: the sums have just said they are what the VM made, so the file's pin is a size check
        // and a comparison of the sums' own hashes
        if (kk.summary != null) {
            String sumPin = pinProblem(new File(kw, SUMMARY), kk.summary, p -> { }, cancelled);
            if (sumPin != null) {
                throw new IOException("the kernel job's audit is not the one this build expects: " + sumPin);
            }
        }
        String why = sumProblem(sums.get(KERNEL), new File(kw, KERNEL).length(), kk.kernel);
        if (why == null && kk.hashes != null) {
            why = sumProblem(sums.get(HASHES), new File(kw, HASHES).length(), kk.hashes);
        }
        if (why != null) {
            throw new IOException("the kernel made on this phone is not the one this build expects: " + why);
        }
    }

    private static String sumProblem(String sha, long size, HostedSetupPlan.KitFile pin) {
        if (size != pin.size) {
            return pin.path + " is " + size + " bytes, this build expects " + pin.size;
        }
        if (!sha.equals(pin.sha256)) {
            return pin.path + " has SHA-256 " + sha.substring(0, 16) + "..., this build expects " + pin.sha256.substring(0, 16) + "...";
        }
        return null;
    }

    /** Puts the checked collection and its list in @to (a rename: the out folder is on the same file system), where the step takes them from. */
    static void place(File dir, File to) throws IOException {
        File kw = new File(dir, KWORK);
        to.mkdirs();
        // (a job that made no hash list leaves none to place)
        if (new File(kw, HASHES).exists()) {
            Files.move(new File(kw, HASHES).toPath(), new File(to, HASHES).toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(new File(kw, KERNEL).toPath(), new File(to, KERNEL).toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    // -- the job --------------------------------------------------------------------------------------------

    /** What the Refetch of a missing kernelcache begins with (HostedUpdate turns it into plain words). */
    static final String NO_KERNELCACHE = "Apple's kernelcache is not there";

    /** The kernelcache's IM4P as the fetch step left it (inputs/<member>), or null when it is not there at its size. */
    static File kernelcache(File root, HostedSetupPlan plan) {
        HostedSetupPlan.Member m = plan.memberByRole("kernelcache");
        if (m == null) {
            return null;
        }
        File f = new File(HostedSetupCore.inputs(root), m.leaf());
        return f.isFile() && f.length() == m.bytes ? f : null;
    }

    /**
     * Runs the kernel job over the unpacked kernel kit in @kitDir and puts the checked kernel.kc and kernel.kc.hashes in @to.
     * A kernelcache that is not there (or not whole) any more clears the fetch before it and asks for a new run
     * (HostedSetupCore.Refetch). Everything the job takes is deleted again when the step ends, whatever way it ends.
     */
    static void run(Context c, HostedSetupCore.Env e, File kitDir, File to) throws IOException {
        HostedSetupPlan plan = e.plan;
        plan.needKernelKit();
        String step = step(plan), job = job(plan), life = plan.system.id;
        File im4p = kernelcache(e.root, plan);
        if (im4p == null) {
            for (String m : new String[] {HostedSetupCore.FETCH_MARK, HostedSetupCore.DECRYPT_MARK, HostedSetupCore.HASHES_MARK,
                    HostedSetupCore.VERIFY_MARK}) {
                e.clearDone.accept(m);
            }
            throw new HostedSetupCore.Refetch(NO_KERNELCACHE + " at its size any more: the earlier steps are run again");
        }
        File jd = jobDir(e.root);
        HostedSetupCore.deleteTree(jd);
        jd.mkdirs();
        File unpacked = new File(jd, "out");
        File work = new File(unpacked, KWORK);
        try {
            work.mkdirs();
            File sums = new File(jd, "kit.sums");
            Files.write(sums.toPath(), kitSums(plan.needKernelKit().kit).getBytes(StandardCharsets.UTF_8));
            String[] fail = {null};
            NativeTool.Listener l = new NativeTool.Listener() {
                @Override
                public void progress(int pct, String text) {
                    // the job's own 0-100 is the middle of the kernel step (the kit came before it, the taking-in comes after)
                    e.progress.step(step, pctJob(pct), text);
                }

                @Override
                public void line(String text) {
                    e.progress.log(text);
                    if (text.startsWith("ASOFT: " + life)) {
                        note(c, "setup-hosted: kernel job: " + text);
                        if (text.startsWith("ASOFT: " + life + "-fail")) {
                            fail[0] = text.substring("ASOFT: ".length());
                        }
                    }
                }
            };
            e.progress.step(step, pctJob(0), "Starting the kernel job");
            NativeTool.Result r = NativeTool.run(NativeTool.path(c), toolArgs(plan, kitDir, sums, im4p, work), jd, l, e.cancelled);
            if (r.rc != 0) {
                String tail = r.killed() ? "the phone ended it (its memory killer): " + String.join(" | ", r.tail) : String.join(" | ", r.tail);
                throw new IOException(failureText(plan.system, r.rc, fail[0], tail));
            }
            note(c, "setup-hosted: kernel job rc 0 in " + r.seconds + " s");
            e.progress.step(step, pctVerify(0), "Checking the kernel");
            verifyOut(unpacked, plan, p -> e.progress.step(step, pctVerify(p), "Checking the kernel"), e.cancelled);
            place(unpacked, to);
        } finally {
            // (on a failure too: the first runs of a new job are read from it)
            HostedSetupCore.deleteTree(jd);
        }
    }

    private static void note(Context c, String text) {
        if (c != null) {
            AppLog.note(c, text);
        }
    }

    /** sha256sum's lines for the kernel kit's files (path relative to the kit folder), which the job checks first. */
    static String kitSums(HostedSetupPlan.Kit kit) {
        return HostedSeedJob.kitSums(kit);
    }
}
