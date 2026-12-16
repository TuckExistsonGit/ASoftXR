package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/** RamCaps: the GPU path's two caches by the phone's MemTotal, and where they reach the engine's command line and environment. */
public class RamCapsTest {
    // MemTotal as phones report it: 6 GB (5.6), 8 GB (7.5, as LowMemoryTest), 12 GB (the S25 Ultra's 11.1-11.7), 16 GB (15.5)
    private static final long SIX = 5_600_000_000L, EIGHT = 7_500_000_000L, TWELVE = 11_700_000_000L, SIXTEEN = 15_500_000_000L;

    @Test
    public void threeClassesByPhoneRam() {
        assertEquals(64, RamCaps.blobCacheMb(SIX));
        assertEquals(64, RamCaps.shaderCapMib(SIX));
        assertEquals(128, RamCaps.blobCacheMb(EIGHT));
        assertEquals(128, RamCaps.shaderCapMib(EIGHT));
        assertEquals(64, RamCaps.blobCacheMb(3_700_000_000L));
        assertEquals(128, RamCaps.blobCacheMb(9_500_000_000L));          // a 10 GB phone
    }

    @Test
    public void aBigPhonePassesNothing() {
        for (long total : new long[]{LowMemory.BIG_PHONE, TWELVE, 11_113L * 1024 * 1024, SIXTEEN}) {
            assertEquals(-1, RamCaps.blobCacheMb(total));
            assertEquals(-1, RamCaps.shaderCapMib(total));
            assertEquals("", RamCaps.shaderWord(total, null));
        }
        // an unread MemTotal changes nothing either
        assertEquals(-1, RamCaps.blobCacheMb(0));
        assertEquals("", RamCaps.shaderWord(-1, null));
        // never 0: drm2kgsl takes 0 as "no limit"
        for (long total = 1; total < 20_000_000_000L; total += 250_000_000L) {
            assertTrue(RamCaps.blobCacheMb(total) != 0);
        }
    }

    @Test
    public void theWordIsInTheEnginesRange() {
        assertEquals("asoft-shcache-cap=64", RamCaps.shaderWord(SIX, Collections.<String>emptyList()));
        assertEquals("asoft-shcache-cap=128", RamCaps.shaderWord(EIGHT, null));
    }

    @Test
    public void aDevArgsWordIsTheUsersAndWins() {
        assertEquals("", RamCaps.shaderWord(SIX, Arrays.asList("--set", "boot-args-add=asoft-shcache-cap=512")));
        assertEquals("asoft-shcache-cap=64", RamCaps.shaderWord(SIX, Arrays.asList("--set", "boot-args-add=asoft-warm=1")));
    }

    @Test
    public void theWordJoinsTheOneBootArgsAddOfIos27() {
        List<String> c = HostedRun.command("/lib/x.so", new File("i"), new File("d"), new File("s"), 3072, null,
                "asoft_tz=Europe/Istanbul asoft_region=TR asoft_clock=24", "gpu-kit=ab12", RamCaps.shaderWord(SIX, null));
        assertEquals(1, count(c, "boot-args-add="));
        assertTrue(c.toString(), c.contains("boot-args-add=oneios-actuator=0 asoft-warm=0 gpu-kit=ab12 asoft-shcache-cap=64 "
                + "asoft_tz=Europe/Istanbul asoft_region=TR asoft_clock=24"));
        // no word on a big phone: the line is what it was
        assertEquals(HostedRun.command("/lib/x.so", new File("i"), new File("d"), new File("s"), 3072, null, "asoft_tz=Europe/Istanbul",
                "gpu-kit=ab12"), HostedRun.command("/lib/x.so", new File("i"), new File("d"), new File("s"), 3072, null,
                "asoft_tz=Europe/Istanbul", "gpu-kit=ab12", RamCaps.shaderWord(TWELVE, null)));
    }

    @Test
    public void theWordJoinsTheOneBootArgsAddOfMacos() {
        List<String> c = HostedRun.macCommand("/lib/x.so", new File("i"), new File("d"), new File("s"), 4096, null,
                "asoft_tz=Europe/Istanbul", RamCaps.shaderWord(EIGHT, null));
        assertEquals(1, count(c, "boot-args-add="));
        assertTrue(c.toString(), c.contains("boot-args-add=oneios-actuator=0 asoft-shcache-cap=128 asoft_tz=Europe/Istanbul"));
    }

    @Test
    public void theWordJoinsTheBootArgsAddSettingsOfIos16AndTheWatch() {
        List<String> sets = new ArrayList<>(HostedRun.ios16BootArgsAdd("Europe/Istanbul"));
        sets.add("boot-args-add=" + RamCaps.shaderWord(SIX, null));
        List<String> c = HostedRun.joinBootArgsAdd(HostedRun.command("/lib/x.so", new File("i"), new File("d"), new File("s"), 2048, sets));
        assertEquals(1, count(c, "boot-args-add="));
        String joined = c.get(indexOfKey(c, "boot-args-add="));
        assertTrue(joined, joined.endsWith(" asoft-shcache-cap=64") && joined.contains("asoft-timezone=Europe/Istanbul"));
    }

    @Test
    public void aBadCapWordIsRefused() {
        try {
            HostedRun.macCommand("/lib/x.so", new File("i"), new File("d"), new File("s"), 4096, null, "", "x y");
            assertFalse("a word with a space is refused", true);
        } catch (IllegalArgumentException expected) {
            // refused
        }
    }

    @Test
    public void theBlobCacheIsAnEnvironmentVariableOnlyOnASmallPhone() {
        Map<String, String> base = new HashMap<>();
        base.put("PATH", "/system/bin");
        assertEquals(Arrays.asList("PATH=/system/bin"), Arrays.asList(HostedRun.environment(base, RamCaps.blobCacheMb(TWELVE))));
        assertEquals(Arrays.asList(HostedRun.environment(base)), Arrays.asList(HostedRun.environment(base, -1)));
        List<String> small = Arrays.asList(HostedRun.environment(base, RamCaps.blobCacheMb(SIX)));
        assertEquals(Arrays.asList("PATH=/system/bin", "DRM2KGSL_BLOB_CACHE_MB=64"), small);
        // a value the app already runs with (a test launch) is kept
        base.put("DRM2KGSL_BLOB_CACHE_MB", "512");
        assertEquals(1, Arrays.asList(HostedRun.environment(base, 64)).size() - 1);
        assertTrue(Arrays.asList(HostedRun.environment(base, 64)).contains("DRM2KGSL_BLOB_CACHE_MB=512"));
    }

    private static int count(List<String> c, String prefix) {
        int n = 0;
        for (String s : c) {
            if (s.startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    private static int indexOfKey(List<String> c, String prefix) {
        for (int i = 0; i < c.size(); i++) {
            if (c.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }
}
