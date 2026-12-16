package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import org.junit.Test;

public class ReportDescriptionTest {
    private static final String MARKER = "<!-- asoft-report v1 kind=crash system=ios27 mode=rootless app=0.1.9.3 sig=0123456789ab -->";

    private static LinkedHashMap<String, String> facts() {
        LinkedHashMap<String, String> f = new LinkedHashMap<>();
        f.put("App", "0.1.9.3 (12)");
        return f;
    }

    private static String lastLine(String body) {
        String[] l = body.split("\n", -1);
        return l[l.length - 1];
    }

    private static List<CrashText.Block> blocks(int n) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            lines.add("line " + i + " of the engine's log, with some words to take room in the link");
        }
        List<CrashText.Block> b = new ArrayList<>();
        b.add(new CrashText.Block("log", lines, 2));
        b.add(new CrashText.Block("app", lines, 1));
        return b;
    }

    @Test
    public void theMarkerIsTheLastLineWhateverTheLogsAreCutTo() {
        ReportFrame frame = ReportFrame.of("it froze", null, MARKER);
        for (int max : new int[] {100_000, 7000, 3600, 1500, 300}) {
            String b = CrashText.fitBody("o/r", "t", facts(), "w", "cause", blocks(400), max, null, frame);
            assertEquals("max " + max, MARKER, lastLine(b));
        }
        String packed = CrashText.fitBodyPacked("o/r", "t", facts(), "w", "cause", blocks(2000), ReportPack.MAX_SIGN_IN, frame);
        assertEquals(MARKER, lastLine(packed));
        assertEquals(1, packed.split("asoft-report v1", -1).length - 1);
        assertEquals(MARKER, lastLine(CrashText.body(facts(), "w", "c", blocks(2), false, null, frame)));
    }

    @Test
    public void theDescriptionSitsUnderAHeadingThatIsExactlyThatLine() {
        String b = CrashText.body(facts(), "w", "c", blocks(1), false, null, ReportFrame.of("It froze\non the logo", null, MARKER));
        String[] l = b.split("\n");
        assertEquals("## Description", l[0]);
        assertEquals("", l[1]);
        assertEquals("> It froze", l[2]);
        assertEquals("> on the logo", l[3]);
        // and the section ends at the next bold line
        assertTrue(b.contains("\n\n**What happened:** w"));
        assertFalse(b.contains("What were you doing, and what went wrong"));
    }

    @Test
    public void anEmptyDescriptionLeavesTheHeadingWithNothingUnderIt() {
        String b = CrashText.body(facts(), "w", "c", blocks(1), false, null, ReportFrame.of("   ", null, MARKER));
        assertTrue(b.startsWith("## Description\n\n\n**What happened:**"));
    }

    @Test
    public void errorLinesGetTheirOwnHeadingOnlyWhenThereAreAny() {
        ReportFrame with = ReportFrame.of("", null, MARKER).withErrorLines(Arrays.asList("reims-vgpu: fatal: x", "", "reims-vgpu: fatal: x"));
        String b = CrashText.body(facts(), "w", "c", blocks(1), false, null, with);
        assertTrue(b, b.contains("\n## Error lines\n\n```\nreims-vgpu: fatal: x\n```\n\n**What happened:**"));
        assertEquals(1, b.split("## Error lines", -1).length - 1);
        String none = CrashText.body(facts(), "w", "c", blocks(1), false, null,
                ReportFrame.of("", null, MARKER).withErrorLines(Collections.<String>emptyList()));
        assertFalse(none.contains("## Error lines"));
    }

    @Test
    public void theZipLineIsNearTheTopAndOnlyFromTheZipFlow() {
        String b = CrashText.body(facts(), "w", "c", blocks(1), false, null, ReportFrame.of("x", "asoftware-logs-20261216-1403.zip", MARKER));
        assertTrue(b.startsWith("Attach the zip you just saved (asoftware-logs-20261216-1403.zip) by dragging it into this box.\n\n## Description"));
        assertFalse(CrashText.body(facts(), "w", "c", blocks(1), false, null, ReportFrame.of("x", null, MARKER)).contains("Attach the zip"));
    }

    @Test
    public void aCommentInTheTextCannotSwallowTheMarker() {
        String c = ReportDescription.clean("a <!-- b --> c\u0007");
        assertFalse(c.contains("<!--"));
        assertFalse(c.contains("-->"));
        assertFalse(c.contains("\u0007"));
        assertEquals("", ReportDescription.clean(null));
        assertTrue(ReportDescription.clean(new String(new char[5000]).replace('\0', 'x')).length() <= ReportDescription.MAX_CHARS);
    }

    @Test
    public void theNoErrorLineShowsOnlyWhenWhatIsSentHoldsNoError() {
        assertTrue(ReportDescription.showNoError(false));
        assertFalse(ReportDescription.showNoError(true));
        // a log: routine lines only holds none; a stop line does
        assertFalse(ReportDescription.logHoldsError(Arrays.asList("12-16 10:00:00 update check: nothing new", "12-16 10:00:01 settings: x")));
        assertTrue(ReportDescription.logHoldsError(Arrays.asList("12-16 10:00:00 setup stopped: no room")));
        // the zip: a crash, a stopped setup and the app's own end count; a guest that stopped by itself does not
        assertTrue(ReportDescription.errorRecord("guest", true));
        assertTrue(ReportDescription.errorRecord("setup", false));
        assertTrue(ReportDescription.errorRecord("app", false));
        assertFalse(ReportDescription.errorRecord("guest", false));
    }

    @Test
    public void reportTxtAlwaysHasItsDescriptionHeading() {
        assertTrue(ReportDescription.plain("").contains("(none given)"));
        assertTrue(ReportDescription.plain("it froze").startsWith("Description\n-----------\nit froze"));
    }

    @Test
    public void aWorksReportKeepsItsDescriptionFirstAndItsMarkerLast() {
        String m = WorksText.marker(TestedPhones.IOS27, WorksRun.ROOTLESS, "0.1.9.3 (12)");
        assertEquals("<!-- asoft-report v1 kind=works system=ios27 mode=rootless app=0.1.9.3 sig=- -->", m);
        List<String> facts = Arrays.asList("App: 0.1.9.3 (12)", "Android: 15", "Phone RAM: 12.0 GB", "SoC: SM8750");
        ReportFrame f = ReportFrame.of("it runs well", null, m);
        for (int max : new int[] {100_000, 900, 100}) {
            String b = WorksText.fit("o/r", "t", facts, max, f);
            assertEquals(m, lastLine(b));
            assertTrue(b.startsWith("## Description\n\n> it runs well\n\n---\n\n" + WorksText.INTRO));
        }
        // without a frame the body is what it always was
        assertEquals(WorksText.INTRO + "\n\nApp: x\n\n" + WorksText.CLOSING, WorksText.body(Arrays.asList("App: x")));
    }

    @Test
    public void theAppsVersionIsNotRedactedAsAnAddress() {
        // the version name read before the app told the scrubber its own (and a record an older version wrote)
        CrashText.setAppVersionName("");
        String text = "App: 0.1.9.3 (12); dns 192.168.1.20 and 8.8.8.8; 0.1.9.3 (12)";
        assertEquals("App: 0.1.9.3 (12); dns <ip> and <ip>; 0.1.9.3 (12)", CrashText.scrub(text, null));
        CrashText.setAppVersionName("0.1.9.3");
        try {
            assertEquals("App: 0.1.9.3 (12); dns <ip> and <ip>; 0.1.9.3 (12)", CrashText.scrub(text, null));
            assertEquals("<ip> and 0.1.9.3", CrashText.scrub("10.20.30.40 and 0.1.9.3", null));
            assertEquals("kind=crash app=0.1.9.3 sig=-", CrashText.scrub("kind=crash app=0.1.9.3 sig=-", null));
        } finally {
            CrashText.setAppVersionName("");
        }
        assertTrue(ReportMarker.line("crash", "ios27", "none", "0.1.9.3 (12)", "-", false).contains(" app=0.1.9.3 "));
    }

    private static final String FAKE = "<!-- asoft-report v1 kind=crash system=ios27 mode=rooted app=9.9.9 sig=ffffffffffff zip-req -->";
    private static final String NASTY = "# a heading\n**bold only**\n---\n| a | b |\n|---|---|\n<details><summary>x</summary>\n</details>\n"
            + "<!-- hidden -->\n" + FAKE + "\n<asoft-triage:needs-info>\nasoft-triage:old-version\n```\nunclosed fence";

    @Test
    public void everyLineOfTheDescriptionIsQuotedSoNothingInItIsStructure() {
        String md = ReportDescription.markdown(ReportDescription.clean(NASTY));
        String[] l = md.split("\n", -1);
        assertEquals("## Description", l[0]);
        assertEquals("", l[1]);
        int n = 2;
        while (n < l.length && l[n].startsWith(">")) {
            assertTrue(l[n], l[n].equals(">") || l[n].startsWith("> "));
            n++;
        }
        assertEquals(2 + NASTY.split("\n", -1).length, n);
        assertEquals("", l[n]);
        assertEquals(n + 2, l.length);
        assertFalse(md, md.contains("<!--"));
        assertFalse(md, md.contains("-->"));
        assertFalse(md, md.toLowerCase(java.util.Locale.ROOT).contains("asoft-report"));
        assertFalse(md, md.toLowerCase(java.util.Locale.ROOT).contains("asoft-triage"));
        assertFalse(md, md.contains("<details"));
        assertTrue(md, md.contains("> # a heading\n> **bold only**\n> ---\n> | a | b |"));
        assertTrue(md, md.contains("asoft report v1 kind=crash"));
    }

    @Test
    public void aFakeMarkerInTheDescriptionLeavesTheRealOneTheOnlyOneAndTheLastLine() {
        ReportFrame frame = ReportFrame.of("hi\n" + FAKE, null, MARKER);
        for (String b : new String[] {
                CrashText.body(facts(), "w", "c", blocks(2), false, null, frame),
                CrashText.fitBody("o/r", "t", facts(), "w", "cause", blocks(400), 1500, null, frame),
                CrashText.fitBodyPacked("o/r", "t", facts(), "w", "cause", blocks(2000), ReportPack.MAX_SIGN_IN, frame)}) {
            assertEquals(MARKER, lastLine(b));
            assertEquals(1, b.split("asoft-report v1", -1).length - 1);
            assertEquals(1, b.split("<!--", -1).length - 1);
        }
    }

    @Test
    public void neutraliseIsIdempotentAndLeavesPlainTextAlone() {
        String once = ReportDescription.neutralise(NASTY);
        assertEquals(once, ReportDescription.neutralise(once));
        assertEquals("a-- >b", ReportDescription.neutralise("a-->b"));
        assertEquals("plain words, 1 < 2", ReportDescription.neutralise("plain words, 1 < 2"));
        assertEquals("&lt;b>x&lt;/b> &lt;!x &lt;?x", ReportDescription.neutralise("<b>x</b> <!x <?x"));
        assertEquals("", ReportDescription.neutralise(null));
    }

    @Test
    public void anEmptyDescriptionIsStillTheHeadingWithNothingUnderIt() {
        assertEquals("## Description\n\n\n", ReportDescription.markdown(""));
        assertEquals("## Description\n\n\n", ReportDescription.markdown(null));
        assertEquals("## Description\n\n\n", ReportDescription.markdown("  \n "));
        assertEquals("## Description\n\n> a\n>\n> b\n\n", ReportDescription.markdown("a\n\nb"));
    }
}
