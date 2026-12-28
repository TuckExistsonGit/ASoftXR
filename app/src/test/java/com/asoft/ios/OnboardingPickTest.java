package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What the first-run screen says (OnboardingPick) and the words it says it in: a row for each of iOS 27, macOS, iOS 16 and watchOS. */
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
        assertEquals(4, p.systems.size());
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
        assertEquals(4, p.systems.size());
        assertFalse(p.systems.get(0).yes);
        assertFalse(p.any());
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

    private static OnboardingPick.Other other(OnboardingPick.Facts f, String name, String guest, boolean ok) {
        OnboardingPick.Other o = new OnboardingPick.Other(name, guest);
        o.inBuild = true;
        o.ran = true;
        o.ok = ok;
        if (!ok) {
            o.reasons.add(name + " needs a 64-bit ARM phone; this one reports armeabi-v7a.");
        }
        o.download = name.equals("macOS") ? "13.8 GB from Apple, about an hour" : "8.2 GB from Apple, about an hour";
        o.need = 20_000_000_000L;
        f.others.add(o);
        return o;
    }

    private static OnboardingPick.Facts all(boolean ok) {
        OnboardingPick.Facts f = ok ? strong() : weak();
        f.freeBytes = 60_000_000_000L;
        f.hostedNeed = 13_000_000_000L;
        f.hostedDownload = "11.4 GB from Apple, about an hour";
        other(f, "macOS", OnboardingPick.MACOS, ok);
        other(f, "iOS 16", TestedPhones.IOS16, ok);
        other(f, "watchOS", TestedPhones.WATCH, ok);
        return f;
    }

    @Test
    public void everyAnswerHasTheFourRowsInOrder() {
        for (boolean ok : new boolean[] {true, false}) {
            OnboardingPick.Pick p = OnboardingPick.decide(all(ok));
            assertEquals(4, p.systems.size());
            assertEquals("iOS 27", p.systems.get(0).name);
            assertEquals("macOS", p.systems.get(1).name);
            assertEquals("iOS 16", p.systems.get(2).name);
            assertEquals("watchOS", p.systems.get(3).name);
        }
    }

    @Test
    public void aPhoneThatPassesGetsFourYesRowsWithTheirSizeAndTime() {
        OnboardingPick.Pick p = OnboardingPick.decide(all(true));
        assertTrue(p.any());
        for (OnboardingPick.Row r : p.systems) {
            assertTrue(r.name, r.yes);
            assertEquals("yes", r.value);
            assertFalse(r.name, r.guest.isEmpty());
        }
        assertEquals("11.4 GB from Apple, about an hour", p.systems.get(0).info);
        assertEquals("13.8 GB from Apple, about an hour", p.systems.get(1).info);
        assertEquals("8.2 GB from Apple, about an hour", p.systems.get(2).info);
        assertEquals(OnboardingPick.MACOS, p.systems.get(1).guest);
        assertEquals(TestedPhones.IOS16, p.systems.get(2).guest);
        assertEquals(TestedPhones.WATCH, p.systems.get(3).guest);
    }

    @Test
    public void aPhoneThatFailsTheGateGetsFourNoRowsWithReasons() {
        OnboardingPick.Pick p = OnboardingPick.decide(all(false));
        assertFalse(p.any());
        assertEquals("", p.guest);
        for (OnboardingPick.Row r : p.systems) {
            assertFalse(r.name, r.yes);
            assertEquals("", r.guest);
            assertFalse(r.name, r.value.isEmpty());
        }
        assertEquals("macOS needs a 64-bit ARM phone", OnboardingPick.decide(all(false)).systems.get(1).value);
    }

    @Test
    public void aSystemMissingFromTheFactsIsNotInThisBuild() {
        OnboardingPick.Pick p = OnboardingPick.decide(strong());
        assertEquals("not in this build", p.systems.get(1).value);
        assertFalse(p.systems.get(3).yes);
        assertTrue(p.systems.get(0).yes);
        assertTrue(p.any());
    }

    @Test
    public void macosWithoutRoomSaysNoWithTheRealNumbers() {
        OnboardingPick.Facts f = all(true);
        f.freeBytes = 9_000_000_000L;
        f.others.get(0).need = 21_500_000_000L;
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        OnboardingPick.Row mac = p.systems.get(1);
        assertFalse(mac.yes);
        assertEquals("not enough room", mac.value);
        assertEquals("9.0 GB free, about 21.5 GB needed", mac.info);
        assertTrue(mac.detail, mac.detail.contains("9.0 GB free and about 21.5 GB needed"));
        assertEquals("", mac.guest);
        // the others (20 GB needed) do not fit either; iOS 27 (13 GB) does not with 9 GB free
        assertFalse(p.systems.get(0).yes);
        assertFalse(p.any());
    }

    @Test
    public void roomOnlyCountsWhenBothNumbersAreKnown() {
        assertEquals(null, OnboardingPick.noRoom(-1, 5_000_000_000L));
        assertEquals(null, OnboardingPick.noRoom(10_000_000_000L, -1));
        assertEquals(null, OnboardingPick.noRoom(10_000_000_000L, 10_000_000_000L));
        assertTrue(OnboardingPick.noRoom(10_000_000_001L, 10_000_000_000L).startsWith("not enough free storage"));
    }

    @Test
    public void theGatesNoteOfAYesRowIsShortAndBelongsToItsRow() {
        OnboardingPick.Facts f = all(true);
        f.others.get(1).note = "Not tested on this phone model yet: iOS 16 has only been run on the Galaxy S25 Ultra (this is a SM-A556B).";
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertEquals("8.2 GB from Apple, about an hour\nNot tested on this phone model yet: iOS 16 has only been run on the Galaxy S25 Ultra.",
                p.systems.get(2).info);
        assertTrue(p.systems.get(2).detail.contains("(this is a SM-A556B)"));
        assertEquals("13.8 GB from Apple, about an hour", p.systems.get(1).info);
    }

    @Test
    public void noteShortKeepsEveryLineOfTheNoteAtItsFirstStop() {
        assertEquals("", OnboardingPick.noteShort(""));
        assertEquals("", OnboardingPick.noteShort(null));
        assertEquals("This phone's GPU (Mali) has no GPU path in the app yet. Not tested on this phone model yet: macOS has only been run on the Galaxy S25 Ultra.",
                OnboardingPick.noteShort("This phone's GPU (Mali) has no GPU path in the app yet. macOS will be drawn by the CPU only, so it will open slower."
                        + "\nNot tested on this phone model yet: macOS has only been run on the Galaxy S25 Ultra (this is a X)."));
    }

    @Test
    public void iosSixteenCanFitWhereIos27DoesNot() {
        OnboardingPick.Facts f = all(false);
        f.others.get(1).ok = true;
        f.others.get(1).reasons.clear();
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertTrue(p.any());
        assertEquals(TestedPhones.IOS16, p.guest);
        assertFalse(p.systems.get(0).yes);
        assertTrue(p.systems.get(2).yes);
    }

    private static OnboardingPick.Facts seven() {
        OnboardingPick.Facts f = all(true);
        for (String[] s : OnboardingPick.EXPERIMENTS) {
            other(f, s[0], s[1], true);
        }
        return f;
    }

    @Test
    public void theExperimentsHaveRowsOfTheirOwn() {
        OnboardingPick.Pick p = OnboardingPick.decide(seven());
        assertEquals(4, p.systems.size());
        assertEquals(3, p.golden.size());
        for (int i = 0; i < 3; i++) {
            OnboardingPick.Row r = p.golden.get(i);
            assertTrue(r.yes);
            assertEquals(OrchardStage.SYSTEMS[OrchardStage.HANGING + i], Onboarding.systemOf(r.guest));
            assertEquals(OrchardStage.SYSTEMS[OrchardStage.HANGING + i].name, r.name);
        }
        assertEquals("This phone can run all seven", OnboardingPick.heading(p));
        assertEquals("", OnboardingPick.missing(p));
        assertEquals(TestedPhones.IOS27, p.first().guest);
    }

    @Test
    public void anExperimentThatDoesNotRunSaysWhy() {
        OnboardingPick.Facts f = seven();
        OnboardingPick.Other vision = f.others.get(5);
        vision.ok = false;
        vision.reasons.add("visionOS needs an Adreno GPU. This phone has another.");
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertEquals("This phone can run six of the seven", OnboardingPick.heading(p));
        assertEquals("visionOS needs an Adreno GPU", OnboardingPick.missing(p));
        // one that is not in the build is not spoken of
        vision.inBuild = false;
        p = OnboardingPick.decide(f);
        assertEquals("This phone can run all six", OnboardingPick.heading(p));
        assertEquals("", OnboardingPick.missing(p));
    }

    @Test
    public void anExperimentAloneCanBeWhatRuns() {
        OnboardingPick.Facts f = all(false);
        other(f, "iOS 7", OnboardingPick.IOS7, true);
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertTrue(p.any());
        assertEquals(OnboardingPick.IOS7, p.guest);
        assertEquals("iOS 7", p.first().name);
        assertEquals("This phone can run iOS 7", OnboardingPick.heading(p));
    }

    @Test
    public void theDuoIsNotShownTwiceOnAPhoneThatFolds() {
        OnboardingPick.Facts f = seven();
        f.folds = true;
        OnboardingPick.Pick p = OnboardingPick.decide(f);
        assertEquals(OnboardingPick.DUO, p.duo.guest);
        assertEquals(2, p.golden.size());
        // it does not run: no page, and its reason under the tree
        f.others.get(4).ok = false;
        p = OnboardingPick.decide(f);
        org.junit.Assert.assertNull(p.duo);
        assertEquals("iPhone Duo: not on this phone", OnboardingPick.missing(p));
    }

    private static OnboardingPick.Facts folding(boolean ok) {
        OnboardingPick.Facts f = strong();
        f.folds = true;
        OnboardingPick.Other o = new OnboardingPick.Other("iPhone Duo", OnboardingPick.DUO);
        o.inBuild = o.ran = true;
        o.ok = ok;
        o.download = "12.5 GB from Apple";
        f.others.add(o);
        return f;
    }

    @Test
    public void aPhoneThatFoldsIsToldAboutTheDuoWhereItRuns() {
        OnboardingPick.Pick p = OnboardingPick.decide(folding(true));
        assertEquals(OnboardingPick.DUO, p.duo.guest);
        assertEquals("12.5 GB from Apple", p.duoDownload);
        // iOS 27 stays the proposed one, and the tree keeps its four
        assertEquals(TestedPhones.IOS27, p.guest);
        assertEquals(4, p.systems.size());
        assertEquals(HostedSystem.DUO, Onboarding.systemOf(p.duo.guest));
    }

    @Test
    public void nothingIsSaidAboutTheDuoElsewhere() {
        org.junit.Assert.assertNull(OnboardingPick.decide(strong()).duo);
        org.junit.Assert.assertNull(OnboardingPick.decide(folding(false)).duo);
        OnboardingPick.Facts f = folding(true);
        f.others.get(0).need = 40_000_000_000L;
        f.freeBytes = 5_000_000_000L;
        org.junit.Assert.assertNull(OnboardingPick.decide(f).duo);
    }
}
