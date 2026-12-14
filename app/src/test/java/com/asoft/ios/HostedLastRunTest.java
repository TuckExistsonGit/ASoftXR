package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

/** The last run's length is each system's own: a macOS run does not decide which iOS 27 logs are kept (and the other way). */
public class HostedLastRunTest {

    @Test
    public void everySystemKeepsItsOwn() {
        Set<String> files = new HashSet<>();
        for (HostedSystem s : HostedSystem.EVERY) {
            assertEquals(s.id, s.prefs, HostedPrefs.lastRunFile(s));
            files.add(HostedPrefs.lastRunFile(s));
        }
        assertEquals(HostedSystem.EVERY.length, files.size());
    }

    @Test
    public void iosKeepsTheFileEverySystemSharedBefore() {
        // the value written before this change stays iOS 27's: no move needed
        assertEquals("hosted27", HostedPrefs.lastRunFile(HostedSystem.IOS27));
    }

    @Test
    public void aLongMacRunNoLongerHidesAShortIosStart() {
        // iOS 27's start failed after 3 s, then macOS ran 547 s (the length a rootless macOS run wrote into iOS 27's file on the
        // S25 on 2026-12-14): with one shared value iOS 27's next start read 547 s and pushed out the log of the run before the
        // failed start
        long ios = 3_000, mac = 547_425;
        assertTrue(HostedRun.keepExtraGeneration(false, ios));
        assertFalse(HostedRun.keepExtraGeneration(false, mac));
        // a system with none known yet keeps no extra generation unless its own run was cut
        assertFalse(HostedRun.keepExtraGeneration(false, -1));
        assertTrue(HostedRun.keepExtraGeneration(true, -1));
    }
}
