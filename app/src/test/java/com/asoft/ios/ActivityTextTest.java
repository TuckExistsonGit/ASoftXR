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
}
