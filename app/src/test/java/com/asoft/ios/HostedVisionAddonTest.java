package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedK2Fixture.Rec;
import com.asoft.ios.HostedSetupCore.Env;

/**
 * visionOS's GPU plug-in as a file of its own (HostedAddonVision, the plan's "gpuAddon"): the pins, the kernel and manifest steps
 * over small stand-ins, what a missing, wrong or half plug-in does, and the finished set against the PC's reference manifest.
 */
@SuppressWarnings("unchecked")
public class HostedVisionAddonTest {
    private static final int KERNEL_BYTES = 9 << 20;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final Rec rec = new Rec();
    private File root, image, imports;
    private byte[] kernel, addon, pack;
    private HostedSetupPlan plan;
    /** How often the plug-in was asked of its source. */
    private int fetches;
    private byte[] served;

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static Map<String, Object> tree() throws IOException {
        return (Map<String, Object>) MiniJson.parse(text("../setup/hosted-vision.json"));
    }

    private static HostedSetupPlan real() throws IOException {
        return HostedSetupPlan.parse(text("../setup/hosted-vision.json"));
    }

    @Before
    public void make() throws Exception {
        root = tmp.newFolder("hostedvision");
        image = HostedSetupCore.image(root);
        image.mkdirs();
        imports = HostedKernelImport.importDir(root);
        kernel = Files.readAllBytes(HostedK2Fixture.kernel(tmp.newFile("kc"), KERNEL_BYTES, "24A446").toPath());
        addon = new byte[300_000];
        new Random(59).nextBytes(addon);
        Map<String, Object> entries = new LinkedHashMap<>();
        List<Object> inside = new ArrayList<>();
        List<String> names = new ArrayList<>(Arrays.asList(HostedSetupPlan.PLUGIN_TEXTS));
        names.add(HostedAddon.ADDON);
        for (String n : names) {
            byte[] b = n.equals(HostedAddon.ADDON) ? addon : ("text " + n + "\n").getBytes(StandardCharsets.US_ASCII);
            entries.put(n, put(new File(tmp.getRoot(), "pack-src/" + n), b));
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("path", n);
            f.put("size", (double) b.length);
            f.put("sha256", HostedK2Fixture.sha256(b));
            inside.add(f);
        }
        File tar = new File(tmp.getRoot(), "pack.tar");
        TarIo.write(tar, entries);
        pack = Files.readAllBytes(tar.toPath());
        served = pack;
        Map<String, Object> t = tree();
        Map<String, Object> os = HostedK2Fixture.file(t, "os.img");
        os.put("size", (double) (2 << 20));
        ((Map<String, Object>) os.get("hashes")).put("size", (double) HostedHashList.listSize(2 << 20, HostedSetupPlan.CHUNK));
        Map<String, Object> kk = HostedK2Fixture.block(t, "kernelKit");
        Map<String, Object> k = (Map<String, Object>) ((Map<String, Object>) kk.get("result")).get("kernel");
        k.put("size", (double) KERNEL_BYTES);
        k.put("sha256", HostedK2Fixture.sha256(kernel));
        ((Map<String, Object>) ((Map<String, Object>) kk.get("result")).get("hashes")).put("size",
                (double) HostedHashList.listSize(KERNEL_BYTES, HostedSetupPlan.CHUNK));
        Map<String, Object> g = HostedK2Fixture.block(t, "gpuAddon");
        g.put("size", (double) addon.length);
        g.put("sha256", HostedK2Fixture.sha256(addon));
        g.put("kernel", HostedK2Fixture.sha256(kernel));
        Map<String, Object> pk = (Map<String, Object>) g.get("package");
        pk.put("size", (double) pack.length);
        pk.put("sha256", HostedK2Fixture.sha256(pack));
        pk.put("files", inside);
        plan = HostedK2Fixture.plan(t);
    }

    private Env env() {
        Env e = new Env(root, plan, rec, () -> false, new IpswFetch[1], null, null, step -> { }, "unused");
        e.gpuAddonStream = () -> {
            fetches++;
            return new ByteArrayInputStream(served);
        };
        return e;
    }

    private static File put(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
        return f;
    }

    private File in(String name) {
        return new File(image, name);
    }

    /** What the earlier steps leave, small: the images, the seed, the overlay and the job's reports; the kernel in the set with its conf. */
    private void setUpTheSet() throws Exception {
        for (HostedSetupPlan.FileSpec f : plan.files) {
            put(in(f.path), new byte[(int) f.size]);
            if (f.hashes != null) {
                put(in(f.hashes.path), new byte[(int) f.hashes.size]);
            }
        }
        put(in("data.seed"), new byte[10240]);
        put(in("kernel.kc"), kernel);
        HostedHashList.write(in("kernel.kc"), in("kernel.kc.hashes"), HostedSetupPlan.CHUNK, d -> { }, () -> false);
        put(in("xnuhost.conf"), "conf\n".getBytes(StandardCharsets.US_ASCII));
        put(in("overlay/userland/visionos-first-boot.json"), "{}".getBytes(StandardCharsets.US_ASCII));
        put(in("overlay/userland/xnuhost.conf"), "x\n".getBytes(StandardCharsets.US_ASCII));
        File keep = HostedSeedJob.keep(root);
        put(new File(keep, "seed.json"), "{\"format\": \"tar\", \"root\": \"/private/var\", \"entries\": 5, \"added\": 4, \"changed\": 1}\n"
                .getBytes(StandardCharsets.US_ASCII));
        put(new File(keep, "hook-info.json"), "{\"build\": \"24N120\"}\n".getBytes(StandardCharsets.US_ASCII));
    }

    private void thePairIsInTheSet() throws IOException {
        assertArrayEquals(addon, Files.readAllBytes(in(HostedAddon.ADDON).toPath()));
        assertEquals(HostedAddon.listText(plan.gpuAddon().pins), new String(Files.readAllBytes(in(HostedAddon.LIST).toPath()),
                StandardCharsets.UTF_8));
    }

    // -- the pins ------------------------------------------------------------------------------------------------

    @Test
    public void thePlanPinsThePairAndTheKernelKitHoldsNoPlugIn() throws Exception {
        HostedSetupPlan p = real();
        HostedSetupPlan.GpuAddon g = p.gpuAddon();
        assertNotNull(g);
        assertNull(g.pins.problem);
        assertEquals(10178512L, g.pins.size);
        assertEquals("bbe3bba7c0b9c645ba481078239a2cb481ec961604806788117a8d9b117c42df", g.pins.sha256);
        assertEquals(p.kernelKit.kernel.sha256, g.kernel);
        assertTrue(g.pack.url, g.pack.url.endsWith("/hostedvision-gpu-addon-24N120-TESTONLY.tar.gz"));
        assertEquals(HostedSetupPlan.PLUGIN_TEXTS.length + 1, g.pack.files.size());
        // the list written from the pins is the reference set's file
        assertEquals("1a8e1b1df182e35ce1613f572ad7305189411cc9527b24472cf45561d0309fb0",
                HostedK2Fixture.sha256(HostedAddon.listText(g.pins).getBytes(StandardCharsets.UTF_8)));
        for (HostedSetupPlan.KitFile f : p.kernelKit.kit.files) {
            assertFalse(f.path, f.path.contains("gpuaddon"));
        }
        assertEquals(1, p.kernelKit.place.size());
        assertEquals("xnuhost.conf", p.kernelKit.place.get(0).to);
        assertEquals(3, p.setPlaces().size());
    }

    @Test
    public void aPlanWhosePairDoesNotBelongTogetherIsRefused() throws Exception {
        Map<String, Object> t = tree();
        HostedK2Fixture.block(t, "gpuAddon").put("kernel", HostedK2Fixture.sha256(new byte[1]));
        IOException e = assertThrows(IOException.class, () -> HostedK2Fixture.plan(t));
        assertTrue(e.getMessage(), e.getMessage().contains("pinned together"));
        Map<String, Object> bare = tree();
        Map<String, Object> pk = (Map<String, Object>) HostedK2Fixture.block(bare, "gpuAddon").get("package");
        ((List<Map<String, Object>>) pk.get("files")).removeIf(f -> f.get("path").equals("LICENSE-GPL-2.0"));
        e = assertThrows(IOException.class, () -> HostedK2Fixture.plan(bare));
        assertTrue(e.getMessage(), e.getMessage().contains("licence texts"));
        Map<String, Object> none = tree();
        none.remove("gpuAddon");
        assertThrows(IOException.class, () -> HostedK2Fixture.plan(none));
    }

    @Test
    public void theOtherSystemsPlansAreAsTheyWere() throws Exception {
        for (String n : new String[] {"hosted27.json", "hostedmac.json", "hosted-watch.json", "hosted16.json"}) {
            HostedSetupPlan p = HostedSetupPlan.parse(text("../setup/" + n));
            assertNull(n, p.gpuAddon());
            assertEquals(n, p.kernelKit.place, p.setPlaces());
        }
    }

    // -- the setup's steps ---------------------------------------------------------------------------------------

    @Test
    public void theKernelAndManifestStepsPutThePairInAndFinishTheSet() throws Exception {
        setUpTheSet();
        HostedSetupCore.kernel(env());
        thePairIsInTheSet();
        assertEquals(1, fetches);
        HostedSetupCore.manifest(env());
        assertEquals(1, fetches);
        HostedImage.Check c = HostedImage.check(image, HostedSystem.VISIONOS);
        assertTrue(c.problem, c.ok);
    }

    @Test
    public void aMissingWrongOrHalfPlugInIsFetchedAgain() throws Exception {
        setUpTheSet();
        HostedSetupCore.kernel(env());
        // missing
        assertTrue(in(HostedAddon.ADDON).delete());
        HostedSetupCore.manifest(env());
        thePairIsInTheSet();
        assertEquals(2, fetches);
        // other bytes of the same size
        byte[] other = addon.clone();
        other[7] ^= 1;
        put(in(HostedAddon.ADDON), other);
        HostedSetupCore.kernel(env());
        thePairIsInTheSet();
        assertEquals(3, fetches);
        // half a file, and a list that is gone
        put(in(HostedAddon.ADDON), Arrays.copyOf(addon, 1000));
        HostedSetupCore.kernel(env());
        thePairIsInTheSet();
        assertTrue(in(HostedAddon.LIST).delete());
        HostedSetupCore.manifest(env());
        thePairIsInTheSet();
        assertEquals(5, fetches);
    }

    @Test
    public void aPlugInThatCannotBeHadStopsTheSetupInWordsAndResumeGetsIt() throws Exception {
        setUpTheSet();
        served = Arrays.copyOf(pack, pack.length / 2);
        IOException e = assertThrows(IOException.class, () -> HostedSetupCore.kernel(env()));
        assertTrue(e.getMessage(), e.getMessage().startsWith("visionOS's GPU plug-in"));
        assertTrue(e.getMessage(), e.getMessage().contains("not finished") && e.getMessage().contains("Resume"));
        assertFalse(in(HostedAddon.ADDON).exists());
        // the manifest step does not finish without it either
        e = assertThrows(IOException.class, () -> HostedSetupCore.manifest(env()));
        assertTrue(e.getMessage(), e.getMessage().startsWith("visionOS's GPU plug-in"));
        assertFalse(in("manifest.json").exists());
        served = pack;
        HostedSetupCore.kernel(env());
        HostedSetupCore.manifest(env());
        thePairIsInTheSet();
    }

    @Test
    public void aKernelOfTheUsersOwnDoesNotGetThePinnedPlugIn() throws Exception {
        setUpTheSet();
        File k = HostedK2Fixture.kernel(in("kernel.kc"), KERNEL_BYTES + 4096, "24A446");
        HostedHashList.write(k, in("kernel.kc.hashes"), HostedSetupPlan.CHUNK, d -> { }, () -> false);
        IOException e = assertThrows(IOException.class, () -> HostedSetupCore.kernel(env()));
        assertTrue(e.getMessage(), e.getMessage().contains("does not belong to it"));
        assertEquals(0, fetches);
        // half of a pair is not taken
        put(new File(imports, HostedAddon.ADDON), new byte[10]);
        assertThrows(IOException.class, () -> HostedSetupCore.kernel(env()));
        put(new File(imports, HostedAddon.LIST), new byte[3]);
        HostedSetupCore.kernel(env());
        assertEquals(10, in(HostedAddon.ADDON).length());
        assertEquals(3, in(HostedAddon.LIST).length());
        assertEquals(0, fetches);
    }

    @Test
    public void thePinnedFileInImportIsTakenWithoutADownload() throws Exception {
        setUpTheSet();
        put(new File(imports, HostedAddon.ADDON), addon);
        HostedSetupCore.kernel(env());
        thePairIsInTheSet();
        assertEquals(0, fetches);
        assertFalse(HostedAddonVision.downloadLeft(root, plan));
    }

    @Test
    public void thePackagesLicenceTextsStayOnThePhoneBesideTheSet() throws Exception {
        setUpTheSet();
        HostedSetupCore.kernel(env());
        for (String n : HostedSetupPlan.PLUGIN_TEXTS) {
            assertTrue(n, new File(HostedAddonVision.licences(root), n).isFile());
        }
        assertFalse(new File(HostedAddonVision.licences(root), HostedAddon.ADDON).exists());
        assertFalse(new File(root, "setup/gpuaddon").exists());
        assertFalse(new File(root, "setup/gpuaddon.tar").exists());
    }

    @Test
    public void thePackageInImportIsTakenWithoutADownload() throws Exception {
        setUpTheSet();
        String url = plan.gpuAddon().pack.url;
        put(new File(imports, url.substring(url.lastIndexOf('/') + 1)), pack);
        Env e = env();
        e.gpuAddonUrl = HostedAddonVision.localPackage(root, plan);
        assertFalse(HostedAddonVision.downloadLeft(root, plan));
        HostedSetupCore.kernel(e);
        thePairIsInTheSet();
        assertEquals(0, fetches);
    }

    @Test
    public void aFinishedSetThatLostThePlugInIsSeenAsSuch() throws Exception {
        setUpTheSet();
        assertFalse(HostedAddonVision.lost(image, plan));
        HostedSetupCore.kernel(env());
        HostedSetupCore.manifest(env());
        assertFalse(HostedAddonVision.lost(image, plan));
        assertTrue(in(HostedAddon.LIST).delete());
        assertTrue(HostedAddonVision.lost(image, plan));
        assertFalse(HostedImage.check(image, HostedSystem.VISIONOS).ok);
        // a set whose manifest names another plug-in (put there by hand) is left alone
        assertFalse(HostedAddonVision.lost(image, real()));
    }

    @Test
    public void aSetWithoutThePlugInIsNotWhole() throws Exception {
        List<String> roles = Arrays.asList(HostedImage.requiredRoles(HostedSystem.VISIONOS));
        assertTrue(roles.contains("gpu-addon") && roles.contains("gpu-addon-cdhashes"));
        assertFalse(Arrays.asList(HostedImage.requiredRoles(HostedSystem.WATCHOS)).contains("gpu-addon"));
    }

    // -- the reference ---------------------------------------------------------------------------------------------

    /** The manifest of the real plan's set is the PC's (D:/visionos-hosted/k17k59): the same files, sizes, hashes and words. */
    @Test
    public void theFinishedSetsManifestIsTheReferences() throws Exception {
        HostedSetupPlan p = real();
        Map<String, Object> ref = (Map<String, Object>) MiniJson.parse(text("src/test/resources/hostedvision-reference-manifest.json"));
        Map<String, Map<String, Object>> files = new LinkedHashMap<>();
        for (Object o : (List<Object>) ref.get("files")) {
            files.put((String) ((Map<String, Object>) o).get("path"), (Map<String, Object>) o);
        }
        Map<String, Object> seedInfo = new LinkedHashMap<>();
        for (String key : new String[] {"format", "root", "entries", "added", "changed"}) {
            seedInfo.put(key, files.get("data.seed").get(key));
        }
        Map<String, Object> hook = (Map<String, Object>) ((Map<String, Object>) ref.get("tweaks")).get("info");
        List<HostedManifest.FileFact> overlay = new ArrayList<>(), placed = new ArrayList<>();
        for (String path : files.keySet()) {
            if (path.startsWith("overlay/")) {
                overlay.add(refFact(files, path));
            }
        }
        // what the steps put beside the kernel, from the plan's pins: the kit's conf, the plug-in and the list written for it
        HostedSetupPlan.KitFile conf = p.kernelKit.kit.file("vision/xnuhost.conf");
        byte[] list = HostedAddon.listText(p.gpuAddon().pins).getBytes(StandardCharsets.UTF_8);
        placed.add(new HostedManifest.FileFact("xnuhost.conf", conf.size, conf.sha256));
        placed.add(new HostedManifest.FileFact(HostedAddon.ADDON, p.gpuAddon().pins.size, p.gpuAddon().pins.sha256));
        placed.add(new HostedManifest.FileFact(HostedAddon.LIST, list.length, HostedK2Fixture.sha256(list)));
        byte[] built = HostedManifest.build(p, new HostedManifest.Facts(refFact(files, "data.seed"), seedInfo, refFact(files, "kernel.kc"),
                refFact(files, "kernel.kc.hashes"), overlay, hook, null, placed));
        Map<String, Object> got = (Map<String, Object>) MiniJson.parse(new String(built, StandardCharsets.UTF_8));
        assertEquals(ref.get("files"), got.get("files"));
        // (the reference has zeros for the IPSW's SHA-256; the plan has Apple's)
        ((Map<String, Object>) ref.get("source")).put("ipsw_sha256", ((Map<String, Object>) got.get("source")).get("ipsw_sha256"));
        assertEquals(ref, got);
    }

    private static HostedManifest.FileFact refFact(Map<String, Map<String, Object>> files, String path) {
        Map<String, Object> f = files.get(path);
        return new HostedManifest.FileFact(path, ((Number) f.get("size")).longValue(), (String) f.get("sha256"));
    }
}
