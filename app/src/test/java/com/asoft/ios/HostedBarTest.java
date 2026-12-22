package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HostedBarTest {
    @Test
    public void aPullAwayFromTheEdgeOpensTheBarAndADragAlongItDoesNot() {
        // the bar on the right edge: a pull to the left
        assertTrue(HostedBar.pullsOpen(-40, 5, 24, false));
        assertFalse(HostedBar.pullsOpen(40, 5, 24, false));
        // on the left edge (the watch): a pull to the right
        assertTrue(HostedBar.pullsOpen(40, -5, 24, true));
        assertFalse(HostedBar.pullsOpen(-40, 0, 24, true));
        // under the slop, or more along the edge than across: not a pull (that drag moves the bar)
        assertFalse(HostedBar.pullsOpen(-20, 0, 24, false));
        assertFalse(HostedBar.pullsOpen(-40, 60, 24, false));
        assertFalse(HostedBar.pullsOpen(-40, -60, 24, false));
    }

    @Test
    public void theStripThatTakesTheTouchesIsWiderThanTheLineAndTheWordsSayWhichLookIsOn() {
        assertTrue(HostedBar.STRIP_DP >= 24 && HostedBar.LINE_DP <= 6);
        assertEquals("Side bar when closed: Thin line\u2026", HostedBar.slimMenu(true));
        assertEquals("Side bar when closed: Round button\u2026", HostedBar.slimMenu(false));
    }

    @Test
    public void theBarStaysWholeOnTheScreen() {
        assertEquals(0, HostedBar.top(-50, 1000, 72));
        assertEquals(928, HostedBar.top(2000, 1000, 72));
        assertEquals(464, HostedBar.topFor(-1f, 1000, 72));
    }
}
