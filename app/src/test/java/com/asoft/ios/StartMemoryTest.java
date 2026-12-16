package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The question before a start: the rule for tight memory, the three cases of its one line, and its words (StartMemory). */
public class StartMemoryTest {
    @Test
    public void tightIsTheRuleTheMemorySheetAlreadyUses() {
        long need = HostedPrefs.needBytes(4096);
        assertTrue(StartMemory.tight(need - 1, need));
        assertFalse(StartMemory.tight(need, need));
        assertFalse(StartMemory.tight(need + 1, need));
        // an unread reading (0 or less) is not "tight"
        assertFalse(StartMemory.tight(0, need));
        assertFalse(StartMemory.tight(-1, need));
    }

    @Test
    public void theGuestsRamSetsWhatItNeeds() {
        // iOS 16 and watchOS fix their own RAM (3 GiB): 3/4 of it and 1.5 GiB
        long need = HostedPrefs.needBytes(HostedSystem.IOS16.ramMiB);
        assertEquals((3072L * 3 / 4 + 1536) << 20, need);
        assertTrue(StartMemory.tight(3_000_000_000L, need));
        assertFalse(StartMemory.tight(5_000_000_000L, need));
    }

    @Test
    public void pairedAndLoopOffOffersToTurnItOn() {
        assertEquals(StartMemory.Hint.TURN_ON, StartMemory.hint(true, false, true, true));
        // Android 13 and older can do it without a pairing too
        assertEquals(StartMemory.Hint.TURN_ON, StartMemory.hint(true, false, true, false));
    }

    @Test
    public void notPairedRecommendsThePairing() {
        assertEquals(StartMemory.Hint.PAIR, StartMemory.hint(true, false, false, true));
    }

    @Test
    public void loopAlreadyOnOrMemoryNotTightSaysNothing() {
        assertEquals(StartMemory.Hint.NONE, StartMemory.hint(true, true, true, true));
        assertEquals(StartMemory.Hint.NONE, StartMemory.hint(false, false, true, true));
        assertEquals(StartMemory.Hint.NONE, StartMemory.hint(false, false, false, true));
        // nothing to pair with on this phone: nothing to recommend
        assertEquals(StartMemory.Hint.NONE, StartMemory.hint(true, false, false, false));
    }

    @Test
    public void theLinesAreShortAndPlain() {
        assertEquals("", StartMemory.line(StartMemory.Hint.NONE));
        assertTrue(StartMemory.line(StartMemory.Hint.TURN_ON).startsWith("Memory is low"));
        assertTrue(StartMemory.line(StartMemory.Hint.PAIR).contains("Pairing with Wireless debugging is recommended"));
        for (StartMemory.Hint h : StartMemory.Hint.values()) {
            assertFalse(StartMemory.line(h).contains("!"));
        }
    }

    @Test
    public void theQuestionNamesTheSystem() {
        assertEquals("Start iOS 16?", StartMemory.title(HostedSystem.IOS16));
        assertEquals("Start watchOS?", StartMemory.title(HostedSystem.WATCHOS));
        assertEquals("Start macOS?", StartMemory.title(HostedSystem.MACOS));
        assertEquals("Start iOS 27?", StartMemory.title(HostedSystem.IOS27));
        assertEquals("iOS 16 runs in this app, next to Android.", StartMemory.sentence(HostedSystem.IOS16, false));
        assertTrue(StartMemory.sentence(HostedSystem.IOS27, true).contains("Android stops while it runs"));
    }

    @Test
    public void aMemoryLineShownBeforeAStartSilencesTheSheetOnce() {
        LowMemory.clearAsked();
        assertFalse(LowMemory.takeAsked(1_000));
        LowMemory.markAsked(1_000);
        assertTrue(LowMemory.takeAsked(1_000 + LowMemory.ASKED_MS));
        // used up
        assertFalse(LowMemory.takeAsked(1_001));
        // too old
        LowMemory.markAsked(1_000);
        assertFalse(LowMemory.takeAsked(1_000 + LowMemory.ASKED_MS + 1));
        // cancelled
        LowMemory.markAsked(5_000);
        LowMemory.clearAsked();
        assertFalse(LowMemory.takeAsked(5_001));
    }
}
