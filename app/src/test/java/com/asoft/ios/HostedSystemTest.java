package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** HostedSystem: the two systems of the hosted mode, their words and what each keeps apart (R-14.13). */
public class HostedSystemTest {

    @Test
    public void wordsAndDefault() {
        assertSame(HostedSystem.IOS27, HostedSystem.of(null));
        assertSame(HostedSystem.IOS27, HostedSystem.of("hosted27"));
        assertSame(HostedSystem.MACOS, HostedSystem.of("hostedmac"));
        assertNull(HostedSystem.of(""));
        assertNull(HostedSystem.of("hostedios"));
        assertNull(HostedSystem.of("HOSTEDMAC"));
        assertEquals("hosted27", HostedSystem.IOS27.id);
        assertEquals("hostedmac", HostedSystem.MACOS.id);
        assertTrue(HostedSystem.IOS27.ios27());
        assertTrue(!HostedSystem.MACOS.ios27());
    }

    @Test
    public void iosKeepsItsOwnPlaces() {
        // iOS 27's folder and preference file are the ones from before macOS: nothing of an installed iOS 27 moves
        assertEquals("hosted27", HostedSystem.IOS27.prefs);
        assertEquals(4096, HostedSystem.IOS27.ramMiB);
        assertNotEquals(HostedSystem.IOS27.prefs, HostedSystem.MACOS.prefs);
        assertNotEquals(HostedSystem.IOS27.id, HostedSystem.MACOS.id);
    }

    @Test
    public void macRamIsAChoiceTheCommandLineKeeps() {
        assertEquals(HostedSystem.MACOS.ramMiB, HostedPrefs.clampRam(HostedSystem.MACOS.ramMiB));
    }

    @Test
    public void exitTextsNameTheSystem() {
        assertEquals("iOS 27 shut down", HostedRun.exitText(0));
        assertEquals("macOS shut down", HostedRun.exitText(0, null, HostedSystem.MACOS.name));
        assertTrue(HostedRun.exitText(4 << 8, null, HostedSystem.MACOS.name).contains("the macOS kernel panicked"));
        assertTrue(HostedRun.exitText(3 << 8, null, HostedSystem.MACOS.name).startsWith("macOS asked for a restart"));
    }

    @Test
    public void macCoverSaysItIsStartingAndWhenItsScreenIsOffLikeIos() {
        String starting = SmallWindow.coverText(SmallWindow.COVER_STARTING, false, HostedSystem.MACOS);
        assertTrue(starting, starting.startsWith("starting macOS"));
        assertTrue(starting, !starting.contains("without a picture") && !starting.contains("Log"));
        assertEquals("starting\nmacOS", SmallWindow.coverText(SmallWindow.COVER_STARTING, true, HostedSystem.MACOS));
        assertEquals("macOS's screen is off\n\ntap to wake", SmallWindow.coverText(SmallWindow.COVER_OFF, false, HostedSystem.MACOS));
        assertEquals("macOS's screen\nis off", SmallWindow.coverText(SmallWindow.COVER_OFF, true, HostedSystem.MACOS));
        for (int state : new int[] {SmallWindow.COVER_OFF, SmallWindow.COVER_STARTING}) {
            for (String line : SmallWindow.coverText(state, true, HostedSystem.MACOS).split("\n")) {
                assertTrue(line, line.length() <= 14);
            }
            // iOS 27's words stay as they were
            assertEquals(SmallWindow.coverText(state, false), SmallWindow.coverText(state, false, HostedSystem.IOS27));
            assertEquals(SmallWindow.coverText(state, true), SmallWindow.coverText(state, true, HostedSystem.IOS27));
        }
        // iOS 27's start has no cover text: its boot screen is there until the first picture
        assertEquals("", SmallWindow.coverText(SmallWindow.COVER_STARTING, false, HostedSystem.IOS27));
        assertEquals("iOS's screen is off\n\ntap to wake", SmallWindow.coverText(SmallWindow.COVER_OFF, false, HostedSystem.IOS27));
        assertEquals("waking iOS…", SmallWindow.wakingText(HostedSystem.IOS27));
        assertEquals("waking macOS…", SmallWindow.wakingText(HostedSystem.MACOS));
    }

    @Test
    public void shortNamesDevicesAndTaskCountsPerSystem() {
        assertEquals("iOS", HostedSystem.IOS27.shortName);
        assertEquals("macOS", HostedSystem.MACOS.shortName);
        assertEquals("iPhone", HostedSystem.IOS27.device);
        assertEquals("Mac", HostedSystem.MACOS.device);
        assertEquals("about 250", HostedSystem.IOS27.taskProcesses);
        assertEquals("about 500", HostedSystem.MACOS.taskProcesses);
    }

    @Test
    public void perSystemNamesKeepIosAsItWasAndSuffixTheOthers() {
        assertEquals("render", HostedSystem.IOS27.keyed("render"));
        assertEquals("render_hostedmac", HostedSystem.MACOS.keyed("render"));
        assertEquals("image_stamp_hostedmac", HostedSystem.MACOS.keyed("image_stamp"));
        // the notification channels: iOS 27's keeps its id, macOS has its own
        assertEquals("hosted", HostedSystem.IOS27.channelId());
        assertEquals("hosted_hostedmac", HostedSystem.MACOS.channelId());
        assertEquals("rooted", RootedReturn.channelId(HostedSystem.IOS27));
        assertEquals("rooted_hostedmac", RootedReturn.channelId(HostedSystem.MACOS));
        assertEquals("iOS 27 with root", RootedReturn.channelName(HostedSystem.IOS27));
        assertEquals("macOS with root", RootedReturn.channelName(HostedSystem.MACOS));
        assertNotEquals(RootedReturn.channelId(HostedSystem.MACOS), HostedSystem.MACOS.channelId());
    }

    @Test
    public void rootedKeysOfEachSystem() {
        assertEquals("render", RootedPrefs.key("render", HostedSystem.IOS27));
        assertEquals("hz60_hostedmac", RootedPrefs.key("hz60", HostedSystem.MACOS));
        assertEquals("fps_hostedmac", RootedPrefs.key("fps", HostedSystem.MACOS));
        assertEquals("cell_hostedmac", RootedPrefs.key("cell", HostedSystem.MACOS));
    }

    @Test
    public void macOSStartsAt60HzAndTheOthersAtThePanelsRate() {
        for (HostedSystem s : HostedSystem.EVERY) {
            assertEquals(s.id, s == HostedSystem.MACOS, RootedPrefs.hz60Default(s));
        }
        // its row says that 60 Hz is the default and what the panel's rate costs
        assertTrue(RootedPrefs.frameRateLine(HostedSystem.MACOS).startsWith("60 Hz by default"));
        assertTrue(RootedPrefs.frameRateLine(HostedSystem.MACOS).contains("much hotter"));
        assertEquals("60 Hz: at most 60 frames a second, less heat and battery", RootedPrefs.frameRateLine(HostedSystem.IOS27));
    }

    @Test
    public void macOSFrameRateBecomesItsDefaultOnceThenStaysTheUsers() {
        java.util.Map<String, Object> kept = new java.util.HashMap<>();
        // an earlier build wrote iOS 27's "off" as macOS's own: the first read of this build turns it to 60 Hz
        kept.put("hz60_hostedmac", false);
        assertEquals(Boolean.TRUE, RootedPrefs.macHz60Once(kept));
        // a fresh install: the same
        assertEquals(Boolean.TRUE, RootedPrefs.macHz60Once(new java.util.HashMap<>()));
        // done once: what the switch keeps afterwards is the user's
        kept.put(RootedPrefs.MAC_HZ60_SET, true);
        assertNull(RootedPrefs.macHz60Once(kept));
    }

    @Test
    public void bothSetsUseOneCommandLine() {
        // the set carries what makes it macOS (task-va=macos, its kernel and device tree): the app's argv is iOS 27's
        java.io.File root = new java.io.File("/data/user/0/com.asoft.ios/files/hostedmac");
        java.util.List<String> a = HostedRun.command("/x/libxnuhost.so", HostedRun.image(root), HostedRun.data(root),
                HostedRun.session(root), HostedSystem.MACOS.ramMiB, null);
        // (the platform's separator: the JVM tests also run on Windows)
        assertTrue(a.contains(new java.io.File(root, "image").getPath()));
        assertTrue(a.contains(new java.io.File(new java.io.File(root, "run"), "data").getPath()));
        assertTrue(a.contains("4096M"));
        assertTrue(HostedRun.ownCmdline(String.join("\0", a)));
    }
}
