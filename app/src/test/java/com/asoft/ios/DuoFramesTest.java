package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** DuoFrames: a buffer goes back only after a newer one and two more frames, the newest never; panels fade in and out. */
public class DuoFramesTest {
    @Test
    public void aReplacedBufferGoesBackAfterFurtherFramesAndTheNewestStays() {
        DuoFrames f = new DuoFrames();
        f.frame(0, 0, 7, 0);
        for (int i = 0; i < 10; i++) {
            assertTrue(f.tick(i * 16).isEmpty());
        }
        f.frame(0, 1, 8, 200);
        assertEquals(1, f.index(0));
        assertTrue(f.pending());
        assertTrue(f.tick(216).isEmpty());
        assertTrue(f.tick(232).isEmpty());
        List<DuoFrames.Back> back = f.tick(248);
        assertEquals(1, back.size());
        assertEquals(0, back.get(0).panel);
        assertEquals(0, back.get(0).index);
        assertEquals(7, back.get(0).sequence);
        assertFalse(f.pending());
        for (int i = 0; i < 10; i++) {
            assertTrue(f.tick(300 + i).isEmpty());
        }
    }

    @Test
    public void aBufferTakenAgainIsNotGivenBack() {
        DuoFrames f = new DuoFrames();
        f.frame(1, 0, 1, 0);
        f.frame(1, 1, 2, 0);
        f.frame(1, 0, 3, 0);
        int n = 0;
        for (int i = 0; i < 5; i++) {
            for (DuoFrames.Back b : f.tick(i)) {
                assertEquals(1, b.index);
                n++;
            }
        }
        assertEquals(1, n);
    }

    @Test
    public void theFirstFrameFadesInAndAPanelThatGoesOffFadesAndIsDropped() {
        DuoFrames f = new DuoFrames();
        f.period();
        assertFalse(f.fresh());
        f.power(0, true, 0);
        f.power(1, false, 0);
        assertFalse(f.fresh());
        f.frame(0, 0, 1, 1000);
        assertTrue(f.fresh());
        assertEquals(0f, f.alpha(0, 1000), 1e-3);
        assertEquals(0.5f, f.alpha(0, 1100), 1e-3);
        assertEquals(1f, f.alpha(0, 1400), 1e-3);
        f.power(0, false, 2000);
        assertEquals(0.5f, f.alpha(0, 2100), 1e-3);
        assertTrue(f.tick(2100).isEmpty());
        assertEquals(0, f.index(0));
        f.tick(2300);
        assertEquals("dropped", -1, f.index(0));
        int n = 0;
        for (int i = 0; i < 4; i++) {
            n += f.tick(2400 + i).size();
        }
        assertEquals(1, n);
        // on again: dark until its next frame
        f.power(0, true, 3000);
        assertEquals(0f, f.alpha(0, 3500), 1e-3);
        f.frame(0, 2, 9, 4000);
        assertEquals(1f, f.alpha(0, 4200), 1e-3);
    }

    @Test
    public void aKeptPictureWaitsForTheEnginesWordWhenFramesAreWantedAgain() {
        DuoFrames f = new DuoFrames();
        f.frame(0, 0, 1, 0);
        f.frame(1, 0, 2, 0);
        f.period();
        assertEquals(0f, f.alpha(0, 500), 1e-3);
        f.power(0, true, 500);
        assertEquals("at once", 1f, f.alpha(0, 500), 1e-3);
        f.power(1, false, 500);
        assertEquals(0f, f.alpha(1, 900), 1e-3);
        f.reset();
        assertEquals(-1, f.index(0));
        assertFalse(f.pending());
    }
}
