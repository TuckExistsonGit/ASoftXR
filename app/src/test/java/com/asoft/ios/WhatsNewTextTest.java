package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** The words of the "what's new" screen: pinned here, so a change of them is a change of this test. */
public class WhatsNewTextTest {
    private static OldQemuInstall.Found old(OldQemuInstall.System s, long bytes) {
        return new OldQemuInstall.Found(s, new ArrayList<>(), bytes);
    }

    private static WhatsNewText.Facts all() {
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        f.mac = f.family = true;
        return f;
    }

    @Test
    public void thePagesAndTheirWords() {
        List<WhatsNewText.Page> p = WhatsNewText.pages(all(), "Name");
        assertEquals(4, p.size());
        assertEquals("Name 0.2.0", p.get(0).heading);
        assertEquals("A new name, a new look, and more than one system.", p.get(0).line);
        assertEquals("Three new systems", p.get(1).heading);
        assertEquals("Tap an apple to open it. Something is still up there.", p.get(1).line);
        assertEquals("Three experiments", p.get(2).heading);
        assertEquals("The golden ones. Tried on one phone so far.", p.get(2).line);
        assertEquals("On this phone", p.get(3).heading);
        assertEquals("A Mac desktop on this phone, beside iOS 27.", WhatsNewText.about(HostedSystem.MACOS));
        assertEquals("An Apple Watch on this phone. It now runs like iOS 27, on the phone's own chip.", WhatsNewText.about(HostedSystem.WATCHOS));
        assertEquals("Now on the phone's own chip too. The emulator is out of the app, so the app is much smaller.", WhatsNewText.about(HostedSystem.IOS16));
        assertEquals("Now on the phone's own chip too.", WhatsNewText.ios16Line(false));
    }

    @Test
    public void aPhoneThatFoldsSeesTheDuoRightAfterTheName() {
        WhatsNewText.Facts f = all();
        f.duo = true;
        List<WhatsNewText.Page> p = WhatsNewText.pages(f, "Name");
        assertEquals(5, p.size());
        assertEquals(WhatsNewText.Page.Art.DUO, p.get(1).art);
        assertEquals("This phone folds. So does iPhone Duo.", p.get(1).heading);
        assertEquals("It follows your phone's hinge. Not tried on a folding phone yet; for speed, pick iOS 27.", p.get(1).line);
        assertEquals("It follows your phone's hinge. Not tried on a folding phone yet.", WhatsNewText.duoLine(false));
        // it is not told twice
        assertEquals("Two more experiments", p.get(3).heading);
        assertEquals(2, WhatsNewText.golden(true).length);
    }

    @Test
    public void whatFallsIsWhatTheBuildHas() {
        HostedSystem[] tree = OrchardStage.SYSTEMS;
        for (int i : WhatsNewText.fruit(all())) {
            assertTrue(i > 0 && i < OrchardStage.HANGING);
        }
        for (int i : WhatsNewText.golden(false)) {
            assertTrue(i >= OrchardStage.HANGING && i < tree.length);
        }
        for (int i : WhatsNewText.golden(true)) {
            assertFalse(tree[i].duo());
        }
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        f.mac = true;
        assertEquals("One new system", WhatsNewText.pages(f, "Name").get(1).heading);
        assertEquals("Tap an apple to open it.", WhatsNewText.pages(f, "Name").get(1).line);
        assertTrue(tree[WhatsNewText.fruit(f)[0]].mac());
        // every apple has its own words
        java.util.Set<String> said = new java.util.HashSet<>();
        for (HostedSystem s : tree) {
            assertTrue(s.name, said.add(WhatsNewText.about(s)));
        }
    }

    @Test
    public void aBuildWithoutASystemDoesNotTalkAboutIt() {
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        List<WhatsNewText.Page> p = WhatsNewText.pages(f, "Name");
        assertEquals(2, p.size());
        assertEquals(WhatsNewText.Page.Art.HELLO, p.get(0).art);
        assertEquals(WhatsNewText.Page.Art.PHONE, p.get(1).art);
    }

    @Test
    public void nothingOnThePhoneIsOneLine() {
        List<WhatsNewText.Note> n = WhatsNewText.notes(all());
        assertEquals(1, n.size());
        assertNull(n.get(0).device);
        assertEquals("Nothing to do. Pick a system on the home screen and set it up.", n.get(0).line);
    }

    @Test
    public void ios27StaysAndSaysWhenItsSetNeedsTheUpdate() {
        WhatsNewText.Facts f = all();
        f.ios27 = true;
        assertEquals("iOS 27 and everything in it stays as it is.", WhatsNewText.notes(f).get(0).line);
        f.ios27Update = true;
        assertEquals("iOS 27 and everything in it stays. Its page asks for a short update before the next start.", WhatsNewText.notes(f).get(0).line);
        assertEquals(HomeSystem.Device.IPHONE, WhatsNewText.notes(f).get(0).device);
    }

    @Test
    public void whatAnOlderVersionLeftIsSaidPerSystem() {
        WhatsNewText.Facts f = all();
        f.old.add(old(OldQemuInstall.System.IOS26, 23_400_000_000L));
        f.old.add(old(OldQemuInstall.System.WATCHOS, 850_000_000L));
        f.old.add(old(OldQemuInstall.System.IOS16, 9_100_000_000L));
        List<WhatsNewText.Note> n = WhatsNewText.notes(f);
        assertEquals(3, n.size());
        assertEquals("iOS 26 is retired; iOS 27 replaces it. The home screen offers to delete it (23.4 GB).", n.get(0).line);
        assertEquals("The old watchOS (850 MB) cannot be opened by this version. Set it up again from its page; the home screen offers to delete the old one.",
                n.get(1).line);
        assertEquals(HomeSystem.Device.WATCH, n.get(1).device);
        assertEquals("The old iOS 16 (9.1 GB) cannot be opened by this version. Set it up again from its page; the home screen offers to delete the old one.",
                n.get(2).line);
        assertEquals(HomeSystem.Device.IPHONE_NOTCH, n.get(2).device);
    }

    @Test
    public void withoutTheNewSystemsAnOldOneIsNotToldToBeSetUpAgain() {
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        f.old.add(old(OldQemuInstall.System.IOS16, 9_100_000_000L));
        assertEquals(OldQemuText.notice(f.old.get(0)), WhatsNewText.notes(f).get(0).line);
    }

    @Test
    public void theWordsKeepTheRules() {
        WhatsNewText.Facts f = all();
        f.ios27 = f.ios27Update = true;
        f.old.add(old(OldQemuInstall.System.IOS26, 1L << 30));
        f.old.add(old(OldQemuInstall.System.IOS16, 1L << 30));
        StringBuilder all = new StringBuilder();
        for (WhatsNewText.Page p : WhatsNewText.pages(f, Brand.NAME)) {
            all.append(p.heading).append(' ').append(p.line).append(' ');
        }
        for (HostedSystem h : OrchardStage.SYSTEMS) {
            all.append(WhatsNewText.about(h)).append(' ');
        }
        for (WhatsNewText.Note n : WhatsNewText.notes(f)) {
            all.append(n.line).append(' ');
        }
        String s = all.toString().toLowerCase(java.util.Locale.ROOT);
        assertFalse(s.contains("first "));
        assertFalse(s.contains("unmodified"));
        assertFalse(s.contains("rewrite"));
        assertTrue(s.contains(Brand.NAME.toLowerCase(java.util.Locale.ROOT)));
    }
}
