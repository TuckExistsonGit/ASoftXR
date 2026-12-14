package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the first-run screen recommends (OnboardingPick) and the words it says it in: iOS 27, or nothing. */
public class OnboardingPickTest {
    private static OnboardingPick.Facts strong() {
        OnboardingPick.Facts f = new OnboardingPick.Facts();
        f.model = "SM-S938B";
        f.ramBytes = 11_500_000_000L;
        f.hostedPanel = true;
        f.hostedRan = true;
        f.hostedOk = true;
        f.listKnown = true;
        return f;
    }

    private static OnboardingPick.Facts weak() {
        OnboardingPick.Facts f = new OnboardingPick.Facts();
        f.model = "25028RN03A";
        f.ramBytes = 3_700_000_000L;
        f.hostedPanel = true;
        f.hostedRan = true;
        f.hostedReasons.add("iOS 27 only runs on phones with a Qualcomm Adreno GPU for now; this phone has a Mali GPU.");
        f.listKnown = true;
        return f;
    }

    @Test
    public void strongPhoneGetsIos27() {
        OnboardingPick.Pick p = OnboardingPick.decide(strong());
        assertEquals(TestedPhones.IOS27, p.guest);
        assertEquals(OnboardingPick.ISLAND, p.device);
        assertEquals("iOS 27 fits this phone", p.title);
        assertEquals("Not emulated: it runs on the phone's own chip.", p.line);
        assertEquals("Set up iOS 27", p.button);
        assertFalse(p.quiet);
        assertEquals("", p.also);
        assertEquals("from Apple \u00b7 about an hour", p.hint);
        assertEquals(1, p.systems.size());
        assertTrue(p.systems.get(0).yes);
    }

    @Test
    public void theGatesNoteGoesUnderIt() {
        OnboardingPick.Facts f = strong();
        f.hostedNote = "Only measured on the Galaxy S25 Ultra.";
        assertEquals("Only measured on the Galaxy S25 Ultra.", OnboardingPick.decide(f).caution);
    }

    @Test
    public void rootWithAPortAlsoOffersIos27WhenTheGateFails() {
        OnboardingPick.Facts f = weak();
        f.rootSeen = true;
        f.rootedPort = true;
        f.rootedInBuild = true;
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertEquals(TestedPhones.IOS27, p.guest);
        assertEquals("iOS 27 fits this phone, with root", p.title);
        assertEquals("yes, with root", p.systems.get(0).value);
    }

    @Test
    public void aWeakPhoneGetsNothingAndTheGatesReason() {
        OnboardingPick.Pick p = OnboardingPick.decide(weak());
        assertEquals("", p.guest);
        assertEquals("iOS 27 does not fit this phone", p.title);
        assertEquals("", p.button);
        assertEquals(1, p.systems.size());
        assertFalse(p.systems.get(0).yes);
        assertTrue(p.others.get(0), p.others.get(0).startsWith("iOS 27: iOS 27 only runs on phones with a Qualcomm Adreno GPU"));
    }

    @Test
    public void whyNotIsSaidWhenTheGateDidNotRunOrIsNotInTheBuild() {
        OnboardingPick.Facts f = new OnboardingPick.Facts();
        assertEquals("iOS 27: not in this build.", OnboardingPick.decide(f).others.get(0));
        f.hostedPanel = true;
        assertEquals("iOS 27: its test did not finish.", OnboardingPick.decide(f).others.get(0));
    }

    @Test
    public void aPhoneThatIsNoArmPhoneGetsNothingToRecommend() {
        OnboardingPick.Facts f = strong();
        f.notArm = true;
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertEquals("", p.guest);
        assertTrue(p.systems.isEmpty());
    }

    @Test
    public void getButtonSaysGetWhereSetUpWasSaid() {
        assertEquals("Get iOS 27", OnboardingPick.getButton("Set up iOS 27"));
        assertEquals("Close", OnboardingPick.getButton("Close"));
    }
}