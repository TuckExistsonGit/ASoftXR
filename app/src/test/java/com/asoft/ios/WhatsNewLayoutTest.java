package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The first run's and the "what's new" screen's room and timing (WhatsNewLayout). */
public class WhatsNewLayoutTest {
    @Test
    public void aLongListTakesRoomFromTheTreeWithinLimits() {
        assertEquals(1f, WhatsNewLayout.lastPageRoom(1), 0.001f);
        assertTrue(WhatsNewLayout.lastPageRoom(3) > WhatsNewLayout.lastPageRoom(2));
        assertEquals(1.9f, WhatsNewLayout.lastPageRoom(9), 0f);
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
