package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;

import org.junit.Test;

public class OldQemuTextTest {
    private static OldQemuInstall.Found found(OldQemuInstall.System s, long bytes) {
        return new OldQemuInstall.Found(s, new ArrayList<File>(), bytes);
    }

    @Test
    public void noticeNamesWhatWasFoundAndItsSize() {
        assertEquals("iOS 26 from an older version is still on this phone (23.4 GB). This version cannot open it. "
                + "Delete it to free the space; iOS 27 replaces it.", OldQemuText.notice(found(OldQemuInstall.System.IOS26, 23_400_000_000L)));
        assertEquals("watchOS from an older version is still on this phone (850 MB). This version cannot open it. Delete it to free the space.",
                OldQemuText.notice(found(OldQemuInstall.System.WATCHOS, 850_000_000L)));
    }

    @Test
    public void theQuestionSaysEverythingIsLostForGood() {
        String m = OldQemuText.confirmMessage(found(OldQemuInstall.System.IOS26, 5_000_000_000L), Brand.NAME);
        assertTrue(m, m.contains("(photos, files, apps, settings) is deleted for good"));
        assertTrue(m, m.contains(Brand.NAME + " cannot open it any more"));
        assertFalse(m, m.contains("installed fresh"));
        for (OldQemuInstall.System s : new OldQemuInstall.System[] {OldQemuInstall.System.IOS16, OldQemuInstall.System.WATCHOS}) {
            String x = OldQemuText.confirmMessage(found(s, 5_000_000_000L), Brand.NAME);
            assertTrue(x, x.contains("installed fresh from Apple on this phone; nothing is carried over"));
        }
        assertEquals("Delete iOS 16 from this phone?", OldQemuText.confirmTitle(found(OldQemuInstall.System.IOS16, 1)));
    }
}
