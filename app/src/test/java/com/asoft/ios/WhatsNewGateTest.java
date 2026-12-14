package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Who sees the "what's new" screen, and when (WhatsNew.step). */
public class WhatsNewGateTest {
    @Test
    public void aFreshInstallIsOnlyMarked() {
        assertEquals(WhatsNew.Step.MARK, WhatsNew.step(0, false, false, false, false));
        // also while its first-run screen is due, which is the usual first start
        assertEquals(WhatsNew.Step.MARK, WhatsNew.step(0, false, true, false, false));
    }

    @Test
    public void someoneWhoHadAnOlderVersionSeesIt() {
        assertEquals(WhatsNew.Step.SHOW, WhatsNew.step(0, true, false, false, false));
    }

    @Test
    public void onceSeenItStaysAway() {
        assertEquals(WhatsNew.Step.NOTHING, WhatsNew.step(WhatsNew.RELEASE, true, false, false, false));
        assertEquals(WhatsNew.Step.NOTHING, WhatsNew.step(WhatsNew.RELEASE + 10, true, false, false, false));
    }

    @Test
    public void aLaterReleaseShowsAgainToAnyoneWhoStartedOnAnEarlierOne() {
        // a phone marked by an earlier release (fresh then, or seen then) is an updater now, whatever the package's times say
        assertEquals(WhatsNew.Step.SHOW, WhatsNew.step(WhatsNew.RELEASE - 10, false, false, false, false));
    }

    @Test
    public void itWaitsWhileSomethingElseIsGoingOn() {
        assertEquals(WhatsNew.Step.NOTHING, WhatsNew.step(0, true, true, false, false));
        assertEquals(WhatsNew.Step.NOTHING, WhatsNew.step(0, true, false, true, false));
        assertEquals(WhatsNew.Step.NOTHING, WhatsNew.step(0, true, false, false, true));
    }

    @Test
    public void anUpdateInPlaceIsToldByThePackagesTwoTimes() {
        assertFalse(WhatsNew.updatedInPlace(1_000, 1_000));
        assertTrue(WhatsNew.updatedInPlace(1_000, 2_000));
        assertFalse(WhatsNew.updatedInPlace(0, 2_000));
    }
}
