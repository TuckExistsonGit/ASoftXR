package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * visionOS's setup (setup/hosted-vision.json, written by tools/guests-setup/gen_guest_pins.py, and setup/vision-rooms.json by
 * gen_vision_rooms.py): the plan reads and its pins are the reference set's, the seed job gets what it needs, and a set put there by
 * hand is not replaced by another seed.
 */
public class HostedVisionSetupTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static HostedSetupPlan vision() throws IOException {
        return HostedSetupPlan.parse(text("../setup/hosted-vision.json"));
    }

    @Test
    public void thePlanReadsAndPinsTheReferenceSet() throws IOException {
        HostedSetupPlan p = vision();
        assertEquals(HostedSystem.VISIONOS, p.system);
        assertEquals("hosted-vision.json", p.system.planFile());
        assertEquals("24N120", p.build);
        assertEquals(6, p.members.size());
        assertEquals(12348030976L, p.memberByRole("os").bytes);
        assertTrue(p.memberByRole("os").aea);
        assertEquals(17827889152L, p.file("os.img").size);
        assertEquals("7a78764b5b76e3d37c7a2bb567e8877cf1a211c1dcaf32a3cd581bad51befa0e", p.file("os.img").sha256);
        assertEquals("bad5304a7eb357ac96774feb78a81ea9fbe709e394906828d9298200ed89515f", p.file("os.img").hashes.sha256);
        assertEquals("3ea47c125a3b7a22501499c98001181ec9cdcbc8364d728dd9ad2a272ae035c0", p.seed.expectFor("").seedSha256);
        assertEquals(991159296L, p.seed.expectFor("").seedBytes);
        assertEquals(10721, p.seed.expectFor("").entries);
        assertEquals(10633, p.seed.entries);
        assertEquals("99b3b7d559e7ab08f47045fd5c3b0ab57c867b27bf57bc7e09ef74ee05f266fd", p.kernelKit.kernel.sha256);
        assertEquals("24A446", p.kernelKit.build);
        assertEquals(3, p.kernelKit.place.size());
        assertEquals("kernel.kc.gpuaddon", p.kernelKit.place.get(1).to);
        // the helper kit is the hook's pin alone and is never fetched
        assertFalse(p.kit.fetched());
        assertEquals(p.manifest.hookSha256, p.kit.file(p.seed.hook).sha256);
        assertTrue(p.kernelKit.kit.url.endsWith("hostedvision-kernel-kit-24N120-TESTONLY.tar.gz"));
        assertNotNull(p.rooms);
    }

    @Test
    public void theRoomsRecipeAndCertificateAreThePinnedFiles() throws IOException {
        HostedSetupPlan p = vision();
        File recipe = new File("../setup/" + p.rooms.recipe);
        assertEquals(p.rooms.sha256, HostedRooms.sha256(recipe));
        assertEquals(p.rooms.rootCaSha256, HostedRooms.sha256(new File("../setup/phone/vision/" + p.rooms.rootCa)));
        HostedRooms.Recipe r = HostedRooms.parse(text(recipe.getPath()));
        assertEquals(p.rooms.download, r.downloadBytes);
        assertEquals(p.rooms.bytes, r.roomsBytes);
        assertEquals("24N120", r.build);
        assertEquals(56, r.files.size());
        // only the rooms: a fortieth of the archive
        assertTrue(r.downloadBytes < 200_000_000L && r.assetBytes > 7_000_000_000L);
        long sum = 0;
        for (long[] s : r.segments.values()) {
            sum += s[1];
        }
        assertEquals(r.downloadBytes, sum);
    }

    @Test
    public void theSeedJobGetsVisionsHookAndChecks() throws IOException {
        HostedSetupPlan p = vision();
        List<String> a = HostedSeedJob.hookToolArgs(p, new File("/s/os.img"), null, new File("/s/dt.im4p"), new File("/s/kit"), new File("/s/w"));
        assertEquals("visionos", a.get(a.indexOf("--kind") + 1));
        assertEquals("10633", a.get(a.indexOf("--entries") + 1));
        assertEquals("userland/image-hook-visionos", a.get(a.indexOf("--hook-label") + 1));
        assertTrue(a.contains("System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e"));
        assertTrue(a.contains("userland/visionos-first-boot.json"));
        assertEquals("userland/visionos-first-boot.json", HostedSeedJob.guestOverlay(HostedSystem.VISIONOS)[0]);
        // the recipe changes with the rooms' recipe
        String script = text("../setup/phone/jobs/hostedvision-seed.sh");
        String one = HostedSeedJob.recipe(script, p);
        p.rooms = new HostedSetupPlan.RoomsPin(p.rooms.recipe, p.rooms.rootCaSha256, p.rooms.rootCa, p.rooms.rootCaSha256, p.rooms.download, p.rooms.bytes);
        assertNotEquals(one, HostedSeedJob.recipe(script, p));
    }

    private File store(String seed) throws IOException {
        File root = tmp.newFolder();
        File data = HostedRun.data(root);
        assertTrue(data.mkdirs());
        Files.write(HostedData.store(data).toPath(), new byte[16]);
        if (seed != null) {
            HostedStoreSeed.write(data, seed);
        }
        return root;
    }

    @Test
    public void aDataStoreKeepsItsSeed() throws IOException {
        HostedSetupPlan p = vision();
        String seed = p.seed.expectFor("").seedSha256;
        // the set put there by hand on the S25 has this very seed: its store takes the one Set up makes
        assertNull(HostedSeedJob.resultRefusal(store(seed), p, seed));
        // no store: nothing to lose
        assertNull(HostedSeedJob.resultRefusal(tmp.newFolder("empty"), p, seed));
        // another seed, or a store that says nothing: the new seed is not put in place
        assertNotNull(HostedSeedJob.resultRefusal(store(seed), p, p.file("os.img").sha256));
        assertNotNull(HostedSeedJob.resultRefusal(store(null), p, seed));
    }

    @Test
    public void thePhoneNeedsItsAdrenoGpu() {
        HostedGate.Facts f = new HostedGate.Facts();
        f.abi = "arm64-v8a";
        f.sdk = 35;
        f.gpu = HostedGate.GPU_MALI;
        f.skip.add("ram");
        String no = HostedGate.decide(f, HostedSystem.VISIONOS).problem();
        assertNotNull(no);
        assertTrue(no, no.contains("visionOS draws only with an Adreno GPU"));
    }
}
