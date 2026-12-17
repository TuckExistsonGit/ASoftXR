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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class HostedVulkanLayerTest {
    private static final byte[] LAYER = "a Metal-to-Vulkan layer, as the GPU process loads it".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OLDER = "the layer of an older pin".getBytes(StandardCharsets.UTF_8);

    private File files;
    private File target;
    private final List<String> said = new ArrayList<>();

    @Before
    public void setUp() throws IOException {
        files = Files.createTempDirectory("files").toFile();
        target = HostedVulkanLayer.file(files);
    }

    @After
    public void tearDown() {
        delete(files);
    }

    private static void delete(File f) {
        File[] in = f.listFiles();
        if (in != null) {
            for (File c : in) {
                delete(c);
            }
        }
        f.setWritable(true);
        f.delete();
    }

    private static String sha(byte[] b) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) {
                s.append(String.format(Locale.ROOT, "%02x", x));
            }
            return s.toString();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String runtime(String file, String size, String sha) {
        return "{\"vulkan_layer\":{\"file\":\"" + file + "\",\"size\":" + size + ",\"sha256\":\"" + sha + "\",\"vulkan_min\":\"1.1\"}}";
    }

    private static HostedVulkanLayer.Pins pins(byte[] b) {
        return HostedVulkanLayer.parse(runtime("libreims_vgpu.so", String.valueOf(b.length), sha(b)));
    }

    private static HostedAddon.Source bytes(byte[] b) {
        return () -> new ByteArrayInputStream(b);
    }

    private HostedAddon.Result obtain(HostedVulkanLayer.Pins p, HostedAddon.Source asset, HostedAddon.Source net) throws IOException {
        return HostedVulkanLayer.obtain(target, p, asset, net, said::add);
    }

    private void noPart() {
        assertFalse(new File(target.getParentFile(), HostedVulkanLayer.FILE + ".part").exists());
    }

    // -- the pins

    @Test
    public void aWholeEntryIsPinned() {
        HostedVulkanLayer.Pins p = pins(LAYER);
        assertNull(p.problem);
        assertEquals(LAYER.length, p.size);
        assertEquals(sha(LAYER), p.sha256);
        assertTrue(HostedVulkanLayer.pinned(runtime("libreims_vgpu.so", "21206808", sha(LAYER))));
    }

    @Test
    public void noEntryIsNoPinAndAWrongOneSaysWhy() {
        assertNull(HostedVulkanLayer.parse("{}"));
        assertNull(HostedVulkanLayer.parse(null));
        assertNull(HostedVulkanLayer.parse("not json"));
        assertFalse(HostedVulkanLayer.pinned("{}"));
        String s = sha(LAYER);
        String[][] wrong = {
                {"{\"vulkan_layer\":\"libreims_vgpu.so\"}", "not an object"},
                {runtime("libother.so", "12", s), "not libreims_vgpu.so"},
                {runtime("libreims_vgpu.so", "0", s), "whole number"},
                {runtime("libreims_vgpu.so", "1.5", s), "whole number"},
                {runtime("libreims_vgpu.so", "\"12\"", s), "whole number"},
                {runtime("libreims_vgpu.so", "12", s.toUpperCase(Locale.ROOT)), "64 lower-case"},
                {runtime("libreims_vgpu.so", "12", s.substring(1)), "64 lower-case"},
        };
        for (String[] w : wrong) {
            HostedVulkanLayer.Pins p = HostedVulkanLayer.parse(w[0]);
            assertNotNull(w[0], p);
            assertNotNull(w[0], p.problem);
            assertTrue(p.problem, p.problem.contains(w[1]));
            assertFalse(w[0], HostedVulkanLayer.pinned(w[0]));
        }
    }

    // -- where a release gets it

    private static String hosted(String file, String url, long size, String sha) {
        return "{\"vulkanLayer\":{\"file\":\"" + file + "\",\"url\":\"" + url + "\",\"size\":" + size + ",\"sha256\":\"" + sha + "\"}}";
    }

    @Test
    public void theSetupFileNamesTheAddressOfThePinnedLayer() throws IOException {
        HostedVulkanLayer.Pins p = pins(LAYER);
        String url = "https://example.invalid/hosted27-vulkan-layer.so";
        assertEquals(url, HostedVulkanLayer.downloadUrl(hosted("libreims_vgpu.so", url, LAYER.length, sha(LAYER)), p));
        String[][] wrong = {
                {"{}", "has no \"vulkanLayer\" entry"},
                {hosted("libreims_vgpu.so", "ftp://example.invalid/x", LAYER.length, sha(LAYER)), "is not an http(s) address"},
                {hosted("libreims_vgpu.so", url, LAYER.length + 1, sha(LAYER)), "pins another file"},
                {hosted("libreims_vgpu.so", url, LAYER.length, sha(OLDER)), "pins another file"},
                {hosted("libother.so", url, LAYER.length, sha(LAYER)), "pins another file"},
        };
        for (String[] w : wrong) {
            try {
                HostedVulkanLayer.downloadUrl(w[0], p);
                fail(w[0]);
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains(w[1]));
            }
        }
    }

    // -- obtain

    @Test
    public void theBuildsOwnCopyIsLaidReadOnlyAndThenLeftAlone() throws IOException {
        HostedAddon.Source never = () -> {
            throw new AssertionError("a build that carries the layer never downloads it");
        };
        assertEquals(HostedAddon.Result.LAID, obtain(pins(LAYER), bytes(LAYER), never));
        assertArrayEquals(LAYER, Files.readAllBytes(target.toPath()));
        assertFalse(target.canWrite());
        assertTrue(HostedVulkanLayer.current(target, pins(LAYER)));
        noPart();
        assertEquals(HostedAddon.Result.IN_PLACE, obtain(pins(LAYER), bytes(LAYER), never));
        assertTrue(said.isEmpty());
    }

    @Test
    public void aReleaseDownloadsIt() throws IOException {
        assertEquals(HostedAddon.Result.LAID, obtain(pins(LAYER), null, bytes(LAYER)));
        assertArrayEquals(LAYER, Files.readAllBytes(target.toPath()));
        assertEquals(HostedAddon.Result.IN_PLACE, obtain(pins(LAYER), null, null));
    }

    @Test
    public void aDownloadThatIsNotThePinnedFileIsNeverNamed() throws IOException {
        byte[] longer = (new String(LAYER, StandardCharsets.UTF_8) + "!").getBytes(StandardCharsets.UTF_8);
        byte[] shorter = new byte[LAYER.length - 1];
        System.arraycopy(LAYER, 0, shorter, 0, shorter.length);
        byte[] other = LAYER.clone();
        other[3] ^= 1;
        for (byte[] b : new byte[][] {longer, shorter, other}) {
            said.clear();
            assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(pins(LAYER), null, bytes(b)));
            assertFalse(target.exists());
            noPart();
            assertEquals(1, said.size());
            assertTrue(said.get(0), said.get(0).contains("not the pinned one"));
        }
    }

    @Test
    public void aDownloadThatFailsKeepsWhatWasThereAndSaysWhy() throws IOException {
        assertEquals(HostedAddon.Result.LAID, obtain(pins(OLDER), null, bytes(OLDER)));
        HostedAddon.Source offline = () -> {
            throw new IOException("The GPU library of drawing through this phone's Vulkan driver is not published yet (404)");
        };
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(pins(LAYER), null, offline));
        assertArrayEquals(OLDER, Files.readAllBytes(target.toPath()));
        assertFalse(HostedVulkanLayer.current(target, pins(LAYER)));
        assertTrue(said.toString(), said.get(0).contains("not published yet"));
        noPart();
    }

    @Test
    public void aNewPinReplacesTheLayerOfTheOlderOne() throws IOException {
        assertEquals(HostedAddon.Result.LAID, obtain(pins(OLDER), null, bytes(OLDER)));
        assertFalse(target.canWrite());
        assertEquals(HostedAddon.Result.LAID, obtain(pins(LAYER), null, bytes(LAYER)));
        assertArrayEquals(LAYER, Files.readAllBytes(target.toPath()));
        assertFalse(target.canWrite());
        noPart();
    }

    @Test
    public void aStalePartFromAStoppedDownloadIsReplaced() throws IOException {
        assertTrue(target.getParentFile().mkdirs());
        File part = new File(target.getParentFile(), HostedVulkanLayer.FILE + ".part");
        Files.write(part.toPath(), OLDER);
        assertTrue(part.setReadOnly());
        assertEquals(HostedAddon.Result.LAID, obtain(pins(LAYER), null, bytes(LAYER)));
        assertArrayEquals(LAYER, Files.readAllBytes(target.toPath()));
        noPart();
    }

    @Test
    public void noSourceIsUnavailableAndNoPinsIsNothing() throws IOException {
        assertEquals(HostedAddon.Result.UNAVAILABLE, obtain(pins(LAYER), null, null));
        assertEquals(HostedAddon.Result.NOTHING, obtain(null, bytes(LAYER), bytes(LAYER)));
        assertEquals(HostedAddon.Result.NOTHING, obtain(HostedVulkanLayer.Pins.problem("bad"), bytes(LAYER), bytes(LAYER)));
        assertFalse(target.exists());
    }

    // -- this repository

    private static File find(String... names) {
        for (String n : names) {
            if (new File(n).isFile()) {
                return new File(n);
            }
        }
        return null;
    }

    @Test
    public void theRepositoryPinsTheLayerTheSetupDownloadsAndAnEngineThatTakesItsPath() throws IOException {
        File rt = find("src/main/assets/hosted/runtime.json", "app/src/main/assets/hosted/runtime.json");
        File hp = find("../setup/hosted27.json", "setup/hosted27.json");
        assertNotNull(rt);
        assertNotNull(hp);
        String runtime = new String(Files.readAllBytes(rt.toPath()), StandardCharsets.UTF_8);
        HostedVulkanLayer.Pins p = HostedVulkanLayer.parse(runtime);
        assertNotNull(p);
        assertNull(p.problem);
        String url = HostedVulkanLayer.downloadUrl(new String(Files.readAllBytes(hp.toPath()), StandardCharsets.UTF_8), p);
        // the kits' scheme: the tag is the file's name without its extension, a dash and the first eight hex digits of its SHA-256
        assertEquals("https://github.com/alpersamur3/asoft-ios-android/releases/download/hosted27-vulkan-layer-" + p.sha256.substring(0, 8)
                + "/hosted27-vulkan-layer.so", url);
        assertTrue(HostedRun.engineKnows(runtime, HostedRun.KEY_ASOFT_GPU_LIB));
        // the pinned layer carries metal2vulkan's Vulkan 1.3 adapter: the gate offers the way from Vulkan 1.1 on
        assertEquals((1 << 22) | (1 << 12), HostedRun.vulkanMin(runtime));
    }
}
