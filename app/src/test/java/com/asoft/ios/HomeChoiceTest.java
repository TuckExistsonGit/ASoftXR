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
    public void theNewestRunWinsOverAnOlderSelection() {
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {1000, 2000, 0, 0}, "iOS 27", 1500));
        assertEquals("iOS 16", HomeChoice.pick(NAMES, new long[] {1000, 2000, 500, 3000}, "macOS", 0));
    }

    @Test
    public void aSelectionNewerThanEveryRunWins() {
        // macOS ran yesterday, iOS 27 was picked today, the app is opened again (or the page is rebuilt by a rotation)
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {0, 2000, 0, 0}, "iOS 27", 3000));
        assertEquals("watchOS", HomeChoice.pick(NAMES, new long[] {1000, 2000, 500, 0}, "watchOS", 2001));
    }

    @Test
    public void aSelectionOlderThanARunLosesAndASystemRunningNowBeatsIt() {
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {0, 2000, 0, 0}, "iOS 27", 1999));
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {0, Long.MAX_VALUE, 0, 0}, "iOS 27", 9000));
    }

    @Test
    public void withNoRunTheSavedSelectionIsUsed() {
        assertEquals("watchOS", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, "watchOS", 0));
        assertEquals("watchOS", HomeChoice.pick(NAMES, new long[0], "watchOS", 0));
    }

    @Test
    public void withNothingKnownOrASavedOneThatIsGoneItIsTheFirst() {
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, null, 0));
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {0, 0, 0, 0}, "Vision", 0));
    }

    @Test
    public void aTieGoesToTheEarlierSystemAndNegativeTimesCountAsNone() {
        assertEquals("iOS 27", HomeChoice.pick(NAMES, new long[] {5, 5, 0, 0}, null, 0));
        assertEquals("macOS", HomeChoice.pick(NAMES, new long[] {-1, 0, 0, 0}, "macOS", 0));
    }

    @Test
    public void aSystemThePageDoesNotListIsNotChosen() {
        List<String> two = Arrays.asList("iOS 27", "watchOS");
        assertEquals("watchOS", HomeChoice.pick(two, new long[] {10, 20}, "macOS", 0));
        assertEquals("iOS 27", HomeChoice.pick(two, new long[] {0, 0}, "macOS", 0));
    }

    @Test
    public void noSystemsNoChoice() {
        assertNull(HomeChoice.pick(Collections.<String>emptyList(), new long[0], "macOS", 0));
    }
}
