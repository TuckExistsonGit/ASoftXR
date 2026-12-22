package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * visionOS, the hosted mode's fifth system: its own folder, preferences, RAM, crash number and logs entry, started the lean way like the
 * watch (own()) but with nothing of the watch's own added, and no setup (it is in EVERY, not in ALL).
 */
public class HostedVisionTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final File DATA = new File("/f/run/data"), SESSION = new File("/f/run/session");

    @Test
    public void ownFolderPrefsAndWords() {
        HostedSystem v = HostedSystem.VISIONOS;
        assertSame(v, HostedSystem.of("hostedvision"));
        assertEquals("hostedvision", v.id);
        assertEquals("hostedvision", v.prefs);
        assertEquals("visionOS", v.name);
        assertEquals("visionOS", v.shortName);
        assertEquals("Apple Vision Pro", v.device);
        assertEquals("many", v.taskProcesses);
        assertEquals(6144, v.ramMiB);
        assertEquals("hosted_hostedvision", v.channelId());
        assertTrue(v.vision());
        assertTrue(v.own());
        assertFalse(v.watch() || v.ios16() || v.ios27() || v.mac());
        for (HostedSystem o : new HostedSystem[] {HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16}) {
            assertFalse(o.vision());
            assertNotEquals(o.id, v.id);
            assertNotEquals(o.prefs, v.prefs);
        }
        // it has no setup: started from EVERY, never listed where a setup or a kit is talked about
        assertTrue(Arrays.asList(HostedSystem.EVERY).contains(v));
        assertFalse(Arrays.asList(HostedSystem.ALL).contains(v));
    }

    @Test
    public void ramChoicesAreFourAndSixGb() {
        HostedSystem v = HostedSystem.VISIONOS;
        assertArrayEquals(new int[] {4096, 6144}, HostedRam.choices(v));
        assertEquals(6144, HostedRam.defaultMiB(v));
        assertEquals(6144, HostedRam.clamp(v, 6144));
        assertEquals(6144, HostedRam.clamp(v, 3072));
        long gib = 1L << 30, s25 = 10_513L << 20;
        assertEquals(6144, HostedRam.defaultFor(v, 15 * gib));
        // the S25: 6 GB does not fit by the rule, but stays a choice with the warning (its runs there use 6 GB); the default is 4 GB
        assertEquals(4096, HostedRam.defaultFor(v, s25));
        assertTrue(HostedRam.selectable(v, 6144, s25));
        assertEquals(6144, HostedRam.resolve(v, 6144, s25));
        assertSame(v, HostedRam.named("visionOS"));
        assertEquals("visionOS's memory: 6 GB…", HostedRam.menu(v, 6144));
    }

    @Test
    public void crashNumberAndLogsEntryAreItsOwn() {
        Set<Integer> numbers = new HashSet<>();
        for (HostedSystem s : HostedSystem.EVERY) {
            assertTrue(s.name, numbers.add(HostedCrash.osOf(s)));
        }
        assertEquals(HostedService.OS + 4, HostedCrash.osOf(HostedSystem.VISIONOS));
        assertEquals("visionos", LogsFilter.of(HostedSystem.VISIONOS));
        assertEquals("visionOS", LogsFilter.nameOf("visionos"));
        assertEquals(5, LogsFilter.indexOf("visionos"));
        assertEquals(LogsFilter.IDS.length, LogsFilter.NAMES.length);
        for (HostedSystem s : HostedSystem.EVERY) {
            assertTrue(s.name, LogsFilter.of(s) != null);
        }
    }

    @Test
    public void oneSystemAtATime() {
        assertEquals("Only one system at a time", HostedRules.onlyOne(HostedSystem.VISIONOS, HostedSystem.IOS27));
        assertEquals("Only one system at a time", HostedRules.onlyOne(HostedSystem.IOS27, HostedSystem.VISIONOS));
        assertEquals("Only one iOS at a time", HostedRules.onlyOne(HostedSystem.IOS27, HostedSystem.IOS16));
    }

    @Test
    public void oneVolumeSetLikeTheWatchs() throws IOException {
        assertArrayEquals(HostedImage.WATCH_REQUIRED_ROLES, HostedImage.requiredRoles(HostedSystem.VISIONOS));
    }

    @Test
    public void theLeanStartWithTheSetsOwnGpuPlugin() throws IOException {
        File with = tmp.newFolder("addon");
        Files.write(new File(with, HostedRun.WATCH_ADDON).toPath(), new byte[4]);
        File without = tmp.newFolder("noaddon");
        List<String> c = HostedRun.command(HostedSystem.VISIONOS, "/lib/libxnuhost.so", with, DATA, SESSION, HostedSystem.VISIONOS.ramMiB, null);
        assertEquals(Arrays.asList("/lib/libxnuhost.so", "--session-abi", "1", "--mode", "overlay", "--image", with.getPath(),
                "--data", DATA.getPath(), "--session", SESSION.getPath(), "--ram", "6144M", "--display", "shm", "--no-input",
                "--set", "input-socket=1", "--set", "cpus=4", "--set", "clusters=EEPPPP", "--set", "baseband=off",
                "--set", "boot-args-add=asoft-headpose-live=1"), c);
        // 4 GB is the other choice; 3 GB (the watch's) is not one of its sizes
        assertTrue(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 4096, null).contains("4096M"));
        assertTrue(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 3072, null).contains("6144M"));
        // a set without its plug-in starts on the CPU, 2D, once; the gate's CPU drawing does too
        assertEquals(1, Collections.frequency(HostedRun.command(HostedSystem.VISIONOS, "/e", without, DATA, SESSION, 6144, null), "gpu=2d"));
        assertEquals(1, Collections.frequency(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 6144, null, true), "gpu=2d"));
        // nothing of the watch's own: no zone, no Metal words, no Wi-Fi, no Actuator argument (the set's dev-args.txt has its boot arguments)
        for (String x : c) {
            assertFalse(x, x.contains("timezone") || x.contains("display-ready") || x.startsWith("wifi") || x.contains("actuator")
                    || x.contains("display-ppi"));
        }
    }

    @Test
    public void theLiveHeadPoseWordIsVisionosAloneAndSurvivesOtherBootWords() throws IOException {
        File set = tmp.newFolder("set");
        for (HostedSystem s : HostedSystem.EVERY) {
            List<String> c = HostedRun.command(s, "/e", set, DATA, SESSION, s.ramMiB, null);
            assertEquals(s.name, s == HostedSystem.VISIONOS ? 1 : 0,
                    Collections.frequency(c, "boot-args-add=asoft-headpose-live=1"));
            assertEquals(s.name, s == HostedSystem.VISIONOS, c.toString().contains("headpose"));
        }
        // the shader cap's and a dev-args.txt's boot-args-add join it in the one setting the engine keeps (HostedService)
        List<String> c = new java.util.ArrayList<>(HostedRun.command(HostedSystem.VISIONOS, "/e", set, DATA, SESSION, 6144,
                Collections.singletonList("boot-args-add=asoft-shcache-cap=64")));
        c.add("--set");
        c.add("boot-args-add=asoft-rooms=1");
        List<String> joined = HostedRun.joinBootArgsAdd(c);
        assertTrue(joined.contains("boot-args-add=asoft-headpose-live=1 asoft-shcache-cap=64 asoft-rooms=1"));
    }

    @Test
    public void theCardsDrawLineNamesVisionosNotTheWatch() {
        HostedSystem v = HostedSystem.VISIONOS;
        assertEquals("The Metal add-on is in the set: visionOS gets the phone's GPU.", HostedGate.guestDrawLine(v, true, false));
        assertEquals("No Metal add-on in the set: visionOS draws on the CPU.", HostedGate.guestDrawLine(v, false, false));
        assertEquals("The Metal add-on is in the set, but this phone's GPU cannot be used: visionOS draws on the CPU.", HostedGate.guestDrawLine(v, true, true));
        assertEquals("No Metal add-on in the set: the watch draws on the CPU.", HostedGate.guestDrawLine(HostedSystem.WATCHOS, false, false));
        assertEquals("the home view", HostedHomeState.firstPicture(v));
    }
}
