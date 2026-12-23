package com.asoft.ios;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VersionRailTest {
    @Test
    public void theNumberBesideTheFingerIsShownAndTheEndsHold() {
        assertEquals(0, VersionRail.rankAt(0f, 44f, 3));
        assertEquals(0, VersionRail.rankAt(43.9f, 44f, 3));
        assertEquals(1, VersionRail.rankAt(44f, 44f, 3));
        assertEquals(2, VersionRail.rankAt(100f, 44f, 3));
        // a finger that slides past the first or the last number stays with it
        assertEquals(0, VersionRail.rankAt(-500f, 44f, 3));
        assertEquals(2, VersionRail.rankAt(900f, 44f, 3));
        assertEquals(0, VersionRail.rankAt(900f, 0f, 1));
    }
}
