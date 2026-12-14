package com.asoft.ios;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AskTest {
    @Test
    public void aChoiceThatTakesSomethingAwayIsRed() {
        for (String s : new String[] {"Erase", "Delete", "Delete all", "Remove", "Remove from this phone", "Discard", "Wipe", "Reset", "Forget this phone", "Yes, erase", "Erase…"}) {
            assertTrue(s, Ask.irreversible(s));
        }
    }

    @Test
    public void otherChoicesAreNotRed() {
        for (String s : new String[] {"OK", "Cancel", "Start", "Start anyway", "Turn off", "Removed files stay", "Deleted", "Keep", "Open the setting", "", null}) {
            assertFalse(String.valueOf(s), Ask.irreversible(s));
        }
    }
}
