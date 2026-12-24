package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The phone's own setup of iOS 7.1.2: the plan, the steps (with a stand-in for the native tool), the key and the room. */
public class HostedIos7SetupTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** A made-up key of the right form. */
    private static final String KEY = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff00112233";

    private File root;
    private HostedSetupPlan plan;
    private final List<String> cleared = new ArrayList<>();
    private final List<String> ran = new ArrayList<>();

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static HostedSetupPlan plan() throws IOException {
        return HostedSetupPlan.parse(text("../setup/hosted7.json"));
    }

    @Before
    public void folder() throws IOException {
        root = tmp.newFolder("hosted7");
        plan = plan();
    }

    private static File put(File f, byte[] bytes) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), bytes);
        return f;
    }

    private HostedSetupCore.Env env(HostedIos7.Tool tool) {
        HostedSetupCore.Env e = new HostedSetupCore.Env(root, plan, new SetupProgress() {
            @Override
            public void step(String step, int pct, String text) {
            }

            @Override
            public void fetch(List<IpswFetch.Item> items, IpswFetch f) {
            }

            @Override
            public void log(String line) {
                assertFalse("the key is in no log", line.contains(KEY));
            }
        }, () -> false, new IpswFetch[1], null, null, cleared::add, plan.url);
        e.tool = tool;
        return e;
    }

    private static NativeTool.Result ended(int rc, String... tail) {
        NativeTool.Result r = new NativeTool.Result();
        r.rc = rc;
        r.tail.addAll(Arrays.asList(tail));
        return r;
    }

    // -- the plan -------------------------------------------------------------------------------------------------

    @Test
    public void thePlanNamesApplesFileAndOnlyWhatIsNeeded() throws IOException {
        assertSame(HostedSystem.IOS7, plan.system);
        assertEquals("hosted7.json", plan.system.planFile());
        assertEquals("11D257", plan.build);
        assertEquals("iPhone6,1", plan.device);
        assertEquals("https://secure-appldnld.apple.com/iOS7.1/031-4821.20140627.ZhtJx/iPhone6,1_7.1.2_11D257_Restore.ipsw", plan.url);
        assertEquals(1541699106L, plan.ipswBytes);
        assertEquals(2, plan.members.size());
        HostedSetupPlan.Member dmg = plan.memberByRole(HostedIos7.ROOT_ROLE);
        assertEquals("058-4438-009.dmg", dmg.name);
        assertEquals(1465254400L, dmg.bytes);
        assertTrue(dmg.input);
        assertTrue(plan.files.isEmpty());
        assertNull(plan.manifest);
        assertEquals("ios-7.1.2-11D257-iPhone6-1", plan.needImage().setId);
        // (the set on the PC was made with these: tools/ios7, D:\ios7\tools\mk7.sh)
        assertEquals("7C1E5A2B-7D34-4C0B-9B7E-1157C0DE0712", plan.needImage().volumeUuid);
        assertTrue(plan.needKit().fetched());
        assertNotNull(plan.needKit().file(HostedIos7.PATCHES));
        assertNotNull(plan.needKit().file("slots/slot0"));
        // no key anywhere in the plan
        assertFalse(text("../setup/hosted7.json").matches("(?s).*(?<![0-9a-fA-F])[0-9a-fA-F]{72}(?![0-9a-fA-F]).*"));
    }

    @Test
    public void theKernelIsIos16sWithoutItsConfAndItsBootWords() throws IOException {
        HostedSetupPlan.KernelKit mine = plan.needKernelKit(),
                other = HostedSetupPlan.parse(text("../setup/hosted16.json")).needKernelKit();
        assertEquals(other.kit.sha256, mine.kit.sha256);
        assertEquals(other.kernel.sha256, mine.kernel.sha256);
        assertEquals(other.hashes.sha256, mine.hashes.sha256);
        assertTrue(mine.place.isEmpty());
        assertFalse(text("../setup/hosted7.json").contains("bootWords"));
    }

    @Test
    public void theKitsConfIsTheOneInTheRepo() throws IOException {
        byte[] conf = text("../tools/ios7/xnuhost.conf").replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8);
        HostedSetupPlan.KitFile pinned = plan.needKit().file(HostedIos7.CONF);
        assertEquals("run tools/ios7/make-ios7-kit.py again", pinned.sha256, HostedSetupCore.digestOf(conf, "SHA-256"));
    }

    // -- the key --------------------------------------------------------------------------------------------------

    @Test
    public void aKeyIs72HexDigits() {
        assertEquals(KEY, Ios7Key.clean("  " + KEY.toUpperCase(java.util.Locale.ROOT) + "\r\n"));
        assertEquals(KEY, Ios7Key.clean(KEY.substring(0, 32) + " " + KEY.substring(32)));
        assertEquals("the wiki's whole line", KEY, Ios7Key.clean("Key: " + KEY));
        for (String bad : new String[] {null, "", KEY.substring(1), KEY + "0", KEY.substring(1) + "g", "RootFSKey = " + KEY}) {
            assertNull(Ios7Key.clean(bad));
        }
    }

    @Test
    public void theImportedKeyIsTakenOverAndBothFilesGo() throws IOException {
        assertFalse(Ios7Key.there(root));
        assertThrows(IOException.class, () -> Ios7Key.forTool(root));
        put(Ios7Key.imported(root), (KEY + "\n").getBytes(StandardCharsets.US_ASCII));
        assertTrue(Ios7Key.there(root));
        File given = Ios7Key.forTool(root);
        assertEquals(KEY, new String(Files.readAllBytes(given.toPath()), StandardCharsets.US_ASCII));
        assertFalse(Ios7Key.imported(root).exists());
        Ios7Key.forget(root);
        assertFalse(given.exists());
        assertFalse(Ios7Key.there(root));
        assertThrows(IOException.class, () -> Ios7Key.store(root, "1234"));
    }

    @Test
    public void thePageIsThisBuildsAndTheAddressHoldsNoKey() {
        assertTrue(Ios7Key.PAGE.startsWith("https://theapplewiki.com/"));
        assertTrue(Ios7Key.PAGE.contains("11D257_(iPhone6,1)"));
        assertFalse(Ios7Key.PAGE.matches(".*[0-9a-fA-F]{32}.*"));
    }

    @Test
    public void theKeysStopsAreAnswersNotErrors() {
        assertTrue(HostedSetupWords.isOwn(Ios7Key.MISSING));
        assertTrue(HostedSetupWords.isOwn(Ios7Key.WRONG));
    }

    // -- the steps ------------------------------------------------------------------------------------------------

    @Test
    public void theSteps() throws IOException {
        List<String> ids = new ArrayList<>();
        for (String[] s : HostedSetupWords.steps(HostedSystem.IOS7, plan)) {
            ids.add(s[0]);
            assertFalse(s[1], s[1].indexOf('\u2014') >= 0);
        }
        assertEquals(Arrays.asList("fetch", "kit", "root", "image", "kernel", "manifest"), ids);
        assertEquals("iOS 7.1.2 from Apple, about 1.5 GB", HostedSetupWords.steps(HostedSystem.IOS7, plan)[0][1]);
        assertEquals("fetch", HostedSetupWords.steps(HostedSystem.IOS7, null)[0][0]);
        String words = HostedSetupWords.details(HostedSystem.IOS7, plan) + HostedSetupWords.details(HostedSystem.IOS7, null);
        assertTrue(words, words.contains("key"));
        assertFalse(words, words.indexOf('\u2014') >= 0);
        assertEquals("Disk image (iOS 7 itself)", HostedSetupText.memberName(HostedSystem.IOS7, HostedIos7.ROOT_ROLE, "x"));
    }

    @Test
    public void theRoomIsThePeakOfWhatIsLeft() {
        // the most is while the set is made beside the file system: 1.5 + 0.03 + 0.7 held, and 1.6 more
        assertEquals(3.83, HostedIos7.peakGB("fetch"), 0.001);
        assertEquals(1.6, HostedIos7.peakGB("image"), 0.001);
        assertEquals(0.6, HostedIos7.peakGB("kernel"), 0.001);
        assertEquals((long) ((HostedIos7.peakGB("fetch") + HostedSetupWords.MARGIN_GB) * 1e9),
                HostedSetupWords.needFrom(HostedSystem.IOS7, plan, 0));
        assertEquals(0, HostedSetupWords.needBytes(HostedSystem.IOS7, plan, s -> true));
    }

    @Test
    public void theDiskImageIsNotFetchedAgainOnceItIsOpen() throws IOException {
        assertEquals(2, HostedIos7.wanted(root, plan).size());
        put(HostedIos7.rootFs(root), new byte[1]);
        assertEquals("kernelcache", HostedIos7.wanted(root, plan).get(0).role);
        assertEquals(1, HostedIos7.wanted(root, plan).size());
        HostedIos7.rootFs(root).delete();
        put(new File(HostedRun.image(root), HostedImage.MANIFEST), new byte[1]);
        assertEquals(1, HostedIos7.wanted(root, plan).size());
    }

    @Test
    public void anIpswOfTheUsersIsTakenByItsLength() throws IOException {
        assertNull(HostedIos7.localIpsw(root, plan));
        put(new File(HostedKernelImport.importDir(root), "other.ipsw"), new byte[5]);
        assertNull(HostedIos7.localIpsw(root, plan));
        File right = new File(HostedKernelImport.importDir(root), "mine.IPSW");
        try (java.io.RandomAccessFile f = new java.io.RandomAccessFile(right, "rw")) {
            f.setLength(plan.ipswBytes);
        }
        assertEquals(right, HostedIos7.localIpsw(root, plan));
    }

    /** The DMG member at its pinned length (sparse: no bytes of it are read). */
    private File dmg() throws IOException {
        File f = HostedIos7.dmg(root, plan);
        f.getParentFile().mkdirs();
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw")) {
            r.setLength(plan.memberByRole(HostedIos7.ROOT_ROLE).bytes);
        }
        return f;
    }

    @Test
    public void rootOpensTheImageWithTheKeyAndDeletesBoth() throws IOException {
        File dmg = dmg();
        Ios7Key.store(root, KEY);
        HostedIos7.root(env((args, dir, l, stop) -> {
            ran.addAll(args);
            put(HostedIos7.rootFs(root), new byte[1]);
            return ended(0);
        }));
        assertEquals("ios7-root", ran.get(0));
        assertFalse("the key is no argument", ran.contains(KEY));
        assertTrue(HostedIos7.rootFs(root).isFile());
        assertFalse(dmg.exists());
        assertFalse(Ios7Key.there(root));
    }

    @Test
    public void aWrongKeyIsForgottenAndTheImageKept() throws IOException {
        File dmg = dmg();
        Ios7Key.store(root, KEY);
        IOException no = assertThrows(IOException.class, () -> HostedIos7.root(env((args, dir, l, stop) ->
                ended(1, "ios7-root: no UDIF trailer after decryption: the key is not this image's"))));
        assertEquals(Ios7Key.WRONG, no.getMessage());
        assertTrue(dmg.exists());
        assertFalse(Ios7Key.there(root));
    }

    @Test
    public void anotherFailureKeepsTheKeyForTheResume() throws IOException {
        dmg();
        Ios7Key.store(root, KEY);
        assertThrows(IOException.class, () -> HostedIos7.root(env((args, dir, l, stop) -> ended(1, "ios7-root: no space left"))));
        assertTrue(Ios7Key.there(root));
    }

    @Test
    public void whatIsGoneIsMadeAgain() {
        assertThrows(HostedSetupCore.Refetch.class, () -> HostedIos7.root(env(null)));
        assertEquals(Collections.singletonList("fetch"), cleared);
        cleared.clear();
        assertThrows(HostedSetupCore.Refetch.class, () -> HostedIos7.image(env(null)));
        assertEquals(Collections.singletonList("kit"), cleared);
    }

    private void kit() throws IOException {
        File kit = HostedKit.dir(root);
        put(new File(kit, HostedIos7.PATCHES), "{}".getBytes(StandardCharsets.UTF_8));
        put(new File(kit, "slots/slot0"), new byte[1]);
        put(new File(kit, HostedIos7.CONF), "scale=2\n".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void imageThenKernelThenManifestGiveAWholeSet() throws IOException {
        kit();
        put(HostedIos7.rootFs(root), new byte[1]);
        File image = HostedRun.image(root);
        HostedIos7.image(env((args, dir, l, stop) -> {
            ran.addAll(args);
            StringBuilder files = new StringBuilder();
            for (String[] f : new String[][] {{"os.img", "os"}, {"data.seed", "data-seed"}, {"data.container", "data-container"}}) {
                byte[] b = f[0].getBytes(StandardCharsets.UTF_8);
                put(new File(image, f[0]), b);
                files.append(files.length() == 0 ? "" : ",").append("{\"path\":\"").append(f[0]).append("\",\"size\":").append(b.length)
                        .append(",\"sha256\":\"").append(HostedSetupCore.digestOf(b, "SHA-256")).append("\",\"role\":\"").append(f[1]).append("\"}");
            }
            put(new File(image, HostedImage.MANIFEST), ("{\"format\":1,\"os\":\"iOS\",\"version\":\"7.1.2\",\"build\":\"11D257\",\"kernel\":null,"
                    + "\"files\":[" + files + "]}").getBytes(StandardCharsets.UTF_8));
            return ended(0);
        }));
        assertEquals("ios7-image", ran.get(0));
        assertEquals(plan.needImage().volumeUuid, ran.get(ran.indexOf("--volume-uuid") + 1));
        assertEquals("the manifest says which kit made the set", plan.needKit().sha256, ran.get(ran.indexOf("--kit-sha256") + 1));
        assertFalse(HostedIos7.rootFs(root).exists());
        assertEquals("scale=2\n", new String(Files.readAllBytes(new File(image, HostedIos7.CONF).toPath()), StandardCharsets.UTF_8));
        put(new File(image, HostedKernelImport.KERNEL), new byte[] {1, 2, 3});
        put(new File(image, HostedKernelImport.HASHES), new byte[] {4});
        HostedIos7.manifest(env(null));
        String once = new String(Files.readAllBytes(new File(image, HostedImage.MANIFEST).toPath()), StandardCharsets.UTF_8);
        assertTrue(HostedImage.check(image, HostedSystem.IOS7).ok);
        assertFalse(HostedKit.dir(root).exists());
        // the step run again writes the same file: the three entries are replaced, not added twice
        HostedIos7.manifest(env(null));
        assertEquals(once, new String(Files.readAllBytes(new File(image, HostedImage.MANIFEST).toPath()), StandardCharsets.UTF_8));
        // as Python's json.dump(indent=2) writes it (tools/ios7/make-ios7-set.py)
        assertTrue(once, once.startsWith("{\n  \"format\": 1,\n  \"os\": \"iOS\","));
        assertTrue(once, once.contains("\"kernel\": \"kernel.kc\","));
        assertTrue(once, once.contains("    {\n      \"path\": \"kernel.kc\",\n      \"size\": 3,\n      \"sha256\": \""
                + HostedSetupCore.digestOf(new byte[] {1, 2, 3}, "SHA-256") + "\",\n      \"role\": \"kernel\",\n      \"format\": "
                + "\"kernel-collection\",\n      \"read_only\": true,\n      \"hashes\": \"kernel.kc.hashes\"\n    },"));
        assertTrue(once, once.endsWith("\"role\": \"conf\"\n    }\n  ]\n}\n"));
        // a file that is not what the manifest says: the set is made again
        put(new File(image, "data.seed"), new byte[2]);
        assertThrows(HostedSetupCore.Refetch.class, () -> HostedIos7.manifest(env(null)));
        assertTrue(cleared.contains("image"));
    }

    @Test
    public void aCancelDeletesWhatTheStepsMakeAndKeepsTheKernel() throws IOException {
        List<String> names = new ArrayList<>();
        for (File f : HostedIos7.own(root)) {
            names.add(f.getName());
        }
        for (String made : new String[] {"os.img", "os.img.hashes", "os.img.undo", "data.seed", "data.container", "data.container.new", "trust", "overlay",
                "xnuhost.conf", "manifest.json"}) {
            assertTrue(made, names.contains(made));
        }
        assertFalse(names.contains(HostedKernelImport.KERNEL));
    }

    @Test
    public void manifestMapKeepsTheToolsOrder() throws IOException {
        put(new File(root, "m.json"), "{\"b\":1,\"a\":2}".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> m = HostedSetupCore.readObject(new File(root, "m.json"));
        assertArrayEquals(new Object[] {"b", "a"}, m.keySet().toArray());
    }
}
