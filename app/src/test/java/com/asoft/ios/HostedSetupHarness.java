package com.asoft.ios;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * The hosted setup's K1 steps (HostedSetupCore: fetch, decrypt, hashes, verify) run for real on a PC JVM against Apple's
 * CDN, into a folder of your choice, and every file they made compared with the SHA-256 the manifest of a set made on the
 * PC (OneiOS's own build) lists. Not a unit test (it fetches 11.4 GB and needs about 30 GB of room): run it by hand,
 *
 *   java -Xmx1g -cp CLASSES:TESTCLASSES:android.jar:junit.jar com.asoft.ios.HostedSetupHarness DIR [steps]
 *
 * DIR holds root/ (files/hosted27's layout), phone/STEP.done (the markers a resume reads), harness.log and result.txt.
 * [steps] is a comma list of plan, fetch, decrypt, hashes, verify, compare, kit, manifest (default: fetch, decrypt, hashes,
 * verify, compare). "plan" reads only Apple's zip directory (about 1 MB) and compares the 13 members' sizes and CRC-32 with
 * the pins. A file DIR/STOP stops the run at its next piece of work (as Pause does in the app); running it again goes on.
 *
 * K2's two steps that a PC can run: "kit" runs the kit step (HostedKit) from the tar HOSTED_KIT names (a local path; with none
 * it asks the plan's url, which answers 404 until the kit is published) into DIR/root/setup/kit and compares the plan's kit
 * pins with HOSTED_KIT_JSON (default kit.json beside the tar). "manifest" rebuilds the manifest from the pins and the pieces of
 * a set made before and compares the bytes: (1) from the pieces of the PC set's manifest (HOSTED_REFERENCE) with that file,
 * byte for byte, with the awake-on seed of the PC original; (2) from the files measured in HOSTED_IMAGE (default
 * D:\asoft-android\tmp-hosted-image: data.seed, kernel.kc and its list, overlay/) with that folder's manifest.json, and that
 * rebuilt manifest against (1), where the only difference should be data.seed's sha256 (the phone's seed has the awake keys
 * patched out). Neither needs the network.
 *
 * K3's two steps (the kernel job, HostedKernelJob): "kernelkit" runs the kernel kit step (HostedKit with the kernel Spec) from the tar
 * HOSTED_KERNEL_KIT names (default D:\asoft-android\tmp-hosted-kernel\kit\hosted27-kernel-kit-24A446.tar) into
 * DIR/root/setup/kernelkit and compares the plan's kernelKit pins with the kit.json beside the tar; "kernelout" puts what the helper VM
 * handed back (HOSTED_KERNEL_OUT, default D:\asoft-android\tmp-hosted-kernel\out: kernel.kc, kernel.kc.hashes, kernel.kc.binds.summary, sums.txt)
 * in a kwork/ folder, runs the job's own output check (HostedKernelJob.verifyOut, the plan's pins) and takes the kernel in
 * (HostedKernelImport.take) with the job's list as the reference; "kernelrun" runs the kernel job exactly as the app does (HostedKernelJob.run over the kernel
 * kit folder that "kernelkit" left in DIR/root and the kernelcache IM4P of HOSTED_KERNEL_IM4P), with the setup tool the system property
 * asoft.setup.tool names (an executable or a wrapper script that runs libasoftsetup.so under qemu-aarch64: java -Dasoft.setup.tool=...), checks
 * the plan's pins and the job's own output check, and keeps the files in DIR/kernel-native-made. None needs the network.
 *
 * macOS: HOSTED_PLAN pointing at setup/hostedmac.json is all it takes; the system is the plan's. The same steps run with macOS's own
 * parts: "kit" and "kernelkit" (the kernel kit's default tar is D:\asoft-android\tmp-macos-setup\kits\hostedmac-kernel-kit-26B131.tar),
 * and these: "identity" decodes the real device tree's IM4P (HOSTED_DEVICETREE_IM4P, default the WSL copy
 * \\wsl.localhost\ios-emu\root\asoft-macos\kc\DeviceTree.vma2macosap.im4p) with Unpack.im4p and compares identity.adt with the plan's pins (the
 * LZFSE decoder is native code: on a JVM without libunpack the step says so and counts as skipped); "seedout" verifies what a PC run of the
 * seed job left (HOSTED_SEED_OUT: data.seed, seed.json, sums.txt) with the job's own check for the account in HOSTED_ACCOUNT (an
 * account.json; default the plan's reference account) and places it; "kernelout" does the same for the kernel job's answer (the plan's
 * pinned files only: no hash list for macOS); "kernel" is the kernel step itself over import/ and the kernel kit (HOSTED_KERNEL_KIT) and
 * checks the files placed beside it; "manifest" rebuilds the manifest from the pieces of the reference (HOSTED_REFERENCE, default the PC
 * set D:\macos27\image\26B131\manifest.json) and compares it with that file written as the phone writes it (indent 1, no newline at the
 * end); what the reference does not have (the owner trust list, the plan's other pins) is named, not hidden. No account value is ever printed.
 *
 * Environment: HOSTED_PLAN (default setup/hosted27.json, found from the working directory or app/), HOSTED_REFERENCE (default
 * the PC set's manifest of this machine), HOSTED_KIT, HOSTED_KIT_JSON, HOSTED_IMAGE, HOSTED_KERNEL_KIT, HOSTED_KERNEL_OUT, HOSTED_KERNEL_IM4P,
 * HOSTED_DEVICETREE_IM4P, HOSTED_SEED_OUT, HOSTED_ACCOUNT.
 */
public final class HostedSetupHarness {
    private HostedSetupHarness() {}

    private static PrintStream log;

    private static void say(String s) {
        String line = String.format(Locale.ROOT, "%tT %s", System.currentTimeMillis(), s);
        System.out.println(line);
        log.println(line);
        log.flush();
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "harness-run");
        dir.mkdirs();
        log = new PrintStream(new FileOutputStream(new File(dir, "harness.log"), true), true, "UTF-8");
        List<String> steps = new ArrayList<>();
        for (String s : (args.length > 1 ? args[1] : "fetch,decrypt,hashes,verify,compare").split(",")) {
            steps.add(s.trim());
        }
        File planFile = new File(System.getenv().getOrDefault("HOSTED_PLAN", findPlan()));
        HostedSetupPlan plan = HostedSetupPlan.load(planFile);
        boolean mac = !plan.system.ios27();
        File reference = new File(System.getenv().getOrDefault("HOSTED_REFERENCE",
                mac ? "D:\\macos27\\image\\26B131\\manifest.json" : "D:\\asoft-android\\tmp-rootless\\stage\\manifest.json"));
        say("plan " + planFile + " (" + plan.system.id + "): " + plan.members.size() + " members, " + plan.files.size() + " files, " + plan.downloadBytes() + " bytes to fetch");
        File root = new File(dir, "root");
        root.mkdirs();
        File marks = new File(dir, "phone");
        marks.mkdirs();
        File stop = new File(dir, "STOP");
        BooleanSupplier cancelled = stop::exists;
        IpswFetch[] current = new IpswFetch[1];
        Unpack.KeySource keys = Unpack.keySource(new File(root, "setup/keys"),
                "https://raw.githubusercontent.com/blacktop/ipsw/v3.1.739/pkg/aea/data/fcs-keys.gz",
                "5632BD384FCF07F107066DC1360804343EAA3510DE0F408ED0A1888D480F30EA", HostedSetupHarness::say);
        SetupProgress p = new SetupProgress() {
            String lastStep = "";
            int lastPct = -100;
            long lastFetch, lastBytes;

            @Override
            public void step(String step, int pct, String text) {
                if (!step.equals(lastStep) || pct >= lastPct + 5) {
                    lastStep = step;
                    lastPct = pct;
                    say("[" + step + (pct >= 0 ? " " + pct + "%" : "") + "] " + text);
                }
            }

            @Override
            public void fetch(List<IpswFetch.Item> items, IpswFetch f) {
                long now = System.currentTimeMillis();
                if (now - lastFetch < 10_000) {
                    return;
                }
                long done = 0, total = 0;
                for (IpswFetch.Item it : items) {
                    done += it.done.get();
                    total += it.total;
                }
                long got = f.received.get();
                double mbps = lastFetch == 0 ? 0 : (got - lastBytes) / 1e6 / ((now - lastFetch) / 1e3);
                lastFetch = now;
                lastBytes = got;
                say(String.format(Locale.ROOT, "[fetch] %.2f of %.2f GB, %.1f MB/s, %d connections", done / 1e9, total / 1e9, mbps, f.active.get()));
            }

            @Override
            public void log(String line) {
                say("  " + line);
            }
        };
        HostedSetupCore.Env env = new HostedSetupCore.Env(root, plan, p, cancelled, current, keys, null,
                step -> new File(marks, step + ".done").delete(), plan.url);
        env.kitUrl = System.getenv("HOSTED_KIT");
        int failed = 0;
        for (String s : steps) {
            try {
                long t0 = System.currentTimeMillis();
                switch (s) {
                    case "plan": checkZipDirectory(plan); break;
                    case "compare": failed = compare(plan, root, reference, dir); break;
                    case "kernelkit": failed += kernelKit(plan, env, dir); break;
                    case "identity": failed += identity(plan, dir); break;
                    case "seedout": failed += seedOut(plan, dir); break;
                    case "setmanifest": failed += setManifest(plan, env, dir, reference); break;
                    case "kernel": failed += kernelStep(plan, env, dir); break;
                    case "kernelrun": failed += kernelRun(plan, env, dir); break;
                    case "kernelout": failed += kernelOut(plan, new File(System.getenv().getOrDefault("HOSTED_KERNEL_OUT",
                            "D:\\asoft-android\\tmp-hosted-kernel\\out")), dir); break;
                    case "kernelcheck": failed += kernelCheck(plan, new File(System.getenv().getOrDefault("HOSTED_IMAGE",
                            "D:\\asoft-android\\tmp-hosted-image")), dir); break;
                    case "manifest":
                        failed += mac ? macManifest(plan, reference) : manifest(plan, reference, new File(System.getenv().getOrDefault("HOSTED_IMAGE",
                                "D:\\asoft-android\\tmp-hosted-image")), dir);
                        break;
                    case "fetch": case "decrypt": case "hashes": case "verify": case "kit":
                        if (new File(marks, s + ".done").isFile()) {
                            say("== " + s + ": done before");
                            continue;
                        }
                        say("== " + s);
                        runStep(env, s);
                        new File(marks, s + ".done").createNewFile();
                        say(String.format(Locale.ROOT, "== %s done in %d s, %.1f GB free on %s", s, (System.currentTimeMillis() - t0) / 1000,
                                dir.getUsableSpace() / 1e9, dir.toPath().getRoot()));
                        break;
                    default:
                        throw new IOException("no step " + s);
                }
            } catch (HostedSetupCore.Refetch r) {
                say("!! " + s + " asked to fetch again: " + r.getMessage() + " (run again)");
                System.exit(3);
            } catch (IOException e) {
                say("!! " + s + " failed: " + e.getMessage());
                e.printStackTrace(log);
                System.exit("stopped".equals(e.getMessage()) ? 2 : 1);
            }
        }
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void runStep(HostedSetupCore.Env env, String s) throws IOException {
        switch (s) {
            case "fetch": HostedSetupCore.fetch(env); break;
            case "decrypt": HostedSetupCore.decrypt(env); break;
            case "hashes": HostedSetupCore.hashes(env); break;
            case "kit": HostedKit.run(env); kitPins(env); break;
            default: HostedSetupCore.verify(env); break;
        }
    }

    /** The plan's kit pins against the kit.json that came with the tar (HOSTED_KIT_JSON, else beside HOSTED_KIT). */
    private static void kitPins(HostedSetupCore.Env env) throws IOException {
        String json = System.getenv("HOSTED_KIT_JSON");
        if (json == null && env.kitUrl != null) {
            json = new File(new File(env.kitUrl).getAbsoluteFile().getParentFile(), "kit.json").getPath();
        }
        if (json == null || !new File(json).isFile()) {
            say("no kit.json to compare the plan's kit pins with (set HOSTED_KIT_JSON)");
            return;
        }
        Object doc = MiniJson.parse(new String(Files.readAllBytes(new File(json).toPath()), StandardCharsets.UTF_8));
        if (!(doc instanceof Map)) {
            throw new IOException(json + " is not a kit.json");
        }
        Map<?, ?> m = (Map<?, ?>) doc;
        HostedSetupPlan.Kit kit = env.plan.needKit();
        int bad = 0;
        if ((long) MiniJson.num(m, "size", -1) != kit.size || !MiniJson.str(m, "sha256").equals(kit.sha256)) {
            say("FAIL the kit tar pins of the plan (" + kit.size + " bytes, " + kit.sha256 + ") are not those of " + json);
            bad++;
        }
        List<?> files = (List<?>) m.get("files");
        if (files == null || files.size() != kit.files.size()) {
            say("FAIL the plan lists " + kit.files.size() + " kit files, " + json + " " + (files == null ? 0 : files.size()));
            bad++;
        } else {
            for (Object o : files) {
                Map<?, ?> f = (Map<?, ?>) o;
                HostedSetupPlan.KitFile k = kit.file(MiniJson.str(f, "path"));
                if (k == null || k.size != (long) MiniJson.num(f, "size", -1) || !k.sha256.equals(MiniJson.str(f, "sha256"))) {
                    say("FAIL the pin of " + MiniJson.str(f, "path") + " in the plan is not that of " + json);
                    bad++;
                }
            }
        }
        if (bad > 0) {
            throw new IOException("the kit pins of the plan differ from " + json + " in " + bad + " places");
        }
        say("PASS the kit pins of the plan equal " + json + " (" + kit.files.size() + " files)");
    }

    /** The files under @dir (not the .ok/.pushed markers the PC's copy tool leaves), sorted by path. */
    private static void files(File dir, List<File> out) {
        File[] all = dir.listFiles();
        if (all == null) {
            return;
        }
        java.util.Arrays.sort(all);
        for (File f : all) {
            if (f.isDirectory()) {
                files(f, out);
            } else if (!f.getName().endsWith(".ok") && !f.getName().endsWith(".pushed") && !f.getName().endsWith(".part")) {
                out.add(f);
            }
        }
    }

    private static HostedManifest.FileFact measure(File image, File f) throws IOException {
        String rel = image.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/');
        say("  hashing " + rel + " (" + f.length() + " bytes)");
        return new HostedManifest.FileFact(rel, f.length(), Unpack.sha256(f));
    }

    private static String text(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    /** The lines in which @a and @b differ, as "N: a | b". */
    private static List<String> diff(byte[] a, byte[] b) {
        String[] x = text(a).split("\n", -1), y = text(b).split("\n", -1);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            String l = i < x.length ? x[i] : "(none)", r = i < y.length ? y[i] : "(none)";
            if (!l.equals(r)) {
                out.add((i + 1) + ": " + l.trim() + " | " + r.trim());
            }
        }
        return out;
    }

    /**
     * HostedManifest against the manifests of the set made on the PC (see the class comment): the number of comparisons that
     * did not hold.
     */
    private static int manifest(HostedSetupPlan plan, File reference, File image, File dir) throws IOException {
        int failed = 0;
        byte[] pc = Files.readAllBytes(reference.toPath());
        HostedManifest.Facts pieces = HostedManifestFacts.from(MiniJson.parse(text(pc)));
        byte[] again = HostedManifest.build(plan, pieces);
        boolean same = java.util.Arrays.equals(pc, again);
        say((same ? "PASS " : "FAIL ") + "the manifest rebuilt from the pieces of " + reference + " is " + (same ? "" : "not ") + "its bytes ("
                + again.length + " vs " + pc.length + ", SHA-256 " + HostedK2Fixture.sha256(again) + ")");
        if (!same) {
            failed++;
            for (String d : diff(pc, again)) {
                say("  differs at line " + d);
            }
        }
        if (!image.isDirectory()) {
            say("FAIL " + image + " is not a folder (HOSTED_IMAGE)");
            return failed + 1;
        }
        // the phone's set: the files measured, the reports of the job as the PC manifest has them (the folder holds no seed.json)
        List<File> overlay = new ArrayList<>();
        files(new File(image, "overlay"), overlay);
        List<HostedManifest.FileFact> overlayFacts = new ArrayList<>();
        for (File f : overlay) {
            overlayFacts.add(measure(image, f));
        }
        HostedManifest.Facts measured = new HostedManifest.Facts(measure(image, new File(image, "data.seed")), pieces.seedInfo,
                measure(image, new File(image, "kernel.kc")), measure(image, new File(image, "kernel.kc.hashes")), overlayFacts,
                pieces.hookInfo);
        byte[] built = HostedManifest.build(plan, measured);
        File phone = new File(image, "manifest.json");
        if (phone.isFile()) {
            byte[] have = Files.readAllBytes(phone.toPath());
            boolean ok = java.util.Arrays.equals(have, built);
            say((ok ? "PASS " : "FAIL ") + "the manifest rebuilt from the files in " + image + " is " + (ok ? "" : "not ") + phone + " ("
                    + built.length + " vs " + have.length + " bytes, SHA-256 " + HostedK2Fixture.sha256(built) + ")");
            if (!ok) {
                failed++;
                for (String d : diff(have, built)) {
                    say("  differs at line " + d);
                }
            }
        } else {
            say("no manifest.json in " + image + " to compare with");
        }
        List<String> d = diff(pc, built);
        boolean onlySeed = d.isEmpty() || d.size() == 1 && d.get(0).contains("\"sha256\"") && d.get(0).contains(measured.seed.sha256);
        say((onlySeed ? "PASS " : "FAIL ") + "rebuilt from " + image + " against the PC original: " + d.size() + " line(s) differ"
                + (d.size() == 1 ? ", " + d.get(0) : ""));
        if (!onlySeed) {
            failed++;
            for (String l : d) {
                say("  differs at line " + l);
            }
        }
        Files.write(new File(dir, "manifest-rebuilt.json").toPath(), built);
        return failed;
    }

    /**
     * The kernel import on the PC build's real kernel.kc: HostedKernelImport.take makes the copy and its hash list from the
     * file alone and compares it with the list the PC made; the copy's size and SHA-256 and the list's must equal the
     * reference set's. Returns the number of failed checks.
     */
    private static void copy(File from, File to) throws IOException {
        to.getParentFile().mkdirs();
        Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** The kernel kit step over the tar (HOSTED_KERNEL_KIT), then the plan's kernelKit pins against the kit.json made with the tar. */
    @SuppressWarnings("unchecked")
    private static int kernelKit(HostedSetupPlan plan, HostedSetupCore.Env env, File dir) throws IOException {
        File tar = new File(System.getenv().getOrDefault("HOSTED_KERNEL_KIT", plan.system.ios27()
                ? "D:\\asoft-android\\tmp-hosted-kernel\\kit\\hosted27-kernel-kit-24A446.tar"
                : "D:\\asoft-android\\tmp-macos-setup\\kits\\hostedmac-kernel-kit-26B131.tar"));
        File table = new File(tar.getParentFile(), "kit.json");
        env.kernelKitUrl = tar.getPath();
        HostedSetupCore.deleteTree(HostedKit.kernelDir(env.root));
        HostedKit.run(env, HostedKit.kernel(env, 100));
        int failed = 0;
        HostedSetupPlan.Kit kit = plan.needKernelKit().kit;
        String tarSha = Unpack.sha256(tar);
        boolean ok = tar.length() == kit.size && tarSha.equals(kit.sha256);
        failed += ok ? 0 : 1;
        say((ok ? "PASS " : "FAIL ") + "the tar: " + tar.length() + " bytes, " + tarSha + (ok ? "" : " (the plan pins " + kit.size + ", " + kit.sha256 + ")"));
        if (table.isFile()) {
            Map<String, Object> t = HostedSetupCore.readObject(table);
            Map<String, long[]> sizes = new java.util.LinkedHashMap<>();
            Map<String, String> shas = new java.util.LinkedHashMap<>();
            for (Object o : (List<Object>) t.get("files")) {
                Map<String, Object> f = (Map<String, Object>) o;
                // (iOS 27's kit.json says "bytes", the one mk-mac-kits.py writes says "size")
                sizes.put((String) f.get("path"), new long[] {((Number) (f.containsKey("bytes") ? f.get("bytes") : f.get("size"))).longValue()});
                shas.put((String) f.get("path"), (String) f.get("sha256"));
            }
            boolean same = sizes.size() == kit.files.size();
            for (HostedSetupPlan.KitFile k : kit.files) {
                long[] sz = sizes.get(k.path);
                same &= sz != null && sz[0] == k.size && k.sha256.equals(shas.get(k.path));
            }
            failed += same ? 0 : 1;
            say((same ? "PASS " : "FAIL ") + "the plan's " + kit.files.size() + " kernel kit files equal " + table.getName() + " (" + sizes.size() + " files)");
        } else {
            say("no " + table + ": the files are not compared with it");
        }
        say("PASS the kernel kit step left " + HostedKit.kernelDir(env.root) + " as the pins say");
        return failed;
    }

    /** The job's in.tar as the app writes it: the real prelude and script, the plan, the unpacked kernel kit, the kernelcache's IM4P. */
    private static int kernelRun(HostedSetupPlan plan, HostedSetupCore.Env env, File dir) throws IOException {
        File im4p = new File(System.getenv().getOrDefault("HOSTED_KERNEL_IM4P", "D:\\asoft-android\\tmp-hosted-kernel\\in\\kernelcache.release.v54"));
        HostedSetupPlan.Member m = plan.memberByRole("kernelcache");
        File into = new File(HostedSetupCore.inputs(env.root), m.leaf());
        copy(im4p, into);
        File to = new File(dir, "kernel-native-made");
        HostedSetupCore.deleteTree(to);
        long t0 = System.currentTimeMillis();
        HostedKernelJob.run(null, env, HostedKit.kernelDir(env.root), to);
        say("the kernel job ran in " + (System.currentTimeMillis() - t0) / 1000 + " s (tool " + System.getProperty(NativeTool.PROPERTY) + ")");
        HostedKernelJob.checkPins(plan, new File(to, "kernel.kc"), new File(to, "kernel.kc.hashes"), pct -> {
        }, () -> false);
        say("PASS kernel.kc " + new File(to, "kernel.kc").length() + " bytes sha256 " + Unpack.sha256(new File(to, "kernel.kc"))
                + " and its list are the plan's pins");
        return 0;
    }

    /** What the helper VM handed back (HOSTED_KERNEL_OUT) through the job's own output check, the plan's pins and the taking in. */
    private static int kernelOut(HostedSetupPlan plan, File out, File dir) throws IOException {
        File answer = new File(dir, "kernel-answer"), kw = new File(answer, HostedKernelJob.KWORK), image = new File(dir, "kernel-answer-image");
        HostedSetupCore.deleteTree(answer);
        HostedSetupCore.deleteTree(image);
        // (the files the job of this plan hands back: macOS's makes no hash list)
        for (String n : HostedKernelJob.out(plan)) {
            n = n.substring(HostedKernelJob.KWORK.length() + 1);
            copy(new File(out, n), new File(kw, n));
        }
        int failed = 0;
        try {
            HostedKernelJob.verifyOut(answer, plan, pct -> {
            }, () -> false);
            say("PASS the job's output check (the files, sums.txt, the plan's pins for the kernel, its list and the audit line)");
        } catch (IOException e) {
            say("FAIL the job's output check: " + e.getMessage());
            failed++;
        }
        File to = new File(dir, "kernel-made");
        HostedSetupCore.deleteTree(to);
        HostedKernelJob.place(answer, to);
        HostedKernelJob.checkPins(plan, new File(to, "kernel.kc"), new File(to, "kernel.kc.hashes"), pct -> {
        }, () -> false);
        say("PASS checkPins on the placed files");
        boolean list = HostedSetupCore.kernelList(plan);
        HostedKernelImport.Taken t = HostedKernelImport.take(new File(to, "kernel.kc"), list ? new File(to, "kernel.kc.hashes") : null, image, plan.chunk,
                plan.build, d -> {
                }, () -> false, plan.system, list);
        boolean listOk = t.listChecked || !list;
        failed += listOk ? 0 : 1;
        say((listOk ? "PASS" : "FAIL") + " taken in: " + t.size + " bytes, " + t.sha256 + (list ? ", the job's list equals the one made here (byte for byte)"
                : ", no hash list for this system"));
        HostedSetupPlan.KernelKit k = plan.needKernelKit();
        boolean pins = t.sha256.equals(k.kernel.sha256) && t.size == k.kernel.size && (k.hashes == null || t.listSha256.equals(k.hashes.sha256));
        failed += pins ? 0 : 1;
        say((pins ? "PASS" : "FAIL") + " the taken kernel and list are the plan's result pins");
        return failed;
    }

    private static int kernelCheck(HostedSetupPlan plan, File image, File dir) throws IOException {
        File out = new File(dir, "kernel-import");
        File ref = new File(image, "kernel.kc.hashes");
        HostedKernelImport.Taken t = HostedKernelImport.take(new File(image, "kernel.kc"), ref, out, plan.chunk, plan.build, d -> {
        }, () -> false);
        int failed = 0;
        String[][] want = {{"kernel.kc", t.sha256}, {"kernel.kc.hashes", t.listSha256}};
        for (String[] w : want) {
            String ours = Unpack.sha256(new File(out, w[0])), theirs = Unpack.sha256(new File(image, w[0]));
            boolean ok = ours.equals(theirs) && ours.equals(w[1]);
            failed += ok ? 0 : 1;
            say((ok ? "PASS " : "FAIL ") + w[0] + ": " + new File(out, w[0]).length() + " bytes, " + ours + (ok ? "" : " (reference " + theirs + ")"));
        }
        say((t.listChecked ? "PASS" : "FAIL") + " the list made here equals the list that came with the kernel (byte for byte)");
        failed += t.listChecked ? 0 : 1;
        return failed;
    }

    /**
     * The real device tree's IM4P decoded the way the decrypt step does it (HostedSetupCore.fromInputs) and compared with the pins of
     * identity.adt. LZFSE is native code (libunpack): on a JVM that has none this says so and does not count as a failure.
     */
    private static int identity(HostedSetupPlan plan, File dir) throws IOException {
        File in = new File(System.getenv().getOrDefault("HOSTED_DEVICETREE_IM4P",
                "\\\\wsl.localhost\\ios-emu\\root\\asoft-macos\\kc\\DeviceTree.vma2macosap.im4p"));
        HostedSetupPlan.FileSpec spec = plan.file("identity.adt");
        if (spec == null || spec.from == null) {
            say("FAIL the plan has no file made from an input (identity.adt)");
            return 1;
        }
        File out = new File(dir, "identity.adt");
        out.delete();
        String how;
        try {
            how = Unpack.im4p(in, out);
        } catch (UnsatisfiedLinkError e) {
            say("SKIP " + in + " is LZFSE packed and this JVM has no libunpack (" + e.getMessage() + "): run the step where it is");
            return 0;
        }
        String sha = Unpack.sha256(out);
        boolean ok = out.length() == spec.size && sha.equals(spec.sha256);
        say((ok ? "PASS " : "FAIL ") + "identity.adt from " + in.getName() + " (" + how + "): " + out.length() + " bytes, " + sha
                + (ok ? "" : " (the plan pins " + spec.size + " bytes, " + spec.sha256 + ")"));
        return ok ? 0 : 1;
    }

    /** The account the seed was made for: HOSTED_ACCOUNT's file, else the plan's reference account. Its values are never printed. */
    private static HostedMacAccount account(HostedSetupPlan plan) throws IOException {
        String path = System.getenv("HOSTED_ACCOUNT");
        if (path == null) {
            return HostedMacAccount.reference(plan);
        }
        HostedMacAccount a = HostedMacAccount.read(new File(path));
        if (a == null) {
            throw new IOException(path + " is not a usable account.json");
        }
        return a;
    }

    /** What a PC run of the seed job left (HOSTED_SEED_OUT), through the job's own output check and placing. */
    private static int seedOut(HostedSetupPlan plan, File dir) throws IOException {
        File out = new File(System.getenv().getOrDefault("HOSTED_SEED_OUT", "D:\\asoft-android\\tmp-macos-setup\\seed\\out"));
        File answer = new File(dir, "seed-answer"), image = new File(dir, "seed-answer-image"), keep = new File(dir, "seed-answer-keep");
        HostedSetupCore.deleteTree(answer);
        HostedSetupCore.deleteTree(image);
        HostedSetupCore.deleteTree(keep);
        for (String o : HostedSeedJob.out(plan)) {
            String n = o.substring(HostedSeedJob.SEEDWORK.length() + 1);
            File from = new File(out, n);
            if (from.isDirectory()) {
                continue;
            }
            copy(from, new File(answer, o));
        }
        HostedMacAccount account = plan.system.ios27() ? null : account(plan);
        HostedSeedJob.Answer a;
        try {
            a = HostedSeedJob.verifyOut(answer, plan, p -> { }, () -> false, account);
        } catch (IOException e) {
            say("FAIL the seed job's output check: " + e.getMessage());
            return 1;
        }
        say("PASS the seed job's output check (the files, sums.txt, the counts seed.json says): " + a.seedBytes + " bytes, " + a.seedSha256);
        say("  " + HostedSeedJob.compareWithReference(plan, a.seedSha256, a.seedBytes, a.overlay, account == null || account.isReference(plan)));
        HostedSeedJob.place(answer, image, keep, "0".repeat(64));
        say("PASS placed: " + new File(image, "data.seed").length() + " bytes in " + image);
        return 0;
    }

    /** The kernel step over import/ and the kernel kit in DIR/root (the job is not run: a kernel in import/ or in the image folder is what it takes). */
    private static int kernelStep(HostedSetupPlan plan, HostedSetupCore.Env env, File dir) throws IOException {
        File kit = new File(System.getenv().getOrDefault("HOSTED_KERNEL_KIT", ""));
        if (kit.isFile()) {
            env.kernelKitUrl = kit.getPath();
        }
        HostedSetupCore.kernel(env);
        File image = HostedSetupCore.image(env.root);
        int failed = 0;
        for (HostedSetupPlan.Place p : plan.needKernelKit().place) {
            File f = new File(image, p.to);
            HostedSetupPlan.KitFile pin = plan.kernelKit.kit.file(p.file);
            boolean ok = f.isFile() && (pin == null || f.length() == pin.size && Unpack.sha256(f).equals(pin.sha256));
            failed += ok ? 0 : 1;
            say((ok ? "PASS " : "FAIL ") + p.to + " placed (" + (f.isFile() ? f.length() + " bytes" : "missing") + ")");
        }
        return failed;
    }

    /**
     * macOS's manifest from the pieces of the reference manifest (HOSTED_REFERENCE) against that manifest written the way the phone writes
     * it. Files the reference does not list but the plan places are measured from the kit's pins and said so.
     */
    private static int macManifest(HostedSetupPlan plan, File reference) throws IOException {
        Object doc = MiniJson.parse(new String(Files.readAllBytes(reference.toPath()), StandardCharsets.UTF_8));
        Map<?, ?> ref = (Map<?, ?>) doc;
        HostedManifest.Facts f = HostedMacFixture.referenceFacts(ref, plan);
        List<HostedManifest.FileFact> placed = new ArrayList<>(f.placed);
        for (HostedSetupPlan.Place p : plan.needKernelKit().place) {
            boolean there = false;
            for (HostedManifest.FileFact x : placed) {
                there |= x.path.equals(p.to);
            }
            if (!there) {
                HostedSetupPlan.KitFile pin = plan.kernelKit.kit.file(p.file);
                say("  note: " + reference.getName() + " lists no " + p.to + "; the kit's pin (" + pin.size + " bytes) stands in for it");
                placed.add(new HostedManifest.FileFact(p.to, pin.size, pin.sha256));
            }
        }
        HostedManifest.Facts facts = new HostedManifest.Facts(f.seed, f.seedInfo, f.kernel, null, new ArrayList<>(), null, null, placed);
        byte[] built = HostedManifest.build(plan, facts);
        byte[] expected = HostedManifest.dumps(ref, 1).getBytes(StandardCharsets.UTF_8);
        boolean same = java.util.Arrays.equals(built, expected);
        say((same ? "PASS " : "FAIL ") + "the manifest rebuilt from the pieces of " + reference + " is " + (same ? "" : "not ") + "that file as the phone writes it ("
                + built.length + " vs " + expected.length + " bytes)");
        if (!same) {
            for (String d : diff(expected, built)) {
                say("  differs at line " + d);
            }
        }
        return same ? 0 : 1;
    }

    /**
     * The real manifest step (HostedSetupCore.manifest) over DIR/root once everything else is in: the images, lists and identity of fetch
     * to hashes, the kernel and its placed files ("kernel"), and the seed that "seedout" checked (moved here from DIR/seed-answer-image and
     * DIR/seed-answer-keep). It writes image/manifest.json and HostedImage.check has to find the whole set; then that file is compared with
     * HOSTED_REFERENCE as the phone writes it, line by line.
     */
    @SuppressWarnings("unchecked")
    private static int setManifest(HostedSetupPlan plan, HostedSetupCore.Env env, File dir, File reference) throws IOException {
        File image = HostedSetupCore.image(env.root), keep = new File(env.root, "setup/seed");
        File seed = new File(new File(dir, "seed-answer-image"), "data.seed"), info = new File(new File(dir, "seed-answer-keep"), "seed.json");
        if (seed.isFile()) {
            keep.mkdirs();
            Files.copy(info.toPath(), new File(keep, "seed.json").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.move(seed.toPath(), new File(image, "data.seed").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        HostedSetupCore.manifest(env);
        byte[] written = Files.readAllBytes(new File(image, HostedImage.MANIFEST).toPath());
        say("PASS the manifest step wrote " + written.length + " bytes and HostedImage.check found the whole set");
        Map<String, Object> ref = HostedSetupCore.readObject(reference);
        byte[] expected = HostedManifest.dumps(ref, 1).getBytes(StandardCharsets.UTF_8);
        boolean same = java.util.Arrays.equals(written, expected);
        say((same ? "PASS " : "DIFF ") + "image/manifest.json against " + reference + " as the phone writes it (" + written.length + " vs " + expected.length + " bytes)");
        if (!same) {
            for (String d : diff(expected, written)) {
                say("  differs at line " + d);
            }
        }
        return 0;
    }

    private static String findPlan() {
        for (String p : new String[] {"setup/hosted27.json", "../setup/hosted27.json", "app/src/main/assets/setup/hosted27.json"}) {
            if (new File(p).isFile()) {
                return p;
            }
        }
        return "setup/hosted27.json";
    }

    /** Apple's zip directory against the pins: the 13 members' sizes and CRC-32 (about 1 MB of traffic). */
    private static void checkZipDirectory(HostedSetupPlan plan) throws IOException {
        IpswFetch f = new IpswFetch(plan.url, new IpswFetch.Listener() {
            @Override
            public void progress(IpswFetch.Item item) {
            }

            @Override
            public void log(String line) {
                say("  " + line);
            }
        });
        IpswFetch.Index ix = f.index();
        say("IPSW " + ix.size + " bytes (pinned " + plan.ipswBytes + "), " + ix.entries.size() + " entries");
        int bad = 0;
        for (HostedSetupPlan.Member m : plan.members) {
            IpswFetch.Entry e = ix.entries.get(m.name);
            String got = e == null ? "missing" : String.format(Locale.ROOT, "%d bytes, crc %08x, method %d, zip %d", e.usize, e.crc, e.method, e.csize);
            boolean ok = e != null && e.usize == m.bytes && String.format(Locale.ROOT, "%08x", e.crc).equals(m.crc32)
                    && e.method == m.method && (m.zipBytes == 0 || e.csize == m.zipBytes);
            say((ok ? "PASS " : "FAIL ") + m.name + ": " + got);
            bad += ok ? 0 : 1;
        }
        if (ix.size != plan.ipswBytes || bad > 0) {
            throw new IOException("the IPSW differs from the pins (" + bad + " members)");
        }
    }

    /** Every file the K1 steps made against the PC set's manifest (read here, not through the pins): size and SHA-256. */
    private static int compare(HostedSetupPlan plan, File root, File reference, File dir) throws IOException {
        Object doc = MiniJson.parse(new String(Files.readAllBytes(reference.toPath()), StandardCharsets.UTF_8));
        if (!(doc instanceof Map)) {
            throw new IOException(reference + " is not a manifest");
        }
        Object list = ((Map<?, ?>) doc).get("files");
        File image = HostedSetupCore.image(root);
        StringBuilder out = new StringBuilder();
        int failed = 0, checked = 0;
        List<String> paths = new ArrayList<>();
        for (HostedSetupPlan.FileSpec f : plan.files) {
            paths.add(f.path);
            if (f.hashes != null) {
                paths.add(f.hashes.path);
            }
        }
        for (String path : paths) {
            Map<?, ?> want = null;
            for (Object o : (List<?>) list) {
                if (o instanceof Map && path.equals(MiniJson.str((Map<?, ?>) o, "path"))) {
                    want = (Map<?, ?>) o;
                }
            }
            String line;
            if (want == null) {
                line = "FAIL " + path + ": not in the reference manifest";
                failed++;
            } else {
                File f = new File(image, path);
                if (!f.isFile()) {
                    line = "FAIL " + path + ": not made";
                    failed++;
                } else {
                    String sha = Unpack.sha256(f);
                    long size = f.length();
                    boolean ok = size == (long) MiniJson.num(want, "size", -1) && sha.equalsIgnoreCase(MiniJson.str(want, "sha256"));
                    line = (ok ? "PASS " : "FAIL ") + path + ": " + size + " bytes, " + sha
                            + (ok ? "" : " (reference " + (long) MiniJson.num(want, "size", -1) + " bytes, " + MiniJson.str(want, "sha256") + ")");
                    failed += ok ? 0 : 1;
                    checked++;
                }
            }
            say(line);
            out.append(line).append('\n');
        }
        out.append(String.format(Locale.ROOT, "%d files compared, %d failed%n", checked, failed));
        Files.write(new File(dir, "result.txt").toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
        say(checked + " files compared with " + reference + ", " + failed + " failed");
        return failed;
    }
}
