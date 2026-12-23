package com.asoft.ios;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** ARCore has the head only while its camera can run: Walking set, head tracking on, no failure. */
public class HostedWalkMovesTest {
    @Test
    public void onlyWhileItRuns() {
        assertTrue(HostedWalkMode.moves(true, true, false));
        assertFalse(HostedWalkMode.moves(true, false, false));      // Walking set, head tracking off: the controller walks
        assertFalse(HostedWalkMode.moves(false, true, false));
        assertFalse(HostedWalkMode.moves(true, true, true));        // ARCore gave up
    }
}
