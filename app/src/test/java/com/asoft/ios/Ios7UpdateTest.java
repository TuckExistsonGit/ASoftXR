package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * iOS 7's update (Ios7Update in HostedUpdate's stage and journal), on a small set with a stand-in for the native tool. What the tool makes
 * is tested with it (tools/setup-native, ios7_test.rs: an updated set is the fresh one, byte for byte). Here: what is compared, that the
 * user's data and the Data seed are never touched, and that a stop or a kill at any point leaves the old set or the new one, whole.
 */
public class Ios7UpdateTest {
    private static final int KERNEL_BYTES = 9 << 20;
    private static final String OLD = String.join("", Collections.nCopies(64, "a")), NEW = String.join("", Collections.nCopies(64, "b"));

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File root, image;
    private HostedSetupPlan plan;
    private final List<List<String>> ran = new ArrayList<>();
    private int toolRc;

    private static File put(File f, String text) throws IOException {
        return put(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private static File put(File f, byte[] bytes) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), bytes);
        return f;
    }

    private static Map<String, Object> fact(String path, byte[] b) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("path", path);
        m.put("size", (double) b.length);
        m.put("sha256", HostedSetupCore.digestOf(b, "SHA-256"));
        return m;
    }

    @SuppressWarnings("unchecked")
    @Before
    public void make() throws Exception {
        root = tmp.newFolder("hosted7");
        image = HostedRun.image(root);
        // the kernel this version makes, as a job run before has left it (kernelFromKit checks it and takes it in)
        File made = HostedKernelJob.made(root);
        made.mkdirs();
        File kernel = HostedK2Fixture.kernel(new File(made, "kernel.kc"), KERNEL_BYTES, "24A446"), list = new File(made, "kernel.kc.hashes");
        HostedHashList.write(kernel, list, HostedSetupPlan.CHUNK, d -> { }, () -> false);
        // the plan of the repo with a small kit and that kernel
        Map<String, Object> t = (Map<String, Object>) MiniJson.parse(new String(Files.readAllBytes(new File("../setup/hosted7.json").toPath()),
                StandardCharsets.UTF_8));
        List<Object> files = new ArrayList<>();
        for (String n : new String[] {HostedIos7.PATCHES, "slots/slot0", HostedIos7.CONF}) {
            files.add(fact(n, ("new " + n).getBytes(StandardCharsets.UTF_8)));
        }
        Map<String, Object> kit = (Map<String, Object>) t.get("kit");
        kit.put("sha256", NEW);
        kit.put("files", files);
        Map<String, Object> result = (Map<String, Object>) ((Map<String, Object>) t.get("kernelKit")).get("result");
        for (File f : new File[] {kernel, list}) {
            Map<String, Object> pin = (Map<String, Object>) result.get(f == kernel ? "kernel" : "hashes");
            pin.put("size", (double) f.length());
            pin.put("sha256", HostedSetupCore.digest(f, "SHA-256"));
        }
        plan = HostedSetupPlan.parse(HostedManifest.dumps(t));
        kit();
        HostedSetupPlan.Member kc = plan.memberByRole("kernelcache");
        File in = put(new File(HostedSetupCore.inputs(root), kc.leaf()), "");
        try (RandomAccessFile f = new RandomAccessFile(in, "rw")) {
            f.setLength(kc.bytes);
        }
    }

    private void kit() throws IOException {
        for (String n : new String[] {HostedIos7.PATCHES, "slots/slot0", HostedIos7.CONF}) {
            put(new File(HostedKit.dir(root), n), "new " + n);
        }
    }

    /** What the native tool writes: a set's files with @word in them, all but the seed, and its manifest, which lists the set's seed. */
    private void toolFiles(File to, String word, String kitSha) throws IOException {
        String[][] of = {{"os.img", "os"}, {"os.img.hashes", "hashes"}, {"data.container", "data-container"},
                {"trust/static.trustcache", "trust-static"}, {"overlay/userland/xnuhost.conf", "overlay"}};
        List<Object> files = new ArrayList<>();
        for (String[] f : of) {
            byte[] b = (word + " " + f[0]).getBytes(StandardCharsets.UTF_8);
            put(new File(to, f[0]), b);
            Map<String, Object> m = fact(f[0], b);
            m.put("role", f[1]);
            files.add(m);
        }
        Map<String, Object> seed = fact("data.seed", Files.readAllBytes(new File(image, "data.seed").toPath()));
        seed.put("role", "data-seed");
        files.add(seed);
        put(new File(to, Ios7Update.UNDO), "asoft ios7 undo 1\n" + word);
        String setup = kitSha == null ? "" : ",\"setup\":{\"kit_sha256\":\"" + kitSha + "\",\"undo\":\"os.img.undo\"}";
        put(new File(to, HostedImage.MANIFEST), "{\"format\":1,\"os\":\"iOS\",\"version\":\"7.1.2\",\"build\":\"11D257\",\"kernel\":null,\"files\":"
                + HostedManifest.dumps(files) + setup + "}");
    }

    /** A finished set made with @kitSha, its user's data beside it. */
    private void finished(String kitSha, boolean oldKernel) throws Exception {
        put(new File(image, "data.seed"), "the seed");
        toolFiles(image, "old", kitSha);
        put(new File(image, HostedIos7.CONF), "old conf");
        File made = HostedKernelJob.made(root), kernel = new File(image, "kernel.kc"), list = new File(image, "kernel.kc.hashes");
        Files.copy(new File(made, "kernel.kc").toPath(), kernel.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (oldKernel) {
            try (RandomAccessFile f = new RandomAccessFile(kernel, "rw")) {
                f.seek(5000);
                int b = f.read();
                f.seek(5000);
                f.write(b ^ 1);
            }
        }
        HostedHashList.write(kernel, list, HostedSetupPlan.CHUNK, d -> { }, () -> false);
        put(new File(image, HostedImage.MANIFEST), HostedIos7.withKernel(image, HostedSetupCore.readObject(new File(image, HostedImage.MANIFEST))));
        put(new File(HostedRun.data(root), "data.img"), "the user's photos");
        HostedImage.Check c = HostedImage.check(image, HostedSystem.IOS7);
        assertTrue(c.problem, c.ok);
    }

    private HostedSetupCore.Env env(BooleanSupplier cancelled) {
        HostedSetupCore.Env e = new HostedSetupCore.Env(root, plan, new SetupProgress() {
            @Override
            public void step(String step, int pct, String text) {
            }

            @Override
            public void fetch(List<IpswFetch.Item> items, IpswFetch f) {
            }

            @Override
            public void log(String line) {
            }
        }, cancelled, new IpswFetch[1], null, null, s -> {
            throw new AssertionError("an update clears no step marker: " + s);
        }, "unused");
        e.kernelJob = (env, kit, to) -> {
            throw new IOException("the kernel is there already");
        };
        e.tool = (args, dir, l, stop) -> {
            ran.add(args);
            NativeTool.Result r = new NativeTool.Result();
            r.rc = toolRc;
            File out = new File(args.get(args.indexOf("--out") + 1));
            assertEquals(HostedUpdate.stageImage(root), out);
            assertEquals(image.getPath(), args.get(args.indexOf("--set") + 1));
            if (toolRc != 0) {
                put(new File(out, "os.img"), "half");
                r.tail.add("ios7-update: no space left");
                return r;
            }
            toolFiles(out, "new", args.get(args.indexOf("--kit-sha256") + 1));
            return r;
        };
        return e;
    }

    private HostedUpdate.Action action() {
        return Ios7Update.decide(image, HostedCurrency.read(image), plan, null);
    }

    private static Map<String, String> snapshot(File dir) throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (java.util.stream.Stream<java.nio.file.Path> s = Files.walk(dir.toPath())) {
            for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) s::iterator) {
                if (Files.isRegularFile(p)) {
                    out.put(dir.toPath().relativize(p).toString().replace(File.separatorChar, '/'), HostedSetupCore.digest(p.toFile(), "SHA-256"));
                }
            }
        }
        return out;
    }

    // -- what is compared -----------------------------------------------------------------------------------------

    @Test
    public void aSetOfThisVersionsKitAndKernelNeedsNothing() throws Exception {
        finished(NEW, false);
        HostedUpdate.Action a = action();
        assertFalse(a.needed());
        assertTrue(a.found.current());
        assertNull(Ios7Update.note(a));
        assertEquals(Collections.emptyList(), a.steps());
    }

    @Test
    public void anotherKitOrKernelIsAnUpdateOfItsOwnSteps() throws Exception {
        finished(OLD, false);
        assertEquals(HostedCurrency.State.OLD, action().found.seed.state);
        assertEquals(Arrays.asList("kit", "image", "manifest"), action().steps());
        finished(NEW, true);
        assertEquals(Arrays.asList("kernel", "manifest"), action().steps());
        finished(OLD, true);
        assertEquals(Arrays.asList("kit", "image", "kernel", "manifest"), action().steps());
        String t = HostedUpdate.panelText(action(), plan, "no space", true, 0);
        assertTrue(t, t.contains("apps and data stay") && t.contains("nor the key") && t.contains("up to 13 MB") && t.contains("no space"));
        assertTrue(HostedUpdate.cardLine(action(), plan, false, 0).contains("up to 5 MB"));
        assertTrue(HostedUpdate.startRefusal(action(), false).contains("iOS 7 needs an update"));
        assertNull(HostedUpdate.startRefusal(action(), true));
    }

    @Test
    public void aSetWithNoRecordOfItsKitIsNotKnownAndNeverCurrent() throws Exception {
        for (String record : new String[] {null, "", "A" + OLD.substring(1), OLD.substring(1)}) {
            finished(record, false);
            HostedUpdate.Action a = action();
            assertEquals(HostedCurrency.State.NOT_KNOWN, a.found.seed.state);
            assertFalse(a.found.current());
            assertTrue("it has the undo file: it can be made this version's", a.needed());
            // as a set of before there was an undo file: nothing can be done here, and that is said
            new File(image, Ios7Update.UNDO).delete();
            a = action();
            assertFalse(a.needed());
            assertTrue(a.seedHeld);
            assertTrue(Ios7Update.note(a), Ios7Update.note(a).startsWith("It is not known which version"));
            assertNull(HostedUpdate.startRefusal(a, false));
        }
        finished(OLD, false);
        put(new File(image, Ios7Update.UNDO), "something else, long enough");
        assertTrue(Ios7Update.note(action()), Ios7Update.note(action()).contains("older version"));
    }

    // -- the run --------------------------------------------------------------------------------------------------

    @Test
    public void aNewKitReplacesWhatItMakesAndNeitherTheDataNorTheSeedNorTheKernel() throws Exception {
        finished(OLD, false);
        Map<String, String> before = snapshot(image), data = snapshot(HostedRun.data(root));
        // (with a Data store there: iOS 7's update does not touch the seed, so that holds nothing up)
        HostedUpdate.run(env(() -> false), action(), () -> true);
        Map<String, String> after = snapshot(image);
        assertEquals(before.keySet(), after.keySet());
        for (String same : new String[] {"data.seed", "kernel.kc", "kernel.kc.hashes"}) {
            assertEquals(same, before.get(same), after.get(same));
        }
        for (String other : new String[] {"os.img", "os.img.hashes", Ios7Update.UNDO, "trust/static.trustcache", "overlay/userland/xnuhost.conf",
                HostedIos7.CONF, HostedImage.MANIFEST}) {
            assertNotEquals(other, before.get(other), after.get(other));
        }
        assertEquals(data, snapshot(HostedRun.data(root)));
        assertTrue(action().found.current());
        assertEquals(NEW, Ios7Update.madeWith(image));
        assertTrue(HostedImage.check(image, HostedSystem.IOS7).ok);
        assertEquals(1, ran.size());
        assertFalse("the key and Apple's image are not asked for", String.join(" ", ran.get(0)).matches(".*(--key-file|--root|\\.dmg).*"));
        assertFalse(HostedUpdate.stage(root).exists());
        assertFalse(HostedKit.dir(root).exists());
    }

    @Test
    public void aNewKernelAloneLeavesTheRestAndTheRecordOfTheKit() throws Exception {
        finished(NEW, true);
        Map<String, String> before = snapshot(image);
        HostedUpdate.run(env(() -> false), action(), () -> true);
        Map<String, String> after = snapshot(image);
        List<String> changed = new ArrayList<>();
        for (String n : after.keySet()) {
            if (!after.get(n).equals(before.get(n))) {
                changed.add(n);
            }
        }
        assertEquals(Arrays.asList("kernel.kc", "kernel.kc.hashes", "manifest.json"), changed);
        assertTrue(ran.isEmpty());
        assertTrue(action().found.current());
    }

    @Test
    public void aToolThatFailsLeavesTheOldSet() throws Exception {
        finished(OLD, true);
        Map<String, String> before = snapshot(image);
        toolRc = 1;
        IOException no = assertThrows(IOException.class, () -> HostedUpdate.run(env(() -> false), action(), () -> true));
        assertTrue(no.getMessage(), no.getMessage().contains("no space left"));
        assertEquals(before, snapshot(image));
        assertFalse(HostedUpdate.stage(root).exists());
    }

    @Test
    public void aStopAtAnyPointLeavesTheOldSetOrTheWholeNewOne() throws Exception {
        finished(OLD, false);
        Map<String, String> before = snapshot(image);
        for (int at = 0; ; at++) {
            kit();
            int[] left = {at};
            try {
                HostedUpdate.run(env(() -> left[0]-- <= 0), action(), () -> true);
                assertTrue("no stop was taken at all", at > 3);
                break;
            } catch (IOException e) {
                assertEquals("stopped", e.getMessage());
                assertEquals("stopped at look " + at, before, snapshot(image));
                assertFalse(HostedUpdate.stage(root).exists());
            }
        }
        assertTrue(action().found.current());
    }

    @Test
    public void aKillBeforeTheJournalDropsTheStageAndOneAfterItIsFinishedFromAnyPoint() throws Exception {
        // the order apply moves things in: the two folders (each deleted first), the files, the manifest last
        String[] order = {"overlay", "trust", "data.container", "os.img", "os.img.hashes", Ios7Update.UNDO, HostedIos7.CONF, HostedImage.MANIFEST};
        Map<String, String> want = null;
        for (int moved = -1; moved <= 2 * order.length; moved++) {
            HostedSetupCore.deleteTree(image);
            finished(OLD, false);
            Map<String, String> before = snapshot(image), data = snapshot(HostedRun.data(root));
            kit();
            File si = HostedUpdate.stageImage(root);
            si.mkdirs();
            HostedUpdate.Action a = action();
            Ios7Update.make(env(() -> false), si);
            Ios7Update.manifest(env(() -> false), si);
            assertEquals(new java.util.TreeSet<>(Arrays.asList(order)), new java.util.TreeSet<>(Arrays.asList(si.list())));
            if (moved < 0) {
                assertEquals(HostedUpdate.DROPPED, HostedUpdate.settle(root));
                assertEquals(before, snapshot(image));
                continue;
            }
            HostedUpdate.begin(root, a);
            for (int i = 0; i < moved; i++) {
                File to = new File(image, order[i / 2]);
                if (i % 2 == 0) {
                    if (to.isDirectory()) {
                        HostedSetupCore.deleteTree(to); // killed between the delete and the move
                    }
                } else {
                    Files.move(new File(si, order[i / 2]).toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            assertEquals(HostedUpdate.FINISHED, HostedUpdate.settle(root));
            want = want == null ? snapshot(image) : want;
            assertEquals("killed after " + moved, want, snapshot(image));
            assertEquals(data, snapshot(HostedRun.data(root)));
            assertTrue(HostedImage.check(image, HostedSystem.IOS7).ok);
            assertTrue(action().found.current());
            assertFalse(HostedUpdate.stage(root).exists());
        }
    }
}
