package com.asoft.ios;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Which setup a Cancel is for. The service's state says which target ran last, and a fresh process (Android killed the app
 * while a setup was stopped) says "hosted27" whatever ran before: a Cancel that names its target deletes that setup's work.
 */
public class SetupCancelTest {
    @Test
    public void theTargetsAreTheHostedSetupsWords() {
        assertEquals("hosted27", SetupCancel.HOSTED27);
        assertEquals("hostedmac", SetupCancel.HOSTEDMAC);
        assertEquals(SetupService.HOSTED27, SetupCancel.HOSTED27);
        assertEquals(SetupService.HOSTEDMAC, SetupCancel.HOSTEDMAC);
    }

    @Test
    public void aCancelThatNamesItsTargetIsForThatTarget() {
        assertEquals("hostedmac", SetupCancel.target("hostedmac", "hosted27"));
        assertEquals("hosted27", SetupCancel.target("hosted27", "hostedmac"));
    }

    @Test
    public void aCancelThatNamesNothingIsForTheOneTheServiceRanLast() {
        assertEquals("hostedmac", SetupCancel.target(null, "hostedmac"));
        assertEquals("hosted27", SetupCancel.target(null, "hosted27"));
    }

    @Test
    public void aNotificationsCancelAsksAboutItsOwnSetup() {
        assertEquals("hostedmac", SetupCancel.askTarget("hostedmac", "hosted27"));
        assertEquals("hosted27", SetupCancel.askTarget("hosted27", "hostedmac"));
        assertEquals("hostedmac", SetupCancel.askTarget(null, "hostedmac"));
        // an unknown extra never reaches a Cancel, only the question about the service's own
        assertEquals("hosted27", SetupCancel.askTarget("tvos", "hosted27"));
        assertEquals("hostedmac", SetupCancel.askTarget("", "hostedmac"));
        assertEquals("hosted27", SetupCancel.askTarget("ios16", "hosted27"));
    }
}