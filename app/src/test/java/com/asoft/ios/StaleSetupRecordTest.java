package com.asoft.ios;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** A set that is gone leaves no stopped-setup line and no Resume (CrashReport.staleSetupRecord, PhoneSetupHosted.resumable). */
public class StaleSetupRecordTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static CrashReport.Record record(String kind, String guest) {
        CrashReport.Record r = new CrashReport.Record();
        r.kind = kind;
        r.guest = guest;
        return r;
    }

    @Test
    public void aSetupRecordWithoutFilesAndWithoutARunIsNotShown() {
        CrashReport.Record r = record(CrashReport.SETUP, "watchOS");
        assertTrue(CrashReport.staleSetupRecord(r, false, false));
        // files still there: a failed setup the user can resume
        assertFalse(CrashReport.staleSetupRecord(r, true, false));
        // a run is going: not stale
        assertFalse(CrashReport.staleSetupRecord(r, false, true));
        // not a setup record, or none
        assertFalse(CrashReport.staleSetupRecord(record(CrashReport.GUEST, "watchOS"), false, false));
        assertFalse(CrashReport.staleSetupRecord(null, false, false));
    }

    @Test
    public void aFailedUpdatesRecordIsStaleOnceAnUpdateOfThatSystemWorked() {
        // a failed update writes a setup record of its system ("iOS 16 setup stopped at Make iOS 16's kernel collection"); the finished
        // update (SetupService, like a finished setup) clears it for that system only
        assertTrue(CrashReport.staleAfterSetup(record(CrashReport.SETUP, "iOS 16"), "iOS 16"));
        assertFalse(CrashReport.staleAfterSetup(record(CrashReport.SETUP, "watchOS"), "iOS 16"));
        assertFalse(CrashReport.staleAfterSetup(record(CrashReport.GUEST, "iOS 16"), "iOS 16"));
    }

    @Test
    public void markersAloneAreNotASetupToResume() {
        assertFalse(PhoneSetupHosted.resumable(true, false, false));
        assertTrue(PhoneSetupHosted.resumable(true, false, true));
        assertFalse(PhoneSetupHosted.resumable(false, false, true));
        assertFalse(PhoneSetupHosted.resumable(true, true, true));
    }

    @Test
    public void theWorkFolderWithOnlyStepMarkersHoldsNothingMore() throws IOException {
        File work = tmp.newFolder("setup");
        assertFalse(PhoneSetupHosted.workHoldsMore(work));
        File phone = new File(work, "phone");
        assertTrue(phone.mkdirs());
        Files.write(new File(phone, "fetch.done").toPath(), new byte[] {'1'});
        Files.write(new File(phone, "decrypt.done").toPath(), new byte[] {'1'});
        assertFalse(PhoneSetupHosted.workHoldsMore(work));
        assertFalse(PhoneSetupHosted.workHoldsMore(new File(work, "nothing")));
    }

    @Test
    public void aKitOrAPartialFileInTheWorkFolderIsASetupWithFiles() throws IOException {
        File work = tmp.newFolder("setup2");
        Files.write(new File(work, "kit.tar.part").toPath(), new byte[] {'1'});
        assertTrue(PhoneSetupHosted.workHoldsMore(work));
        File work2 = tmp.newFolder("setup3");
        File phone = new File(work2, "phone");
        assertTrue(phone.mkdirs());
        Files.write(new File(phone, "seed.tmp").toPath(), new byte[] {'1'});
        assertTrue(PhoneSetupHosted.workHoldsMore(work2));
    }
}
