package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedCurrency.Part;
import com.asoft.ios.HostedCurrency.Result;
import com.asoft.ios.HostedCurrency.State;

/**
 * The guest card's path: HostedGuestFacts.fill (what HostedGuestPanel.apply runs) into HostedHomeState.decide, for iOS 16 and the
 * watch: the card says the kernel needs an update, and shows the first-start note once no update waits.
 */
public class HostedGuestFactsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final HostedGuestFacts.Words WORDS = (id, args) -> "str" + id;

    private static HostedHomeState.Facts base(HostedSystem s) {
        HostedHomeState.Facts f = new HostedHomeState.Facts();
        f.system = s;
        f.checked = true;
        f.setWhole = true;
        f.imageName = s.name;
        f.imageBytes = 9L << 30;
        return f;
    }

    private static PhoneSetupHosted.UpdateState kernelOld(HostedSystem s, boolean waived) {
        Result r = new Result(new Part(State.OLD, "the kernel"), new Part(State.CURRENT, "the seed"));
        return new PhoneSetupHosted.UpdateState(new HostedUpdate.Action(true, false, false, r, s), null, null, waived);
    }

    private static PhoneSetupHosted.UpdateState current(HostedSystem s) {
        Result r = new Result(new Part(State.CURRENT, "the kernel"), new Part(State.CURRENT, "the seed"));
        return new PhoneSetupHosted.UpdateState(new HostedUpdate.Action(false, false, false, r, s), null, null, false);
    }

    @Test
    public void anOldKernelIsSaidOnTheCardForBothGuests() {
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS}) {
            HostedHomeState.Facts f = base(s);
            HostedGuestFacts.fill(f, s, true, kernelOld(s, false), true, false, false, "draws", WORDS);
            HostedHomeState.State st = HostedHomeState.decide(f);
            assertEquals(s.name, "str" + R.string.guest_card_update_kernel_metal, st.line);
            // the update comes before a start, as iOS 27's and macOS's: the button is Update, not Start
            assertEquals(SystemLine.Kind.UPDATE, st.kind);
            assertEquals(HostedHomeState.Action.UPDATE, st.action);
            assertEquals(HostedUpdate.BUTTON, st.button);
            assertFalse(st.ready);
            // the first-start note waits for the kernel: not Metal yet
            assertNull(f.cardNote);

            HostedHomeState.Facts cpu = base(s);
            HostedGuestFacts.fill(cpu, s, true, kernelOld(s, false), false, false, false, "draws", WORDS);
            assertEquals("str" + R.string.guest_card_update_kernel, HostedHomeState.decide(cpu).line);
        }
    }

    @Test
    public void iosSevensUpdateIsOnItsCardAndASetThatCannotBeUpdatedSaysSoAndStarts() {
        HostedSystem s = HostedSystem.IOS7;
        Result r = new Result(new Part(State.CURRENT, "the kernel"), new Part(State.NOT_KNOWN, "the kit"));
        HostedHomeState.Facts f = base(s);
        HostedGuestFacts.fill(f, s, true, new PhoneSetupHosted.UpdateState(new HostedUpdate.Action(false, true, false, r, s), null, null, false),
                false, false, false, "draws", WORDS);
        HostedHomeState.State st = HostedHomeState.decide(f);
        assertEquals(HostedHomeState.Action.UPDATE, st.action);
        assertEquals("A few minutes.", st.line);
        assertTrue(st.full, st.full.contains("apps and data stay"));
        f = base(s);
        HostedGuestFacts.fill(f, s, true, new PhoneSetupHosted.UpdateState(new HostedUpdate.Action(false, false, true, r, s), null, null, false),
                false, false, false, "draws", WORDS);
        st = HostedHomeState.decide(f);
        assertTrue(st.ready);
        assertTrue(st.full, st.full.contains("It is not known which version of the app made this set"));
    }

    @Test
    public void theFirstStartNoteIsOnTheCardOnceNoUpdateWaits() {
        HostedHomeState.Facts f = base(HostedSystem.IOS16);
        HostedGuestFacts.fill(f, HostedSystem.IOS16, true, current(HostedSystem.IOS16), true, true, false, "draws", WORDS);
        HostedHomeState.State st = HostedHomeState.decide(f);
        assertEquals("str" + R.string.first_start_shaders_ios16, st.line);
        assertTrue(f.extra.endsWith("str" + R.string.first_start_shaders_ios16));
        // the same on a watch, and with no update check at all
        HostedHomeState.Facts w = base(HostedSystem.WATCHOS);
        HostedGuestFacts.fill(w, HostedSystem.WATCHOS, true, null, true, true, false, "", WORDS);
        assertEquals("str" + R.string.first_start_shaders_watch, HostedHomeState.decide(w).line);
    }

    @Test
    public void noNoteAfterAMetalStartOrWithoutMetalAndALastRunComesBack() {
        HostedHomeState.Facts made = base(HostedSystem.IOS16);
        made.lastRun = "Last run, today 15:58";
        HostedGuestFacts.fill(made, HostedSystem.IOS16, true, current(HostedSystem.IOS16), true, true, true, "draws", WORDS);
        assertNull(made.cardNote);
        assertEquals("Last run, today 15:58", HostedHomeState.decide(made).line);
        HostedHomeState.Facts cpu = base(HostedSystem.IOS16);
        HostedGuestFacts.fill(cpu, HostedSystem.IOS16, true, current(HostedSystem.IOS16), false, false, false, "draws", WORDS);
        assertNull(cpu.cardNote);
        // a failed start and a set that is not whole keep their own words
        HostedHomeState.Facts failed = base(HostedSystem.IOS16);
        failed.startError = "it broke";
        HostedGuestFacts.fill(failed, HostedSystem.IOS16, true, current(HostedSystem.IOS16), true, true, false, "draws", WORDS);
        assertEquals("it broke", HostedHomeState.decide(failed).line);
    }

    @Test
    public void aWaivedUpdateShowsNoUpdateLineAndTheCardIsStartAgain() {
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS}) {
            HostedHomeState.Facts f = base(s);
            HostedGuestFacts.fill(f, s, true, kernelOld(s, true), true, false, false, "x", WORDS);
            assertNull(f.updateLine);
            // "Start without the update": the set starts as it is (the service then draws on the CPU: metalNeedsKernel)
            HostedHomeState.State st = HostedHomeState.decide(f);
            assertTrue(s.name, st.ready);
            assertEquals(SystemLine.Kind.READY, st.kind);
            assertEquals(HostedHomeState.Action.START, st.action);
        }
    }

    @Test
    public void anUpdateThatDidNotFinishSaysSoAndStillWaits() {
        // a failed or refused update (no network, Apple's kernel too big to fetch): the card says the last try did not finish and
        // keeps Update; the panel's Details then offers "Start without the update…" (HostedGuestPanel.detailRows)
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS}) {
            Result r = new Result(new Part(State.OLD, "the kernel"), new Part(State.CURRENT, "the seed"));
            PhoneSetupHosted.UpdateState us = new PhoneSetupHosted.UpdateState(new HostedUpdate.Action(true, false, false, r, s), null,
                    HostedUpdate.kernelcacheFailed(null, "no network"), false);
            HostedHomeState.Facts f = base(s);
            HostedGuestFacts.fill(f, s, true, us, true, false, false, "x", WORDS);
            HostedHomeState.State st = HostedHomeState.decide(f);
            assertEquals(HostedUpdate.LAST_TRY_LINE, st.line);
            assertEquals(SystemLine.Kind.UPDATE, st.kind);
            assertTrue(st.full, st.full.contains(HostedUpdate.WAIVE_ITEM));
        }
    }

    @Test
    public void aWatchManifestIsCheckedWithTheWatchsRolesNotIosOnes() throws Exception {
        File image = tmp.newFolder("image"), stage = tmp.newFolder("stage");
        String[][] files = {{"data.seed", "data-seed"}, {"kernel.kc", "kernel"}, {"os.img", "os"}, {"trust/static.trustcache", "trust-static"}};
        StringBuilder list = new StringBuilder();
        for (String[] f : files) {
            File file = new File(f[0].equals("kernel.kc") ? stage : image, f[0]);
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), new byte[] {1, 2, 3});
            list.append(list.length() == 0 ? "" : ",").append("{\"path\":\"").append(f[0]).append("\",\"role\":\"").append(f[1])
                    .append("\",\"size\":3}");
        }
        String text = "{\"format\":1,\"os\":\"watchOS\",\"files\":[" + list + "]}";
        // the manifest of a PC-made watch set: no systemos, no app
        assertTrue(HostedUpdate.checkStaged(HostedSystem.WATCHOS, image, stage, text).problem, HostedUpdate.checkStaged(HostedSystem.WATCHOS, image, stage, text).ok);
        HostedImage.Check ios = HostedImage.parse(image, stage, text);
        assertFalse(ios.ok);
        assertTrue(ios.problem, ios.problem.contains("systemos"));
        // iOS 16 keeps the full list
        assertFalse(HostedUpdate.checkStaged(HostedSystem.IOS16, image, stage, text).ok);
        // and the update's own system, not a default, is what decide gives
        Result r = new Result(new Part(State.OLD, "k"), new Part(State.CURRENT, "s"));
        assertEquals(HostedSystem.WATCHOS, HostedUpdate.decide(r, null, false, HostedSystem.WATCHOS).system);
    }

    @Test
    public void theKernelcacheDownloadWordsNameTheSize() {
        assertTrue(HostedUpdate.inputDownload(23_390_449L), HostedUpdate.inputDownload(23_390_449L).equals("downloads about 23 MB from Apple"));
    }

    @Test
    public void theGuestCardDetailsNameTheKernelcacheDownloadOnlyWhenItIsFetched() {
        Result r = new Result(new Part(State.OLD, "the kernel"), new Part(State.CURRENT, "the seed"));
        HostedUpdate.Action a = new HostedUpdate.Action(true, false, false, r, HostedSystem.IOS16);
        HostedHomeState.Facts f = base(HostedSystem.IOS16);
        HostedGuestFacts.fill(f, HostedSystem.IOS16, true, new PhoneSetupHosted.UpdateState(a, null, null, false, false, 23_390_449L),
                true, false, false, "x", WORDS);
        assertTrue(f.updateText, f.updateText.contains("downloads about 23 MB from Apple"));
        HostedHomeState.Facts g = base(HostedSystem.IOS16);
        HostedGuestFacts.fill(g, HostedSystem.IOS16, true, new PhoneSetupHosted.UpdateState(a, null, null, false, false, 0),
                true, false, false, "x", WORDS);
        assertFalse(g.updateText, g.updateText.contains("MB"));
    }
}
