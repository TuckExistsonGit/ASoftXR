package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import org.junit.Test;

/** PrefsCarry: what moves from iOS 27's old preference files to the shared and per-system ones, decided on maps. */
public class PrefsCarryTest {
    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    @Test
    public void anOlderInstallsKeysAreCopiedOnceAndNothingElse() {
        Map<String, Object> old = map("phantom-applied", true, "phantom-before-monitor", "true", "phantom-before-max", 64L,
                "small-window", false, "ram-mib", 6144, "selftest-key", "k");
        Map<String, Object> copy = PrefsCarry.once(map(), old, HostedShared.KEYS);
        assertEquals(true, copy.get("phantom-applied"));
        assertEquals("true", copy.get("phantom-before-monitor"));
        assertEquals(64L, copy.get("phantom-before-max"));
        assertEquals(false, copy.get("small-window"));
        assertEquals("k", copy.get("selftest-key"));
        // iOS 27's own settings stay where they are
        assertNull(copy.get("ram-mib"));
        assertEquals(5, copy.size());
    }

    @Test
    public void theKeysThatMovedAreThePhantomRecordTheSelftestAnswerAndTheSmallWindow() {
        assertEquals(new HashSet<>(Arrays.asList("phantom-applied", "phantom-before-monitor", "phantom-before-max", "selftest-key",
                "selftest-out", "selftest-status", "small-window", "small-window-told")), new HashSet<>(HostedShared.KEYS));
        assertEquals("hosted", HostedShared.FILE);
        assertTrue(HostedShared.FILE.length() > 0);
    }

    @Test
    public void aKeyTheNewFileHasAlreadyIsNotOverwrittenByTheOldOne() {
        Map<String, Object> neu = map("small-window", true);
        Map<String, Object> copy = PrefsCarry.once(neu, map("small-window", false, "small-window-told", true), HostedShared.KEYS);
        assertNull(copy.get("small-window"));
        assertEquals(true, copy.get("small-window-told"));
    }

    @Test
    public void onceDoneNothingIsCopiedAgainSoARemovedRecordStaysRemoved() {
        // the phantom record was cleared by an undo after the carry-over: the old file still has it, and must not bring it back
        Map<String, Object> neu = map(PrefsCarry.DONE, true);
        Map<String, Object> old = map("phantom-applied", true, "phantom-before-max", 64L);
        assertTrue(PrefsCarry.once(neu, old, HostedShared.KEYS).isEmpty());
        // and a value written after the carry-over is never shadowed by the older one
        Map<String, Object> written = map(PrefsCarry.DONE, true, "phantom-before-max", 2147483647L);
        assertTrue(PrefsCarry.once(written, old, HostedShared.KEYS).isEmpty());
    }

    @Test
    public void nothingToCopyFromAnEmptyOldFile() {
        assertTrue(PrefsCarry.once(map(), map(), HostedShared.KEYS).isEmpty());
    }

    @Test
    public void inheritTakesTheOthersValueThenTheDefaultAndOnlyWhenOwnIsAbsent() {
        // already its own: nothing to write
        assertNull(PrefsCarry.inherit(map("render_hostedmac", "full"), "render_hostedmac", map("render", "fast"), "render", "fast"));
        // iOS 27 chose full: macOS starts with full, as its own
        assertEquals("full", PrefsCarry.inherit(map(), "render_hostedmac", map("render", "full"), "render", "fast"));
        // iOS 27 never chose: the default is written, so that a later change of iOS 27's does not move macOS
        assertEquals(Boolean.TRUE, PrefsCarry.inherit(map(), "cell_hostedmac", map(), "cell", Boolean.TRUE));
        assertEquals(Boolean.FALSE, PrefsCarry.inherit(map(), "hz60_hostedmac", map(), "hz60", Boolean.FALSE));
        assertEquals(Boolean.TRUE, PrefsCarry.inherit(map(), "fps_hostedmac", map("fps", true), "fps", Boolean.FALSE));
    }
}
