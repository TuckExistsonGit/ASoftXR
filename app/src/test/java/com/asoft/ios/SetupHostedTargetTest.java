package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The setup's targets with macOS in them: one mapping from a target to its hosted system, and every place that told iOS 27 from the rest. */
public class SetupHostedTargetTest {
    @Test
    public void aTargetNamesItsHostedSystemOrNone() {
        assertSame(HostedSystem.IOS27, SetupService.hostedTarget("hosted27"));
        assertSame(HostedSystem.MACOS, SetupService.hostedTarget("hostedmac"));
        assertNull(SetupService.hostedTarget("ios16"));
        assertNull(SetupService.hostedTarget("a26"));
        assertNull(SetupService.hostedTarget(null));
        assertNull(SetupService.hostedTarget(""));
        assertNull(SetupService.hostedTarget("hosted"));
        // the target is the system's id, and the step ids' group
        for (HostedSystem s : HostedSystem.ALL) {
            assertSame(s, SetupService.hostedTarget(s.id));
        }
        assertEquals(HostedSystem.MACOS.id, SetupService.HOSTEDMAC);
        assertEquals(SetupService.HOSTEDMAC, SetupCancel.HOSTEDMAC);
    }

    @Test
    public void aStepBelongsToItsSystem() {
        assertSame(HostedSystem.MACOS, SetupService.hostedStep("hostedmac:seed"));
        assertSame(HostedSystem.IOS27, SetupService.hostedStep("hosted27:fetch"));
        assertNull(SetupService.hostedStep("ios26:fetch"));
        assertNull(SetupService.hostedStep("ipsw"));
        assertNull(SetupService.hostedStep(""));
    }

    @Test
    public void macosPausesWhereIos27Does() {
        for (String[] s : PhoneSetupHosted.STEPS) {
            boolean expected = s[0].equals("fetch") || s[0].equals("decrypt") || s[0].equals("kit") || s[0].equals("seed");
            assertEquals(s[0], expected, SetupService.pausable("hostedmac:" + s[0]));
            assertEquals(s[0], expected, SetupService.pausable("hosted27:" + s[0]));
        }
        assertTrue(SetupService.keepsStep("hostedmac"));
        assertTrue(SetupService.keepsStep("hosted27"));
        assertFalse(SetupService.keepsStep("ios16"));
    }

    @Test
    public void titlesPerSystemAndIos27sAreTheOldOnes() {
        assertEquals("Installing iOS 27", SetupService.title("hosted27", false));
        assertEquals("iOS 27's image set is made", SetupService.title("hosted27", true));
        assertEquals("Setting up macOS", SetupService.title("hostedmac", false));
        assertEquals("macOS's image set is made", SetupService.title("hostedmac", true));
        assertEquals("Installing iOS 16", SetupService.title("ios16", false));
        assertEquals("iOS 26 / watchOS are set up", SetupService.title("a26", true));
        SetupService.State s = new SetupService.State();
        s.target = "hostedmac";
        s.update = true;
        assertEquals("Updating macOS", SetupService.title(s, false));
        assertEquals("macOS is up to date", SetupService.title(s, true));
        s.target = "hosted27";
        assertEquals("Updating iOS 27", SetupService.title(s, false));
        s.update = false;
        s.target = "hostedmac";
        assertEquals("Setting up macOS", SetupService.title(s, false));
    }

    @Test
    public void aCancelAndARecordKnowMacos() {
        assertEquals("hostedmac", SetupCancel.askTarget("hostedmac", "ios16"));
        assertEquals("hosted27", SetupCancel.askTarget("hosted27", "ios16"));
        assertEquals("a26", SetupCancel.askTarget("nonsense", "a26"));
        assertNull(SetupCancel.work("hostedmac", new java.io.File("a"), new java.io.File("b")));
        assertEquals("Make the Mac's Data seed (helper VM)", SetupRecord.label("hostedmac", "hostedmac:seed"));
        assertEquals("Check every file against Apple's pins", SetupRecord.label("hostedmac", "hostedmac:verify"));
        assertEquals("Make iOS's Data seed (helper VM)", SetupRecord.label("hosted27", "hosted27:seed"));
        // a step of the other system is not this one's
        assertEquals("hosted27:seed", SetupRecord.label("hostedmac", "hosted27:seed"));
        assertEquals("macOS", SetupRecord.system("hostedmac", "hostedmac:seed"));
        assertEquals("iOS 27", SetupRecord.system("hosted27", "hosted27:seed"));
        assertEquals(27, SetupRecord.osValue("hostedmac", "hostedmac:seed"));
        assertEquals("setup.hostedmac", WorksReport.setupKey("hostedmac"));
        assertEquals("setup.hosted27", WorksReport.setupKey("hosted27"));
        assertEquals("setup.a26", WorksReport.setupKey("a26"));
        assertEquals("setup.ios16", WorksReport.setupKey("ios16"));
    }
}
