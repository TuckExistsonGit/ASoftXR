package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/** RootedMemory: the session script's floors, the engine's ram=auto, the start question's line (T-172 has the script's side). */
public class RootedMemoryTest {
    private static long mib(long m) {
        return m << 20;
    }

    private static int floorIn(String script, String name) {
        Matcher m = Pattern.compile("(?m)^" + name + "=(\\d+)M$").matcher(script);
        assertTrue(name + " is in the session script", m.find());
        return Integer.parseInt(m.group(1));
    }

    @Test
    public void theFloorsAreTheSessionScripts() throws Exception {
        String s = new String(Files.readAllBytes(new File("src/main/assets/rooted/asoft_session.sh").toPath()), StandardCharsets.UTF_8);
        assertEquals(floorIn(s, "RAM_HOST_FLOOR"), RootedMemory.FLOOR_IOS27_MIB);
        assertEquals(floorIn(s, "RAM_HOST_FLOOR_MAC"), RootedMemory.FLOOR_MAC_MIB);
        assertEquals(4960, RootedMemory.floorMiB(HostedSystem.IOS27));
        assertEquals(6500, RootedMemory.floorMiB(HostedSystem.MACOS));
    }

    /** The same phones as T-172; the S25 Ultra's numbers are what the engine logged on 2026-12-08 and 2026-12-14. */
    @Test
    public void theGuestGetsWhatRamAutoGives() {
        assertEquals(6144, RootedMemory.guestMiB(mib(11113), HostedSystem.IOS27));
        assertEquals(4608, RootedMemory.guestMiB(mib(11113), HostedSystem.MACOS));
        assertEquals(8448, RootedMemory.guestMiB(mib(15000), HostedSystem.MACOS));
        assertEquals(2304, RootedMemory.guestMiB(mib(7500), HostedSystem.IOS27));
        assertEquals(0, RootedMemory.guestMiB(mib(7500), HostedSystem.MACOS));
        assertEquals(1024, RootedMemory.guestMiB(mib(7524), HostedSystem.MACOS));
        assertEquals(0, RootedMemory.guestMiB(mib(5800), HostedSystem.IOS27));
        // 90 % wins only where the floor is under a tenth of the phone
        assertEquals(46080, RootedMemory.guestMiB(mib(51200), HostedSystem.IOS27));
        assertEquals(0, RootedMemory.guestMiB(0, HostedSystem.MACOS));
    }

    @Test
    public void theQuestionSaysWhatIsShort() {
        // the S25 Ultra: nothing to say for either system
        assertNull(RootedMemory.note(mib(11113), HostedSystem.MACOS));
        assertNull(RootedMemory.note(mib(11113), HostedSystem.IOS27));
        // unknown: left to the engine
        assertNull(RootedMemory.note(-1, HostedSystem.MACOS));
        assertTrue(RootedMemory.startable(-1, HostedSystem.MACOS));
        // an "8 GB" phone: macOS refused below 7524 MiB, and warned above it
        assertFalse(RootedMemory.startable(mib(7500), HostedSystem.MACOS));
        assertEquals("Android keeps 6.3 GB while macOS runs, and this phone has 7.3 GB in all: that leaves macOS less than the "
                + "1 GB the engine needs, so it cannot start here.", RootedMemory.note(mib(7500), HostedSystem.MACOS));
        assertTrue(RootedMemory.startable(mib(7524), HostedSystem.MACOS));
        assertEquals("macOS gets 1 GB of memory on this phone (Android keeps 6.3 GB while it runs). It has only been run with "
                + "4 GB or more: it may not reach its desktop.", RootedMemory.note(mib(7524), HostedSystem.MACOS));
        // iOS 27 there: no line (its 2.25 GB is the script's own estimate, not a macOS-like limit)
        assertTrue(RootedMemory.startable(mib(7500), HostedSystem.IOS27));
        assertNull(RootedMemory.note(mib(7500), HostedSystem.IOS27));
        // a "6 GB" phone: iOS 27 refused too
        assertFalse(RootedMemory.startable(mib(5800), HostedSystem.IOS27));
    }

    @Test
    public void sizesReadAsTheMenusSayThem() {
        assertEquals("4 GB", RootedMemory.gb(4096));
        assertEquals("4.5 GB", RootedMemory.gb(4608));
        assertEquals("6.3 GB", RootedMemory.gb(6500));
    }
}
