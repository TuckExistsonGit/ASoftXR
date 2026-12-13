package com.asoft.ios;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ActivityTextTest {
    @Test
    public void noRecordedReasonSaysItStoppedByItself() {
        assertEquals("It stopped by itself. The app recorded no reason.", ActivityText.sentence(CrashReport.GUEST, false, ""));
        assertEquals("It crashed. The app recorded no reason.", ActivityText.sentence(CrashReport.GUEST, true, null));
    }

    @Test
    public void aRecordedCauseIsQuoted() {
        assertEquals("The setup stopped: not enough room.", ActivityText.sentence(CrashReport.SETUP, false, "not enough room"));
    }

    @Test
    public void theSecondLineSkipsACauseTheTitleAlreadyHas() {
        assertEquals("Today", ActivityText.sub("Today", "", "iOS 26 crashed"));
        assertEquals("Today", ActivityText.sub("Today", "crashed", "iOS 26 crashed"));
        assertEquals("Today \u00b7 out of memory", ActivityText.sub("Today", "out of memory", "iOS 26 crashed"));
    }

    @Test
    public void aLongSummaryIsSplitAtItsColon() {
        String s = "The app was closed by Android while iOS 27 was running: killed (signal 9), usually Android freeing memory";
        assertEquals("The app was closed by Android while iOS 27 was running", ActivityText.title(s));
        assertEquals("killed (signal 9), usually Android freeing memory", ActivityText.rest(s, "x"));
        assertEquals("iOS 27 crashed", ActivityText.title("iOS 27 crashed"));
        assertEquals("the kernel panicked", ActivityText.rest("iOS 27 crashed", "the kernel panicked"));
        assertEquals("", ActivityText.rest("iOS 27 crashed", "crashed"));
        assertEquals("", ActivityText.rest("iOS 27 crashed", null));
    }
}
