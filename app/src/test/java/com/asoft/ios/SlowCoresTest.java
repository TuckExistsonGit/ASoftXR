package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SlowCoresTest {
    @Test
    public void onlySlowCoresIsTrueWhenNoReadableAllowedCoreIsFast() {
        java.util.function.IntUnaryOperator all261 = cpu -> 261;
        // issue #350: allowed 0-3 at 261, best 1024
        assertTrue(SlowCores.onlySlowCores("0-3", all261, 1024));
        // 60 % of 1024 is 615: 614 is slow, 615 is fast (coresDescribe's rule)
        assertTrue(SlowCores.onlySlowCores("0", cpu -> 614, 1024));
        assertFalse(SlowCores.onlySlowCores("0", cpu -> 615, 1024));
        // one fast core among the allowed ones
        assertFalse(SlowCores.onlySlowCores("0-3,7", cpu -> cpu == 7 ? 1024 : 261, 1024));
        // a slow core that can be read is enough when the others cannot be read
        assertTrue(SlowCores.onlySlowCores("0-1", cpu -> cpu == 0 ? 261 : -1, 1024));
        // nothing readable: no claim
        assertFalse(SlowCores.onlySlowCores("-", all261, 1024));
        assertFalse(SlowCores.onlySlowCores(null, all261, 1024));
        assertFalse(SlowCores.onlySlowCores("", all261, 1024));
        assertFalse(SlowCores.onlySlowCores("0-3", cpu -> -1, 1024));
        assertFalse(SlowCores.onlySlowCores("0-3", all261, -1));
    }

    @Test
    public void slowCoresNoteAppearsWithTheScreenOffAndStaysUntilAFastCoreIsBack() {
        String note = SlowCores.slowCoresNote(null, false, true);
        assertEquals(SlowCores.SLOW_CORES_NOTE, note);
        assertTrue(note, note.startsWith("While the screen was off, Android gave the setup only the phone's slow cores"));
        // the user wakes the phone to read it: it stays while the cores stay slow
        assertEquals(note, SlowCores.slowCoresNote(note, true, true));
        // a fast core again (this app in front): it goes, with the screen on or off
        assertNull(SlowCores.slowCoresNote(note, true, false));
        assertNull(SlowCores.slowCoresNote(note, false, false));
        // the screen on with slow cores never starts one (another app in front is not what it says)
        assertNull(SlowCores.slowCoresNote(null, true, true));
        assertNull(SlowCores.slowCoresNote(null, false, false));
    }
}
