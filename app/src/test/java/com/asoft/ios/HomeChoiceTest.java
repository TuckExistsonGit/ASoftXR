package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** HomeChoice: the system the home page opens on. */
public class HomeChoiceTest {
    private static final List<String> NAMES = Arrays.asList("iOS 27", "macOS", "watchOS", "iOS 16");

    @Test
    public void theNewestRunWinsOverTheSavedSelection() {
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {1000, 2000, 0, 0}, "iOS 27"));
        assertEquals("iOS 16", HomeChoice.pick(NAMES, new long[] {1000, 2000, 500, 3000}, "macOS"));
    }

    @Test
    public void withNoRunTheSavedSelectionIsUsed() {
        assertEquals("watchOS", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, "watchOS"));
        assertEquals("watchOS", HomeChoice.pick(NAMES, new long[0], "watchOS"));
    }

    @Test
    public void withNothingKnownOrASavedOneThatIsGoneItIsTheFirst() {
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, null));
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, "Vision"));
    }

    @Test
    public void aTieGoesToTheEarlierSystemAndNegativeTimesCountAsNone() {
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {5, 5, 0, 0}, null));
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {-1, 0, 0, 0}, "macOS"));
    }

    @Test
    public void aSystemThePageDoesNotListIsNotChosen() {
        List<String> two = Arrays.asList("iOS 27", "watchOS");
        assertEquals("watchOS", HomeChoice.pick(two, new long[] {10, 20}, "macOS"));
        assertEquals("iOS 27", HomeChoice.pick(two, new long[] {0, 0}, "macOS"));
    }

    @Test
    public void noSystemsNoChoice() {
        assertNull(HomeChoice.pick(Collections.<String>emptyList(), new long[0], "macOS"));
    }
}
