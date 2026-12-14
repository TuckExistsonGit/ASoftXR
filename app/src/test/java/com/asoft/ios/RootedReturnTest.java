package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** How a rooted session came back, read from the lines of return.outcome and return.cause, and the words for it. */
public class RootedReturnTest {
    @Test
    public void aCauseLineIsReadWhole() {
        RootedReturn.Cause c = RootedReturn.cause("keys 1795783494 booted");
        assertNotNull(c);
        assertEquals("keys", c.word);
        assertEquals(1795783494L, c.at);
        assertTrue(c.booted);
        assertNull(c.detail);
        RootedReturn.Cause d = RootedReturn.cause("noready 7 notbooted 600");
        assertEquals("noready", d.word);
        assertFalse(d.booted);
        assertEquals("600", d.detail);
        // the detail is free text: spaces stay as they are
        assertEquals("a test  asked", RootedReturn.cause("asked 7 booted a test  asked").detail);
        assertNull(RootedReturn.cause("asked 7 booted ").detail);
        for (String w : RootedReturn.CAUSES) {
            assertEquals(w, RootedReturn.cause(w + " 1 booted").word);
        }
    }

    @Test
    public void aLineOfAnotherFormIsNoCause() {
        for (String bad : new String[] {null, "", "keys", "keys 1", "keys 1 maybe", "keys x booted", "keys -1 booted",
                "keys 1234567890123456789 booted", "KEYS 1 booted", "keysx 1 booted", " keys 1 booted", "keys  1 booted",
                "keys 1  booted", "inplace 1 booted", "none"}) {
            assertNull(String.valueOf(bad), RootedReturn.cause(bad));
        }
    }

    @Test
    public void anOutcomeLineIsReadWhole() {
        RootedReturn.Outcome o = RootedReturn.outcome("inplace 1795783494 b97c5b7a-02d6");
        assertEquals("inplace", o.kind);
        assertEquals(1795783494L, o.at);
        assertEquals("b97c5b7a-02d6", o.detail);
        assertEquals(RootedReturn.NEVER_STOPPED, RootedReturn.outcome("inplace 5 Android was never stopped").detail);
        assertEquals("failsafe", RootedReturn.outcome("failsafe 2 F-1: the session is lost").kind);
        assertNull(RootedReturn.outcome("reboot 3").detail);
        for (String bad : new String[] {null, "", "inplace", "inplace x", "garbage 1 x", "inplace  1 x", "keys 1 booted"}) {
            assertNull(String.valueOf(bad), RootedReturn.outcome(bad));
        }
    }

    @Test
    public void causesWithTheHaltAndOomDetailsParse() {
        // R-7.8a: the guest's own halt and the engine's kill for memory carry a detail word; the sentence is the cause's own
        RootedReturn.Cause g = RootedReturn.cause("guest 1700000000 booted shutdown");
        assertEquals("guest", g.word);
        assertEquals("shutdown", g.detail);
        assertEquals("restart", RootedReturn.cause("guest 1 booted restart").detail);
        RootedReturn.Cause e = RootedReturn.cause("engine 1700000000 booted oom");
        assertEquals("engine", e.word);
        assertEquals("oom", e.detail);
        assertEquals("Android ran out of memory and stopped the engine.", RootedReturn.why(e, HostedSystem.MACOS));
        assertEquals("macOS was shut down from its own menu.", RootedReturn.why(g, HostedSystem.MACOS));
        assertEquals("macOS was restarted from its own menu; a session with root ends there.",
                RootedReturn.why(RootedReturn.cause("guest 1 booted restart"), HostedSystem.MACOS));
        assertEquals("Android ran out of memory and stopped the engine before macOS drew anything.",
                RootedReturn.why(RootedReturn.cause("engine 1 notbooted oom"), HostedSystem.MACOS));
        // without a detail the sentences stay the ones they were
        assertEquals("The engine ended by itself.", RootedReturn.why(RootedReturn.cause("engine 1 booted"), HostedSystem.MACOS));
        assertEquals("macOS asked to go back to Android.", RootedReturn.why(RootedReturn.cause("guest 1 booted"), HostedSystem.MACOS));
    }

    @Test
    public void lastRunNamesTheGuestsOwnHaltAndTheMemoryKill() {
        HostedSystem m = HostedSystem.MACOS;
        assertEquals("macOS shut down; Android came back", RootedReturn.endText(null, RootedReturn.cause("guest 1 booted shutdown"), m));
        assertEquals("macOS was restarted from its own menu; a session with root ends there, so Android came back",
                RootedReturn.endText(null, RootedReturn.cause("guest 1 booted restart"), m));
        assertEquals("Android ran out of memory and stopped the engine while macOS ran",
                RootedReturn.endText(null, RootedReturn.cause("engine 1 booted oom"), m));
        assertEquals("Android ran out of memory and stopped the engine before macOS drew anything",
                RootedReturn.endText(null, RootedReturn.cause("engine 1 notbooted oom"), m));
        assertTrue(RootedReturn.endText(null, RootedReturn.cause("engine 1 booted"), m).contains("it crashed, or Android ran out of memory"));
    }

    @Test
    public void everyCauseHasItsSentence() {
        assertEquals("You held both volume keys.", RootedReturn.why(RootedReturn.cause("keys 1 booted"), HostedSystem.IOS27));
        assertEquals("iOS asked to go back to Android.", RootedReturn.why(RootedReturn.cause("guest 1 booted"), HostedSystem.IOS27));
        assertEquals("A return was asked for.", RootedReturn.why(RootedReturn.cause("asked 1 booted by hand"), HostedSystem.IOS27));
        assertEquals("The return was asked from the app.", RootedReturn.why(RootedReturn.cause("app 1 notbooted"), HostedSystem.IOS27));
        assertEquals("The engine ended by itself.", RootedReturn.why(RootedReturn.cause("engine 1 booted"), HostedSystem.IOS27));
        assertEquals("The engine ended before iOS drew anything.", RootedReturn.why(RootedReturn.cause("engine 1 notbooted"), HostedSystem.IOS27));
        assertEquals("iOS drew nothing within 600 s, so the session came back by itself.",
                RootedReturn.why(RootedReturn.cause("noready 1 notbooted 600"), HostedSystem.IOS27));
        assertEquals("iOS drew nothing within the time it gets, so the session came back by itself.",
                RootedReturn.why(RootedReturn.cause("noready 1 notbooted soon"), HostedSystem.IOS27));
        assertEquals("iOS could not be started within 120 s, so the session came back by itself.",
                RootedReturn.why(RootedReturn.cause("nostart 1 notbooted"), HostedSystem.IOS27));
        assertEquals("The switch to iOS failed, so the session came back by itself.",
                RootedReturn.why(RootedReturn.cause("failed 1 notbooted switch-failed"), HostedSystem.IOS27));
        assertEquals("The return was run by hand.", RootedReturn.why(RootedReturn.cause("manual 1 booted"), HostedSystem.IOS27));
        assertEquals("", RootedReturn.why(null, HostedSystem.IOS27));
        for (String w : RootedReturn.CAUSES) {
            assertFalse(w, RootedReturn.why(RootedReturn.cause(w + " 1 booted"), HostedSystem.IOS27).isEmpty());
        }
        assertEquals("iOS 27 had started.", RootedReturn.booted(RootedReturn.cause("keys 1 booted"), HostedSystem.IOS27));
        assertEquals("iOS 27 had not started yet.", RootedReturn.booted(RootedReturn.cause("keys 1 notbooted"), HostedSystem.IOS27));
        assertEquals("", RootedReturn.booted(null, HostedSystem.IOS27));
    }

    private static String note(String outcome, String cause) {
        RootedReturn.Outcome o = RootedReturn.outcome(outcome);
        RootedReturn.Cause c = RootedReturn.cause(cause);
        return RootedReturn.title(o, c, HostedSystem.IOS27) + " | " + RootedReturn.text(o, c, HostedSystem.IOS27);
    }

    @Test
    public void theNoticeSaysWhetherIosStartedAndWhyItCameBack() {
        assertEquals("Back in Android from iOS 27 | You held both volume keys. iOS 27 had started.",
                note("inplace 9 boot-id", "keys 8 booted"));
        assertEquals("iOS 27 did not start | You held both volume keys. iOS 27 had not started yet.",
                note("inplace 9 boot-id", "keys 8 notbooted"));
        assertEquals("Back in Android from iOS 27 | iOS asked to go back to Android. iOS 27 had started.",
                note("inplace 9 boot-id", "guest 8 booted"));
        assertEquals("Back in Android from iOS 27 | The engine ended by itself. iOS 27 had started.",
                note("inplace 9 boot-id", "engine 8 booted"));
        // a sentence that already says iOS did not start is not followed by another that says so
        assertEquals("iOS 27 did not start | The engine ended before iOS drew anything.", note("inplace 9 boot-id", "engine 8 notbooted"));
        assertEquals("iOS 27 did not start | iOS drew nothing within 600 s, so the session came back by itself.",
                note("inplace 9 boot-id", "noready 8 notbooted 600"));
        assertEquals("iOS 27 did not start | iOS could not be started within 120 s, so the session came back by itself.",
                note("inplace 9 boot-id", "nostart 8 notbooted"));
        // the switch stopped before Android was stopped
        assertEquals("iOS 27 did not start | Android was not stopped: nothing was changed. The switch to iOS failed, so the session "
                + "came back by itself.", note("inplace 9 Android was never stopped", "failed 8 notbooted switch-not-armed"));
        // lines that say nothing: still a notice, in general words
        assertEquals("Back in Android | The iOS 27 session ended.", note("inplace 9 boot-id", null));
        assertEquals("Back in Android | The iOS 27 session ended.", note(null, "garbage"));
        assertEquals("iOS 27 did not start | Android was not stopped: nothing was changed.", note("inplace 9 Android was never stopped", ""));
        assertFalse(RootedReturn.RESTART_TITLE.isEmpty());
        assertTrue(RootedReturn.restartText(HostedSystem.IOS27).contains("restart of the phone"));
    }

    private static String noteFor(String outcome, String cause, HostedSystem s) {
        RootedReturn.Outcome o = RootedReturn.outcome(outcome);
        RootedReturn.Cause c = RootedReturn.cause(cause);
        return RootedReturn.title(o, c, s) + " | " + RootedReturn.text(o, c, s);
    }

    @Test
    public void theNoticeAfterAMacOsSessionNamesMacOs() {
        HostedSystem mac = HostedSystem.MACOS;
        assertEquals("Back in Android from macOS | You held both volume keys. macOS had started.",
                noteFor("inplace 9 boot-id", "keys 8 booted", mac));
        assertEquals("macOS did not start | You held both volume keys. macOS had not started yet.",
                noteFor("inplace 9 boot-id", "keys 8 notbooted", mac));
        assertEquals("Back in Android from macOS | macOS asked to go back to Android. macOS had started.",
                noteFor("inplace 9 boot-id", "guest 8 booted", mac));
        assertEquals("macOS did not start | The engine ended before macOS drew anything.", noteFor("inplace 9 boot-id", "engine 8 notbooted", mac));
        assertEquals("macOS did not start | macOS drew nothing within 600 s, so the session came back by itself.",
                noteFor("inplace 9 boot-id", "noready 8 notbooted 600", mac));
        assertEquals("macOS did not start | macOS could not be started within 120 s, so the session came back by itself.",
                noteFor("inplace 9 boot-id", "nostart 8 notbooted", mac));
        assertEquals("macOS did not start | Android was not stopped: nothing was changed. The switch to macOS failed, so the session "
                + "came back by itself.", noteFor("inplace 9 Android was never stopped", "failed 8 notbooted switch-not-armed", mac));
        assertEquals("Back in Android | The macOS session ended.", noteFor("inplace 9 boot-id", null, mac));
        assertEquals("The macOS session ended with a restart of the phone. The rooted mode's page says how.", RootedReturn.restartText(mac));
        assertEquals("The iOS 27 session ended with a restart of the phone. The rooted mode's page says how.",
                RootedReturn.restartText(HostedSystem.IOS27));
        // no sentence of a macOS notice says iOS
        for (String w : RootedReturn.CAUSES) {
            for (String booted : new String[] {"booted", "notbooted"}) {
                RootedReturn.Cause c = RootedReturn.cause(w + " 1 " + booted + " 600");
                assertFalse(w, RootedReturn.why(c, mac).contains("iOS") || RootedReturn.booted(c, mac).contains("iOS"));
            }
        }
    }

    @Test
    public void runLines() {
        RootedReturn.Run r = RootedReturn.run("1700000000 1700000072 1700000900");
        assertNotNull(r);
        assertEquals(1700000000L, r.start);
        assertEquals(1700000072L, r.ready);
        assertEquals(1700000900L, r.end);
        assertEquals(0, RootedReturn.run("1700000000 0 1700000900").ready);
        for (String bad : new String[] {null, "", "1 2", "1 2 3 4", "1 2 x", "1  2 3", " 1 2 3", "1 2 3 ", "-1 2 3", "1 2 3\n",
                "1234567890123456789 2 3"}) {
            assertNull(String.valueOf(bad), RootedReturn.run(bad));
        }
    }

    @Test
    public void aRootedSessionsEndForTheHomePagesLastRunLine() {
        HostedSystem mac = HostedSystem.MACOS;
        RootedReturn.Outcome o = RootedReturn.outcome("inplace 1797252100");
        // the engine ended by itself after macOS had started (the 15:38 OOM death): the words do not claim which of the two it was
        RootedReturn.Cause eng = RootedReturn.cause("engine 1797252021 booted");
        assertEquals(1797252021000L, RootedReturn.endAtMs(o, eng));
        String t = RootedReturn.endText(o, eng, mac);
        assertTrue(t, t.startsWith("the engine ended unexpectedly while macOS ran"));
        assertTrue(t, t.contains("Android ran out of memory") && t.contains("crashed"));
        assertTrue(RootedReturn.endText(o, RootedReturn.cause("engine 1 notbooted"), mac).contains("before macOS drew anything"));
        // shut down from inside the guest
        assertEquals("macOS shut down; Android came back", RootedReturn.endText(o, RootedReturn.cause("guest 5 booted"), mac));
        assertTrue(RootedReturn.endText(o, RootedReturn.cause("keys 5 booted"), mac).contains("volume keys"));
        for (String w : RootedReturn.CAUSES) {
            assertFalse(w, RootedReturn.endText(o, RootedReturn.cause(w + " 5 booted"), mac).isEmpty());
        }
        // no cause line: the outcome alone says what it can; the time falls back to it
        assertEquals(1797252100000L, RootedReturn.endAtMs(o, null));
        assertTrue(RootedReturn.endText(RootedReturn.outcome("reboot 9"), null, mac).contains("restarted"));
        assertTrue(RootedReturn.endText(o, null, mac).contains("fail-safe"));
        // nothing known: no line, no time (the home page keeps what it had)
        assertEquals("", RootedReturn.endText(null, null, mac));
        assertEquals(0, RootedReturn.endAtMs(null, null));
        // and it reads as the home page's line
        assertTrue(HostedData.lastRunLine(t, 1797254340000L, 1797254400000L, java.time.ZoneId.of("UTC")).startsWith("Last run, today "));
    }
}
