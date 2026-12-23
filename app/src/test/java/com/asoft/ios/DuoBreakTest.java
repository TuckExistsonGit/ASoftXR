package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** DuoBreak and DuoCrack: five full folds in time break the next opening, nothing less does; the same seed, the same damage. */
public class DuoBreakTest {
    private long now = 1000;

    /** The hinge goes from where it is to @to in steps of 3 degrees; true when the screen broke on the way. */
    private boolean go(DuoBreak b, float[] at, float to) {
        boolean broke = false;
        while (at[0] != to) {
            at[0] = at[0] < to ? Math.min(to, at[0] + 3) : Math.max(to, at[0] - 3);
            broke |= b.angle(at[0], now += 16, 42);
        }
        return broke;
    }

    /** Opens once, then makes @n full folds, each @ms long. */
    private DuoBreak folded(int n, long ms, float[] at) {
        DuoBreak b = new DuoBreak();
        assertFalse(go(b, at, 180));
        for (int i = 0; i < n; i++) {
            now += ms;
            assertFalse(go(b, at, 0));
            assertFalse("fold " + i, go(b, at, 180));
        }
        return b;
    }

    @Test
    public void fourFoldsDoNotBreakItFiveInTimeDo() {
        float[] at = {0};
        DuoBreak b = folded(4, 1000, at);
        go(b, at, 0);
        assertFalse(go(b, at, 180));
        assertNull(b.crack());

        at[0] = 0;
        b = folded(5, 1000, at);
        go(b, at, 0);
        assertFalse("not before it passes 120", go(b, at, 117));
        assertTrue(go(b, at, 123));
        assertNotNull(b.crack());
        assertFalse(go(b, at, 180));
        // it stays through folding, and does not break twice
        for (int i = 0; i < 8; i++) {
            go(b, at, 0);
            assertFalse(go(b, at, 180));
        }
        assertNotNull(b.crack());
    }

    @Test
    public void fiveFoldsOverALongerTimeDoNot() {
        float[] at = {0};
        DuoBreak b = folded(5, 46_000, at);
        go(b, at, 0);
        assertFalse(go(b, at, 180));
        assertNull(b.crack());
    }

    @Test
    public void halfFoldsDoNotCount() {
        float[] at = {0};
        DuoBreak b = new DuoBreak();
        for (int i = 0; i < 12; i++) {
            assertFalse(go(b, at, 150));
            assertFalse(go(b, at, 0));
        }
        go(b, at, 180);
        for (int i = 0; i < 12; i++) {
            assertFalse(go(b, at, 30));
            assertFalse(go(b, at, 180));
        }
        assertNull(b.crack());
    }

    @Test
    public void repairAndANewStartMakeItWholeAndTheCountBeginsAgain() {
        float[] at = {0};
        DuoBreak b = folded(5, 100, at);
        go(b, at, 0);
        assertTrue(go(b, at, 180));
        b.repair();
        assertNull(b.crack());
        go(b, at, 0);
        assertFalse(go(b, at, 180));
        // (it stood open: that was one fold already)
        for (int i = 0; i < 4; i++) {
            go(b, at, 0);
            assertFalse(go(b, at, 180));
        }
        go(b, at, 0);
        assertTrue(go(b, at, 180));
        b.run(7);
        assertNotNull("the first run it hears of", b.crack());
        b.run(0);
        b.run(7);
        assertNotNull(b.crack());
        b.run(8);
        assertNull(b.crack());
    }

    @Test
    public void theSameSeedIsTheSameDamageAndItKeepsItsKind() {
        DuoCrack a = new DuoCrack(5), same = new DuoCrack(5);
        assertArrayEquals(a.blot, same.blot, 0f);
        assertArrayEquals(a.lineAt, same.lineAt, 0f);
        assertEquals(a.right, same.right);
        boolean left = false, right = false;
        float ys = 0;
        for (long seed = 0; seed < 200; seed++) {
            DuoCrack k = new DuoCrack(seed);
            left |= !k.right;
            right |= k.right;
            assertTrue(k.y >= DuoGeometry.INNER_H * 0.45f && k.y <= DuoGeometry.INNER_H * 0.70f);
            assertEquals(DuoGeometry.INNER_W / 2f, k.x, 11f);
            assertTrue(k.height > k.width && k.thick < DuoGeometry.INNER_H * 0.045f);
            for (int i = 0; i < k.blot.length; i += 2) {
                assertTrue(Math.abs(k.blot[i] - k.x) < k.width && Math.abs(k.blot[i + 1] - k.y) < k.height * 0.6f);
            }
            assertTrue(k.right ? k.column > k.x : k.column < k.x);
            ys += Math.abs(k.y - a.y);
        }
        assertTrue(left && right && ys > 1000);
        assertTrue(DuoCrack.grown(0) < 0.2f && DuoCrack.reach(200) == 0f);
        assertEquals(1f, DuoCrack.grown(DuoCrack.DONE_MS), 0f);
        assertEquals(1f, DuoCrack.reach(DuoCrack.DONE_MS), 0f);
        assertEquals(1f, DuoCrack.light(DuoCrack.DONE_MS), 0f);
    }

    @Test
    public void theMenuHasTheRepairOnlyWhileItIsBroken() {
        assertEquals(2, DuoMenu.items(false).size());
        assertEquals(DuoMenu.Item.REPAIR, DuoMenu.items(true).get(2));
        assertEquals("Crease: off", DuoMenu.label(DuoMenu.Item.CREASE, false, true));
        assertEquals("Cracked screen: on", DuoMenu.label(DuoMenu.Item.CRACK, false, true));
    }

    @Test
    public void theChipStandsInTheFoldsRoomClearOfTheBar() {
        float dp = 3.5f;
        float[] to = new float[2];
        DuoGeometry.Room r = new DuoGeometry.Room();
        for (int[] view : new int[][] {{1440, 3120}, {3120, 1440}}) {
            DuoGeometry.room(view[0], view[1], new float[] {0, 0, 0, 0}, dp, true, r);
            boolean upright = view[1] > view[0];
            float w = 115 * dp, h = 30 * dp;
            DuoGeometry.chip(r.fold, upright, w, h, dp, to);
            assertTrue(to[0] >= r.fold[0] && to[0] + w <= r.fold[2] && to[1] >= r.fold[1] && to[1] + h <= r.fold[3]);
            float[] arc = DuoFoldBar.Touch.arc(r.fold[2] - r.fold[0], r.fold[3] - r.fold[1], dp);
            float cx = r.fold[0] + arc[0], cy = r.fold[1] + arc[1], rad = arc[2] + 8 * dp;
            boolean onArc = to[0] < cx + rad && to[0] + w > cx - rad && to[1] < cy + 4 * dp && to[1] + h > cy - rad;
            boolean onDigits = to[0] < cx + 24 * dp && to[0] + w > cx - 24 * dp && to[1] < cy + 40 * dp && to[1] + h > cy;
            assertFalse(view[0] + ": on the bar", onArc || onDigits);
        }
    }
}
