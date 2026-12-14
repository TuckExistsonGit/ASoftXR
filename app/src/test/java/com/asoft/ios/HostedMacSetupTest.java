package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedCurrency.State;
import com.asoft.ios.HostedMacFixture.Small;
import com.asoft.ios.HostedSetupCore.Env;
import com.asoft.ios.HostedUpdate.Action;

/**
 * macOS's hosted setup, step by step on tiny files (HostedMacFixture): the plan, the manifest against the reference's bytes, fetch,
 * the device tree's payload, hashes and verify, the kits, the seed job's parts, the kernel step with the files placed beside the kernel,
 * the currency rules, the update with its journal, and the words. iOS 27's own tests stay as they were; the first test here pins the
 * seed recipe iOS 27's phones have recorded.
 */
public class HostedMacSetupTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String RECIPE = "a".repeat(64);
    private static final Pattern IOS_WORDS = Pattern.compile("\\b(iOS|iPhone|SpringBoard)\\b");

    private final HostedK2Fixture.Rec rec = new HostedK2Fixture.Rec();
    private final List<String> cleared = new ArrayList<>();
    private final AtomicInteger kernelRuns = new AtomicInteger();
    private Small s;
    private File root, image;

    @Before
    public void make() throws Exception {
        s = new Small(tmp.newFolder("small"));
        root = tmp.newFolder("hostedmac");
        image = HostedSetupCore.image(root);
    }

    // -- iOS 27's recipe ---------------------------------------------------------------------------------------------------

    /**
     * The recipe of the real hosted27.json and the real job script, as HostedSeedJob.recipe gave it before macOS was added to the code
     * (computed from the same text by a separate run). A phone's recorded recipe that stopped matching would call its iPhone out of date.
     */
    @Test
    public void iosTwentySevensSeedRecipeIsTheOneItWasBeforeMacOS() throws Exception {
        HostedSetupPlan p = HostedSetupPlan.load(HostedK2Fixture.PINS);
        String script = new String(Files.readAllBytes(new File("../setup/phone/jobs/hosted27-seed.sh").toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertEquals("0b48a5576c442eed8ea31785d6c3b913ecda80f3651c849822c060ec4d65251f", HostedSeedJob.recipe(script, p));
        assertEquals("hosted27", p.system.id);
        assertEquals("iOS 27.0.1 (24A446) for iPhone18,2", p.title());
    }

    // -- the plan -------------------------------------------------------------------------------------------------------------

    @Test
    public void theMacPlanIsReadAsMacs() throws Exception {
        HostedSetupPlan p = s.plan;
        assertSame(HostedSystem.MACOS, p.system);
        assertEquals("macOS 27.2.1 (26B131) for VirtualMac2,1", p.title());
        assertEquals("hostedmac.json", p.fileName());
        assertNull(p.manifest.kernel);
        assertEquals("kernel.kc", p.manifest.kernelPath());
        assertFalse(p.manifest.kernelList() || p.manifest.hooked());
        assertTrue(p.manifest.referenceStyle());
        assertEquals("devicetree", p.file("identity.adt").from);
        assertNull(p.memberFor("identity.adt"));
        assertNull(p.kernelKit.hashes);
        assertNull(p.kernelKit.summary);
        assertEquals(3, p.kernelKit.place.size());
        assertEquals("gpu-addon", p.kernelKit.placeFor("kernel.kc.gpuaddon").format);
        assertNull(p.kernelKit.placeFor("overlay/userland/owner-trust.json").format);
        assertArrayEquals(new long[] {19298, 9, 2}, p.seed.counts(true, false));
        assertArrayEquals(new long[] {19296, 7, 2}, p.seed.counts(false, false));
        assertArrayEquals(new long[] {19303, 14, 2}, p.seed.counts(true, true));
        assertArrayEquals(new long[] {19301, 12, 2}, p.seed.counts(false, true));
        assertNotNull(p.seed.referenceAccount);
        assertEquals(1, p.seed.expect.size());
        assertEquals(p.seed.referenceSeedSha256, p.seed.expectFor("").seedSha256);
    }

    private static void assertSame(Object a, Object b) {
        assertTrue(a + " is not " + b, a == b);
    }

    @SuppressWarnings("unchecked")
    private void refused(java.util.function.Consumer<Map<String, Object>> change, String file, String message) throws Exception {
        Map<String, Object> t = HostedMacFixture.referenceTree();
        change.accept(t);
        IOException e = assertThrows(IOException.class, () -> HostedMacFixture.plan(t));
        assertTrue(e.getMessage(), e.getMessage().startsWith(file + ": ") && e.getMessage().contains(message));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> block(Map<String, Object> t, String key) {
        return (Map<String, Object>) t.get(key);
    }

    @Test
    public void whatTheMacPlanRefusesIsSaidInItsOwnFilesName() throws Exception {
        refused(t -> t.put("system", "nothing"), "hosted27.json", "is not one this app knows");
        refused(t -> {
            for (Object f : (List<?>) t.get("files")) {
                if ("identity".equals(((Map<?, ?>) f).get("role"))) {
                    ((Map<String, Object>) f).put("from", "kernelcache-not");
                }
            }
        }, "hostedmac.json", "is not one of the plan's inputs");
        refused(t -> ((Map<String, Object>) ((List<?>) block(t, "kernelKit").get("place")).get(0)).put("file", "macos/none"), "hostedmac.json",
                "is not a file of the kernel kit");
        refused(t -> ((Map<String, Object>) ((List<?>) block(t, "kernelKit").get("place")).get(1)).put("to", "identity.adt"), "hostedmac.json",
                "is a file that another step makes");
        refused(t -> ((Map<String, Object>) ((List<?>) block(t, "kernelKit").get("place")).get(1)).put("to", "kernel.kc.gpuaddon"), "hostedmac.json",
                "listed twice");
        refused(t -> block(t, "seed").put("user", "asoft"), "hostedmac.json", "its account is the user's");
        refused(t -> block(t, "seed").remove("plainSha256"), "hostedmac.json", "plainSha256");
        refused(t -> block(block(t, "seed"), "reference").put("account", HostedMacFixture.obj("format", 1L)), "hostedmac.json", "reference.account");
        refused(t -> block(t, "seed").remove("addedWallpaper"), "hostedmac.json", "addedWallpaper");
        refused(t -> block(block(block(t, "seed"), "reference"), "account").put("wallpaper", "sequoia"), "hostedmac.json", "names a wallpaper");
        refused(t -> block(block(block(t, "seed"), "reference"), "account").put("kcpassword", MiniJson.JNULL), "hostedmac.json", "logs in by itself");
        refused(t -> ((List<Object>) block(t, "kernelKit").get("files")).remove(0), "hostedmac.json", "has no file bin/oneios-tool");
    }

    // -- the manifest ---------------------------------------------------------------------------------------------------------

    @Test
    public void theManifestIsTheReferencesBytesWhenGivenTheReferencesOwnPieces() throws Exception {
        HostedSetupPlan p = HostedMacFixture.plan(HostedMacFixture.referenceTree());
        HostedManifest.Facts facts = HostedMacFixture.referenceFacts(HostedMacFixture.referenceDoc(), p);
        assertEquals(3, facts.placed.size());
        byte[] built = HostedManifest.build(p, facts);
        byte[] reference = HostedMacFixture.referenceText().getBytes(StandardCharsets.UTF_8);
        assertEquals(new String(reference, StandardCharsets.UTF_8), new String(built, StandardCharsets.UTF_8));
        assertArrayEquals(reference, built);
        // the tail is in the reference's order, after the sorted files
        List<String> paths = new ArrayList<>();
        for (Object o : (List<?>) HostedManifest.document(p, facts).get("files")) {
            paths.add(String.valueOf(((Map<?, ?>) o).get("path")));
        }
        assertEquals(Arrays.asList("kernel.kc", "kernel.kc.gpuaddon", "identity.adt", "xnuhost.conf", "overlay/userland/owner-trust.json"),
                paths.subList(paths.size() - 5, paths.size()));
    }

    @Test
    public void aManifestThatDoesNotFitTheMacPlanIsRefusedInWords() throws Exception {
        HostedSetupPlan p = HostedMacFixture.plan(HostedMacFixture.referenceTree());
        HostedManifest.Facts f = HostedMacFixture.referenceFacts(HostedMacFixture.referenceDoc(), p);
        HostedManifest.Facts missing = new HostedManifest.Facts(f.seed, f.seedInfo, f.kernel, null, new ArrayList<>(), null, null,
                f.placed.subList(0, 2));
        assertTrue(HostedManifest.problems(p, missing).toString(), HostedManifest.problems(p, missing).get(0).endsWith("was not placed"));
        HostedManifest.Facts withList = new HostedManifest.Facts(f.seed, f.seedInfo, f.kernel, f.kernel, new ArrayList<>(), null, null, f.placed);
        assertTrue(HostedManifest.problems(p, withList).get(0).contains("has none"));
        HostedManifest.Facts stranger = new HostedManifest.Facts(f.seed, f.seedInfo, f.kernel, null, new ArrayList<>(), null, null,
                new ArrayList<>(f.placed));
        stranger.placed.add(new HostedManifest.FileFact("other.bin", 1, "00".repeat(32)));
        assertTrue(HostedManifest.problems(p, stranger).toString(), HostedManifest.problems(p, stranger).get(0).contains("does not place it"));
        assertThrows(IOException.class, () -> HostedManifest.build(p, stranger));
    }

    // -- the steps ------------------------------------------------------------------------------------------------------------

    private Env env() {
        Env e = s.env(root, rec, cleared::add);
        e.kitUrl = s.helper.tar.getPath();
        e.kernelKitUrl = s.kernelKit.tar.getPath();
        e.kernelJob = (env, kitDir, to) -> {
            kernelRuns.incrementAndGet();
            assertNull(HostedKit.problem(kitDir, s.plan.kernelKit.kit, () -> false));
            Files.write(new File(to, "kernel.kc").toPath(), s.kernel);
        };
        return e;
    }

    private static byte[] read(File f) throws IOException {
        return Files.readAllBytes(f.toPath());
    }

    @Test
    public void fetchPlacesTheMembersAndLeavesTheDecryptedImagesAlone() throws Exception {
        s.placeImages(root);
        HostedSetupCore.fetch(env());
        assertArrayEquals(s.app, read(new File(image, "app.img")));
        for (Map.Entry<String, byte[]> e : s.trust.entrySet()) {
            assertArrayEquals(e.getKey(), e.getValue(), read(new File(image, e.getKey())));
        }
        File inputs = HostedSetupCore.inputs(root);
        assertArrayEquals(s.kernelcache, read(new File(inputs, "kernelcache.release.vma2")));
        assertArrayEquals(s.deviceTree, read(new File(inputs, "DeviceTree.vma2macosap.im4p")));
        assertTrue(new File(inputs, "BuildManifest.plist").isFile() && new File(inputs, "Restore.plist").isFile());
        assertFalse(new File(image, "identity.adt").exists());
        assertFalse(new File(root, "setup").exists());
        assertTrue(rec.steps.toString(), rec.steps.get(0).startsWith("hostedmac:fetch "));
        assertTrue(rec.steps.stream().noneMatch(l -> l.startsWith("hosted27")));
        // again: nothing is fetched
        rec.steps.clear();
        HostedSetupCore.fetch(env());
        assertTrue(rec.steps.toString(), rec.steps.isEmpty());
    }

    @Test
    public void theDecryptMakesIdentityAdtFromTheDeviceTreesPayload() throws Exception {
        s.placeImages(root);
        HostedSetupCore.fetch(env());
        HostedSetupCore.decrypt(env());
        File id = new File(image, "identity.adt");
        assertArrayEquals(s.identity, read(id));
        assertTrue(rec.steps.toString(), rec.steps.stream().anyMatch(l -> l.startsWith("hostedmac:decrypt -1 Making identity.adt from DeviceTree")));
        // there at its size and hash: not made again
        long when = id.lastModified();
        rec.steps.clear();
        HostedSetupCore.fromInputs(env());
        assertTrue(rec.steps.toString(), rec.steps.isEmpty());
        assertEquals(when, id.lastModified());
        // a payload that is not the pinned file: the file is removed and the words say which
        id.delete();
        ((Map<String, Object>) s.file("identity.adt")).put("sha256", "00".repeat(32));
        s.replan();
        IOException e = assertThrows(IOException.class, () -> HostedSetupCore.fromInputs(env()));
        assertTrue(e.getMessage(), e.getMessage().startsWith("identity.adt, the payload of DeviceTree.vma2macosap.im4p") && e.getMessage().contains("macOS 27.2.1"));
        assertFalse(id.exists());
    }

    @Test
    public void aDeviceTreeThatIsGoneIsFetchedAgain() throws Exception {
        s.placeImages(root);
        HostedSetupCore.fetch(env());
        new File(HostedSetupCore.inputs(root), "DeviceTree.vma2macosap.im4p").delete();
        assertThrows(HostedSetupCore.Refetch.class, () -> HostedSetupCore.decrypt(env()));
        assertEquals(Arrays.asList("fetch"), cleared);
    }

    @Test
    public void hashesAndVerifyCheckTheExtraFileLikeTheOthers() throws Exception {
        s.placeImages(root);
        HostedSetupCore.fetch(env());
        HostedSetupCore.decrypt(env());
        HostedSetupCore.hashes(env());
        HostedSetupCore.verify(env());
        assertTrue(rec.logs.toString(), rec.logs.contains("verified 13 files"));
        File id = new File(image, "identity.adt");
        byte[] b = read(id);
        b[10] ^= 1;
        Files.write(id.toPath(), b);
        IOException e = assertThrows(IOException.class, () -> HostedSetupCore.verify(env()));
        assertTrue(e.getMessage(), e.getMessage().contains("identity.adt has SHA-256"));
        id.delete();
        e = assertThrows(IOException.class, () -> HostedSetupCore.verify(env()));
        assertTrue(e.getMessage(), e.getMessage().contains("identity.adt is missing"));
        // an image that is not Apple's: asked for again, with the system's own words
        Files.write(new File(image, "app.img").toPath(), new byte[100]);
        HostedSetupCore.Refetch r = assertThrows(HostedSetupCore.Refetch.class, () -> HostedSetupCore.hashes(env()));
        assertTrue(r.getMessage(), r.getMessage().contains("Apple's macOS 27.2.1 has "));
    }

    @Test
    public void theKitStepsSayMacOSAndReportUnderItsStepIds() throws Exception {
        Env e = env();
        HostedKit.run(e);
        assertNull(HostedKit.problem(HostedKit.dir(root), s.plan.kit, () -> false));
        assertTrue(rec.steps.toString(), rec.steps.get(0).startsWith("hostedmac:kit -1 Checking the macOS helper files"));
        HostedKit.run(e, HostedKit.kernel(e, 100));
        assertNull(HostedKit.problem(HostedKit.kernelDir(root), s.plan.kernelKit.kit, () -> false));
        assertTrue(rec.steps.toString(), rec.steps.stream().anyMatch(l -> l.startsWith("hostedmac:kernel ") && l.contains("macOS kernel files")));
        String off = HostedKit.notPublished(HostedSystem.MACOS), koff = HostedKit.kernelNotPublished(HostedSystem.MACOS);
        assertEquals("The macOS helper files are not published yet", off);
        assertTrue(HostedKit.isNotPublished(koff + " (the server answers 404)"));
        assertTrue(OwnAnswer.is(off) && OwnAnswer.is(koff));
        assertTrue(HostedSetupText.kernelAsk(koff));
        // iOS 27's words are what they were
        assertEquals("The iOS 27 helper files are not published yet", HostedKit.NOT_PUBLISHED);
        assertTrue(OwnAnswer.is(HostedKit.NOT_PUBLISHED));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void preflightStopsAtOnceWhenAKitIsNotPublishedAndNotWhenItIsHere() throws Exception {
        // (a server of two lines: HEAD answers 200 under /there and 404 elsewhere)
        java.net.ServerSocket srv = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        Thread server = new Thread(() -> {
            try {
                while (true) {
                    try (java.net.Socket c = srv.accept()) {
                        String line = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream(), StandardCharsets.US_ASCII)).readLine();
                        boolean there = line != null && line.startsWith("HEAD /there/");
                        c.getOutputStream().write(("HTTP/1.1 " + (there ? "200 OK" : "404 Not Found") + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII));
                    }
                }
            } catch (IOException closed) {
                // the test is over
            }
        });
        server.setDaemon(true);
        server.start();
        try {
            String base = "http://127.0.0.1:" + srv.getLocalPort();
            ((Map<String, Object>) s.tree.get("kit")).put("url", base + "/there/" + HostedMacFixture.HELPER_KIT_NAME);
            ((Map<String, Object>) s.tree.get("kernelKit")).put("url", base + "/gone/" + HostedMacFixture.KERNEL_KIT_NAME);
            s.replan();
            Env e = s.env(root, rec, cleared::add);
            IOException ex = assertThrows(IOException.class, () -> HostedKit.preflight(e));
            assertTrue(ex.getMessage(), ex.getMessage().startsWith("The macOS kernel files are not published yet (the server answers 404 for "));
            assertTrue(OwnAnswer.is(ex.getMessage()));
            ((Map<String, Object>) s.tree.get("kit")).put("url", base + "/gone/" + HostedMacFixture.HELPER_KIT_NAME);
            s.replan();
            ex = assertThrows(IOException.class, () -> HostedKit.preflight(s.env(root, rec, cleared::add)));
            assertTrue(ex.getMessage(), ex.getMessage().startsWith("The macOS helper files are not published yet"));
            // the kernel kit is not asked for when the kernel and the files beside it are there
            HostedK2Fixture.kernel(new File(image, "kernel.kc"), 9 << 20, "26B131");
            for (String[] p : HostedMacFixture.PLACE) {
                File f = new File(image, p[1]);
                f.getParentFile().mkdirs();
                Files.write(f.toPath(), new byte[1]);
            }
            ((Map<String, Object>) s.tree.get("kit")).put("url", base + "/there/" + HostedMacFixture.HELPER_KIT_NAME);
            s.replan();
            HostedKit.preflight(s.env(root, rec, cleared::add));
            // a stream of the build, a file in import/, an unpacked kit: no question to the server
            ((Map<String, Object>) s.tree.get("kit")).put("url", base + "/gone/" + HostedMacFixture.HELPER_KIT_NAME);
            s.replan();
            Env own = s.env(root, rec, cleared::add);
            own.kitStream = () -> new java.io.ByteArrayInputStream(new byte[0]);
            HostedKit.preflight(own);
            Env brought = s.env(root, rec, cleared::add);
            brought.kitUrl = s.helper.tar.getPath();
            HostedKit.preflight(brought);
            File unpacked = HostedKit.dir(root);
            s.helper.unpacked(unpacked);
            HostedKit.preflight(s.env(root, rec, cleared::add));
        } finally {
            srv.close();
        }
    }

    // -- the seed job's parts -----------------------------------------------------------------------------------------------

    private HostedMacAccount account(boolean login) throws Exception {
        return HostedMacAccount.make("Zed Qwxy", "zqunique", "pw-s3cret".toCharArray(), "pw-s3cret".toCharArray(), login, new SecureRandom());
    }

    /** What the job hands back, unpacked: seedwork/data.seed, seed.json, sums.txt. */
    private File answer(String name, long entries, long added, long changed) throws Exception {
        File dir = tmp.newFolder(name), sw = new File(dir, "seedwork");
        sw.mkdirs();
        Files.write(new File(sw, "data.seed").toPath(), s.seed);
        Files.write(new File(sw, "seed.json").toPath(), ("{\"format\": \"tar\", \"root\": \"/private/var\", \"entries\": " + entries
                + ", \"added\": " + added + ", \"changed\": " + changed + "}\n").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(sw, "sums.txt").toPath(), (HostedK2Fixture.sha256(s.seed) + "  data.seed\n").getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    @Test
    public void theSeedJobsInTarHasTheAccountBesideRunShAndNoPlaceholderLeft() throws Exception {
        HostedMacAccount a = account(true);
        File kitDir = s.helper.unpacked(tmp.newFolder("kit"));
        Map<String, Object> files = HostedSeedJob.inFiles("# prelude", "BUILD={BUILD} EPOCH={EPOCH} ENTRIES={ENTRIES} PLAIN={PLAIN_SHA256}\n", s.plan, kitDir, a);
        List<String> names = new ArrayList<>(files.keySet());
        assertEquals(Arrays.asList(".job/run", ".job/disks", ".job/out", ".job/scratch", "run.sh", "account.json", "kit.sums"), names.subList(0, 7));
        assertEquals("seedwork/data.seed\nseedwork/seed.json\nseedwork/sums.txt\n", files.get(".job/out"));
        assertEquals("d0 os.img\n", files.get(".job/disks"));
        String run = (String) files.get("run.sh");
        assertTrue(run, run.contains("BUILD=26B131 EPOCH=1791936000 ENTRIES=19289 PLAIN=" + s.plan.seed.plainSha256));
        assertFalse(run, run.contains("{"));
        assertEquals(a.toJson(), files.get("account.json"));
        assertTrue(files.containsKey("kit/oneios/scripts/image/setup_seed.py"));
        // iOS 27's job has no account file
        assertFalse(HostedSeedJob.inFiles("p", "s", HostedSetupPlan.load(HostedK2Fixture.PINS), kitDir.getParentFile(), null).containsKey("account.json"));
    }

    @Test
    public void theAnswerIsCheckedAgainstTheCountsOfTheAccountsLogin() throws Exception {
        HostedMacAccount login = account(true), noLogin = account(false);
        File ok = answer("ok", 19303, 14, 2), ok2 = answer("ok2", 19301, 12, 2), old = answer("old", 19298, 9, 2);
        HostedSeedJob.Answer got = HostedSeedJob.verifyOut(ok, s.plan, p -> { }, () -> false, login);
        assertEquals(HostedK2Fixture.sha256(s.seed), got.seedSha256);
        assertTrue(got.overlay.isEmpty());
        HostedSeedJob.verifyOut(ok2, s.plan, p -> { }, () -> false, noLogin);
        // the other login's counts are the wrong ones
        IOException e = assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(ok2, s.plan, p -> { }, () -> false, login));
        assertTrue(e.getMessage(), e.getMessage().contains("the pins say 19303, 14, 2"));
        assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(ok, s.plan, p -> { }, () -> false, noLogin));
        assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(answer("bad", 19303, 14, 3), s.plan, p -> { }, () -> false, login));
        // an account from before the wallpaper, or the reference account: the counts without it, and only those
        HostedMacAccount ref = HostedMacAccount.reference(s.plan);
        HostedSeedJob.verifyOut(old, s.plan, p -> { }, () -> false, ref);
        assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(ok, s.plan, p -> { }, () -> false, ref));
        assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(old, s.plan, p -> { }, () -> false, login));
        // no hook-info.json is asked for, and an overlay is refused
        File withOverlay = answer("ov", 19303, 14, 2);
        Files.createDirectories(new File(withOverlay, "seedwork/overlay/userland").toPath());
        Files.write(new File(withOverlay, "seedwork/overlay/userland/x").toPath(), new byte[1]);
        Files.write(new File(withOverlay, "seedwork/sums.txt").toPath(), (HostedK2Fixture.sha256(s.seed) + "  data.seed\n" + HostedK2Fixture.sha256(new byte[1])
                + "  overlay/userland/x\n").getBytes(StandardCharsets.UTF_8));
        e = assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(withOverlay, s.plan, p -> { }, () -> false, login));
        assertTrue(e.getMessage(), e.getMessage().contains("has no overlay"));
        File noReport = answer("none", 19303, 14, 2);
        new File(noReport, "seedwork/seed.json").delete();
        assertTrue(assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(noReport, s.plan, p -> { }, () -> false, login)).getMessage()
                .contains("seed.json is missing"));
        // damaged on the way out
        File damaged = answer("dam", 19303, 14, 2);
        Files.write(new File(damaged, "seedwork/data.seed").toPath(), new byte[s.seed.length]);
        assertTrue(assertThrows(IOException.class, () -> HostedSeedJob.verifyOut(damaged, s.plan, p -> { }, () -> false, login)).getMessage()
                .contains("damaged on the way out"));
    }

    @Test
    public void placingASeedLeavesWhatTheKernelStepPlacedAndKeepsTheReport() throws Exception {
        File ov = new File(image, "overlay/userland/owner-trust.json");
        ov.getParentFile().mkdirs();
        Files.write(ov.toPath(), "kept".getBytes(StandardCharsets.UTF_8));
        File dir = answer("place", 19303, 14, 2);
        HostedSeedJob.place(dir, image, HostedSeedJob.keep(root), RECIPE);
        assertArrayEquals(s.seed, read(new File(image, "data.seed")));
        assertEquals("kept", new String(read(ov), StandardCharsets.UTF_8));
        assertTrue(new File(HostedSeedJob.keep(root), "seed.json").isFile());
        assertFalse(new File(HostedSeedJob.keep(root), "hook-info.json").exists());
        assertEquals(RECIPE, HostedSeedJob.madeRecipe(HostedSeedJob.keep(root)));
    }

    @Test
    public void aStoreOnlyTakesTheSeedItWasStartedFrom() throws Exception {
        String result = HostedK2Fixture.sha256(s.seed);
        // no store
        assertNull(HostedSeedJob.resultRefusal(root, s.plan, result));
        File data = HostedRun.data(root);
        data.mkdirs();
        Files.write(HostedData.store(data).toPath(), new byte[10]);
        // a store with no record
        String why = HostedSeedJob.resultRefusal(root, s.plan, result);
        assertNotNull(why);
        assertTrue(why, why.contains("not put in place") && why.contains("erase the Mac first"));
        // another record
        HostedStoreSeed.write(data, "9".repeat(64));
        assertNotNull(HostedSeedJob.resultRefusal(root, s.plan, result));
        // the same record
        HostedStoreSeed.write(data, result);
        assertNull(HostedSeedJob.resultRefusal(root, s.plan, result));
        // iOS 27 keeps its own rule (asked at the start)
        assertNull(HostedSeedJob.resultRefusal(root, HostedSetupPlan.load(HostedK2Fixture.PINS), "00".repeat(32)));
    }

    @Test
    public void theSeedJobsWordsAndNotesAreTheSystemsOwn() throws Exception {
        assertEquals("macOS's files are not what this build expects (in: x)", HostedSeedJob.failureText(HostedSystem.MACOS, 3, "hostedmac-fail in: x", "f"));
        assertEquals("the helper VM's seed job failed (hosted27-fail y)", HostedSeedJob.failureText(HostedSystem.MACOS, 4, "hosted27-fail y", "f"));
        assertEquals("iOS 27's files are not what this build expects (x)", HostedSeedJob.failureText(3, "hosted27-fail x", "f"));
        assertEquals("hostedmac:seed", HostedSeedJob.step(s.plan));
        assertEquals("hostedmac-seed", HostedSeedJob.job(s.plan));
        String refSha = s.plan.seed.referenceSeedSha256;
        assertTrue(HostedSeedJob.compareWithReference(s.plan, refSha, s.plan.seed.referenceSeedBytes, new ArrayList<>(), true)
                .startsWith("matches the PC build's reference (macOS)"));
        assertTrue(HostedSeedJob.compareWithReference(s.plan, "11".repeat(32), 5, new ArrayList<>(), true).startsWith("differs from"));
        assertTrue(HostedSeedJob.compareWithReference(s.plan, "11".repeat(32), 5, new ArrayList<>(), false).startsWith("made for the account chosen"));
        // the recipe: its own head, and the same for any account (no account is in it)
        String r1 = HostedSeedJob.recipe("BUILD={BUILD} PLAIN={PLAIN_SHA256}", s.plan);
        assertEquals(64, r1.length());
        assertEquals(r1, HostedSeedJob.recipe("BUILD={BUILD} PLAIN={PLAIN_SHA256}", s.plan));
        assertFalse(r1.equals(HostedSeedJob.recipe("BUILD={BUILD} PLAIN={PLAIN_SHA256} x", s.plan)));
    }

    // -- the kernel step ------------------------------------------------------------------------------------------------------

    private byte[] kitFile(String path) {
        return s.kernelKit.files.get(path);
    }

    private void assertPlacedFromKit(String... except) throws IOException {
        for (String[] p : HostedMacFixture.PLACE) {
            if (!Arrays.asList(except).contains(p[1])) {
                assertArrayEquals(p[1], kitFile(p[0]), read(new File(image, p[1])));
            }
        }
    }

    @Test
    public void theKernelFromTheKitHasNoHashListAndItsFilesComeFromTheKit() throws Exception {
        HostedSetupCore.kernel(env());
        assertEquals(1, kernelRuns.get());
        assertArrayEquals(s.kernel, read(new File(image, "kernel.kc")));
        assertFalse(new File(image, "kernel.kc.hashes").exists());
        assertPlacedFromKit();
        assertEquals(HostedK2Fixture.sha256(s.kernel), HostedSetupCore.madeKernel(root));
        assertNull(HostedSetupCore.ownKernel(root));
        assertFalse(HostedKit.kernelDir(root).exists() || HostedKernelJob.made(root).exists());
        assertTrue(rec.steps.stream().allMatch(l -> l.startsWith("hostedmac:kernel ")));
        assertEquals("hostedmac:kernel 100 The kernel is in place", rec.last());
    }

    @Test
    public void aKernelBroughtInImportWinsAndSoDoFilesBroughtWithIt() throws Exception {
        File imports = HostedKernelImport.importDir(root);
        File brought = HostedK2Fixture.kernel(new File(imports, "kernel.kc"), (9 << 20) + 8192, "26B131");
        byte[] broughtBytes = read(brought);
        byte[] mine = "my own add-on".getBytes(StandardCharsets.UTF_8);
        Files.write(new File(imports, "kernel.kc.gpuaddon").toPath(), mine);
        Env e = env();
        e.kernelJob = (env, kitDir, to) -> {
            throw new AssertionError("a brought kernel is not made again");
        };
        HostedSetupCore.kernel(e);
        assertArrayEquals(broughtBytes, read(new File(image, "kernel.kc")));
        assertFalse(new File(image, "kernel.kc.hashes").exists());
        assertEquals(HostedK2Fixture.sha256(broughtBytes), HostedSetupCore.ownKernel(root));
        assertNull(HostedSetupCore.madeKernel(root));
        assertArrayEquals(mine, read(new File(image, "kernel.kc.gpuaddon")));
        assertPlacedFromKit("kernel.kc.gpuaddon");
        // what was brought is used up
        assertFalse(imports.exists());
    }

    @Test
    public void aKernelThatStaysKeepsTheFilesBesideItAndAddsOnlyWhatIsMissing() throws Exception {
        HostedK2Fixture.kernel(new File(image, "kernel.kc"), 9 << 20, "26B131");
        byte[] mine = "an add-on of the user's".getBytes(StandardCharsets.UTF_8);
        Files.write(new File(image, "kernel.kc.gpuaddon").toPath(), mine);
        File imports = HostedKernelImport.importDir(root);
        Files.createDirectories(imports.toPath());
        Files.write(new File(imports, "kernel.kc.gpuaddon").toPath(), "not used: the one in the set stays".getBytes(StandardCharsets.UTF_8));
        Env e = env();
        e.kernelJob = (env, kitDir, to) -> {
            throw new AssertionError("a good kernel in the set stays");
        };
        HostedSetupCore.kernel(e);
        assertArrayEquals(mine, read(new File(image, "kernel.kc.gpuaddon")));
        assertPlacedFromKit("kernel.kc.gpuaddon");
        assertFalse(imports.exists());
        assertNull(HostedSetupCore.madeKernel(root));
    }

    @Test
    public void theKernelKitIsNotFetchedWhenNothingOfItIsNeeded() throws Exception {
        HostedK2Fixture.kernel(new File(image, "kernel.kc"), 9 << 20, "26B131");
        for (String[] p : HostedMacFixture.PLACE) {
            File f = new File(image, p[1]);
            f.getParentFile().mkdirs();
            Files.write(f.toPath(), p[1].getBytes(StandardCharsets.UTF_8));
        }
        Env e = env();
        e.kernelKitUrl = new File(tmp.getRoot(), "no-such-kit.tar").getPath();
        e.kernelJob = (env, kitDir, to) -> {
            throw new AssertionError("no job");
        };
        HostedSetupCore.kernel(e);
        assertFalse(HostedKit.kernelDir(root).exists() || HostedKit.kernelTar(root).exists());
        assertEquals("hostedmac:kernel 100 The kernel is in place", rec.last());
    }

    // -- a whole setup ------------------------------------------------------------------------------------------------------------

    private static final String RECIPE_NOW = "b".repeat(64);

    /** Every step from the fetch to the manifest, the seed as a job would give it. */
    private void setup(Small small, File dir, Env env) throws Exception {
        small.placeImages(dir);
        HostedSetupCore.fetch(env);
        HostedSetupCore.decrypt(env);
        HostedSetupCore.hashes(env);
        HostedSetupCore.verify(env);
        HostedKit.run(env);
        File a = answer("seed-" + dir.getName() + "-" + System.nanoTime(), 19303, 14, 2);
        HostedSeedJob.verifyOut(a, small.plan, p -> { }, () -> false, account(true));
        HostedSeedJob.place(a, HostedSetupCore.image(dir), HostedSeedJob.keep(dir), RECIPE_NOW);
        HostedSetupCore.kernel(env);
        HostedSetupCore.manifest(env);
    }

    @SuppressWarnings("unchecked")
    @Test
    public void aWholeSetupMakesTheSetTheManifestListsInTheReferencesOrder() throws Exception {
        setup(s, root, env());
        HostedImage.Check c = HostedImage.check(image);
        assertTrue(c.problem, c.ok);
        assertEquals("macOS 27.2.1 (26B131) for VirtualMac2,1", c.name);
        Map<String, Object> doc = (Map<String, Object>) MiniJson.parse(new String(read(new File(image, "manifest.json")), StandardCharsets.UTF_8));
        assertEquals(MiniJson.JNULL, doc.get("kernel"));
        assertEquals(MiniJson.JNULL, doc.get("tweaks"));
        List<String> paths = new ArrayList<>();
        for (Object o : (List<?>) doc.get("files")) {
            paths.add(String.valueOf(((Map<?, ?>) o).get("path")));
        }
        assertEquals(Arrays.asList("app.img", "app.img.hashes", "data.seed", "os.img", "os.img.hashes", "systemos.img", "systemos.img.hashes",
                "trust/app.root_hash", "trust/app.trustcache", "trust/os.root_hash", "trust/static.trustcache", "trust/system.root_hash",
                "trust/system.trustcache", "kernel.kc", "kernel.kc.gpuaddon", "identity.adt", "xnuhost.conf", "overlay/userland/owner-trust.json"), paths);
        String text = new String(read(new File(image, "manifest.json")), StandardCharsets.UTF_8);
        assertTrue(text.startsWith("{\n \"format\": 1,\n") && text.endsWith("]\n}"));
        // the set is the plan's: nothing in it that verify or the check would not know
        HostedSetupCore.verify(env());
        assertEquals(State.CURRENT, currency(s, root).kernel.state);
        assertEquals(State.CURRENT, currency(s, root).seed.state);
        // every file the set has is listed, and the kernel step's own records are beside it
        assertTrue(new File(root, "kernel.made").isFile());
        assertFalse(new File(root, "kernel.own").exists());
    }

    private HostedCurrency.Result currency(Small small, File dir) {
        return HostedCurrency.check(HostedCurrency.read(HostedSetupCore.image(dir)), small.plan, HostedSetupCore.ownKernel(dir),
                HostedSetupCore.madeKernel(dir), HostedSeedJob.madeRecipe(HostedSeedJob.keep(dir)), RECIPE_NOW);
    }

    // -- currency -------------------------------------------------------------------------------------------------------------------

    private HostedCurrency.SetFacts facts(String kernelSha, long kernelSize) {
        return new HostedCurrency.SetFacts(null, new HostedManifest.FileFact("kernel.kc", kernelSize, kernelSha), null,
                new HostedManifest.FileFact("data.seed", s.plan.seed.referenceSeedBytes, s.plan.seed.referenceSeedSha256), new ArrayList<>(), new java.util.LinkedHashMap<>(),
                null);
    }

    @Test
    public void aMacsKernelIsCurrentOnlyWhenPinnedAndOldOnlyWhenThisPhoneMadeIt() throws Exception {
        HostedSetupPlan p = s.plan;
        String pinned = p.kernelKit.kernel.sha256, other = "12".repeat(32), made = "34".repeat(32);
        // a set that came from a PC (nobody here made or brought its kernel): the user's own
        assertEquals(State.OWN, HostedCurrency.kernel(facts(other, 1000), p, null, null).state);
        assertEquals(State.OWN, HostedCurrency.kernel(facts(other, 1000), p, null).state);
        // the kernel the phone made, and this build pins it
        assertEquals(State.CURRENT, HostedCurrency.kernel(facts(pinned, p.kernelKit.kernel.size), p, null, pinned).state);
        // the pinned kernel needs no record at all
        assertEquals(State.CURRENT, HostedCurrency.kernel(facts(pinned, p.kernelKit.kernel.size), p, null, null).state);
        // replaced by hand: the phone made another one
        assertEquals(State.OWN, HostedCurrency.kernel(facts(other, 1000), p, null, made).state);
        // an older kit's kernel: made here, and this build pins another
        assertEquals(State.OLD, HostedCurrency.kernel(facts(made, 1000), p, null, made).state);
        // brought through import (recorded as own): never replaced
        assertEquals(State.OWN, HostedCurrency.kernel(facts(other, 1000), p, other, made).state);
        // iOS 27's rule for the same facts is the old one: an unrecorded kernel is old
        HostedSetupPlan ios = HostedSetupPlan.load(HostedK2Fixture.PINS);
        HostedCurrency.SetFacts withList = new HostedCurrency.SetFacts(null, new HostedManifest.FileFact("kernel.kc", 1000, other),
                new HostedManifest.FileFact("kernel.kc.hashes", 100, other), null, new ArrayList<>(), null, null);
        assertEquals(State.OLD, HostedCurrency.kernel(withList, ios, null, null).state);
    }

    @Test
    public void aMacsSeedIsTheReferenceByItsHashOrCurrentByItsRecipe() throws Exception {
        HostedSetupPlan p = s.plan;
        HostedCurrency.SetFacts reference = facts("12".repeat(32), 10);
        assertEquals(State.CURRENT, HostedCurrency.seed(reference, p, null, null).state);
        HostedCurrency.SetFacts mine = new HostedCurrency.SetFacts(null, null, null, new HostedManifest.FileFact("data.seed", 1000, "56".repeat(32)),
                new ArrayList<>(), new java.util.LinkedHashMap<>(), null);
        assertEquals(State.CURRENT, HostedCurrency.seed(mine, p, RECIPE, RECIPE).state);
        assertEquals(State.OLD, HostedCurrency.seed(mine, p, RECIPE, RECIPE_NOW).state);
    }

    // -- an update ----------------------------------------------------------------------------------------------------------------------

    private Small later;
    private Env laterEnv;

    private void laterBuild() throws Exception {
        later = new Small(tmp.newFolder("later" + System.nanoTime()), 1);
        laterEnv = later.env(root, rec, cleared::add);
        laterEnv.kitUrl = later.helper.tar.getPath();
        laterEnv.kernelKitUrl = later.kernelKit.tar.getPath();
        laterEnv.kernelJob = (env, kitDir, to) -> {
            kernelRuns.incrementAndGet();
            Files.write(new File(to, "kernel.kc").toPath(), later.kernel);
        };
    }

    private HostedCurrency.Result found() {
        return HostedCurrency.check(HostedCurrency.read(image), later.plan, HostedSetupCore.ownKernel(root), HostedSetupCore.madeKernel(root),
                HostedSeedJob.madeRecipe(HostedSeedJob.keep(root)), RECIPE_NOW);
    }

    private void assertTheUpdatedSet() throws Exception {
        assertArrayEquals(later.kernel, read(new File(image, "kernel.kc")));
        assertArrayEquals(later.kernelKit.files.get("macos/kernel.kc.gpuaddon"), read(new File(image, "kernel.kc.gpuaddon")));
        assertArrayEquals(later.kernelKit.files.get("macos/xnuhost.conf"), read(new File(image, "xnuhost.conf")));
        assertArrayEquals(later.kernelKit.files.get("macos/owner-trust.json"), read(new File(image, "overlay/userland/owner-trust.json")));
        assertArrayEquals(s.seed, read(new File(image, "data.seed")));
        assertEquals(HostedK2Fixture.sha256(later.kernel), HostedSetupCore.madeKernel(root));
        HostedImage.Check c = HostedImage.check(image);
        assertTrue(c.problem, c.ok);
        assertEquals(State.CURRENT, found().kernel.state);
        assertFalse(HostedUpdate.stage(root).exists());
        Map<?, ?> add = null;
        for (Object o : (List<?>) ((Map<?, ?>) MiniJson.parse(new String(read(new File(image, "manifest.json")), StandardCharsets.UTF_8))).get("files")) {
            if ("kernel.kc.gpuaddon".equals(((Map<?, ?>) o).get("path"))) {
                add = (Map<?, ?>) o;
            }
        }
        assertEquals(HostedK2Fixture.sha256(later.kernelKit.files.get("macos/kernel.kc.gpuaddon")), add.get("sha256"));
    }

    @Test
    public void anUpdateOfTheKernelReplacesTheFilesBesideItAndNeverTouchesTheSeed() throws Exception {
        setup(s, root, env());
        laterBuild();
        HostedCurrency.Result f = found();
        assertEquals(f.line(), State.OLD, f.kernel.state);
        // a Data store is there: the seed stays whatever it is
        Action a = HostedUpdate.decide(f, later.plan, true);
        assertTrue(a.kernel);
        assertFalse(a.seed);
        assertSame(HostedSystem.MACOS, a.system);
        byte[] seedBefore = read(new File(image, "data.seed"));
        HostedUpdate.run(laterEnv, a, () -> true);
        assertTheUpdatedSet();
        assertArrayEquals(seedBefore, read(new File(image, "data.seed")));
        assertTrue(cleared.isEmpty());
        assertEquals("hostedmac:manifest 100 macOS is up to date", rec.last());
    }

    /** The files an update puts in place, in the order it does, each one rename. */
    private static final String[] APPLY_ORDER = {"overlay", "kernel.kc", "kernel.kc.gpuaddon", "xnuhost.conf", "manifest.json"};

    @Test
    public void aKillAfterAnyOfTheRenamesIsFinishedByTheJournal() throws Exception {
        for (int moved = 0; moved <= APPLY_ORDER.length; moved++) {
            File dir = tmp.newFolder("cut" + moved);
            rec.steps.clear();
            // (every round is a set of its own, made the same way)
            s = new Small(new File(dir, "small"));
            root = new File(dir, "hostedmac");
            image = HostedSetupCore.image(root);
            cleared.clear();
            setup(s, root, env());
            laterBuild();
            Action a = HostedUpdate.decide(found(), later.plan, true);
            File si = HostedUpdate.stageImage(root);
            si.mkdirs();
            HostedSetupCore.kernelFromKit(laterEnv, si, false);
            HostedSetupCore.updateManifest(laterEnv, si, HostedUpdate.stageKeep(root));
            HostedUpdate.begin(root, a);
            String journal = new String(read(HostedUpdate.journal(root)), StandardCharsets.US_ASCII);
            assertTrue(journal, journal.startsWith("asoft hostedmac update 1\nkernel\nmade " + HostedK2Fixture.sha256(later.kernel) + "\n"));
            for (int i = 0; i < moved; i++) {
                File from = new File(si, APPLY_ORDER[i]);
                File to = new File(image, APPLY_ORDER[i]);
                if (APPLY_ORDER[i].equals("overlay")) {
                    HostedSetupCore.deleteTree(to);
                    Files.move(from.toPath(), to.toPath());
                } else {
                    Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            assertEquals("after " + moved, HostedUpdate.FINISHED, HostedUpdate.settle(root));
            assertTheUpdatedSet();
            assertNull(HostedUpdate.settle(root));
        }
    }

    @Test
    public void anUpdateThatIsStoppedOrCutBeforeTheJournalLeavesTheSetAsItWas() throws Exception {
        setup(s, root, env());
        laterBuild();
        Map<String, byte[]> before = new java.util.TreeMap<>();
        snapshot(image, image, before);
        Action a = HostedUpdate.decide(found(), later.plan, true);
        File si = HostedUpdate.stageImage(root);
        si.mkdirs();
        HostedSetupCore.kernelFromKit(laterEnv, si, false);
        HostedSetupCore.updateManifest(laterEnv, si, HostedUpdate.stageKeep(root));
        assertEquals(HostedUpdate.DROPPED, HostedUpdate.settle(root));
        Map<String, byte[]> after = new java.util.TreeMap<>();
        snapshot(image, image, after);
        assertEquals(before.keySet(), after.keySet());
        for (String k : before.keySet()) {
            assertArrayEquals(k, before.get(k), after.get(k));
        }
        assertEquals(HostedK2Fixture.sha256(s.kernel), HostedSetupCore.madeKernel(root));
        assertTrue(a.kernel);
    }

    private static void snapshot(File base, File dir, Map<String, byte[]> out) throws IOException {
        File[] all = dir.listFiles();
        for (File f : all == null ? new File[0] : all) {
            if (f.isDirectory()) {
                snapshot(base, f, out);
            } else if (f.length() < (4 << 20)) {
                out.put(base.toPath().relativize(f.toPath()).toString(), read(f));
            }
        }
    }

    // -- the words ------------------------------------------------------------------------------------------------------------------------

    @Test
    public void noTextTheCoreGivesForAMacSaysIosIphoneOrSpringBoard() throws Exception {
        List<String> words = new ArrayList<>();
        // a whole setup and an update: every step line and log line
        setup(s, root, env());
        laterBuild();
        HostedUpdate.run(laterEnv, HostedUpdate.decide(found(), later.plan, true), () -> true);
        words.addAll(rec.steps);
        words.addAll(rec.logs);
        HostedSetupPlan p = s.plan;
        words.add(p.title());
        words.add(p.fileName());
        for (HostedSetupPlan.Member m : p.members) {
            words.add(HostedSetupText.memberName(HostedSystem.MACOS, m.role, m.leaf()));
        }
        words.add(HostedSetupText.banner(HostedSystem.MACOS, true));
        words.add(HostedSetupText.notification(HostedSystem.MACOS, true));
        words.add(HostedSetupText.panelDetail(HostedSystem.MACOS, false, HostedSetupText.NOTHING + ": x", "p"));
        words.add(HostedSetupText.panelDetail(HostedSystem.MACOS, true, "a file is missing", "p"));
        // the refusals and the stops
        File data = HostedRun.data(root);
        data.mkdirs();
        Files.write(HostedData.store(data).toPath(), new byte[10]);
        words.add(HostedSeedJob.resultRefusal(root, p, "00".repeat(32)));
        words.add(HostedMacAccount.decide(root, p).reason);
        words.add(HostedSeedJob.failureText(HostedSystem.MACOS, 3, "hostedmac-fail x: y", "z"));
        words.add(HostedSeedJob.failureText(HostedSystem.MACOS, 4, null, "z"));
        words.add(HostedKernelJob.failureText(HostedSystem.MACOS, 3, "hostedmac-fail x: y", "z"));
        words.add(HostedKit.notPublished(HostedSystem.MACOS));
        words.add(HostedKit.kernelNotPublished(HostedSystem.MACOS));
        words.add(HostedKernelImport.neededText(new File("import"), p));
        words.add(HostedKernelImport.neededTextOf(new File("import"), HostedSystem.MACOS));
        words.add(HostedKernelImport.problem(new File(image, "kernel.kc"), "27B999", () -> false, HostedSystem.MACOS));
        words.add(HostedSetupText.kernelNext(new File("import"), p));
        // the update's words
        HostedCurrency.Result r = new HostedCurrency.Result(new HostedCurrency.Part(State.OLD, "k"), new HostedCurrency.Part(State.NOT_KNOWN, "s"));
        for (boolean[] kernelSeedHeld : new boolean[][] {{true, true, false}, {false, true, false}, {true, false, false}, {true, false, true}}) {
            Action a = new Action(kernelSeedHeld[0], kernelSeedHeld[1], kernelSeedHeld[2], r, HostedSystem.MACOS);
            words.add(HostedUpdate.panelText(a, p, "it was cancelled"));
            words.add(HostedUpdate.cardLine(a, p));
            words.add(HostedUpdate.readyNote(a, false));
            words.add(HostedUpdate.readyNote(a, true));
            words.add(HostedUpdate.startRefusal(a, false));
        }
        HostedSystem m = HostedSystem.MACOS;
        words.addAll(Arrays.asList(HostedUpdate.done(m), HostedUpdate.held(m), HostedUpdate.heldLine(m), HostedUpdate.eraseNote(m),
                HostedUpdate.waiveTitle(m), HostedUpdate.waiveText(m), HostedUpdate.menuUpdate(m), HostedUpdate.cancelText(m),
                HostedUpdate.title(m, false), HostedUpdate.title(m, true), HostedUpdate.doneText(m, true)));
        // a plan error
        Map<String, Object> bad = HostedMacFixture.referenceTree();
        bad.put("chunk", 5.0);
        words.add(assertThrows(IOException.class, () -> HostedMacFixture.plan(bad)).getMessage());
        for (String w : words) {
            if (w != null) {
                assertFalse("macOS's words say iOS: " + w, IOS_WORDS.matcher(w).find());
            }
        }
        assertTrue(words.size() > 50);
        // the scan does find what it should
        assertTrue(IOS_WORDS.matcher(HostedUpdate.done(HostedSystem.IOS27)).find());
    }

    // -- the real plan, when it is there -------------------------------------------------------------------------------------------------

    @Test
    public void theRealHostedmacJsonIsReadWhenItIsThere() throws Exception {
        File f = new File("../setup/hostedmac.json");
        assumeTrue("setup/hostedmac.json is not there yet", f.isFile());
        HostedSetupPlan p = HostedSetupPlan.load(f);
        assertSame(HostedSystem.MACOS, p.system);
        assertEquals("macOS 27.2.1 (26B131) for VirtualMac2,1", p.title());
        assertTrue(p.manifest.referenceStyle());
        assertNotNull(p.file("identity.adt").from);
        assertNotNull(p.kernelKit);
        assertEquals(3, p.kernelKit.place.size());
        assertTrue(HostedMacAccount.reference(p).isReference(p));
        assertEquals(HostedMacFixture.REFERENCE_ACCOUNT().get("entropy"), HostedMacAccount.reference(p).entropy);
        assertEquals("b9c7b6f53bf38820f27aab508c827b968080ee92992e85c102e702e07358758f", p.seed.referenceSeedSha256);
        // its words say no iOS either
        assertFalse(IOS_WORDS.matcher(p.title() + " " + HostedKernelImport.neededText(new File("import"), p)).find());
    }

    /**
     * The set's conf, the engine in this build and the plan belong together: the engine refuses to start on a setting it does
     * not know ("bad setting map-trim", 2026-12-13 on the phone), and the plan must pin the conf that is in the tree.
     */
    @Test
    public void theConfOfTheSetFitsTheEngineOfThisBuild() throws Exception {
        byte[] conf = Files.readAllBytes(new File("../setup/phone/mac/xnuhost.conf").toPath());
        HostedSetupPlan.KitFile pin = HostedSetupPlan.load(new File("../setup/hostedmac.json")).kernelKit.kit.file("macos/xnuhost.conf");
        assertEquals(conf.length, pin.size);
        assertEquals(RootedRoot.sha256(conf), pin.sha256);

        File engine = new File("src/oneios/jniLibs/arm64-v8a/libxnuhost.so");
        assumeTrue("the engine is not there (pull-xnuhost.sh)", engine.isFile());
        // (one char per byte: a setting the engine knows is in it as a C string, or as the tail of one)
        String e = new String(Files.readAllBytes(engine.toPath()), StandardCharsets.ISO_8859_1);
        int n = 0;
        for (String line : new String(conf, StandardCharsets.US_ASCII).split("\n")) {
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String key = line.substring(0, line.indexOf('='));
            assertTrue("the engine does not know the setting " + key, e.contains(key + "\0"));
            n++;
        }
        assertTrue(n > 5);
        assertFalse(e.contains("no-such-setting\0"));
    }
}
