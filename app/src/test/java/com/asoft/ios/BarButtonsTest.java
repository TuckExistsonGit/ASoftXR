package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BarButtonsTest {
    @Test
    public void theButtonsStandInOneColumnWhileTheyFitAndInMoreWhenTheyDoNot() {
        assertEquals(1, BarButtons.lines(6, 264, 44));
        assertEquals(2, BarButtons.lines(6, 263, 44));
        assertEquals(2, BarButtons.lines(9, 300, 44));
        assertEquals(3, BarButtons.lines(9, 150, 44));
        // no room at all: never more columns than buttons, and never none
        assertEquals(9, BarButtons.lines(9, 0, 44));
        assertEquals(1, BarButtons.lines(0, -20, 44));
    }

    @Test
    public void allButtonsAreWithinTheRoomOnEveryPhoneHeldAcross() {
        for (int room = 200; room < 500; room += 7) {
            for (int n = 1; n <= 14; n++) {
                int lines = BarButtons.lines(n, room, 44);
                assertTrue(n + " in " + room, (n + lines - 1) / lines * 44 <= room);
            }
        }
    }

    @Test
    public void aLastButtonAloneStandsInTheMiddle() {
        assertEquals(0, BarButtons.halfCells(0, 9, 2));
        assertEquals(2, BarButtons.halfCells(1, 9, 2));
        assertEquals(1, BarButtons.halfCells(8, 9, 2));
        assertEquals(2, BarButtons.halfCells(7, 8, 2));
        assertEquals(0, BarButtons.halfCells(3, 9, 1));
    }
}
