package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** HostedRules: the late fallback that counts a start without a picture as running, and the "one at a time" wording. */
public class HostedRulesTest {
    @Test
    public void macOsStaysStartingUntilItsFirstPictureOrTheLateFallback() {
        // 20 s without a picture was the old rule for a macOS that drew nothing: no longer
        assertFalse(HostedRules.countsAsRunning(HostedSystem.MACOS, false, true, 20_000));
        assertFalse(HostedRules.countsAsRunning(HostedSystem.MACOS, false, true, 4 * 60_000L));
        assertEquals(5 * 60_000L, HostedRules.LATE_RUNNING_MS);
        assertTrue(HostedRules.countsAsRunning(HostedSystem.MACOS, false, true, HostedRules.LATE_RUNNING_MS));
        assertTrue(HostedRules.countsAsRunning(HostedSystem.MACOS, false, true, 10 * 60_000L));
    }

    @Test
    public void theFallbackNeverFiresWhenThePictureCameOrTheRunIsNotStarting() {
        assertFalse(HostedRules.countsAsRunning(HostedSystem.MACOS, true, true, 10 * 60_000L));
        assertFalse(HostedRules.countsAsRunning(HostedSystem.MACOS, false, false, 10 * 60_000L));
    }

    @Test
    public void ios27HasNoFallbackItsPanelSaysStartingUntilThePicture() {
        assertFalse(HostedRules.countsAsRunning(HostedSystem.IOS27, false, true, 60 * 60_000L));
    }

    @Test
    public void onlyOneIosAtATimeUnlessMacOsIsInIt() {
        assertEquals("Only one iOS at a time", HostedRules.onlyOne(HostedSystem.IOS27, null));
        assertEquals("Only one iOS at a time", HostedRules.onlyOne(HostedSystem.IOS27, HostedSystem.IOS27));
        assertEquals("Only one system at a time", HostedRules.onlyOne(HostedSystem.MACOS, null));
        assertEquals("Only one system at a time", HostedRules.onlyOne(HostedSystem.IOS27, HostedSystem.MACOS));
        assertEquals("Only one system at a time", HostedRules.onlyOne(HostedSystem.MACOS, HostedSystem.IOS27));
    }
}
