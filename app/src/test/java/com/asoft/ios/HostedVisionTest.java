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
 * watch (own()) but with its own CPUs and boot words, and with a setup of its own since it is in ALL (HostedVisionSetupTest).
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
        assertEquals(4096, v.ramMiB);
        assertEquals("hosted_hostedvision", v.channelId());
        assertTrue(v.vision());
        assertTrue(v.own());
        assertFalse(v.watch() || v.ios16() || v.ios27() || v.mac());
        for (HostedSystem o : new HostedSystem[] {HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16}) {
            assertFalse(o.vision());
            assertNotEquals(o.id, v.id);
            assertNotEquals(o.prefs, v.prefs);
        }
        // it has a setup, as every system the hosted mode starts
        assertTrue(Arrays.asList(HostedSystem.EVERY).contains(v));
        assertTrue(Arrays.asList(HostedSystem.ALL).contains(v));
    }

    @Test
    public void ramChoicesAreFourFiveAndSixGb() {
        HostedSystem v = HostedSystem.VISIONOS;
        assertArrayEquals(new int[] {4096, 5120, 6144}, HostedRam.choices(v));
        assertEquals(4096, HostedRam.defaultMiB(v));
        assertEquals(6144, HostedRam.clamp(v, 6144));
        assertEquals(4096, HostedRam.clamp(v, 3072));
        long gib = 1L << 30, s25 = 10_513L << 20;
        assertEquals(4096, HostedRam.defaultFor(v, 15 * gib));
        // the S25 as Android counts it (11113 MiB): 5 GB fits by the rule there, and is still not what it starts with
        assertTrue(HostedRam.fits(11_113L << 20, 5120));
        assertEquals(4096, HostedRam.defaultFor(v, 11_113L << 20));
        assertEquals(5120, HostedRam.resolve(v, 5120, 11_113L << 20));      // a stored choice stays
        // the S25: 6 GB does not fit by the rule, but stays a choice with the warning; so does 5 GB, the default before
        assertTrue(HostedRam.selectable(v, 5120, s25));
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
        assertEquals(HostedService.OS + 6, HostedCrash.osOf(HostedSystem.VISIONOS));
        assertEquals("visionos", LogsFilter.of(HostedSystem.VISIONOS));
        assertEquals("visionOS", LogsFilter.nameOf("visionos"));
        assertEquals(7, LogsFilter.indexOf("visionos"));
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
        assertArrayEquals(HostedImage.VISION_REQUIRED_ROLES, HostedImage.requiredRoles(HostedSystem.VISIONOS));
    }

    @Test
    public void theLeanStartWithTheSetsOwnGpuPlugin() throws IOException {
        File with = tmp.newFolder("addon");
        Files.write(new File(with, HostedRun.WATCH_ADDON).toPath(), new byte[4]);
        File without = tmp.newFolder("noaddon");
        List<String> c = HostedRun.command(HostedSystem.VISIONOS, "/lib/libxnuhost.so", with, DATA, SESSION, HostedSystem.VISIONOS.ramMiB, null);
        List<String> want = new java.util.ArrayList<>(Arrays.asList("/lib/libxnuhost.so", "--session-abi", "1", "--mode", "overlay", "--image", with.getPath(),
                "--data", DATA.getPath(), "--session", SESSION.getPath(), "--ram", "4096M", "--display", "shm", "--no-input",
                "--set", "input-socket=1", "--set", "wifi=user", "--set", "cpus=8", "--set", "clusters=EEPPPPPP", "--set", "baseband=off"));
        // no pointer device in visionOS: the word for the kernels that do not have it off by themselves
        assertTrue(HostedRun.VISION_WORDS.contains("asoft-hid-pointer=0"));
        for (String w : HostedRun.VISION_WORDS.split(" ")) {
            want.add("--set");
            want.add("boot-args-add=" + w);
        }
        want.add("--set");
        want.add("boot-args-add=asoft-headpose-live=1");
        assertEquals(want, c);
        assertTrue(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 4096, null).contains("4096M"));
        assertTrue(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 3072, null).contains("4096M"));
        // a set without its plug-in starts on the CPU, 2D, once; the gate's CPU drawing does too
        assertEquals(1, Collections.frequency(HostedRun.command(HostedSystem.VISIONOS, "/e", without, DATA, SESSION, 6144, null), "gpu=2d"));
        assertEquals(1, Collections.frequency(HostedRun.command(HostedSystem.VISIONOS, "/e", with, DATA, SESSION, 6144, null, true), "gpu=2d"));
        // nothing of the watch's own: no zone, no Metal words; and no nameservers where none were given
        for (String x : c) {
            assertFalse(x, x.contains("timezone") || x.contains("display-ready") || x.startsWith("wifi-") || x.contains("display-ppi"));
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
            assertEquals(s.name, s == HostedSystem.VISIONOS, c.toString().contains("asoft-vm-16k"));
            assertEquals(s.name, s == HostedSystem.WATCHOS || s == HostedSystem.IOS16 || s == HostedSystem.IOS7, c.contains("cpus=4"));
        }
        // the shader cap's and a dev-args.txt's boot-args-add join it in the one setting the engine keeps (HostedService)
        List<String> c = new java.util.ArrayList<>(HostedRun.command(HostedSystem.VISIONOS, "/e", set, DATA, SESSION, 6144,
                Collections.singletonList("boot-args-add=asoft-shcache-cap=64")));
        c.add("--set");
        c.add("boot-args-add=asoft-rooms=1");
        List<String> joined = HostedRun.joinBootArgsAdd(c);
        String one = joined.get(indexOfWords(joined));
        assertTrue(one, one.contains("asoft-headpose-live=1 asoft-shcache-cap=64") && one.startsWith("boot-args-add=oneios-actuator=0 asoft-rooms=1 "));
        assertEquals(1, count(one, "asoft-rooms="));
    }

    private static int indexOfWords(List<String> cmd) {
        for (int i = 0; i < cmd.size(); i++) {
            if (cmd.get(i).startsWith("boot-args-add=")) {
                return i;
            }
        }
        return -1;
    }

    private static int count(String s, String part) {
        return s.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    @Test
    public void aDevArgsWordReplacesTheAppsWord() throws IOException {
        File set = tmp.newFolder("set2");
        List<String> c = new java.util.ArrayList<>(HostedRun.command(HostedSystem.VISIONOS, "/e", set, DATA, SESSION, 5120, null));
        // the user's set has a dev-args.txt with its own line; the kernel reads the first word of a name, so the app's must go
        c.addAll(Arrays.asList("--set", "boot-args-add=oneios-actuator=0 asoft-rooms=1 asoft-occl=0 asoft-frametrace=1", "--set", "cpus=4", "--ram", "6G"));
        List<String> joined = HostedRun.joinBootArgsAdd(c);
        String one = joined.get(indexOfWords(joined));
        assertEquals(1, count(one, "asoft-occl="));
        assertTrue(one, one.contains("asoft-occl=0") && one.contains("asoft-frametrace=1") && one.contains("asoft-vm-16k=1"));
        // the engine keeps the last of a repeated key or option: dev-args.txt comes last
        assertTrue(joined.lastIndexOf("cpus=4") > joined.indexOf("cpus=8"));
        assertEquals("6G", joined.get(joined.lastIndexOf("--ram") + 1));
    }

    /** The phone's defaults: a small idle GPU pool and the network as iOS 27's, and a dev-args.txt wins over both. */
    @Test
    public void theGpuPoolAndTheNetworkAreDefaultsThatDevArgsReplaces() throws IOException {
        File set = tmp.newFolder("set3");
        List<String> c = new java.util.ArrayList<>(HostedRun.command(HostedSystem.VISIONOS, "/e", set, DATA, SESSION, 5120,
                Collections.singletonList("wifi-dns=9.9.9.9")));
        assertTrue(c.containsAll(Arrays.asList("wifi=user", "wifi-dns=9.9.9.9", "boot-args-add=oneios-bb-idle-max-mib=96",
                "boot-args-add=oneios-bb-bo-cache-mb=48")));
        c.addAll(Arrays.asList("--set", "boot-args-add=oneios-bb-idle-max-mib=200", "--set", "wifi=off", "--set", "wifi-dns=1.1.1.1"));
        List<String> joined = HostedRun.joinBootArgsAdd(c);
        String one = joined.get(indexOfWords(joined));
        assertEquals(1, count(one, "oneios-bb-idle-max-mib="));
        assertTrue(one, one.contains("oneios-bb-idle-max-mib=200") && one.contains("oneios-bb-bo-cache-mb=48"));
        // the engine keeps the last of a repeated key
        assertTrue(joined.lastIndexOf("wifi=off") > joined.indexOf("wifi=user"));
        assertTrue(joined.lastIndexOf("wifi-dns=1.1.1.1") > joined.indexOf("wifi-dns=9.9.9.9"));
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
