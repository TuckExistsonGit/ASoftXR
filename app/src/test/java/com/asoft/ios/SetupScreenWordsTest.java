package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/** The setup screens' words per system: the run page's step list, no helper VM, the stale stopped line. */
public class SetupScreenWordsTest {
    private static HostedSetupPlan plan(String file) throws IOException {
        return HostedSetupPlan.parse(new String(Files.readAllBytes(new File("../setup/" + file).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    @Test
    public void everySystemListsItsOwnStepsAndNoneSaysHelperVm() throws IOException {
        HostedSetupPlan watch = plan("hosted-watch.json"), ios16 = plan("hosted16.json");
        String[][] w = HostedSetupWords.steps(HostedSystem.WATCHOS, watch), i16 = HostedSetupWords.steps(HostedSystem.IOS16, ios16);
        assertEquals(PhoneSetupHosted.STEPS.length - 1, w.length); // (no kit step)
        assertTrue(w[0][1], w[0][1].startsWith("watchOS"));
        assertTrue(i16[0][1], i16[0][1].startsWith("iOS 16"));
        assertTrue(w[0][1], !w[0][1].contains("iOS 27"));
        assertNotEquals(PhoneSetupHosted.STEPS[0][1], w[0][1]);
        for (HostedSystem s : HostedSystem.EVERY) {
            HostedSetupPlan p = s == HostedSystem.WATCHOS ? watch : s == HostedSystem.IOS16 ? ios16 : null;
            for (String[] st : HostedSetupWords.steps(s, p)) {
                assertFalse(s.name + " " + st[1], st[1].contains("helper VM"));
            }
            assertFalse(s.name, HostedSetupWords.details(s, p).contains("helper VM"));
        }
    }

    @Test
    public void aFinishedSetupMakesOnlyItsOwnSystemsStoppedRecordsStale() {
        CrashReport.Record stopped = new CrashReport.Record();
        stopped.kind = CrashReport.SETUP;
        stopped.guest = "watchOS";
        stopped.what = "watchOS setup stopped at Write the manifest";
        assertTrue(CrashReport.staleAfterSetup(stopped, "watchOS"));
        assertFalse(CrashReport.staleAfterSetup(stopped, "iOS 16"));
        CrashReport.Record crash = new CrashReport.Record();
        crash.kind = CrashReport.GUEST;
        crash.guest = "watchOS";
        assertFalse(CrashReport.staleAfterSetup(crash, "watchOS"));
        assertFalse(CrashReport.staleAfterSetup(null, "watchOS"));
    }

    @Test
    public void onlyAWholeSetIsGreen() {
        assertEquals(SetupSection.THERE, SetupSection.how(true, true, true, false, false));
        // files in, the check says "systemos.img is missing": not green
        assertEquals(SetupSection.PROBLEM, SetupSection.how(true, false, true, false, false));
        // not checked yet: neither green nor red
        assertEquals(SetupSection.OFF, SetupSection.how(true, false, false, false, false));
        assertEquals(SetupSection.WORKING, SetupSection.how(false, false, true, true, false));
        assertEquals(SetupSection.OFF, SetupSection.how(false, false, true, false, false));
    }
}
