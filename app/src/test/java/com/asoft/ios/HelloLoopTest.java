package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

public class HelloLoopTest {
    @Test
    public void theLoopRunsFromZeroToJustUnderOneAndStartsAgain() {
        assertEquals(0.0, HelloLoop.position(0, 6000), 1e-9);
        assertEquals(0.5, HelloLoop.position(3000, 6000), 1e-9);
        assertEquals(0.0, HelloLoop.position(6000, 6000), 1e-9);
        assertEquals(0.25, HelloLoop.position(6000 * 7 + 1500, 6000), 1e-9);
    }

    @Test
    public void oddInputIsTheStart() {
        assertEquals(0.0, HelloLoop.position(-5, 6000), 1e-9);
        assertEquals(0.0, HelloLoop.position(100, 0), 1e-9);
    }

    @Test
    public void noPackIsNotThePack() {
        assertFalse(HelloLoop.fits(null));
    }
}
