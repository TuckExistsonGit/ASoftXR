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
        assertEquals(0, HostedSystem.IOS27.ramMiB);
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
    public void macCoverPromisesNoPicture() {
        for (int state : new int[] {SmallWindow.COVER_OFF, SmallWindow.COVER_STARTING}) {
            String full = SmallWindow.coverText(state, false, HostedSystem.MACOS);
            assertTrue(full, full.startsWith("macOS"));
            assertTrue(full, !full.contains("first picture") && !full.contains("tap"));
            for (String line : SmallWindow.coverText(state, true, HostedSystem.MACOS).split("\n")) {
                assertTrue(line, line.length() <= 14);
            }
        }
        // iOS 27's words stay as they were
        assertEquals(SmallWindow.coverText(SmallWindow.COVER_STARTING, false),
                SmallWindow.coverText(SmallWindow.COVER_STARTING, false, HostedSystem.IOS27));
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
