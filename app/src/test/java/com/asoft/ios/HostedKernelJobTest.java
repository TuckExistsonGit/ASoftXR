package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedK2Fixture.Kit;
import com.asoft.ios.HostedK2Fixture.KernelMade;

/**
 * The kernel job's pure parts (HostedKernelJob): the placeholders of the job script, the files of its in.tar, the check of what
 * the VM hands back against its sums and the plan's pins, and the placement. The VM run itself needs the phone (the same job ran in the app's own
 * helper VM on a PC, KNOWN-ISSUES 2026-11-23). The real script and prelude are read from setup/, so that a change of the script
 * that this class does not follow shows here.
 */
public class HostedKernelJobTest {
    private static final int KERNEL_BYTES = 9 << 20;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Kit helper, kernelKit;
    private KernelMade made;
    private HostedSetupPlan plan;
    private File kitDir, im4p;

    @Before
    public void make() throws Exception {
        helper = new Kit(tmp.newFolder("helperwork"));
        kernelKit = new Kit(tmp.newFolder("kernelwork"), HostedK2Fixture.KERNEL_KIT_PATHS, new String[0]);
        made = new KernelMade(tmp.newFolder("made"), KERNEL_BYTES);
        Map<String, Object> t = HostedK2Fixture.tree();
        HostedK2Fixture.useKit(t, helper, "https://example.invalid/hosted27-kit-24A446.tar");
        HostedK2Fixture.useKernelKit(t, kernelKit, "https://example.invalid/hosted27-kernel-kit-24A446.tar", made);
        plan = HostedK2Fixture.plan(t);
        kitDir = kernelKit.unpacked(tmp.newFolder("kernelkit"));
        im4p = new File(tmp.getRoot(), "kernelcache.release.v54");
        Files.write(im4p.toPath(), "an IM4P of the tests".getBytes(StandardCharsets.US_ASCII));
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    // -- the tool's arguments ------------------------------------------------------------------------------------

    private static final File KERNEL_RS = new File("../tools/setup-native/src/kernel.rs");

    private static String value(List<String> args, String key) {
        int i = args.indexOf(key);
        assertTrue(key + " is not an argument: " + args, i >= 0 && i + 1 < args.size());
        return args.get(i + 1);
    }

    @Test
    public void theToolGetsTheBuildTheDecodedKernelcachesPinAndTheJobsPaths() throws Exception {
        File sums = new File(tmp.getRoot(), "kit.sums"), work = new File(tmp.getRoot(), "kwork");
        List<String> a = HostedKernelJob.toolArgs(HostedSetupPlan.load(HostedK2Fixture.PINS), kitDir, sums, im4p, work);
        assertEquals("kernel", a.get(0));
        assertEquals("hosted27", value(a, "--tag"));
        assertEquals("24A446", value(a, "--build"));
        assertEquals("349c4692a6a85df0d396681f28d2d48dc04b95c6d60df0f94d84501e3d0c57e3", value(a, "--kc-sha"));
        assertEquals(kitDir.getPath(), value(a, "--kit"));
        assertEquals(sums.getPath(), value(a, "--kit-sums"));
        assertEquals(im4p.getPath(), value(a, "--im4p"));
        assertEquals(work.getPath(), value(a, "--work"));
        assertEquals("oneios/kernel/unixnu/profiles/os/ios-27.0.1-24A446/profile.toml", value(a, "--profile"));
        assertEquals("reviewed-24A446-v54.json", value(a, "--reviewed"));
        assertEquals("lead,user", value(a, "--reviewed-dirs"));
    }

    @Test
    public void macOSHasItsOwnProfileAndReviewedFileAndNoLeadOrUserRecords() throws Exception {
        HostedSetupPlan mac = HostedSetupPlan.load(new File(HostedK2Fixture.PINS.getParentFile(), "hostedmac.json"));
        List<String> a = HostedKernelJob.toolArgs(mac, kitDir, new File("k.sums"), im4p, new File("w"));
        assertEquals("hostedmac", value(a, "--tag"));
        assertEquals("26B131", value(a, "--build"));
        assertEquals("b9dd1cdf46a499b43fbd2a304ee0da2a2311bfbde5f7bc7bd1cf1e3b9c4b8142", value(a, "--kc-sha"));
        assertEquals("oneios/kernel/unixnu/profiles/os/macos-27.2.1-26B131/profile.toml", value(a, "--profile"));
        assertEquals("reviewed-26B131-vma2.json", value(a, "--reviewed"));
        assertFalse(a.toString(), a.contains("--reviewed-dirs"));
    }

    @Test
    public void everyArgumentTheToolReadsIsOneThatTheNativeJobDeclares() throws Exception {
        String rs = text(KERNEL_RS);
        for (String k : new String[] {"tag", "build", "kc_sha", "kit", "kit_sums", "im4p", "work", "profile", "reviewed", "reviewed_dirs"}) {
            assertTrue(k + " is not an argument of kernel.rs", rs.contains("    " + k + ": "));
        }
    }

    @Test
    public void theNativeJobKeepsTheScriptsLinesCodesAndChecks() throws Exception {
        // what HostedKernelJob and the app's error text read from the job's console, and the exit codes it decides by
        String rs = text(KERNEL_RS);
        for (String must : new String[] {"ASOFT: {}-fail {}: {}", "ASOFT: progress {} {}", "ASOFT: {}-time {} {} s", "kit checked against kit.sums",
                "a kit file is not what kit.sums says", "the audit report has no counts", "the decoded kernelcache is {}, the pins say {}",
                "the profile pins kernelcache {}, the setup's pin is {}", "kernel.kc is not a 64-bit Mach-O", "an output is empty",
                "no kit.sums: the job does not run a kit it cannot check", "die(3,", "die(2,", "die(4,", "die(6,"}) {
            assertTrue(must + " is gone from kernel.rs", rs.contains(must));
        }
        // the files it hands back are the ones verifyOut reads
        for (String out : HostedKernelJob.OUT) {
            assertTrue(out, rs.contains("\"" + out.substring(out.indexOf('/') + 1) + "\""));
        }
        // no kit.sums stays a stop: the job never runs a kit it cannot check
        assertFalse(rs.contains("-warn"));
    }

    @Test
    public void theKernelJobsFolderIsThePathsTheAppCleansUp() {
        assertEquals("setup/kerneljob", HostedKernelJob.jobDir(new File("r")).getPath().replace('\\', '/').substring(2));
    }

    @Test
    public void theFailureIsTheScriptsOwnLineWhenItPrintedOne() {
        assertEquals("the kernel job failed (emit: prelink emit failed (exit 4))",
                HostedKernelJob.failureText(4, "hosted27-fail emit: prelink emit failed (exit 4)", "killed"));
        assertEquals("iOS 27's files are not what this build expects (kernelcache: the decoded kernelcache is 00, the pins say 11)",
                HostedKernelJob.failureText(3, "hosted27-fail kernelcache: the decoded kernelcache is 00, the pins say 11", "x"));
        assertEquals("the kernel job failed: killed by Android", HostedKernelJob.failureText(137, null, "killed by Android"));
        assertEquals("the kernel job failed: killed by Android", HostedKernelJob.failureText(137, "", "killed by Android"));
    }

    // -- sums.txt ---------------------------------------------------------------------------------------------

    @Test
    public void theProgressWindowsFollowEachOtherAndNeverGoBack() {
        // the kit 0-25 (HostedKit.kernel), the job, its unpack, the checks, the pins, the taking in, the end
        int last = 25;
        for (int p = 0; p <= 100; p += 5) {
            int v = HostedKernelJob.pctJob(p);
            assertTrue(p + " -> " + v, v >= last);
            last = v;
        }
        assertEquals(25, HostedKernelJob.pctJob(0));
        assertEquals(85, HostedKernelJob.pctJob(100));
        assertTrue(HostedKernelJob.PCT_UNPACK > HostedKernelJob.pctJob(100));
        assertTrue(HostedKernelJob.pctVerify(0) > HostedKernelJob.PCT_UNPACK);
        assertTrue(HostedKernelJob.pctCheck(0) > HostedKernelJob.pctVerify(100));
        assertTrue(HostedKernelJob.pctTake(0, 1000) > HostedKernelJob.pctCheck(100));
        assertEquals(94, HostedKernelJob.pctCheck(100));
        assertEquals(95, HostedKernelJob.pctTake(0, 1000));
        // however far the copy and the list count, the line stays under 100 (the step says that itself)
        assertEquals(99, HostedKernelJob.pctTake(2000, 1000));
        // (no division by zero for an empty size)
        assertEquals(99, HostedKernelJob.pctTake(5, 0));
        int prev = 0;
        for (int p = 0; p <= 100; p += 10) {
            int v = HostedKernelJob.pctVerify(p);
            assertTrue(v >= prev);
            prev = v;
        }
    }

    @Test
    public void aKitFileTheVmFoundDamagedIsNotBlamedOnApplesFiles() {
        String text = HostedKernelJob.failureText(3, "hosted27-fail inputs: a kit file is not what kit.sums says", "x");
        assertTrue(text, text.startsWith("a helper file is not what it should be (it was damaged in the phone's storage); tap Resume to try again ("));
        assertFalse(text, text.contains("not what this build expects"));
        assertEquals(text.replace("kernel job", "seed job"), text);
        // the seed job says the same thing for the same line
        assertEquals(text, HostedSeedJob.failureText(3, "hosted27-fail inputs: a kit file is not what kit.sums says", "x"));
        // the other exit-3 lines (the kernelcache's pin) keep their words
        assertTrue(HostedKernelJob.failureText(3, "hosted27-fail kernelcache: the decoded kernelcache is 00", "x").startsWith("iOS 27's files are not what"));
    }

    @Test
    public void theRealJobsSumsFileIsReadAndItsHashesAreThePlansPins() throws Exception {
        // sums.txt as `asoft-setup kernel` (the app's own tool, built for the PC) writes it: here the SHA-256 of the files of kit 8ddd6c6d's kernel (asoft/ios27-snd
        // 6f47fc3; C:\asoft-runs\native-speed\guests16k\kits, 2026-12-24; kit 769721e0's was fac78d75; kit 92d16215's was e1d67576; kit d277f452's was 3ff7067e + hash list 10618bad)
        String real = "8405eafbdfc0ff44d86700e4a5697387bec687714a5e551af5fa5f140f367d68  kernel.kc\n"
                + "4bc8d69f8081c2cc2e224c8e3b653479946fa291b312ee378460ff9a39b66490  kernel.kc.hashes\n"
                + "029a631cc26728da09f43d745219970c40808acbd441d4eea846f8fb609f6a4f  kernel.kc.binds.summary\n";
        Map<String, String> sums = HostedKernelJob.parseSums(real);
        HostedSetupPlan.KernelKit pins = HostedSetupPlan.load(HostedK2Fixture.PINS).kernelKit;
        assertEquals(pins.kernel.sha256, sums.get("kernel.kc"));
        assertEquals(pins.hashes.sha256, sums.get("kernel.kc.hashes"));
        assertEquals(pins.summary.sha256, sums.get("kernel.kc.binds.summary"));
        // the audit line is 47 bytes of this, and the plan pins its hash
        byte[] summary = "\"unpaired\":9,\"paired\":2711,\"stub\":93,\"absent\":1".getBytes(StandardCharsets.US_ASCII);
        assertEquals(pins.summary.size, summary.length);
        assertEquals(pins.summary.sha256, HostedK2Fixture.sha256(summary));
    }

    @Test
    public void aMalformedSumsLineOrAPathNamedTwiceIsRefused() throws IOException {
        String h = "9c2131bbe2ed8c8f560b4adb30639b39766914415881b3e204a86fd8ed9619db";
        assertThrows(IOException.class, () -> HostedKernelJob.parseSums(h + " kernel.kc\n"));
        assertThrows(IOException.class, () -> HostedKernelJob.parseSums(h.substring(1) + "  kernel.kc\n"));
        assertThrows(IOException.class, () -> HostedKernelJob.parseSums(h.toUpperCase() + "  kernel.kc\n"));
        assertThrows(IOException.class, () -> HostedKernelJob.parseSums(h + "  ../kernel.kc\n"));
        assertThrows(IOException.class, () -> HostedKernelJob.parseSums(h + "  kernel.kc\n" + h + "  kernel.kc\n"));
        assertEquals(1, HostedKernelJob.parseSums(h + " *kernel.kc\n\n").size());
    }

    // -- the answer -------------------------------------------------------------------------------------------

    /** The out tar's unpacked folder for the synthetic kernel: kwork/ with the three files and their sums. */
    private File answer() throws Exception {
        File dir = tmp.newFolder("answer" + System.nanoTime());
        File kw = new File(dir, "kwork");
        kw.mkdirs();
        Files.write(new File(kw, "kernel.kc").toPath(), made.kernelBytes);
        Files.write(new File(kw, "kernel.kc.hashes").toPath(), made.hashesBytes);
        Files.write(new File(kw, "kernel.kc.binds.summary").toPath(), made.summaryBytes);
        sums(kw);
        return dir;
    }

    private static void sums(File kw) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String n : new String[] {"kernel.kc", "kernel.kc.hashes", "kernel.kc.binds.summary"}) {
            b.append(HostedK2Fixture.sha256(Files.readAllBytes(new File(kw, n).toPath()))).append("  ").append(n).append('\n');
        }
        Files.write(new File(kw, "sums.txt").toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
    }

    private void refuses(File dir, String message) {
        IOException e = assertThrows(IOException.class, () -> HostedKernelJob.verifyOut(dir, plan, p -> { }, () -> false));
        assertTrue(e.getMessage(), e.getMessage().contains(message));
    }

    @Test
    public void anAnswerThatMatchesItsSumsAndThePinsIsAccepted() throws Exception {
        File dir = answer();
        List<Integer> seen = new ArrayList<>();
        HostedKernelJob.verifyOut(dir, plan, seen::add, () -> false);
        assertFalse(seen.isEmpty());
        assertEquals(100, (int) seen.get(seen.size() - 1));
    }

    @Test
    public void aMissingFolderOrFileIsNamed() throws Exception {
        refuses(tmp.newFolder("empty"), "it handed back no kwork folder");
        for (String n : new String[] {"kernel.kc", "kernel.kc.hashes", "kernel.kc.binds.summary", "sums.txt"}) {
            File dir = answer();
            assertTrue(new File(dir, "kwork/" + n).delete());
            refuses(dir, n + " is missing");
        }
    }

    @Test
    public void sumsThatNameOtherFilesThanTheThreeAreRefused() throws Exception {
        File dir = answer();
        File sums = new File(dir, "kwork/sums.txt");
        String body = text(sums);
        Files.write(sums.toPath(), (body + body.substring(0, 64) + "  extra\n").getBytes(StandardCharsets.UTF_8));
        refuses(dir, "sums.txt names");
        File dir2 = answer();
        Files.write(new File(dir2, "kwork/sums.txt").toPath(), body.lines().limit(2).reduce("", (a, b) -> a + b + "\n").getBytes(StandardCharsets.UTF_8));
        refuses(dir2, "sums.txt names");
    }

    @Test
    public void aFileDamagedOnTheWayOutIsFoundBySums() throws Exception {
        File dir = answer();
        File k = new File(dir, "kwork/kernel.kc");
        byte[] b = Files.readAllBytes(k.toPath());
        b[5000] ^= 1;
        Files.write(k.toPath(), b);
        refuses(dir, "kernel.kc has SHA-256");
        refuses(dir, "damaged on the way out of the job");
    }

    @Test
    public void aKernelThatIsNotTheOneThisBuildWasMadeForIsRefusedEvenWithHonestSums() throws Exception {
        File dir = answer();
        File k = new File(dir, "kwork/kernel.kc");
        byte[] b = Files.readAllBytes(k.toPath());
        b[5000] ^= 1;
        Files.write(k.toPath(), b);
        sums(new File(dir, "kwork"));
        refuses(dir, "the kernel made on this phone is not the one this build expects");
        refuses(dir, "kernel.kc has SHA-256");
        // and a list that is another list, or a longer kernel
        File dir2 = answer();
        File l = new File(dir2, "kwork/kernel.kc.hashes");
        byte[] lb = Files.readAllBytes(l.toPath());
        lb[40] ^= 1;
        Files.write(l.toPath(), lb);
        sums(new File(dir2, "kwork"));
        refuses(dir2, "kernel.kc.hashes has SHA-256");
        File dir3 = answer();
        Files.write(new File(dir3, "kwork/kernel.kc").toPath(), new byte[made.kernelBytes.length + 512]);
        sums(new File(dir3, "kwork"));
        refuses(dir3, "is " + (made.kernelBytes.length + 512) + " bytes, this build expects " + made.kernelBytes.length);
    }

    @Test
    public void anAuditThatIsNotTheOnePinnedIsRefused() throws Exception {
        File dir = answer();
        Files.write(new File(dir, "kwork/kernel.kc.binds.summary").toPath(), "\"unpaired\":9,\"paired\":2000".getBytes(StandardCharsets.US_ASCII));
        sums(new File(dir, "kwork"));
        refuses(dir, "the kernel job's audit is not the one this build expects");
    }

    @Test
    public void aStopWhileHashingTheKernelStopsTheCheck() throws Exception {
        File dir = answer();
        AtomicBoolean stop = new AtomicBoolean();
        IOException e = assertThrows(IOException.class, () -> HostedKernelJob.verifyOut(dir, plan, p -> stop.set(true), stop::get));
        assertEquals("stopped", e.getMessage());
    }

    @Test
    public void thePinsCheckWorksOnTheFilesAloneToo() throws Exception {
        HostedKernelJob.checkPins(plan, made.kernel, made.hashes, p -> { }, () -> false);
        File bad = new File(tmp.getRoot(), "other.kc");
        byte[] b = made.kernelBytes.clone();
        b[7] ^= 1;
        Files.write(bad.toPath(), b);
        IOException e = assertThrows(IOException.class, () -> HostedKernelJob.checkPins(plan, bad, made.hashes, p -> { }, () -> false));
        assertTrue(e.getMessage(), e.getMessage().startsWith("the kernel made on this phone is not the one this build expects: kernel.kc"));
        e = assertThrows(IOException.class, () -> HostedKernelJob.checkPins(plan, made.kernel, new File(tmp.getRoot(), "none"), p -> { }, () -> false));
        assertTrue(e.getMessage(), e.getMessage().contains("kernel.kc.hashes is missing"));
    }

    // -- the kernelcache ----------------------------------------------------------------------------------------

    @Test
    public void theKernelcacheIsTheFetchedMemberAtItsSizeAndNothingElse() throws Exception {
        HostedSetupPlan real = HostedSetupPlan.load(HostedK2Fixture.PINS);
        File root = tmp.newFolder("root");
        assertNull(HostedKernelJob.kernelcache(root, real));
        File f = new File(HostedSetupCore.inputs(root), "kernelcache.release.v54");
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), new byte[100]);
        assertNull("a file of another size is not the member", HostedKernelJob.kernelcache(root, real));
        long size = real.memberByRole("kernelcache").bytes;
        assertEquals(23390449L, size);
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw")) {
            r.setLength(size);
        }
        assertEquals(f, HostedKernelJob.kernelcache(root, real));
    }

    // -- the placement ----------------------------------------------------------------------------------------

    @Test
    public void aCheckedAnswerIsPlacedForTheStepToTakeIn() throws Exception {
        File dir = answer();
        File to = new File(tmp.getRoot(), "setup/kernelmade");
        HostedKernelJob.place(dir, to);
        assertArrayEquals(made.kernelBytes, Files.readAllBytes(new File(to, "kernel.kc").toPath()));
        assertArrayEquals(made.hashesBytes, Files.readAllBytes(new File(to, "kernel.kc.hashes").toPath()));
        assertEquals(new TreeSet<>(Arrays.asList("kernel.kc", "kernel.kc.hashes")), new TreeSet<>(Arrays.asList(to.list())));
        assertFalse(new File(dir, "kwork/kernel.kc").exists());
    }

    @Test
    public void theJobsFoldersAreUnderSetupWhereCancelAndRemoveTakeThem() {
        File root = new File("/data/hosted27");
        assertEquals(new File(root, "setup/kerneljob"), HostedKernelJob.jobDir(root));
        assertEquals(new File(root, "setup/kernelmade"), HostedKernelJob.made(root));
        assertEquals(new File(root, "setup/kernelkit"), HostedKit.kernelDir(root));
        assertEquals(new File(root, "setup/kernelkit.tar"), HostedKit.kernelTar(root));
    }
}
