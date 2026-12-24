package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** HostedAddon: the pins, the list text, the state of the two files beside the kernel, and laying them. */
public class HostedAddonTest {
    private static final String H1 = "788d93b89ab87778b76d1158c10e2c95df02c0b6";
    private static final String H2 = "145e6281bba6734340098f3a9be580022503f9df";
    /** The two plug-in files' CDHashes in add-on d153eb15 (YCbCr 4:2:0 surfaces, the app switcher's cards); H1 and H2 are those of 08cefd43. */
    private static final String H1_NOW = "c9296c6fc8c0f17c95b307e12517046b87159424";
    private static final String H2_NOW = "261a3cbe4fc01b8680e22cb9b370ff613eb85309";
    private static final String N1 = "addons/NativeAdrenoMetal.bundle/NativeAdrenoMetal";
    private static final String N2 = "addons/NativeAdrenoMetal.bundle/libvulkan_freedreno.dylib";
    /** The plug-in's two lines: the first two of D:\asoft-android\tmp-ram\addon-020-720\kernel.kc.gpuaddon.cdhashes. */
    private static final String CAND0_LIST = H1 + " " + N1 + "\n" + H2 + " " + N2 + "\n";
    /** The shipped add-on 9062a8d3 (ccd0fb3c with the job list): the plug-in + sapd and its two hook libraries (the App Store). */
    private static final String SHIPPED_LIST = CAND0_LIST + "8381a31b9e0319c014abfb0e5a4105d9e67cf7af oneios/sapd/sapd-ios\n"
            + "716f33888167b2745fc577c77c34a1139623a64b oneios/sapd/lib/libhakios-mescal.dylib\n"
            + "ea0b7c63618650800d1f282fda2daa2cbff9f8ae oneios/sapd/lib/libhakios-store.dylib\n";

    private File dir, image, tmp;
    private byte[] bytes;
    private String sha;

    @Before
    public void dir() throws Exception {
        dir = Files.createTempDirectory("hostedaddon").toFile();
        image = new File(dir, "image");
        tmp = new File(dir, "addon-tmp");
        assertTrue(image.mkdirs());
        bytes = new byte[100_000];
        new Random(7).nextBytes(bytes);
        sha = hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @After
    public void clean() {
        delete(dir);
    }

    private static void delete(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                delete(k);
            }
        }
        f.delete();
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(String.format("%02x", x));
        }
        return s.toString();
    }

    private static String json(String body) {
        return "{\"format\": 1, \"gpu_addon\": " + body + "}";
    }

    private String entry(String size, String sha256, String cdhashes) {
        return "{\"file\": \"kernel.kc.gpuaddon\", \"size\": " + size + ", \"sha256\": \"" + sha256 + "\", \"cdhashes\": " + cdhashes + "}";
    }

    private static final String GOOD_HASHES = "[{\"cdhash\": \"" + H1 + "\", \"name\": \"" + N1 + "\"}, {\"cdhash\": \"" + H2
            + "\", \"name\": \"" + N2 + "\"}]";

    private HostedAddon.Pins pins() {
        HostedAddon.Pins p = HostedAddon.parse(json(entry(Integer.toString(bytes.length), sha, GOOD_HASHES)));
        assertNotNull(p);
        assertNull(p.problem);
        return p;
    }

    private HostedAddon.Source source() {
        return () -> new ByteArrayInputStream(bytes);
    }

    private void kernel() throws IOException {
        Files.write(new File(image, "kernel.kc").toPath(), new byte[] {1, 2, 3});
    }

    private File addon() {
        return new File(image, HostedAddon.ADDON);
    }

    private File list() {
        return new File(image, HostedAddon.LIST);
    }

    // -- parse

    @Test
    public void parseGivesThePinsOfAGoodEntry() {
        HostedAddon.Pins p = pins();
        assertEquals(bytes.length, p.size);
        assertEquals(sha, p.sha256);
        assertEquals(2, p.entries.size());
        assertEquals(H2, p.entries.get(1).cdhash);
        assertEquals(N2, p.entries.get(1).name);
    }

    @Test
    public void parseGivesNullWithoutAnEntryOrWithoutAReadableFile() {
        assertNull(HostedAddon.parse("{\"format\": 1, \"engine\": {}}"));
        assertNull(HostedAddon.parse(""));
        assertNull(HostedAddon.parse(null));
        assertNull(HostedAddon.parse("not json"));
    }

    private void malformed(String runtimeJson, String wordsIn) {
        HostedAddon.Pins p = HostedAddon.parse(runtimeJson);
        assertNotNull(p);
        assertNotNull("expected a problem", p.problem);
        assertTrue(p.problem, p.problem.contains(wordsIn));
    }

    @Test
    public void parseNamesEachKindOfMalformedEntry() {
        String s = "9062a8d315b23af7fbab5eeccf7f5c19a021a9a61f8f39f8e72c5eec1c50161c";
        malformed(json("[]"), "not an object");
        malformed(json(entry("0", s, GOOD_HASHES)), "size");
        malformed(json(entry("-5", s, GOOD_HASHES)), "size");
        malformed(json(entry("12.5", s, GOOD_HASHES)), "size");
        malformed(json(entry("\"12\"", s, GOOD_HASHES)), "size");
        malformed(json("{\"file\": \"kernel.kc.gpuaddon\", \"sha256\": \"" + s + "\", \"cdhashes\": " + GOOD_HASHES + "}"), "size");
        malformed(json(entry("12", s.substring(1), GOOD_HASHES)), "sha256");
        malformed(json(entry("12", s.toUpperCase(), GOOD_HASHES)), "sha256");
        malformed(json(entry("12", s.replace('0', 'g'), GOOD_HASHES)), "sha256");
        malformed(json(entry("12", s, "[]")), "no CDHash");
        malformed(json(entry("12", s, "\"x\"")), "no CDHash");
        malformed(json(entry("12", s, "[\"x\"]")), "not an object");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1.substring(1) + "\", \"name\": \"a\"}]")), "40");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1.toUpperCase() + "\", \"name\": \"a\"}]")), "40");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \"\"}]")), "empty");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\"}]")), "empty");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \" a\"}]")), "space");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \"a \"}]")), "space");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \"a\\nb\"}]")), "control");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \"a\\tb\"}]")), "control");
        malformed(json(entry("12", s, "[{\"cdhash\": \"" + H1 + "\", \"name\": \"a\\u0001b\"}]")), "control");
        malformed(json(entry("12", s, GOOD_HASHES).replace("kernel.kc.gpuaddon", "other")), "not kernel.kc.gpuaddon");
    }

    // -- listText

    @Test
    public void theListTextIsExactlyWhatTheCandidateShips() {
        assertEquals(CAND0_LIST, HostedAddon.listText(pins()));
    }

    @Test
    public void theRealRuntimeJsonCarriesThePinsOfTheShippedAddon() throws IOException {
        File f = null;
        for (String p : new String[] {"src/main/assets/hosted/runtime.json", "app/src/main/assets/hosted/runtime.json"}) {
            if (new File(p).isFile()) {
                f = new File(p);
            }
        }
        assertNotNull("runtime.json not found", f);
        HostedAddon.Pins p = HostedAddon.parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        assertNotNull(p);
        assertNull(p.problem);
        // d153eb15: 3f2046ae with the Metal plug-in's two files built again (YCbCr 4:2:0 surfaces). 3f2046ae: 08cefd43 (9062a8d3's records and list, then reims-graphics.bundle: drawing through the phone's own Vulkan driver)
        // with two records changed: the Turnip file (waits for any of several semaphores through the kernel's ops 12 and 13) and sapd-ios (retry cap)
        assertEquals(12782856L, p.size);
        assertEquals("d153eb155378e7eeaf73e27477711a396157d197e75c615e1ac29144a69a5b23", p.sha256);
        assertEquals(CAND0_LIST.replace(H1, H1_NOW).replace(H2, H2_NOW) + "c2a1dac78da72fe8d45bd54af7f434fe167fd719 oneios/sapd/sapd-ios\n"
                + "716f33888167b2745fc577c77c34a1139623a64b oneios/sapd/lib/libhakios-mescal.dylib\n"
                + "ea0b7c63618650800d1f282fda2daa2cbff9f8ae oneios/sapd/lib/libhakios-store.dylib\n"
                + "28d3ef4f373ea583ff3c21065489e788f55b383e " + HostedAddon.VULKAN_DRIVER + "\n", HostedAddon.listText(p));
        // the driver is listed, with the kernel of setup/hosted27.json's kernel kit (built with its kext) as the one it works with
        assertTrue(HostedAddon.listText(p).contains(" " + HostedAddon.VULKAN_DRIVER + "\n"));
        assertEquals("8405eafbdfc0ff44d86700e4a5697387bec687714a5e551af5fa5f140f367d68", p.vulkanKernel);
    }

    @Test
    public void theVulkanDriversKernelIsTheKernelKitsResult() throws Exception {
        // the add-on is laid only beside the kernel the build pins (ensure): a vulkan_kernel that is not that kernel would never draw
        File rt = find("src/main/assets/hosted/runtime.json", "app/src/main/assets/hosted/runtime.json");
        File hp = find("../setup/hosted27.json", "setup/hosted27.json");
        HostedAddon.Pins p = HostedAddon.parse(new String(Files.readAllBytes(rt.toPath()), StandardCharsets.UTF_8));
        assertNull(p.problem);
        if (p.vulkanKernel != null) {
            assertEquals(HostedSetupPlan.load(hp).kernelKit.kernel.sha256, p.vulkanKernel);
        }
    }

    // -- the guest's Metal driver of drawing through the phone's Vulkan driver (G1)

    private static final String H3 = "28d3ef4f373ea583ff3c21065489e788f55b383e";

    /** The kernel collection the driver works with (a90660d8: G1-C's prelinked kernel with the ReimsGraphics kext). */
    private static final String VK = "a90660d8".repeat(8), OTHER_KERNEL = "7a36846d".repeat(8);

    private String vulkanEntry(String extra) {
        String e = entry(Integer.toString(bytes.length), sha, GOOD_HASHES.replace("}]",
                "}, {\"cdhash\": \"" + H3 + "\", \"name\": \"" + HostedAddon.VULKAN_DRIVER + "\"}]"));
        return e.substring(0, e.length() - 1) + extra + "}";
    }

    private HostedAddon.Pins vulkanPins() {
        HostedAddon.Pins p = HostedAddon.parse(json(vulkanEntry(", \"vulkan_kernel\": \"" + VK + "\"")));
        assertNotNull(p);
        assertNull(p.problem);
        assertEquals(VK, p.vulkanKernel);
        return p;
    }

    private void manifest(String kernelSha) throws IOException {
        Files.write(new File(image, "manifest.json").toPath(), ("{\"format\":1,\"files\":[{\"path\":\"kernel.kc\",\"size\":96010240,\"sha256\":\""
                + kernelSha + "\",\"role\":\"kernel\",\"hashes\":\"kernel.kc.hashes\"}]}").getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void anAddonCarriesTheVulkanDriverOnlyWhenItsListNamesIt() {
        assertTrue(HostedAddon.carriesVulkanDriver(vulkanPins()));
        assertFalse(HostedAddon.carriesVulkanDriver(pins()));
        assertFalse(HostedAddon.carriesVulkanDriver(null));
        assertFalse(HostedAddon.carriesVulkanDriver(HostedAddon.Pins.problem("bad")));
        // another file of the same bundle is not the driver
        HostedAddon.Pins plist = HostedAddon.parse(json(entry(Integer.toString(bytes.length), sha, "[{\"cdhash\": \"" + H3
                + "\", \"name\": \"addons/reims-graphics.bundle/Info.plist\"}]")));
        assertFalse(HostedAddon.carriesVulkanDriver(plist));
        // the driver listed, but no kernel pinned for it: a kernel without the ReimsGraphics kext would leave the guest without Metal
        HostedAddon.Pins noKernel = HostedAddon.parse(json(vulkanEntry("")));
        assertNull(noKernel.problem);
        assertNull(noKernel.vulkanKernel);
        assertFalse(HostedAddon.carriesVulkanDriver(noKernel));
        // a kernel pin that is no SHA-256 makes the whole entry unusable
        for (String bad : new String[] {"\"a90660d8\"", "\"" + VK.toUpperCase(java.util.Locale.ROOT) + "\"", "12"}) {
            HostedAddon.Pins p = HostedAddon.parse(json(vulkanEntry(", \"vulkan_kernel\": " + bad)));
            assertNotNull(bad, p.problem);
            assertFalse(HostedAddon.carriesVulkanDriver(p));
        }
    }

    @Test
    public void theVulkanDriverIsReadyOnlyWhenThePinnedAddonThatCarriesItIsBesideTheKernel() throws Exception {
        HostedAddon.Pins p = vulkanPins();
        manifest(VK);
        assertEquals(HostedAddon.VulkanDriver.NOT_LAID, HostedAddon.vulkanDriver(image, p));     // a release whose download failed
        assertFalse(HostedAddon.vulkanDriverReady(image, p));
        Files.write(addon().toPath(), bytes);
        Files.write(list().toPath(), HostedAddon.listText(p).getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.VulkanDriver.READY, HostedAddon.vulkanDriver(image, p));
        assertTrue(HostedAddon.vulkanDriverReady(image, p));
        // the set's kernel is an older one (its update not made yet), or the set has no manifest: not that kernel
        manifest(OTHER_KERNEL);
        assertEquals(HostedAddon.VulkanDriver.OTHER_KERNEL, HostedAddon.vulkanDriver(image, p));
        assertFalse(HostedAddon.vulkanDriverReady(image, p));
        assertTrue(new File(image, "manifest.json").delete());
        assertEquals(HostedAddon.VulkanDriver.OTHER_KERNEL, HostedAddon.vulkanDriver(image, p));
        manifest(VK);
        // the older add-on's list beside it: the bytes are the same here, the list is not
        Files.write(list().toPath(), CAND0_LIST.getBytes(StandardCharsets.UTF_8));
        assertFalse(HostedAddon.vulkanDriverReady(image, p));
        // laid as pinned, but the pins carry no driver
        assertFalse(HostedAddon.vulkanDriverReady(image, pins()));
        assertEquals(HostedAddon.VulkanDriver.NOT_CARRIED, HostedAddon.vulkanDriver(image, pins()));
    }

    // -- state

    @Test
    public void stateIsAbsentCurrentOrOther() throws Exception {
        HostedAddon.Pins p = pins();
        assertEquals(HostedAddon.State.ABSENT, HostedAddon.state(image, p));
        Files.write(addon().toPath(), bytes);
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
        Files.write(list().toPath(), CAND0_LIST.getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, p));
        // the list alone
        assertTrue(addon().delete());
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
    }

    @Test
    public void stateIsOtherForAnotherSizeAnotherHashOrAnotherList() throws Exception {
        HostedAddon.Pins p = pins();
        Files.write(list().toPath(), CAND0_LIST.getBytes(StandardCharsets.UTF_8));
        Files.write(addon().toPath(), Arrays.copyOf(bytes, bytes.length - 1));
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
        byte[] other = bytes.clone();
        other[5] ^= 1;
        Files.write(addon().toPath(), other);
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
        Files.write(addon().toPath(), bytes);
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, p));
        Files.write(list().toPath(), (CAND0_LIST + "\n").getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
        Files.write(list().toPath(), CAND0_LIST.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, p));
    }

    // -- lay

    @Test
    public void nothingIsLaidWithoutAKernel() throws Exception {
        assertFalse(HostedAddon.lay(image, tmp, pins(), source()));
        assertFalse(addon().exists());
        assertFalse(list().exists());
        assertFalse(tmp.exists());
    }

    @Test
    public void nothingIsLaidWithoutASourceOrWithBadPins() throws Exception {
        kernel();
        assertFalse(HostedAddon.lay(image, tmp, pins(), null));
        assertFalse(HostedAddon.lay(image, tmp, null, source()));
        assertFalse(HostedAddon.lay(image, tmp, HostedAddon.Pins.problem("x"), source()));
        assertFalse(addon().exists());
        assertFalse(list().exists());
    }

    @Test
    public void bothFilesAreLaidWhenNeitherIsThere() throws Exception {
        kernel();
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        assertArrayEquals(bytes, Files.readAllBytes(addon().toPath()));
        assertArrayEquals(CAND0_LIST.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(list().toPath()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
        assertNoPartIn(image);
        assertEquals(0, tmp.list().length);
    }

    @Test
    public void theListIsThereBeforeTheAddOnAndNoTempFileIsLeftInTheImage() throws Exception {
        kernel();
        HostedAddon.Source breaking = () -> new InputStream() {
            int n;

            @Override
            public int read() throws IOException {
                return read(new byte[1], 0, 1);
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                if (n > 0) {
                    throw new IOException("the source breaks");
                }
                n++;
                return Math.min(len, 10);
            }
        };
        try {
            HostedAddon.lay(image, tmp, pins(), breaking);
            fail("expected an IOException");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("breaks"));
        }
        assertTrue(list().isFile());
        assertEquals(CAND0_LIST, new String(Files.readAllBytes(list().toPath()), StandardCharsets.UTF_8));
        assertFalse(addon().exists());
        assertNoPartIn(image);
        assertEquals(Arrays.asList("kernel.kc", HostedAddon.LIST), sorted(image.list()));
        assertEquals(0, tmp.list().length);
    }

    @Test
    public void aStaleAddOnIsReplaced() throws Exception {
        kernel();
        Files.write(addon().toPath(), new byte[] {9, 9, 9});
        Files.write(list().toPath(), "old\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, pins()));
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
        assertArrayEquals(bytes, Files.readAllBytes(addon().toPath()));
    }

    @Test
    public void aListAloneIsCompletedAndAnAddOnAloneGetsItsList() throws Exception {
        kernel();
        Files.write(list().toPath(), CAND0_LIST.getBytes(StandardCharsets.UTF_8));
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
        assertTrue(list().delete());
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
    }

    @Test
    public void otherBytesFromTheSourceAreRefusedAndLeaveNoAddOn() throws Exception {
        kernel();
        byte[] other = bytes.clone();
        other[0] ^= 1;
        Files.write(addon().toPath(), new byte[] {1});
        try {
            HostedAddon.lay(image, tmp, pins(), () -> new ByteArrayInputStream(other));
            fail("expected an IOException");
        } catch (IOException e) {
            String m = e.getMessage();
            assertTrue(m, m.contains(sha.substring(0, 8)));
            assertTrue(m, m.contains(hex(sha256(other)).substring(0, 8)));
        }
        assertFalse(addon().exists());
        assertNoPartIn(image);
        assertEquals(0, tmp.list().length);
    }

    @Test
    public void aShortOrALongSourceIsRefused() throws Exception {
        kernel();
        for (byte[] wrong : new byte[][] {Arrays.copyOf(bytes, bytes.length - 1), Arrays.copyOf(bytes, bytes.length + 5)}) {
            try {
                HostedAddon.lay(image, tmp, pins(), () -> new ByteArrayInputStream(wrong));
                fail("expected an IOException");
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("not the pinned one"));
            }
            assertFalse(addon().exists());
        }
    }

    @Test
    public void whenCurrentNothingIsDoneAndTheFilesAreUntouched() throws Exception {
        kernel();
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        assertTrue(addon().setLastModified(1_000_000_000L));
        assertTrue(list().setLastModified(2_000_000_000L));
        HostedAddon.Source never = () -> {
            throw new IOException("must not be opened");
        };
        assertFalse(HostedAddon.lay(image, tmp, pins(), never));
        assertEquals(1_000_000_000L, addon().lastModified());
        assertEquals(2_000_000_000L, list().lastModified());
    }

    // -- stampPart

    @Test
    public void stampPartTellsLengthAndTimeOfEachFileOrADashForAMissingOne() throws Exception {
        assertEquals(RootedRuntime.NO_ADDON, HostedAddon.stampPart(image));
        Files.write(addon().toPath(), new byte[7]);
        assertTrue(addon().setLastModified(5000));
        assertEquals("7:5000:-:-", HostedAddon.stampPart(image));
        Files.write(list().toPath(), new byte[3]);
        assertTrue(list().setLastModified(9000));
        assertEquals("7:5000:3:9000", HostedAddon.stampPart(image));
        assertTrue(addon().delete());
        assertEquals("-:-:3:9000", HostedAddon.stampPart(image));
    }

    private static byte[] sha256(byte[] b) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(b);
    }

    private static java.util.List<String> sorted(String[] names) {
        String[] c = names.clone();
        Arrays.sort(c);
        return Arrays.asList(c);
    }

    private static void assertNoPartIn(File folder) {
        for (String n : folder.list()) {
            assertFalse(n, n.endsWith(".part") || n.endsWith(".tmp") || n.endsWith(".progress"));
        }
    }

    // -- where the bytes come from: the debug asset, the download

    private static final String URL = "https://example.invalid/releases/download/hosted27-gpu-addon-24A446-9062a8d3/hosted27-gpu-addon-24A446.bin";

    private String hostedJson(String url, String size, String sha256) {
        return "{\"format\": 1, \"gpuAddon\": {\"file\": \"kernel.kc.gpuaddon\", \"url\": \"" + url + "\", \"size\": " + size
                + ", \"sha256\": \"" + sha256 + "\"}}";
    }

    private static File find(String... names) {
        for (String n : names) {
            if (new File(n).isFile()) {
                return new File(n);
            }
        }
        return null;
    }

    private java.util.List<String> said = new java.util.ArrayList<>();

    private HostedAddon.Result obtain(HostedAddon.Source asset, HostedAddon.Source net) throws IOException {
        return HostedAddon.obtain(image, tmp, pins(), asset, net, said::add);
    }

    @Test
    public void downloadUrlIsTheEntryWhenItPinsTheSameFileAsRuntimeJson() throws Exception {
        assertEquals(URL, HostedAddon.downloadUrl(hostedJson(URL, Integer.toString(bytes.length), sha), pins()));
    }

    @Test
    public void downloadUrlRefusesAMissingEntryABadAddressAndAnotherFile() throws Exception {
        String[] bad = {
                "{\"format\": 1}",
                "not json",
                hostedJson("ftp://example.invalid/x", Integer.toString(bytes.length), sha),
                hostedJson("/sdcard/x", Integer.toString(bytes.length), sha),
                hostedJson(URL, Integer.toString(bytes.length + 1), sha),
                hostedJson(URL, Integer.toString(bytes.length), sha.replace(sha.charAt(0), sha.charAt(0) == 'a' ? 'b' : 'a')),
        };
        for (String b : bad) {
            try {
                HostedAddon.downloadUrl(b, pins());
                fail("expected an IOException for " + b);
            } catch (IOException e) {
                assertNotNull(e.getMessage());
            }
        }
    }

    @Test
    public void theRealHostedPinsNameTheDownloadOfTheRealRuntimePins() throws Exception {
        File rt = find("src/main/assets/hosted/runtime.json", "app/src/main/assets/hosted/runtime.json");
        File hp = find("../setup/hosted27.json", "setup/hosted27.json");
        assertNotNull(rt);
        assertNotNull(hp);
        HostedAddon.Pins p = HostedAddon.parse(new String(Files.readAllBytes(rt.toPath()), StandardCharsets.UTF_8));
        String url = HostedAddon.downloadUrl(new String(Files.readAllBytes(hp.toPath()), StandardCharsets.UTF_8), p);
        // the kits' scheme since 0.2.0: one pre-release, kits-<version>, holds every kit and add-on of the release
        String tag = url.substring(0, url.lastIndexOf('/')).substring(url.substring(0, url.lastIndexOf('/')).lastIndexOf('/') + 1);
        assertEquals("kits-0.2.0", tag);
        assertTrue(url, url.startsWith("https://github.com/alpersamur3/asoft-ios-android/releases/download/"));
    }

    @Test
    public void aReleaseDownloadsTheAddOnWhenItIsWanted() throws Exception {
        kernel();
        assertEquals(HostedAddon.Result.LAID, obtain(null, source()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
        assertArrayEquals(bytes, Files.readAllBytes(addon().toPath()));
        assertEquals(HostedAddon.listText(pins()), new String(Files.readAllBytes(list().toPath()), StandardCharsets.UTF_8));
        assertEquals(0, tmp.list().length);
        assertNoPartIn(image);
        assertTrue(said.isEmpty());
    }

    @Test
    public void nothingIsFetchedWhenTheFilesAreAlreadyCurrent() throws Exception {
        kernel();
        assertTrue(HostedAddon.lay(image, tmp, pins(), source()));
        long when = addon().lastModified();
        HostedAddon.Source net = () -> {
            throw new AssertionError("the network must not be asked");
        };
        assertEquals(HostedAddon.Result.IN_PLACE, obtain(null, net));
        assertEquals(when, addon().lastModified());
    }

    @Test
    public void anotherVersionBesideTheKernelIsReplacedByTheDownload() throws Exception {
        kernel();
        byte[] older = new byte[5000];
        new Random(3).nextBytes(older);
        Files.write(addon().toPath(), older);
        Files.write(list().toPath(), "0000000000000000000000000000000000000000 old\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(HostedAddon.State.OTHER, HostedAddon.state(image, pins()));
        assertEquals(HostedAddon.Result.LAID, obtain(null, source()));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
        assertArrayEquals(bytes, Files.readAllBytes(addon().toPath()));
    }

    @Test
    public void aDownloadWithTheWrongSizeIsDeletedNeverLaidAndLeavesTheOlderAddOn() throws Exception {
        kernel();
        byte[] older = {9, 9, 9};
        Files.write(addon().toPath(), older);
        for (byte[] wrong : new byte[][] {Arrays.copyOf(bytes, bytes.length - 1), Arrays.copyOf(bytes, bytes.length + 5), new byte[0]}) {
            said.clear();
            assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(null, () -> new ByteArrayInputStream(wrong)));
            assertEquals(1, said.size());
            assertTrue(said.get(0), said.get(0).contains("not the pinned one"));
            assertArrayEquals(older, Files.readAllBytes(addon().toPath()));
            assertFalse(list().exists());
            assertEquals(0, tmp.list().length);
            assertNoPartIn(image);
        }
    }

    @Test
    public void aDownloadWithTheWrongHashIsDeletedAndNeverLaid() throws Exception {
        kernel();
        byte[] other = bytes.clone();
        other[bytes.length / 2] ^= 1;
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(null, () -> new ByteArrayInputStream(other)));
        assertTrue(said.get(0), said.get(0).contains(hex(sha256(other)).substring(0, 8)));
        assertFalse(addon().exists());
        assertFalse(list().exists());
        assertEquals(0, tmp.list().length);
    }

    @Test
    public void aDownloadThatFailsIsNotAnExceptionAndLaysNothing() throws Exception {
        kernel();
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(null, () -> {
            throw new java.net.UnknownHostException("github.com");
        }));
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(null, () -> new java.io.InputStream() {
            int n;

            @Override
            public int read() throws IOException {
                if (n++ > 1000) {
                    throw new java.net.SocketTimeoutException("slow");
                }
                return 1;
            }
        }));
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(null, null));
        assertEquals(2, said.size());
        assertFalse(addon().exists());
        assertFalse(list().exists());
        assertEquals(0, tmp.list().length);
    }

    @Test
    public void aDebugBuildsAssetIsLaidAndTheNetworkIsNotAsked() throws Exception {
        kernel();
        HostedAddon.Source net = () -> {
            throw new AssertionError("the network must not be asked");
        };
        assertEquals(HostedAddon.Result.LAID, obtain(source(), net));
        assertEquals(HostedAddon.State.CURRENT, HostedAddon.state(image, pins()));
    }

    @Test
    public void aWrongAssetIsStillAnErrorAsInLay() throws Exception {
        kernel();
        byte[] other = bytes.clone();
        other[0] ^= 1;
        try {
            obtain(() -> new ByteArrayInputStream(other), source());
            fail("expected an IOException");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not the pinned one"));
        }
        assertFalse(addon().exists());
    }

    @Test
    public void obtainDoesNothingWithoutAKernelOrWithBadPins() throws Exception {
        assertEquals(HostedAddon.Result.NOTHING, obtain(null, source()));
        kernel();
        assertEquals(HostedAddon.Result.NOTHING, HostedAddon.obtain(image, tmp, null, null, source(), said::add));
        HostedAddon.Pins bad = HostedAddon.parse(json("{\"file\": \"x\"}"));
        assertEquals(HostedAddon.Result.NOTHING, HostedAddon.obtain(image, tmp, bad, null, source(), said::add));
        assertFalse(addon().exists());
    }
}
