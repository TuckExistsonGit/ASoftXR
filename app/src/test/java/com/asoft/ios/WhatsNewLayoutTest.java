package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The "what's new" screen's sizes and timing (WhatsNewLayout). */
public class WhatsNewLayoutTest {
    @Test
    public void thePictureLeavesRoomOnASmallScreenAndStopsGrowingOnALargeOne() {
        assertEquals(256, WhatsNewLayout.artDp(640));
        assertEquals(150, WhatsNewLayout.artDp(320));
        assertEquals(320, WhatsNewLayout.artDp(1000));
        // picture + bars and button (136) + heading and two lines of text (about 130) fit a 640 dp screen
        assertTrue(WhatsNewLayout.artDp(640) + 136 + 130 <= 640);
    }

    @Test
    public void pagesGoOnByThemselvesAndTheLastStays() {
        assertEquals(0, WhatsNewLayout.pageAt(0, 4));
        assertEquals(0, WhatsNewLayout.pageAt(WhatsNewLayout.PAGE_MS - 1, 4));
        assertEquals(1, WhatsNewLayout.pageAt(WhatsNewLayout.PAGE_MS, 4));
        assertEquals(3, WhatsNewLayout.pageAt(100 * WhatsNewLayout.PAGE_MS, 4));
        assertEquals(0, WhatsNewLayout.pageAt(100 * WhatsNewLayout.PAGE_MS, 1));
    }

    @Test
    public void theWholeSequenceIsAboutTenSeconds() {
        // four pages: three go on by themselves
        assertTrue(3 * WhatsNewLayout.PAGE_MS <= 10_000);
    }

    @Test
    public void segmentsAreFullBehindFillingNowEmptyAhead() {
        assertEquals(1f, WhatsNewLayout.segment(0, 1, 100, 4), 0f);
        assertEquals(0.5f, WhatsNewLayout.segment(1, 1, WhatsNewLayout.PAGE_MS / 2, 4), 0.001f);
        assertEquals(0f, WhatsNewLayout.segment(2, 1, 100, 4), 0f);
        assertEquals(1f, WhatsNewLayout.segment(3, 3, 0, 4), 0f);
    }

    @Test
    public void partsComeInOneAfterAnotherAndEndWhole() {
        assertEquals(0f, WhatsNewLayout.enter(0, 0, 90), 0f);
        assertEquals(0f, WhatsNewLayout.enter(90, 1, 90), 0f);
        assertTrue(WhatsNewLayout.enter(200, 0, 90) > WhatsNewLayout.enter(200, 1, 90));
        assertEquals(1f, WhatsNewLayout.enter(WhatsNewLayout.IN_MS + 3 * 90, 3, 90), 0f);
        assertEquals(1f, WhatsNewLayout.enter(Long.MAX_VALUE / 4, 7, 90), 0f);
    }
}
