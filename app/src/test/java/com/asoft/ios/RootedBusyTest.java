package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RootedBusyTest {
    @Test
    public void nothingRunningIsNoReason() {
        assertNull(RootedBusy.reason(false, false, "iOS 27"));
    }

    @Test
    public void everyThingThatRunsHasItsOwnSentence() {
        String hosted = RootedBusy.reason(false, true, "iOS 27");
        assertTrue(hosted, hosted.startsWith("iOS 27 is running in the app"));
        assertEquals("A setup is running: let it finish, or pause it, before the switch.", RootedBusy.reason(true, false, "iOS 27"));
    }

    @Test
    public void theFirstMatchWinsInTheOrderHostedSetup() {
        assertTrue(RootedBusy.reason(true, true, "iOS 27").startsWith("iOS 27 is running"));
        assertTrue(RootedBusy.reason(true, false, "iOS 27").startsWith("A setup is running"));
    }

    @Test
    public void aRunningHostedSystemIsNamedWhicheverItIs() {
        assertTrue(RootedBusy.reason(false, true, "macOS").startsWith("macOS is running in the app: turn it off first."));
        assertTrue(RootedBusy.reason(false, true, "iOS 27").startsWith("iOS 27 is running in the app: turn it off first."));
    }
}