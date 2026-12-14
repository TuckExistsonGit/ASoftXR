package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedMacAccount.Kind;
import com.asoft.ios.HostedSetupStart.Outcome;

/**
 * What a tap on macOS's Set up does (HostedSetupStart): the checks in their order, each changing nothing; the decision's three answers (ask,
 * go on, refuse); the space in the words; the run's own refusals; and that no personal value of the account reaches a word, a line or a record text.
 */
public class HostedSetupStartTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final HostedSystem M = HostedSystem.MACOS;
    private static final String NAME = "zqunique", REAL = "Zed Qwxy", PASSWORD = "pw-s3cret-xyzzy";
    private HostedSetupPlan plan;
    private File root;
    private final List<String> calls = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        plan = HostedMacFixture.plan(HostedMacFixture.referenceTree());
        root = tmp.newFolder("hostedmac");
    }

    private Outcome check(String gate, IOException preflight, long free, long need) {
        return HostedSetupStart.check(() -> {
            calls.add("gate");
            return gate;
        }, () -> {
            calls.add("decide");
            return HostedMacAccount.decide(root, plan);
        }, () -> {
            calls.add("kits");
            if (preflight != null) {
                throw preflight;
            }
        }, () -> {
            calls.add("free");
            return free;
        }, () -> need, M);
    }

    private HostedMacAccount keep() throws Exception {
        HostedMacAccount a = HostedMacAccount.make(REAL, NAME, PASSWORD.toCharArray(), PASSWORD.toCharArray(), true, new SecureRandom());
        a.write(HostedMacAccount.file(root));
        return a;
    }

    private void store(String record) throws IOException {
        File data = HostedRun.data(root);
        data.mkdirs();
        Files.write(HostedData.store(data).toPath(), new byte[10]);
        if (record != null) {
            HostedStoreSeed.write(data, record);
        }
    }

    @Test
    public void noAccountAsksTheFormAfterEveryCheckPassed() {
        Outcome o = check(null, null, 40_000_000_000L, 25_000_000_000L);
        assertEquals(HostedSetupStart.Kind.ASK, o.kind);
        assertNull(o.words);
        assertEquals(List.of("gate", "decide", "kits", "free"), calls);
    }

    @Test
    public void aKeptAccountGoesOnWithoutAsking() throws Exception {
        keep();
        assertEquals(HostedSetupStart.Kind.GO, check(null, null, 40_000_000_000L, 25_000_000_000L).kind);
    }

    @Test
    public void aStoreMadeFromTheReferenceSeedGoesOnWithTheReferenceAccount() throws Exception {
        store(plan.seed.referenceSeedSha256);
        assertEquals(Kind.REFERENCE, HostedMacAccount.decide(root, plan).kind);
        assertEquals(HostedSetupStart.Kind.GO, check(null, null, 40_000_000_000L, 25_000_000_000L).kind);
    }

    @Test
    public void aStoreThatThisSetupCannotBeTheSeedOfRefusesWithItsWordsAndFetchesNothing() throws Exception {
        store("6".repeat(64));
        Outcome o = check(null, null, 40_000_000_000L, 25_000_000_000L);
        assertEquals(HostedSetupStart.Kind.STOP, o.kind);
        assertEquals(HostedMacAccount.decide(root, plan).reason, o.words);
        assertTrue(o.words.contains("erase the Mac"));
        // the kits and the room were not even asked
        assertEquals(List.of("gate", "decide"), calls);
        // nothing was changed
        assertFalse(HostedMacAccount.file(root).exists());
        assertTrue(HostedData.store(HostedRun.data(root)).isFile());
    }

    @Test
    public void thePhonesGateStopsFirst() throws Exception {
        Outcome o = check("This phone's CPU cannot run it.", null, 40_000_000_000L, 25_000_000_000L);
        assertEquals(HostedSetupStart.Kind.STOP, o.kind);
        assertEquals("This phone's CPU cannot run it.", o.words);
        assertEquals(List.of("gate"), calls);
    }

    @Test
    public void aKitThatIsNotPublishedStopsBeforeThePasswordIsAsked() throws Exception {
        IOException no = new IOException(HostedKit.notPublished(M) + " (the server answers 404 for x.tar).");
        Outcome o = check(null, no, 40_000_000_000L, 25_000_000_000L);
        assertEquals(HostedSetupStart.Kind.STOP, o.kind);
        assertTrue(o.words.startsWith("The macOS helper files are not published yet"));
        assertTrue(OwnAnswer.is(o.words));
        assertEquals(List.of("gate", "decide", "kits"), calls);
    }

    @Test
    public void notEnoughRoomSaysTheNumbers() {
        Outcome o = check(null, null, 9_100_000_000L, 25_300_000_000L);
        assertEquals(HostedSetupStart.Kind.STOP, o.kind);
        assertEquals("Not enough room: 9.1 GB free, about 25.3 GB needed. Free some space, then tap Set up.", o.words);
        assertEquals(List.of("gate", "decide", "kits", "free"), calls);
        // exactly enough is enough
        assertEquals(HostedSetupStart.Kind.ASK, check(null, null, 25_300_000_000L, 25_300_000_000L).kind);
    }

    @Test
    public void theRunRefusesAWholeSetItDidNotMakeAndAnAccountNobodyGave() throws Exception {
        assertTrue(HostedSetupStart.runRefusal(M, true, true, HostedMacAccount.decide(root, plan)).contains("already set up"));
        assertTrue(HostedSetupStart.runRefusal(M, true, false, null).contains("Nothing was changed."));
        String ask = HostedSetupStart.runRefusal(M, false, true, HostedMacAccount.decide(root, plan));
        assertEquals("Set up has not been given the Mac's account yet: tap Set up and fill it in.", ask);
        assertTrue(OwnAnswer.is(ask));
        keep();
        assertNull(HostedSetupStart.runRefusal(M, false, true, HostedMacAccount.decide(root, plan)));
        // once the seed is placed the account does not matter to the run any more
        Files.delete(HostedMacAccount.file(root).toPath());
        assertNull(HostedSetupStart.runRefusal(M, false, false, HostedMacAccount.decide(root, plan)));
        store(null);
        assertNotNull(HostedSetupStart.runRefusal(M, false, true, HostedMacAccount.decide(root, plan)));
    }

    @Test
    public void noPersonalValueReachesAnyTextTheSetupGives() throws Exception {
        HostedMacAccount a = keep();
        List<String> texts = new ArrayList<>();
        // the stops and the lines, with a store that refuses and without
        Outcome go = check(null, null, 40_000_000_000L, 25_000_000_000L);
        texts.add(String.valueOf(go));
        texts.add(String.valueOf(check("gate words", null, 1, 2)));
        texts.add(String.valueOf(check(null, new IOException(HostedKit.notPublished(M)), 1, 2)));
        texts.add(String.valueOf(check(null, null, 1, 2)));
        texts.add(HostedSetupStart.runRefusal(M, true, true, HostedMacAccount.decide(root, plan)));
        texts.add(a.toString());
        // the form's checks never say what was typed
        for (String[] bad : new String[][] {{REAL, "Zqunique"}, {"", NAME}, {REAL, "_" + NAME}, {REAL, "root"}}) {
            texts.add(HostedMacAccount.problem(bad[0], bad[1], PASSWORD.toCharArray(), (PASSWORD + "x").toCharArray()));
        }
        texts.add(HostedMacAccount.problem(REAL, NAME, "abc".toCharArray(), "abc".toCharArray()));
        texts.add(HostedMacAccount.problem(REAL, NAME, PASSWORD.toCharArray(), (PASSWORD + "x").toCharArray()));
        try {
            HostedMacAccount.make(REAL, "Zqunique", PASSWORD.toCharArray(), PASSWORD.toCharArray(), true, new SecureRandom());
        } catch (HostedMacAccount.Refused e) {
            texts.add(e.getMessage());
        }
        // the setup card's lines and the record's step labels for a run that has the account kept
        HostedSetupHome.Facts f = new HostedSetupHome.Facts();
        f.started = true;
        f.error = "It stopped.";
        texts.add(HostedSetupHome.line(f).text());
        f.error = null;
        texts.add(HostedSetupHome.line(f).text());
        f.started = false;
        f.imageProblem = HostedSetupText.NOTHING;
        texts.add(HostedSetupHome.line(f).text());
        for (String[] st : HostedSetupWords.steps(M, plan)) {
            texts.add(st[1]);
            texts.add(SetupRecord.label("hostedmac", "hostedmac:" + st[0]));
        }
        texts.add(HostedSetupWords.details(M, plan));
        texts.add(HostedSetupWords.storeNote(M, 5_000_000_000L));
        texts.add(HostedSetupWords.removeText(M, "20 GB", true, 5_000_000_000L));
        assertTrue(texts.size() > 20);
        for (String t : texts) {
            if (t == null) {
                continue;
            }
            for (String secret : new String[] {NAME, REAL, PASSWORD, "Zed", "Qwxy", "xyzzy", a.guid, a.salt, a.entropy, a.kcpassword}) {
                assertFalse("'" + t + "' says " + secret, t.contains(secret));
            }
        }
    }
}
