package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The seed step of the hosted setup: the Data seed (data.seed) and the overlay/ files of the image set, made in the helper
 * VM from the OS image (os.img, read-only) and the kit (HostedKit). What OneiOS's build.sh does between "the images are
 * ready" and "the manifest" runs there as one job, setup/phone/jobs/hosted27-seed.sh: copy /private/var out of an
 * apfs-fuse mount, run OneiOS's image-hook (roottweak) on the copy, give the copy our device name ("ASoftware iPhone":
 * configd's preferences.plist, the one file of the seed that is ours), pack the copy as a deterministic tar. This class
 * builds the job's in.tar (the script with its placeholders filled from the plan's seed block, the kit's files), runs it
 * the way PhoneSetup26.runJob runs the iOS 26 jobs (native engine first, once more under TCG for a failure that may be the
 * engine's), unpacks what it hands back, checks that against the job's own sums.txt and places it in image/.
 *
 * The pure parts (placeholders, the in.tar's files, the check of the output, the placement) are static and tested without
 * Android (HostedSeedJobTest); only run() needs the app. What the job hands back, in seedwork/: data.seed, seed.json (the
 * seed's report: format, root, entries, added, changed), hook-info.json (the hook's own, which becomes tweaks.info of the
 * manifest), sums.txt (sha256sum of data.seed and every overlay file) and overlay/ (a folder).
 *
 * macOS's seed job (hostedmac-seed.sh, from a plan whose system is macOS) is the same job with the Mac's own parts: it copies
 * /private/var out of the Templates/Data of os.img, makes the account of the setup skip (the plan's user and password) and packs
 * it. It hands back data.seed, seed.json and sums.txt, no hook-info.json and no overlay; seed.json must say what the plan's
 * counts the plan pins for the account (seed.counts: with or without the automatic login). The account is the user's
 * (HostedMacAccount): account.json goes into in.tar beside run.sh and nothing of it is a placeholder, a log line or an exception text.
 * Its lines start with "hostedmac-fail". A Mac's Data store is never replaced by a seed that is not the one the store was started
 * from (resultRefusal), and account.seed is written after the seed is placed.
 */
final class HostedSeedJob {
    private HostedSeedJob() {}

    static final String STEP = "hosted27:seed";
    static final String JOB = "hosted27-seed";

    /** The step id and the job's name of @plan's system ("hostedmac:seed", "hostedmac-seed"). */
    static String step(HostedSetupPlan plan) {
        return HostedSetupCore.step(plan, "seed");
    }

    static String job(HostedSetupPlan plan) {
        return plan.system.id + "-seed";
    }
    /** The folder the job works and answers in (a scratch folder on its own disk: the copy and the seed are too big for RAM). */
    static final String SEEDWORK = "seedwork";
    /** The script's exit codes that no second run can change: its input is not what the pins say (3) or the job is not set up right (2). */
    static final int EXIT_NOT_SET_UP = 2, EXIT_INPUT = 3;
    /** The scratch disk (the copy 1.2 GB + the seed 1.3 GB + the binaries) and the answer disk (the seed 1.3 GB, a tar). */
    static final long SCRATCH_BYTES = 8L << 30, OUT_BYTES = 2L << 30;

    /** setup/seed/: seed.json and hook-info.json, kept for the manifest step. */
    static File keep(File root) {
        return new File(root, "setup/seed");
    }

    private static File jobDir(File root) {
        return new File(root, "setup/seedjob");
    }

    /** The file beside the job's reports that keeps the recipe the seed was made by (setup/seed/recipe). */
    static final String RECIPE = "recipe";

    /**
     * What the seed job is made of, as one SHA-256: its script with the placeholders filled from the plan, the kit's files
     * (kit.sums) and the OS image it reads (the pin of os.img). The same recipe gives the same job, so a set whose seed was
     * made by this recipe is this build's, whatever came out of the helper VM (HostedCurrency); a build that changes the
     * script, a constant, the kit or the image has another one. The prelude is not in it: every job of the app starts with
     * it, and a change made there for another system must not make every iOS 27 seed look old.
     *
     * Since 0.2.0 the jobs run in the setup's native tool (tools/setup-native), not in a helper VM, but the recipe is still computed
     * from the text of the old job script. That is deliberate: the native job is proven byte-identical to the script's output for the
     * same inputs (data.seed, overlay files, kernel.kc; see notes in the native-setup branch), so a set made by the VM job is as
     * current as one made natively, and a different recipe would mark every existing set out of date (an update, and for a set with
     * data a new seed erases the Data store). The scripts stay in setup/phone/jobs as the recipe's definition and the reference for
     * the proofs; they are not run. A change to what the native job produces must change the script text (or the recipe's
     * header line) so that this hash changes with it.
     */
    static String recipe(String script, HostedSetupPlan plan) throws IOException {
        HostedSetupPlan.Kit kit = plan.needKit();
        String text = "asoft " + plan.system.id + " seed recipe 1\n" + fill(script, vars(plan)) + "\n-- kit\n" + kitSums(kit) + "-- os\n"
                + plan.file("os.img").sha256 + "\n" + (!plan.system.ios16() ? "" : plan.file("systemos.img").sha256 + "\n");
        try {
            return HostedHashList.hex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** The recipe the set's seed was made by, as the job that made it recorded it in @keep; null when there is no record. */
    static String madeRecipe(File keep) {
        File f = new File(keep, RECIPE);
        try {
            if (!f.isFile() || f.length() > 200) {
                return null;
            }
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim();
            return s.matches("[0-9a-f]{64}") ? s : null;
        } catch (IOException e) {
            return null;
        }
    }

    // -- the pure parts -------------------------------------------------------------------------------------

    /** The job script's placeholders ({BUILD} ...) and what the plan fills them with. */
    static Map<String, String> vars(HostedSetupPlan plan) throws IOException {
        HostedSetupPlan.Seed seed = plan.needSeed();
        Map<String, String> v = new LinkedHashMap<>();
        v.put("BUILD", plan.build);
        v.put("EPOCH", String.valueOf(seed.epoch));
        if (plan.system.own()) {
            // watchOS and iOS 16: the hook's constants (scale, the commit and the dirty flag the reference manifest names)
            v.put("VERSION", plan.version);
            v.put("SCALE", String.valueOf(seed.scale));
            v.put("ENTRIES", String.valueOf(seed.entries));
            v.put("COMMIT", plan.needManifest().commit);
            v.put("DIRTY", String.valueOf(plan.needManifest().dirty));
            return v;
        }
        if (!plan.system.ios27()) {
            // (no UI scale, no SpringBoard keys, no hook's commit; the account is a file of the job's, never a placeholder)
            v.put("ENTRIES", String.valueOf(seed.entries));
            v.put("PLAIN_SHA256", seed.plainSha256);
            return v;
        }
        v.put("SCALE", String.valueOf(seed.scale));
        v.put("ROOTTWEAK_ARGS", seed.roottweakArgs);
        v.put("ENTRIES", String.valueOf(seed.entries));
        v.put("COMMIT", plan.needManifest().commit);
        return v;
    }

    /** @text with every {KEY} of @v replaced (a plain replace, as PhoneSetup26.fill does). */
    static String fill(String text, Map<String, String> v) {
        for (Map.Entry<String, String> e : v.entrySet()) {
            text = text.replace("{" + e.getKey() + "}", e.getValue());
        }
        return text;
    }

    /** sha256sum's lines for the kit's files (path relative to the kit folder), which the job checks when the file is there. */
    static String kitSums(HostedSetupPlan.Kit kit) {
        StringBuilder b = new StringBuilder();
        for (HostedSetupPlan.KitFile f : kit.files) {
            b.append(f.sha256).append("  ").append(f.path).append('\n');
        }
        return b.toString();
    }

    /** What the job writes out for the host to read, as .job/out lists it. */
    static final String[] OUT = {SEEDWORK + "/data.seed", SEEDWORK + "/seed.json", SEEDWORK + "/hook-info.json", SEEDWORK + "/sums.txt",
            SEEDWORK + "/overlay"};
    /** The same for a system whose seed has no hook and no overlay (macOS). */
    static final String[] OUT_PLAIN = {SEEDWORK + "/data.seed", SEEDWORK + "/seed.json", SEEDWORK + "/sums.txt"};

    /** The same for watchOS and iOS 16: the hook's report and overlay, and identity.adt, which the job makes of the device tree. */
    static final String[] OUT_GUEST = {SEEDWORK + "/data.seed", SEEDWORK + "/seed.json", SEEDWORK + "/hook-info.json", SEEDWORK + "/sums.txt",
            SEEDWORK + "/identity.adt", SEEDWORK + "/overlay"};
    /** Where the device tree's payload is in the job's in.tar (watchOS, iOS 16). */
    static final String DEVICETREE = "inputs/devicetree.bin";

    static String[] out(HostedSetupPlan plan) {
        return plan.system.own() ? OUT_GUEST : plan.system.ios27() ? OUT : OUT_PLAIN;
    }

    /**
     * The files of the job's in.tar, in the order they are written (TarIo.write, ustar: names of at most 100 bytes): the
     * job's control files, run.sh (the prelude, then the script with its placeholders filled), kit.sums and the kit's
     * files under kit/. None of the iOS 26 setup's steps or scripts: the job needs none of them.
     */
    static Map<String, Object> inFiles(String prelude, String script, HostedSetupPlan plan, File kitDir) throws IOException {
        return inFiles(prelude, script, plan, kitDir, null);
    }

    /** As above with the Mac's account (account.json beside run.sh); null for iOS 27. */
    static Map<String, Object> inFiles(String prelude, String script, HostedSetupPlan plan, File kitDir, HostedMacAccount account)
            throws IOException {
        return inFiles(prelude, script, plan, kitDir, account, null);
    }

    /** As above with the device tree's payload (inputs/devicetree.bin) for watchOS and iOS 16, whose job makes identity.adt of it. */
    static Map<String, Object> inFiles(String prelude, String script, HostedSetupPlan plan, File kitDir, HostedMacAccount account,
            File deviceTree) throws IOException {
        HostedSetupPlan.Kit kit = plan.needKit();
        Map<String, String> v = vars(plan);
        Map<String, Object> files = new LinkedHashMap<>();
        files.put(".job/run", "run.sh\n");
        files.put(".job/disks", plan.system.ios16() ? "d0 os.img\nd1 systemos.img\n" : "d0 os.img\n");
        StringBuilder out = new StringBuilder();
        for (String o : out(plan)) {
            out.append(o).append('\n');
        }
        files.put(".job/out", out.toString());
        files.put(".job/scratch", SEEDWORK + "\n");
        files.put("run.sh", "export ASOFT_S=scripts\n" + prelude + "\n" + fill(script, v));
        if (account != null) {
            files.put("account.json", account.toJson());
        }
        if (plan.system.own()) {
            if (deviceTree == null) {
                throw new IOException("the " + plan.system.name + " seed job needs the device tree's payload");
            }
            files.put(DEVICETREE, deviceTree);
        }
        files.put("kit.sums", kitSums(kit));
        for (HostedSetupPlan.KitFile f : kit.files) {
            files.put("kit/" + f.path, new File(kitDir, f.path));
        }
        return files;
    }

    /** Whether a failure of the job is worth the one retry under TCG: not when the script says its input is wrong or it is not set up right. */
    static boolean retryable(int rc) {
        return rc != EXIT_NOT_SET_UP && rc != EXIT_INPUT;
    }

    /**
     * What to tell the user about a failed job: the script's own line ("hosted27-fail STAGE: WHY") when it printed one,
     * else @fallback (Helper.Result.failure). An input that is not what the pins say (exit 3) is said as that.
     */
    static String failureText(int rc, String failLine, String fallback) {
        return failureText(HostedSystem.IOS27, rc, failLine, fallback);
    }

    /** As above for @system's job: its lines start with "<id>-fail" and its files are named after it. */
    static String failureText(HostedSystem system, int rc, String failLine, String fallback) {
        if (failLine == null || failLine.isEmpty()) {
            return "the helper VM's seed job failed: " + fallback;
        }
        String head = system.id + "-fail ";
        String why = failLine.startsWith(head) ? failLine.substring(head.length()) : failLine;
        if (kitDamaged(why)) {
            return KIT_DAMAGED + " (" + why + ")";
        }
        if (rc == EXIT_INPUT) {
            return system.name + "'s files are not what this build expects (" + why + ")";
        }
        return "the helper VM's seed job failed (" + why + ")";
    }

    /**
     * What the job says when a kit file is not what kit.sums lists: the kit was pinned and checked on the phone before the job was
     * given it, so this is a file damaged on the way into the helper VM, not Apple's files being other than expected (exit 3 would read so).
     */
    static final String KIT_DAMAGED = "a helper file was damaged on its way into the helper VM; tap Resume to try again";

    /** Whether the script's failure text @why is the kit.sums check. */
    static boolean kitDamaged(String why) {
        return why != null && why.contains("kit.sums");
    }

    private static final Pattern SUM_LINE = Pattern.compile("^([0-9a-f]{64}) [ *](.+)$");

    private static String sha256(File f, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        MessageDigest d;
        try {
            d = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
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

    private static void files(File base, File dir, List<String> out) {
        File[] all = dir.listFiles();
        if (all == null) {
            return;
        }
        Arrays.sort(all);
        for (File f : all) {
            if (f.isDirectory()) {
                files(base, f, out);
            } else {
                out.add(base.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/'));
            }
        }
    }

    private static IOException wrong(String why) {
        return new IOException("the seed job's answer is not what it should be: " + why);
    }

    /** One of the job's JSON reports as a map; a file that is not one is the job's answer being wrong. */
    private static Map<String, Object> report(File f) throws IOException {
        try {
            return HostedSetupCore.readObject(f);
        } catch (IOException e) {
            throw wrong(e.getMessage());
        }
    }

    /**
     * Checks what the job handed back (@dir holds the unpacked out tar, so @dir/seedwork): the files are there, seed.json
     * and hook-info.json say what the plan expects, and every file named in sums.txt has that SHA-256 in what was unpacked,
     * overlay/ having no file that sums.txt does not name. @progress gets 0-100 while data.seed is hashed. Throws an
     * IOException that names the first thing wrong; returns what was checked (for compareWithReference).
     */
    static Answer verifyOut(File dir, HostedSetupPlan plan, IntConsumer progress, BooleanSupplier cancelled) throws IOException {
        return verifyOut(dir, plan, progress, cancelled, null);
    }

    /** As above; @account is the Mac's (its login decides the counts seed.json must say), null for iOS 27 (macOS then counts with the login). */
    static Answer verifyOut(File dir, HostedSetupPlan plan, IntConsumer progress, BooleanSupplier cancelled, HostedMacAccount account)
            throws IOException {
        HostedSetupPlan.Seed seed = plan.needSeed();
        File sw = new File(dir, SEEDWORK);
        if (!sw.isDirectory()) {
            throw wrong("it handed back no " + SEEDWORK + " folder");
        }
        boolean own = plan.system.own();
        boolean ios = plan.system.ios27() || own;   // (a hook ran: hook-info.json and an overlay come back)
        File data = new File(sw, "data.seed");
        for (String n : own ? new String[] {"data.seed", "seed.json", "hook-info.json", "sums.txt", "identity.adt"}
                : ios ? new String[] {"data.seed", "seed.json", "hook-info.json", "sums.txt"}
                : new String[] {"data.seed", "seed.json", "sums.txt"}) {
            if (!new File(sw, n).isFile()) {
                throw wrong(n + " is missing");
            }
        }
        // a tar is whole 512-byte blocks and ends with two empty ones
        if (data.length() < 10240 || data.length() % 512 != 0) {
            throw wrong("data.seed is " + data.length() + " bytes, not a tar");
        }
        Map<String, Object> info = report(new File(sw, "seed.json"));
        if (!"tar".equals(info.get("format")) || !"/private/var".equals(info.get("root"))) {
            throw wrong("seed.json does not say a tar of /private/var");
        }
        double[] n = new double[3];
        String[] keys = {"entries", "added", "changed"};
        for (int i = 0; i < 3; i++) {
            Object o = info.get(keys[i]);
            n[i] = o instanceof Number ? ((Number) o).doubleValue() : -1;
            if (n[i] < 0 || n[i] != Math.rint(n[i])) {
                throw wrong("seed.json has no whole number \"" + keys[i] + "\"");
            }
        }
        HostedSetupPlan.Expect pin = own ? seed.expectFor("") : null;
        if (pin != null && (n[0] != pin.entries || n[1] != pin.added || n[2] != pin.changed)) {
            throw wrong("seed.json says " + (long) n[0] + " entries, " + (long) n[1] + " added, " + (long) n[2] + " changed; the pins say "
                    + pin.entries + ", " + pin.added + ", " + pin.changed);
        }
        long[] pinned = ios ? null : seed.counts(account == null || account.autoLogin(), account != null && account.wallpaper != null);
        if (pinned != null) {
            // the Mac's seed is pinned by counts (the account is the user's, so its bytes are not): the plain copy plus what the skip adds
            if (n[0] != pinned[0] || n[1] != pinned[1] || n[2] != pinned[2]) {
                throw wrong("seed.json says " + (long) n[0] + " entries, " + (long) n[1] + " added, " + (long) n[2] + " changed; the pins say "
                        + pinned[0] + ", " + pinned[1] + ", " + pinned[2]);
            }
        } else if (n[0] < seed.entries - 100 || n[1] <= 0 || n[0] < n[1]) {
            // what the copy had (ENTRIES) is in the seed unless the hook took some away, and the hook added some
            throw wrong("seed.json says " + (long) n[0] + " entries, " + (long) n[1] + " added; the copy of /private/var has " + seed.entries);
        }
        if (ios) {
            Map<String, Object> hook = report(new File(sw, "hook-info.json"));
            if (!plan.build.equals(hook.get("build"))) {
                throw wrong("hook-info.json is for build " + hook.get("build") + ", not " + plan.build);
            }
        }

        // sums.txt against what was unpacked
        Map<String, String> sums = new LinkedHashMap<>();
        for (String line : new String(Files.readAllBytes(new File(sw, "sums.txt").toPath()), StandardCharsets.UTF_8).split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            Matcher m = SUM_LINE.matcher(line);
            if (!m.matches() || !HostedImage.safePath(m.group(2)) || sums.put(m.group(2), m.group(1)) != null) {
                throw wrong("a line of sums.txt is not \"sha256  path\" with a plain path, or names a path twice: " + line);
            }
        }
        List<String> overlay = new ArrayList<>();
        files(sw, new File(sw, "overlay"), overlay);
        Set<String> named = new HashSet<>(sums.keySet());
        if (!named.remove("data.seed")) {
            throw wrong("sums.txt does not name data.seed");
        }
        if (own && !named.remove("identity.adt")) {
            throw wrong("sums.txt does not name identity.adt");
        }
        for (String o : overlay) {
            if (!named.remove(o)) {
                throw wrong(o + " came back but sums.txt does not name it");
            }
        }
        if (!named.isEmpty()) {
            throw wrong("sums.txt names " + named.iterator().next() + ", which did not come back");
        }
        for (String need : own ? new String[] {"overlay/userland/xnuhost.conf"}
                : ios ? new String[] {"overlay/userland/owner-trust.json", "overlay/userland/xnuhost.conf"} : new String[0]) {
            if (!overlay.contains(need)) {
                throw wrong("the hook left no " + need + " (xnuhost reads it)");
            }
        }
        if (!ios && !overlay.isEmpty()) {
            throw wrong("it handed back " + overlay.get(0) + ", and " + plan.system.name + "'s seed has no overlay");
        }
        for (Map.Entry<String, String> e : sums.entrySet()) {
            File f = new File(sw, e.getKey());
            String got = sha256(f, e.getKey().equals("data.seed") ? progress : p -> { }, cancelled);
            if (!got.equals(e.getValue())) {
                throw wrong(e.getKey() + " has SHA-256 " + got.substring(0, 16) + "... where the job's sums.txt has " + e.getValue().substring(0, 16)
                        + "... (it was damaged on the way out of the helper VM)");
            }
        }
        if (own) {
            HostedSetupPlan.FileSpec id = plan.file("identity.adt");
            File idf = new File(sw, "identity.adt");
            if (id == null || idf.length() != id.size || !sums.get("identity.adt").equals(id.sha256)) {
                throw wrong("identity.adt is not the " + (id == null ? "pinned" : id.size + "-byte") + " file the plan pins (the device tree is not the one this build was made for)");
            }
        }
        List<HostedManifest.FileFact> facts = new ArrayList<>();
        for (String o : overlay) {
            facts.add(new HostedManifest.FileFact(o, new File(sw, o).length(), sums.get(o)));
        }
        return new Answer(sums.get("data.seed"), data.length(), facts);
    }

    /** What verifyOut checked: the seed's SHA-256 and size, and every overlay file (path "overlay/userland/..."), as hashed here. */
    static final class Answer {
        final String seedSha256;
        final long seedBytes;
        final List<HostedManifest.FileFact> overlay;

        Answer(String seedSha256, long seedBytes, List<HostedManifest.FileFact> overlay) {
            this.seedSha256 = seedSha256;
            this.seedBytes = seedBytes;
            this.overlay = overlay;
        }
    }

    /**
     * One line that says whether this phone's result is the one the PC build gave for the same arguments (the plan's
     * seed.expect, reproduced byte for byte on a PC): "matches the PC build's reference (--no-awake)", or "differs from the
     * PC build's reference (--no-awake): ..." naming what differs (the seed's size or SHA-256, each overlay file that is
     * missing, extra, of another size or another SHA-256), or "no reference for these arguments". Only a note: a difference
     * that nobody explained yet is for the log, never a reason to stop the setup.
     */
    static String compareWithReference(HostedSetupPlan plan, String seedSha256, long seedBytes, List<HostedManifest.FileFact> overlay) {
        return compareWithReference(plan, seedSha256, seedBytes, overlay, true);
    }

    /**
     * As above; @referenceUsed false (macOS, an account the user wrote): the seed is not the reference's by design, so it is said and not
     * compared. iOS 27 passes true.
     */
    static String compareWithReference(HostedSetupPlan plan, String seedSha256, long seedBytes, List<HostedManifest.FileFact> overlay,
            boolean referenceUsed) {
        if (!referenceUsed) {
            return "made for the account chosen at Set up: not compared with the PC build's reference";
        }
        HostedSetupPlan.Seed seed = plan.seed;
        String args = seed == null ? "" : seed.roottweakArgs;
        String label = !plan.system.ios27() ? plan.system.name : args.isEmpty() ? "awake on" : args;
        HostedSetupPlan.Expect x = seed == null ? null : seed.expectFor(args);
        if (x == null) {
            return "no reference for these arguments (" + label + ")";
        }
        List<String> diff = new ArrayList<>();
        if (seedBytes != x.seedBytes) {
            diff.add("data.seed is " + seedBytes + " bytes, the reference " + x.seedBytes);
        }
        if (!x.seedSha256.equalsIgnoreCase(seedSha256)) {
            diff.add("data.seed has SHA-256 " + shortHash(seedSha256) + ", the reference " + shortHash(x.seedSha256));
        }
        Map<String, HostedManifest.FileFact> have = new LinkedHashMap<>();
        for (HostedManifest.FileFact f : overlay) {
            have.put(f.path, f);
        }
        for (HostedSetupPlan.KitFile want : x.overlay) {
            HostedManifest.FileFact f = have.remove(want.path);
            if (f == null) {
                diff.add(want.path + " is missing");
            } else if (f.size != want.size) {
                diff.add(want.path + " is " + f.size + " bytes, the reference " + want.size);
            } else if (!want.sha256.equalsIgnoreCase(f.sha256)) {
                diff.add(want.path + " has SHA-256 " + shortHash(f.sha256) + ", the reference " + shortHash(want.sha256));
            }
        }
        for (String extra : have.keySet()) {
            diff.add(extra + " is not in the reference");
        }
        if (diff.isEmpty()) {
            return "matches the PC build's reference (" + label + ")";
        }
        StringBuilder b = new StringBuilder("differs from the PC build's reference (" + label + "): ");
        for (int i = 0; i < Math.min(diff.size(), 6); i++) {
            b.append(i == 0 ? "" : "; ").append(diff.get(i));
        }
        if (diff.size() > 6) {
            b.append("; and ").append(diff.size() - 6).append(" more");
        }
        return b.toString();
    }

    private static String shortHash(String sha) {
        return sha == null || sha.length() < 16 ? String.valueOf(sha) : sha.substring(0, 16) + "...";
    }

    /**
     * Puts a checked answer in its place: overlay/ replaces image/overlay, data.seed becomes image/data.seed (a rename: the
     * out folder is on the same file system), seed.json and hook-info.json go to @keep for the manifest step. The reports go
     * first and the seed last, so that a stop in between leaves a set the manifest step will not accept. @recipe (the job's,
     * recipe(); null: none is kept, and one an earlier seed left goes) is written beside the reports before the seed lands,
     * so that the record never names a seed it is not of.
     */
    static void place(File dir, File image, File keep, String recipe) throws IOException {
        File sw = new File(dir, SEEDWORK);
        keep.mkdirs();
        new File(keep, RECIPE).delete();
        // (a seed with no hook, macOS's, has no hook-info.json and no overlay: what the kernel step placed in overlay/ stays)
        for (String n : new String[] {"seed.json", "hook-info.json"}) {
            if (n.equals("seed.json") || new File(sw, n).exists()) {
                Files.move(new File(sw, n).toPath(), new File(keep, n).toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (recipe != null) {
            Files.write(new File(keep, RECIPE).toPath(), (recipe + "\n").getBytes(StandardCharsets.US_ASCII));
        }
        image.mkdirs();
        if (new File(sw, "identity.adt").exists()) {
            Files.move(new File(sw, "identity.adt").toPath(), new File(image, "identity.adt").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (new File(sw, "overlay").exists()) {
            File overlay = new File(image, "overlay");
            HostedSetupCore.deleteTree(overlay);
            Files.move(new File(sw, "overlay").toPath(), overlay.toPath());
        }
        Files.move(new File(sw, "data.seed").toPath(), new File(image, "data.seed").toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** The same with no recipe to keep. */
    static void place(File dir, File image, File keep) throws IOException {
        place(dir, image, keep, null);
    }

    // -- a Data store and the seed ----------------------------------------------------------------------------

    /**
     * Why a seed that was made must not be put in place, null when it may: the Mac's rule on the result. A Data store in run/data
     * (HostedData.exists) was started from one seed, which the store's record (data.img.seed, HostedStoreSeed) names; any other seed
     * makes the guest start the Mac over (the store's first 64 MiB are zeroed). So with a store there the result's SHA-256 has to be
     * the record, and a store with no record takes none. Nothing here erases or replaces anything. iOS 27's own rule is
     * HostedStoreSeed's, asked at the start: null here.
     */
    static String resultRefusal(File root, HostedSetupPlan plan, String resultSha256) {
        if (!plan.system.mac() || !HostedData.exists(HostedRun.data(root))) {
            return null;
        }
        String recorded = HostedStoreSeed.recorded(HostedRun.data(root));
        if (recorded != null && recorded.equalsIgnoreCase(resultSha256)) {
            return null;
        }
        return "The " + plan.system.device + " has data on this phone, and the seed just made is not the one it was started from: "
                + plan.system.name + " would start it over and erase that data. The seed was not put in place and nothing was changed. "
                + "To set it up again, erase the " + plan.system.device + " first (its menu on the home screen), then tap Set up.";
    }

    // -- the job --------------------------------------------------------------------------------------------

    private static String asset(Context c, String name) throws IOException {
        try (InputStream s = c.getAssets().open(name)) {
            return new String(Io.readAll(s), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new IOException("this build has no " + name + " (pull-setup.sh): " + e.getMessage());
        }
    }

    /**
     * Runs the seed job and puts its answer in image/ (data.seed, overlay/) and setup/seed/. @cpus is the helper VM's. A
     * kit or an OS image that is not there (or not whole) any more clears the step before it and asks for a new run
     * (HostedSetupCore.Refetch). Everything the job and its unpack take is deleted again when the step ends, whatever
     * way it ends.
     */
    static void run(Context c, HostedSetupCore.Env e, int cpus) throws IOException {
        run(c, e, cpus, HostedSetupCore.image(e.root), keep(e.root));
    }

    /**
     * As above, with the answer placed in @toImage (data.seed, overlay/) and @toKeep (the reports and the recipe) instead of the
     * set and setup/seed: an update of a finished set makes its seed beside the set and puts it in place later, in one go
     * (HostedUpdate). The OS image and the kit are read from where they always are.
     */
    static void run(Context c, HostedSetupCore.Env e, int cpus, File toImage, File toKeep) throws IOException {
        HostedSetupPlan plan = e.plan;
        plan.needSeed();
        HostedSetupPlan.Kit kit = plan.needKit();
        String step = step(plan), job = job(plan), life = plan.system.id;
        // macOS: the account the seed is made for (the form wrote account.json, or the store's own account is used again)
        HostedMacAccount account = null;
        if (plan.system.mac()) {
            HostedMacAccount.Decision d = HostedMacAccount.decide(e.root, plan);
            if (d.kind == HostedMacAccount.Kind.REFUSED) {
                throw new IOException(d.reason);
            }
            if (d.account == null) {
                throw new IOException("Set up has not been given the " + plan.system.device + "'s account yet: tap Set up and fill it in.");
            }
            account = d.account;
        }
        File image = HostedSetupCore.image(e.root);
        File os = new File(image, "os.img");
        HostedSetupPlan.FileSpec osPin = plan.file("os.img");
        if (!os.isFile() || os.length() != osPin.size) {
            for (String m : new String[] {HostedSetupCore.FETCH_MARK, HostedSetupCore.DECRYPT_MARK, HostedSetupCore.HASHES_MARK,
                    HostedSetupCore.VERIFY_MARK}) {
                e.clearDone.accept(m);
            }
            throw new HostedSetupCore.Refetch("os.img is not there at its size any more: the earlier steps are run again");
        }
        if (plan.system.mac()) {
            // macOS: the native tool reads the OS volume from its records (no helper VM, no kit: the account step is in the tool)
            runMac(c, e, plan, os, account, toImage, toKeep);
            return;
        }
        if (os.length() % 512 != 0) {
            throw new IOException("os.img is " + os.length() + " bytes, not a multiple of 512: the helper VM cannot read it as a disk");
        }
        File kitDir = HostedKit.dir(e.root);
        e.progress.step(step, 0, "Checking the helper files");
        String why = HostedKit.problem(kitDir, kit, e.cancelled);
        if (why != null) {
            e.clearDone.accept("kit");
            throw new HostedSetupCore.Refetch("the " + plan.system.name + " helper files are not whole any more (" + why + "): they are made again");
        }

        if (plan.system.ios27() || plan.system.own()) {
            // iOS 27 (and the guests that use the same tool): the hook is ported into the native tool, no helper VM
            runHook(c, e, plan, os, kitDir, toImage, toKeep);
            return;
        }
        File jd = jobDir(e.root);
        Helper.endLeftover(c, jd);
        HostedSetupCore.deleteTree(jd);
        jd.mkdirs();
        File inTar = new File(jd, "in.tar"), outRaw = new File(jd, "out.raw"), scratch = new File(jd, "scratch.img");
        File unpacked = new File(jd, "out");
        try {
            String script = asset(c, "setup/phone/jobs/" + job + ".sh");
            String recipe = recipe(script, plan);
            File deviceTree = null;
            if (plan.system.own()) {
                // the device tree member's payload (the IM4P decoded), for the job's make-identity.py
                HostedSetupPlan.Member dt = plan.memberByRole("devicetree");
                deviceTree = new File(jd, "devicetree.bin");
                Unpack.im4p(new File(HostedSetupCore.inputs(e.root), dt.leaf()), deviceTree);
            }
            TarIo.write(inTar, inFiles(asset(c, "setup/phone/prelude.sh"), script, plan, kitDir, account, deviceTree));
            try (RandomAccessFile r = new RandomAccessFile(outRaw, "rw")) {
                r.setLength(OUT_BYTES);
            }
            Io.sparseFile(scratch, SCRATCH_BYTES);
            List<Helper.Disk> all = new ArrayList<>();
            all.add(new Helper.Disk("in", inTar, "raw", true));
            all.add(new Helper.Disk("out", outRaw, "raw", false));
            all.add(new Helper.Disk("scratch", scratch, "raw", false));
            all.add(new Helper.Disk("d0", os, "raw", true));
            if (plan.system.ios16()) {
                // (the hook looks for the dyld shared cache in the SystemOS cryptex)
                File sysimg = new File(image, "systemos.img");
                HostedSetupPlan.FileSpec sysPin = plan.file("systemos.img");
                if (!sysimg.isFile() || sysimg.length() != sysPin.size) {
                    for (String m : new String[] {HostedSetupCore.FETCH_MARK, HostedSetupCore.DECRYPT_MARK, HostedSetupCore.HASHES_MARK,
                            HostedSetupCore.VERIFY_MARK}) {
                        e.clearDone.accept(m);
                    }
                    throw new HostedSetupCore.Refetch("systemos.img is not there at its size any more: the earlier steps are run again");
                }
                all.add(new Helper.Disk("d1", sysimg, "raw", true));
            }
            String[] fail = {null};
            Helper.Listener l = new Helper.Listener() {
                @Override
                public void progress(int pct, String text) {
                    e.progress.step(step, pct, text);
                }

                @Override
                public void line(String text) {
                    e.progress.log(text);
                    if (text.startsWith(life)) {
                        // the script's own lines (versions, timings, what failed): the app's log keeps them for later questions
                        AppLog.note(c, "setup-hosted: seed job: " + text);
                        if (text.startsWith(life + "-fail")) {
                            fail[0] = text;
                        }
                    }
                }
            };
            int ram = Helper.ramMiB(c, Helper.FLOOR_WORK_IN_RAM);
            Helper.Result r = Helper.run(c, "run", all, cpus, jd, l, e.cancelled, true, ram);
            if (Helper.worthRetry(r, Helper.FLOOR_WORK_IN_RAM) && retryable(r.rc) && !e.cancelled.getAsBoolean()) {
                // the native engine for Linux is young: once more under TCG (after Android's memory killer with less RAM)
                int again = Helper.retryRam(r, Helper.FLOOR_WORK_IN_RAM);
                AppLog.note(c, "setup-hosted: seed job failed (" + r.failure() + ", " + r.how() + "); again under TCG with " + again + " MiB");
                fail[0] = null;
                scratch.delete();
                Io.sparseFile(scratch, SCRATCH_BYTES);
                r = Helper.run(c, "run", all, cpus, jd, l, e.cancelled, false, again);
            }
            if (r.rc != 0) {
                throw new IOException(failureText(plan.system, r.rc, fail[0], r.failure()));
            }
            if (r.outBytes <= 0) {
                throw new IOException("the helper VM's seed job handed nothing back");
            }
            AppLog.note(c, "setup-hosted: seed job rc 0 in " + r.seconds + " s" + (r.nat ? " (native)" : " (TCG)") + ", " + r.outBytes + " bytes out");
            // the disks have done their work: their room is needed for the unpack
            scratch.delete();
            inTar.delete();
            e.progress.step(step, 88, "Unpacking the seed");
            TarIo.read(outRaw, r.outBytes, unpacked);
            outRaw.delete();
            e.progress.step(step, 90, "Checking the seed");
            Answer answer = verifyOut(unpacked, plan, p -> e.progress.step(step, 90 + p / 10, "Checking the seed"), e.cancelled, account);
            // whether this phone's seed is the PC build's: a note for the log, never a stop (an unexplained difference is for later)
            String same = compareWithReference(plan, answer.seedSha256, answer.seedBytes, answer.overlay,
                    account == null || account.isReference(plan));
            e.progress.log(same);
            AppLog.note(c, "setup-hosted: seed " + same + "; recipe " + recipe.substring(0, 12));
            // (a store there, now or made while the job ran: only the seed it was started from is put in place)
            String refused = resultRefusal(e.root, plan, answer.seedSha256);
            if (refused != null) {
                throw new IOException(refused);
            }
            place(unpacked, toImage, toKeep, recipe);
            if (account != null && toImage.equals(image)) {
                HostedMacAccount.writeSeedRecord(e.root, answer.seedSha256);
            }
            e.progress.step(step, 100, "The seed is made");
        } finally {
            // (on a failure too: the first runs of a new job are read from it)
            keepConsole(c, e, jd, job);
            HostedSetupCore.deleteTree(jd);
        }
    }

    /** The tool's arguments for the macOS seed job (`asoft-setup seed-mac`): what the script's placeholders and paths were. */
    static List<String> macToolArgs(HostedSetupPlan plan, File os, File account, File work) throws IOException {
        HostedSetupPlan.Seed seed = plan.needSeed();
        List<String> a = new ArrayList<>();
        a.add("seed-mac");
        a.add("--tag");
        a.add(plan.system.id);
        a.add("--build");
        a.add(plan.build);
        a.add("--version");
        a.add(plan.version);
        a.add("--epoch");
        a.add(String.valueOf(seed.epoch));
        a.add("--entries");
        a.add(String.valueOf(seed.entries));
        a.add("--plain-sha");
        a.add(seed.plainSha256);
        a.add("--os");
        a.add(os.getPath());
        a.add("--account");
        a.add(account.getPath());
        a.add("--work");
        a.add(work.getPath());
        return a;
    }

    private static void note(Context c, String text) {
        if (c != null) {
            AppLog.note(c, text);
        }
    }

    /**
     * The macOS seed job without a helper VM: the setup's native tool reads the OS volume from its records, copies the Data template,
     * packs it and makes the account's seed (tools/setup-native, the port of hostedmac-seed.sh and setup_seed.py). What it hands back,
     * the checks after it and the placing are the VM job's, unchanged.
     */
    private static void runMac(Context c, HostedSetupCore.Env e, HostedSetupPlan plan, File os, HostedMacAccount account, File toImage,
            File toKeep) throws IOException {
        String step = step(plan), job = job(plan), life = plan.system.id;
        File image = HostedSetupCore.image(e.root);
        File jd = jobDir(e.root);
        HostedSetupCore.deleteTree(jd);
        jd.mkdirs();
        File unpacked = new File(jd, "out"), work = new File(unpacked, SEEDWORK), acct = new File(jd, "account.json");
        List<String> console = new ArrayList<>();
        try {
            work.mkdirs();
            // the recipe: what the VM job's script said, which the tool reproduces byte for byte (the same recipe keeps a set's seed current)
            String recipe = recipe(asset(c, "setup/phone/jobs/" + job + ".sh"), plan);
            Files.write(acct.toPath(), account.toJson().getBytes(StandardCharsets.UTF_8));
            acct.setReadable(false, false);
            acct.setReadable(true, true);
            acct.setWritable(false, false);
            acct.setWritable(true, true);
            String[] fail = {null};
            NativeTool.Listener l = new NativeTool.Listener() {
                @Override
                public void progress(int pct, String text) {
                    // the job's 0-100 is the first 88 % of the step (the checks after it take the rest)
                    e.progress.step(step, pct * 88 / 100, text);
                }

                @Override
                public void line(String text) {
                    e.progress.log(text);
                    console.add(text);
                    if (text.startsWith("ASOFT: " + life)) {
                        // the tool's own lines (versions, timings, what failed): the app's log keeps them for later questions
                        note(c, "setup-hosted: seed job: " + text);
                        if (text.startsWith("ASOFT: " + life + "-fail")) {
                            fail[0] = text.substring("ASOFT: ".length());
                        }
                    }
                }
            };
            e.progress.step(step, 0, "Starting the seed job");
            NativeTool.Result r = NativeTool.run(NativeTool.path(c), macToolArgs(plan, os, acct, work), jd, l, e.cancelled);
            if (r.rc != 0) {
                String tail = r.killed() ? "the phone ended it (its memory killer): " + String.join(" | ", r.tail) : String.join(" | ", r.tail);
                throw new IOException(failureText(plan.system, r.rc, fail[0], tail));
            }
            note(c, "setup-hosted: seed job rc 0 in " + r.seconds + " s");
            acct.delete();
            e.progress.step(step, 90, "Checking the seed");
            Answer answer = verifyOut(unpacked, plan, p -> e.progress.step(step, 90 + p / 10, "Checking the seed"), e.cancelled, account);
            String same = compareWithReference(plan, answer.seedSha256, answer.seedBytes, answer.overlay, account.isReference(plan));
            e.progress.log(same);
            note(c, "setup-hosted: seed " + same + "; recipe " + recipe.substring(0, 12));
            String refused = resultRefusal(e.root, plan, answer.seedSha256);
            if (refused != null) {
                throw new IOException(refused);
            }
            place(unpacked, toImage, toKeep, recipe);
            if (toImage.equals(image)) {
                HostedMacAccount.writeSeedRecord(e.root, answer.seedSha256);
            }
            e.progress.step(step, 100, "The seed is made");
        } finally {
            acct.delete();
            keepConsoleLines(c, e, console, job);
            HostedSetupCore.deleteTree(jd);
        }
    }

    /** The files the hook must leave under overlay/ (the script's list). */
    static final String[] HOOK_OVERLAY = {"userland/boot-contract.json", "userland/owner-trust.json", "userland/report.json", "userland/report.txt",
            "userland/tweaks.manifest.json", "userland/xnuhost.conf", "userland/bin/oneios-seed"};

    /** The tool's arguments for the iOS 27 seed job (`asoft-setup seed-hook`): the script's placeholders and paths. */
    static List<String> hookToolArgs(HostedSetupPlan plan, File os, File kitDir, File work) throws IOException {
        return hookToolArgs(plan, os, null, null, kitDir, work);
    }

    /** The overlay files the hook of watchOS and iOS 16 leaves (the scripts' list). */
    static String[] guestOverlay(HostedSystem s) {
        return new String[] {"userland/" + (s.watch() ? "watchos" : "ios16") + "-first-boot.json", "userland/xnuhost.conf"};
    }

    /**
     * As above for watchOS and iOS 16 (kind watchos / ios16): @systemos is iOS 16's cryptex image, @deviceTree the payload of the device
     * tree member (identity.adt is made of it); the hook's name in the kit and the OneiOS tree, the strict seed check and the path the
     * volume must have are what hostedwatch-seed.sh and hosted16-seed.sh said.
     */
    static List<String> hookToolArgs(HostedSetupPlan plan, File os, File systemos, File deviceTree, File kitDir, File work) throws IOException {
        HostedSetupPlan.Seed seed = plan.needSeed();
        if (plan.system.own()) {
            List<String> g = new ArrayList<>();
            g.add("seed-hook");
            g.add("--tag");
            g.add(plan.system.id);
            g.add("--kind");
            g.add(plan.system.watch() ? "watchos" : "ios16");
            g.add("--build");
            g.add(plan.build);
            g.add("--version");
            g.add(plan.version);
            g.add("--epoch");
            g.add(String.valueOf(seed.epoch));
            g.add("--entries");
            g.add(String.valueOf(seed.entries));
            g.add("--os");
            g.add(os.getPath());
            if (systemos != null) {
                g.add("--systemos");
                g.add(systemos.getPath());
            }
            g.add("--work");
            g.add(work.getPath());
            g.add("--kit");
            g.add(kitDir.getPath());
            g.add("--scale");
            g.add(String.valueOf(seed.scale));
            g.add("--commit");
            g.add(plan.needManifest().commit);
            g.add("--dirty");
            g.add(String.valueOf(plan.needManifest().dirty));
            g.add("--hook");
            g.add(seed.hook);
            g.add("--hook-label");
            g.add("userland/" + seed.hook.substring(seed.hook.lastIndexOf('/') + 1));
            g.add("--seed-check");
            g.add("strict");
            g.add("--require");
            g.add(plan.system.watch() ? "System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e" : "private/var/mobile");
            if (deviceTree != null) {
                g.add("--devicetree");
                g.add(deviceTree.getPath());
            }
            for (String f : guestOverlay(plan.system)) {
                g.add("--overlay-file");
                g.add(f);
            }
            return g;
        }
        List<String> a = new ArrayList<>();
        a.add("seed-hook");
        a.add("--tag");
        a.add(plan.system.id);
        a.add("--build");
        a.add(plan.build);
        a.add("--version");
        a.add(plan.version);
        a.add("--epoch");
        a.add(String.valueOf(seed.epoch));
        a.add("--entries");
        a.add(String.valueOf(seed.entries));
        a.add("--os");
        a.add(os.getPath());
        a.add("--work");
        a.add(work.getPath());
        a.add("--kit");
        a.add(kitDir.getPath());
        a.add("--scale");
        a.add(String.valueOf(seed.scale));
        a.add("--roottweak-args=" + seed.roottweakArgs);
        a.add("--commit");
        a.add(plan.needManifest().commit);
        a.add("--device-name");
        a.add("ASoftware iPhone");
        a.add("--host-name");
        a.add("ASoftware-iPhone");
        for (String f : HOOK_OVERLAY) {
            a.add("--overlay-file");
            a.add(f);
        }
        return a;
    }

    /** The seed job of iOS 27 without a helper VM: the ported hook runs in the native tool; what comes back is checked and placed as before. */
    private static void runHook(Context c, HostedSetupCore.Env e, HostedSetupPlan plan, File os, File kitDir, File toImage, File toKeep) throws IOException {
        String step = step(plan), job = job(plan), life = plan.system.id;
        File jd = jobDir(e.root);
        HostedSetupCore.deleteTree(jd);
        jd.mkdirs();
        File unpacked = new File(jd, "out"), work = new File(unpacked, SEEDWORK);
        List<String> console = new ArrayList<>();
        try {
            work.mkdirs();
            String recipe = recipe(asset(c, "setup/phone/jobs/" + job + ".sh"), plan);
            File systemos = null, deviceTree = null;
            if (plan.system.own()) {
                if (plan.system.ios16()) {
                    systemos = new File(HostedSetupCore.image(e.root), "systemos.img");
                }
                // the device tree member's payload (the IM4P decoded), for the tool's make-identity
                deviceTree = new File(jd, "devicetree.bin");
                Unpack.im4p(new File(HostedSetupCore.inputs(e.root), plan.memberByRole("devicetree").leaf()), deviceTree);
            }
            String[] fail = {null};
            NativeTool.Listener l = new NativeTool.Listener() {
                @Override
                public void progress(int pct, String text) {
                    e.progress.step(step, pct * 88 / 100, text);
                }

                @Override
                public void line(String text) {
                    e.progress.log(text);
                    console.add(text);
                    if (text.startsWith("ASOFT: " + life)) {
                        note(c, "setup-hosted: seed job: " + text);
                        if (text.startsWith("ASOFT: " + life + "-fail")) {
                            fail[0] = text.substring("ASOFT: ".length());
                        }
                    }
                }
            };
            e.progress.step(step, 0, "Starting the seed job");
            NativeTool.Result r = NativeTool.run(NativeTool.path(c), hookToolArgs(plan, os, systemos, deviceTree, kitDir, work), jd, l, e.cancelled);
            if (r.rc != 0) {
                String tail = r.killed() ? "the phone ended it (its memory killer): " + String.join(" | ", r.tail) : String.join(" | ", r.tail);
                throw new IOException(failureText(plan.system, r.rc, fail[0], tail));
            }
            note(c, "setup-hosted: seed job rc 0 in " + r.seconds + " s");
            e.progress.step(step, 90, "Checking the seed");
            Answer answer = verifyOut(unpacked, plan, p -> e.progress.step(step, 90 + p / 10, "Checking the seed"), e.cancelled, null);
            String same = compareWithReference(plan, answer.seedSha256, answer.seedBytes, answer.overlay, true);
            e.progress.log(same);
            note(c, "setup-hosted: seed " + same + "; recipe " + recipe.substring(0, 12));
            String refused = resultRefusal(e.root, plan, answer.seedSha256);
            if (refused != null) {
                throw new IOException(refused);
            }
            place(unpacked, toImage, toKeep, recipe);
            e.progress.step(step, 100, "The seed is made");
        } finally {
            keepConsoleLines(c, e, console, job);
            HostedSetupCore.deleteTree(jd);
        }
    }

    /** The job's console (what the tool printed) stays in setup/phone/logs for later questions. */
    private static void keepConsoleLines(Context c, HostedSetupCore.Env e, List<String> lines, String job) {
        File logs = new File(e.root, "setup/phone/logs");
        logs.mkdirs();
        try {
            Files.write(new File(logs, job + ".txt").toPath(), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            note(c, "setup-hosted: could not keep the console of " + job + ": " + ex.getMessage());
        }
    }

    /** The job's console (what its script printed) stays in setup/phone/logs for later questions, as the iOS 26 jobs' does. */
    private static void keepConsole(Context c, HostedSetupCore.Env e, File jd, String job) {
        File logs = new File(e.root, "setup/phone/logs");
        logs.mkdirs();
        File serial = new File(jd, "serial.txt");
        if (serial.isFile() && !serial.renameTo(new File(logs, job + ".txt"))) {
            AppLog.note(c, "setup-hosted: could not keep " + serial);
        }
    }
}
