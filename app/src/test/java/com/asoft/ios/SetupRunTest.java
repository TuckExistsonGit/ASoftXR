package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SetupRunTest {
    private static SetupRun.Input running() {
        SetupRun.Input in = new SetupRun.Input();
        in.name = "iOS 27";
        in.running = true;
        in.n = 3;
        in.m = 8;
        in.pct = 40;
        in.text = "Downloading from Apple";
        return in;
    }

    @Test
    public void aRunningSetupSaysWhatItDoesAndTheStepPlace() {
        SetupRun.Model m = SetupRun.of(running());
        assertEquals("Getting iOS 27", m.title);
        assertEquals("Downloading from Apple", m.now);
        assertEquals("Step 3 of 8", m.left);
        assertEquals("30%", m.centre);
        assertEquals(3.0f, m.ring, 0.01f);
        assertEquals("Pause", m.button);
        assertFalse(m.stall);
    }

    @Test
    public void theTimeLeftIsSaidOnlyWhenTheSpeedIsKnown() {
        SetupRun.Input in = running();
        in.size = 7_400_000_000L;
        in.got = 3_100_000_000L;
        in.mbps = 0;
        assertEquals("Step 3 of 8", SetupRun.of(in).left);
        in.mbps = 1.8;
        assertEquals("3.1 GB of 7.4 GB · about 40 min left", SetupRun.of(in).left);
        in.m = 0;
        in.mbps = 0;
        assertEquals("", SetupRun.of(in).left);
    }

    @Test
    public void aStallIsATitleASentenceAndOneButton() {
        SetupRun.Input in = running();
        in.waitingForNetwork = true;
        SetupRun.Model m = SetupRun.of(in);
        assertEquals("No internet", m.title);
        assertTrue(m.now.startsWith("It goes on by itself"));
        assertTrue(m.stall);
        in = running();
        in.waitingForWifi = true;
        assertEquals("Waiting for Wi-Fi", SetupRun.of(in).title);
        in = running();
        in.paused = true;
        in.buttonWord = "Resume";
        m = SetupRun.of(in);
        assertEquals("Paused", m.title);
        assertEquals("Resume", m.button);
        in = running();
        in.held = true;
        in.holdNote = "The phone is at 43 C.";
        m = SetupRun.of(in);
        assertEquals("On hold", m.title);
        assertEquals("The phone is at 43 C.", m.now);
    }

    @Test
    public void aFailureShowsItsOwnReasonAndTryAgain() {
        SetupRun.Input in = running();
        in.running = false;
        in.error = "Not enough room: 2.1 GB more is needed.";
        SetupRun.Model m = SetupRun.of(in);
        assertEquals("It stopped", m.title);
        assertEquals(in.error, m.now);
        assertEquals("Try again", m.button);
    }

    @Test
    public void thePartsFillOneAfterAnother() {
        assertEquals(1f, SetupRun.partShare(3.5f, 0), 0.001f);
        assertEquals(0.5f, SetupRun.partShare(3.5f, 3), 0.001f);
        assertEquals(0f, SetupRun.partShare(3.5f, 4), 0.001f);
    }
}
