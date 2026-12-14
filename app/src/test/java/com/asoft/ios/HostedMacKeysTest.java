package com.asoft.ios;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** The on-screen keyboard's keys (HostedMacKeys): what reaches the guest's keyboard device. */
public class HostedMacKeysTest {
    /** "+code" down, "-code" up. */
    private final List<String> sent = new ArrayList<>();
    private final HostedMacKeys keys = new HostedMacKeys((code, down) -> sent.add((down ? "+" : "-") + code));

    private String take() {
        String s = String.join(" ", sent);
        sent.clear();
        return s;
    }

    @Test
    public void textIsTypedAsAUsKeyboardTypesIt() {
        keys.commit("aZ1!");
        assertEquals("+30 -30 +42 +44 -44 -42 +2 -2 +42 +2 -2 -42", take());
        keys.commit(" ,.\n");
        assertEquals("+57 -57 +51 -51 +52 -52 +28 -28", take());
    }

    @Test
    public void curlyQuotesAreStraightAndTheUntypeableIsLeftOut() {
        keys.commit("’çş”");
        assertEquals("+40 -40 +42 +40 -40 -42", take());
        assertEquals("ab", HostedMacKeys.typeable("ağb"));
    }

    @Test
    public void aComposedWordSendsOnlyTheDifference() {
        keys.compose("he");
        assertEquals("+35 -35 +18 -18", take());
        keys.compose("hen");
        assertEquals("+49 -49", take());
        keys.compose("hey");
        assertEquals("+14 -14 +21 -21", take());
        keys.commit("hey");
        assertEquals("", take());
        keys.compose("a");
        assertEquals("+30 -30", take());
    }

    @Test
    public void aLatchedModifierHoldsForOneKey() {
        keys.modifier(HostedMacKeys.COMMAND, 1000);
        assertEquals("+125", take());
        assertEquals(HostedMacKeys.LATCHED, keys.state(HostedMacKeys.COMMAND));
        keys.commit("cv");
        assertEquals("+46 -46 -125 +47 -47", take());
        assertEquals(HostedMacKeys.OFF, keys.state(HostedMacKeys.COMMAND));
    }

    @Test
    public void aSecondTapLocksAndALaterOneReleases() {
        keys.modifier(HostedMacKeys.SHIFT, 1000);
        keys.modifier(HostedMacKeys.SHIFT, 1300);
        assertEquals(HostedMacKeys.LOCKED, keys.state(HostedMacKeys.SHIFT));
        keys.stroke(HostedMacKeys.RIGHT);
        keys.stroke(HostedMacKeys.RIGHT);
        assertEquals("+42 +106 -106 +106 -106", take());
        keys.modifier(HostedMacKeys.SHIFT, 5000);
        assertEquals("-42", take());
        // a second tap that comes late releases instead of locking
        keys.modifier(HostedMacKeys.CONTROL, 6000);
        keys.modifier(HostedMacKeys.CONTROL, 6500);
        assertEquals("+29 -29", take());
    }

    @Test
    public void aShiftedCharacterWithShiftHeldPressesItOnce() {
        keys.modifier(HostedMacKeys.SHIFT, 0);
        keys.commit("A");
        assertEquals("+42 +30 -30 -42", take());
    }

    @Test
    public void aClickReleasesWhatWasLatchedForIt() {
        keys.modifier(HostedMacKeys.COMMAND, 0);
        keys.modifier(HostedMacKeys.OPTION, 0);
        keys.used();
        assertEquals("+125 +56 -56 -125", take());
    }

    @Test
    public void spotlightIsCommandSpace() {
        keys.spotlight();
        assertEquals("+125 +57 -57 -125", take());
        keys.modifier(HostedMacKeys.COMMAND, 0);
        keys.spotlight();
        assertEquals("+125 +57 -57 -125", take());
    }

    @Test
    public void releaseAllLetsGoOfEveryModifier() {
        keys.modifier(HostedMacKeys.COMMAND, 0);
        keys.modifier(HostedMacKeys.COMMAND, 100);
        keys.modifier(HostedMacKeys.CONTROL, 200);
        keys.releaseAll();
        assertEquals("+125 +29 -29 -125", take());
        keys.releaseAll();
        assertEquals("", take());
    }
}
