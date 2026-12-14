package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedMacAccount.Kind;

/** The Mac's account: the form's checks, the derivations (equal to the reference account's), the file, the question before a setup, and what is kept. */
public class HostedMacAccountTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private HostedSetupPlan plan;
    private File root;
    private static final String NAME = "zqunique", REAL = "Zed Qwxy", PASSWORD = "pw-s3cret-xyzzy";

    @Before
    public void setUp() throws Exception {
        plan = HostedMacFixture.plan(HostedMacFixture.referenceTree());
        root = tmp.newFolder("hostedmac");
    }

    private static char[] pw(String s) {
        return s.toCharArray();
    }

    private HostedMacAccount make(String real, String name, String password, boolean login) throws Exception {
        return HostedMacAccount.make(real, name, pw(password), pw(password), login, new SecureRandom());
    }

    // -- the derivations --------------------------------------------------------------------------------------------

    @Test
    public void thePasswordOfTheReferenceAccountGivesItsPbkdf2AndItsKcpassword() throws Exception {
        HostedMacAccount ref = HostedMacAccount.reference(plan);
        assertNotNull(ref);
        assertEquals("asoft", ref.name);
        assertEquals("ASoftware", ref.realname);
        // the values the old script derived for asoft/asoft (setup_seed-recovered.py), which gave the set b9c7b6f5...
        byte[] salt = Unpack.hex(ref.salt);
        assertEquals(ref.entropy, HostedMacAccount.hex(HostedMacAccount.pbkdf2("asoft".getBytes(StandardCharsets.UTF_8), salt, 50000)));
        assertEquals(ref.kcpassword, HostedMacAccount.hex(HostedMacAccount.kcpassword("asoft".getBytes(StandardCharsets.UTF_8))));
        assertEquals("1cfa3d45a6bcddeaa3b91f7d", ref.kcpassword);
        assertEquals("10EECE6C-D44F-B2E1-491D-DD5410049153", ref.guid);
        assertTrue(ref.isReference(plan));
        assertEquals(HostedMacFixture.REFERENCE_ACCOUNT().get("entropy"), ref.entropy);
    }

    @Test
    public void kcpasswordIsPaddedToWholeTwelves() {
        assertEquals(12, HostedMacAccount.kcpassword(new byte[11]).length);
        assertEquals(24, HostedMacAccount.kcpassword(new byte[12]).length);
        assertEquals(12, HostedMacAccount.kcpassword(new byte[4]).length);
    }

    // -- the form -----------------------------------------------------------------------------------------------------

    @Test
    public void aGoodFormMakesAnAccountWithRandomGuidAndSaltAndWipesThePassword() throws Exception {
        char[] one = pw(PASSWORD), two = pw(PASSWORD);
        HostedMacAccount a = HostedMacAccount.make(REAL, NAME, one, two, true, new SecureRandom());
        assertEquals(NAME, a.name);
        assertEquals(REAL, a.realname);
        assertTrue(a.guid.matches("[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}"));
        assertEquals(64, a.salt.length());
        assertEquals(256, a.entropy.length());
        assertTrue(a.autoLogin());
        assertEquals(HostedMacAccount.hex(HostedMacAccount.pbkdf2(PASSWORD.getBytes(StandardCharsets.UTF_8), Unpack.hex(a.salt), 50000)), a.entropy);
        assertArrayEquals(new char[one.length], one);
        assertArrayEquals(new char[two.length], two);
        HostedMacAccount b = make(REAL, NAME, PASSWORD, true);
        assertNotEquals(a.guid, b.guid);
        assertNotEquals(a.salt, b.salt);
        assertNotEquals(a.entropy, b.entropy);
        assertNull(make(REAL, NAME, PASSWORD, false).kcpassword);
    }

    @Test
    public void everyRefusalSaysWhatToChangeAndNothingAboutWhatWasTyped() throws Exception {
        List<String> said = new ArrayList<>();
        for (String bad : new String[] {"", "Root", "root", "daemon", "nobody", "guest", "admin", "staff", "wheel", "everyone", "shared", "_www", "postfix", "windowserver", "lpadmin", "www", "1abc",
                "a b", "Zq", "x".repeat(32), "ça"}) {
            String why = HostedMacAccount.nameProblem(bad);
            assertNotNull("'" + bad + "' is refused", why);
            assertFalse(why, !bad.isEmpty() && why.contains(bad) && bad.length() > 2);
            said.add(why);
        }
        assertNull(HostedMacAccount.nameProblem("a"));
        assertNull(HostedMacAccount.nameProblem("x".repeat(31)));
        assertNull(HostedMacAccount.nameProblem("ab-c_d9"));
        assertNotNull(HostedMacAccount.realnameProblem(""));
        assertNotNull(HostedMacAccount.realnameProblem("   "));
        assertNotNull(HostedMacAccount.realnameProblem("a\nb"));
        assertNotNull(HostedMacAccount.realnameProblem("x".repeat(256)));
        assertNull(HostedMacAccount.realnameProblem("x".repeat(255)));
        assertNull(HostedMacAccount.realnameProblem("Ömer Çağ"));
        assertNotNull(HostedMacAccount.passwordProblem(pw("abc"), pw("abc")));
        assertNotNull(HostedMacAccount.passwordProblem(pw("abcd"), pw("abce")));
        assertNotNull(HostedMacAccount.passwordProblem(pw("ab\tcd"), pw("ab\tcd")));
        assertNull(HostedMacAccount.passwordProblem(pw("abcd"), pw("abcd")));
        HostedMacAccount.Refused r = assertThrows(HostedMacAccount.Refused.class, () -> make(REAL, "root", PASSWORD, true));
        assertFalse(r.getMessage().contains(PASSWORD));
        r = assertThrows(HostedMacAccount.Refused.class,
                () -> HostedMacAccount.make(REAL, NAME, pw(PASSWORD), pw(PASSWORD + "x"), true, new SecureRandom()));
        assertFalse(r.getMessage(), r.getMessage().contains(PASSWORD) || r.getMessage().contains(NAME));
    }

    @Test
    public void theSuggestedNameIsPlainLettersFromTheFullName() {
        assertEquals("omercag", HostedMacAccount.suggest("Ömer Çağ"));
        assertEquals("ipeksahin", HostedMacAccount.suggest("İpek Şahin"));
        assertEquals("isik", HostedMacAccount.suggest("Işık"));
        assertEquals("jose", HostedMacAccount.suggest("José"));
        assertEquals("ab12", HostedMacAccount.suggest("  1 a-b 12"));
        assertEquals("", HostedMacAccount.suggest("***"));
        assertEquals("", HostedMacAccount.suggest(null));
        assertEquals(31, HostedMacAccount.suggest("x".repeat(60)).length());
        assertNull(HostedMacAccount.nameProblem(HostedMacAccount.suggest("Ömer Çağ")));
    }

    // -- the file -----------------------------------------------------------------------------------------------------

    /** The account file decides the seed's bytes: one from before the wallpaper must stay as it was, or a set made again would not fit the Mac's data. */
    @Test
    public void aNewMacStartsWithTheStillWallpaperAndAnOldAccountStaysAsItWas() throws Exception {
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        assertEquals("sequoia", a.wallpaper);
        assertEquals("sequoia", HostedMacAccount.parse(a.toJson()).wallpaper);
        String old = a.toJson().replace(",\n \"wallpaper\": \"sequoia\"", "");
        assertFalse(old, old.contains("wallpaper"));
        HostedMacAccount b = HostedMacAccount.parse(old);
        assertNull(b.wallpaper);
        assertEquals(old, b.toJson());
        assertNull(HostedMacAccount.reference(plan).wallpaper);
        for (String bad : new String[] {"\"aerial\"", "null", "1"}) {
            assertThrows(bad, java.io.IOException.class, () -> HostedMacAccount.parse(a.toJson().replace("\"sequoia\"", bad)));
        }
    }

    /** Same rule as the wallpaper: the key is for new accounts, one without it must give the seed it always gave. */
    @Test
    public void aNewMacDoesNotReopenWindowsAndAnOldAccountStaysAsItWas() throws Exception {
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        assertEquals(Boolean.FALSE, a.reopenWindows);
        assertEquals(Boolean.FALSE, HostedMacAccount.parse(a.toJson()).reopenWindows);
        String old = a.toJson().replace(",\n \"reopenWindows\": false", "");
        assertFalse(old, old.contains("reopenWindows"));
        HostedMacAccount b = HostedMacAccount.parse(old);
        assertNull(b.reopenWindows);
        assertEquals(old, b.toJson());
        assertNull(HostedMacAccount.reference(plan).reopenWindows);
        for (String bad : new String[] {"true", "null", "1", "\"no\""}) {
            assertThrows(bad, java.io.IOException.class, () -> HostedMacAccount.parse(a.toJson().replace("\"reopenWindows\": false", "\"reopenWindows\": " + bad)));
        }
    }

    @Test
    public void theFileRoundTripsHoldsNoPasswordAndIsOwnerOnlyWhereTheSystemHasIt() throws Exception {
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        File f = HostedMacAccount.file(root);
        a.write(f);
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        assertFalse(text.contains(PASSWORD));
        Map<?, ?> m = (Map<?, ?>) MiniJson.parse(text);
        assertEquals(1.0, m.get("format"));
        assertEquals(NAME, m.get("name"));
        assertEquals(50000.0, m.get("iterations"));
        assertEquals(java.util.Arrays.asList("format", "name", "realname", "guid", "salt", "iterations", "entropy", "kcpassword", "wallpaper", "reopenWindows"),
                new ArrayList<>(((Map<?, ?>) m).keySet()));
        HostedMacAccount b = HostedMacAccount.read(f);
        assertEquals(a.entropy, b.entropy);
        assertEquals(a.kcpassword, b.kcpassword);
        assertEquals(a.guid, b.guid);
        assertFalse(new File(f.getPath() + ".part").exists());
        try {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath())));
        } catch (UnsupportedOperationException e) {
            // (a file system with no permissions: nothing to hold)
        }
        // no autologin: kcpassword is null in the file
        make(REAL, NAME, PASSWORD, false).write(f);
        assertTrue(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("\"kcpassword\": null"));
        assertFalse(HostedMacAccount.read(f).autoLogin());
        // a file that is not an account asks again
        Files.write(f.toPath(), "{\"format\": 1}".getBytes(StandardCharsets.UTF_8));
        assertNull(HostedMacAccount.read(f));
        assertNull(HostedMacAccount.read(new File(root, "none.json")));
    }

    @Test
    public void nothingThatTheAccountHoldsIsInAnyTextItGives() throws Exception {
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        List<String> texts = new ArrayList<>();
        texts.add(a.toString());
        texts.add(HostedMacAccount.decide(root, plan).toString());
        for (String broken : new String[] {"{}", "[]", "{\"format\": 1, \"name\": \"" + NAME + "\"}",
                a.toJson().replace("\"iterations\": 50000", "\"iterations\": 9")}) {
            IOException e = assertThrows(IOException.class, () -> HostedMacAccount.parse(broken));
            texts.add(e.getMessage());
        }
        // the answer check and the logs of the seed job
        texts.add(HostedSeedJob.compareWithReference(plan, "ab".repeat(32), 5, new ArrayList<>(), false));
        texts.add(HostedSeedJob.failureText(HostedSystem.MACOS, 3, "hostedmac-fail x: y", "z"));
        for (String t : texts) {
            for (String secret : new String[] {NAME, REAL, PASSWORD, a.guid, a.salt, a.entropy, a.kcpassword}) {
                assertFalse("'" + t + "' says " + secret, t.contains(secret));
            }
        }
        // a store's refusal and the result's refusal name no account either
        File data = HostedRun.data(root);
        data.mkdirs();
        Files.write(HostedData.store(data).toPath(), new byte[10]);
        for (String t : new String[] {HostedMacAccount.decide(root, plan).reason, HostedSeedJob.resultRefusal(root, plan, "00".repeat(32))}) {
            assertNotNull(t);
            for (String secret : new String[] {NAME, REAL, PASSWORD, a.guid, a.salt, a.entropy}) {
                assertFalse(t, t.contains(secret));
            }
        }
    }

    // -- the question before a setup -------------------------------------------------------------------------------------

    private void store(String record) throws IOException {
        File data = HostedRun.data(root);
        data.mkdirs();
        Files.write(HostedData.store(data).toPath(), new byte[10]);
        if (record != null) {
            HostedStoreSeed.write(data, record);
        }
    }

    @Test
    public void withNoStoreTheFormAsksUnlessAnUnfinishedSetupKeptAnAccount() throws Exception {
        assertEquals(Kind.ASK, HostedMacAccount.decide(root, plan).kind);
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        a.write(HostedMacAccount.file(root));
        HostedMacAccount.Decision d = HostedMacAccount.decide(root, plan);
        assertEquals(Kind.KEPT, d.kind);
        assertEquals(a.entropy, d.account.entropy);
        assertNull(d.reason);
    }

    @Test
    public void aStoreMadeFromTheKeptAccountsSeedUsesTheKeptAccountAgain() throws Exception {
        HostedMacAccount a = make(REAL, NAME, PASSWORD, true);
        a.write(HostedMacAccount.file(root));
        String seed = "5".repeat(64);
        HostedMacAccount.writeSeedRecord(root, seed);
        store(seed);
        HostedMacAccount.Decision d = HostedMacAccount.decide(root, plan);
        assertEquals(Kind.KEPT, d.kind);
        assertEquals(a.entropy, d.account.entropy);
    }

    @Test
    public void aStoreMadeFromTheReferenceSeedUsesTheReferenceAccount() throws Exception {
        store(plan.seed.referenceSeedSha256);
        HostedMacAccount.Decision d = HostedMacAccount.decide(root, plan);
        assertEquals(Kind.REFERENCE, d.kind);
        assertTrue(d.account.isReference(plan));
        // a kept account that is not that seed's does not change it
        make(REAL, NAME, PASSWORD, true).write(HostedMacAccount.file(root));
        assertEquals(Kind.REFERENCE, HostedMacAccount.decide(root, plan).kind);
    }

    @Test
    public void aStoreOfAnyOtherSeedOrWithNoRecordRefusesAndNamesTheWayOut() throws Exception {
        store("6".repeat(64));
        HostedMacAccount.Decision d = HostedMacAccount.decide(root, plan);
        assertEquals(Kind.REFUSED, d.kind);
        assertTrue(d.reason, d.reason.contains("erase the Mac first") && d.reason.contains("Nothing was changed"));
        assertNull(d.account);
        // the account the record names but no account.json: the file is gone, so it cannot be used again
        HostedMacAccount.writeSeedRecord(root, "6".repeat(64));
        assertEquals(Kind.REFUSED, HostedMacAccount.decide(root, plan).kind);
        // no record at all
        HostedStoreSeed.forget(HostedRun.data(root));
        d = HostedMacAccount.decide(root, plan);
        assertEquals(Kind.REFUSED, d.kind);
        assertTrue(d.reason, d.reason.contains("no note"));
        // nothing was erased or replaced
        assertTrue(HostedData.store(HostedRun.data(root)).isFile());
    }

    // -- Cancel, Remove, Erase -----------------------------------------------------------------------------------------------

    private void kept() throws Exception {
        make(REAL, NAME, PASSWORD, true).write(HostedMacAccount.file(root));
    }

    private void placed() throws IOException {
        File image = HostedRun.image(root);
        image.mkdirs();
        Files.write(new File(image, "data.seed").toPath(), new byte[3]);
        HostedMacAccount.writeSeedRecord(root, "7".repeat(64));
    }

    @Test
    public void cancelDeletesTheAccountOnlyWhenNoSeedWasPlacedAndNoStoreIsThere() throws Exception {
        kept();
        assertTrue(HostedMacAccount.cancel(root));
        assertFalse(HostedMacAccount.file(root).exists());
        kept();
        store(null);
        assertFalse(HostedMacAccount.cancel(root));
        assertTrue(HostedMacAccount.file(root).exists());
        HostedData.erase(HostedRun.data(root), f -> 0L);
        placed();
        assertFalse(HostedMacAccount.cancel(root));
        assertTrue(HostedMacAccount.file(root).exists());
    }

    @Test
    public void removeDeletesBothFilesUnlessAStoreIsThere() throws Exception {
        kept();
        placed();
        store(null);
        assertFalse(HostedMacAccount.remove(root));
        assertTrue(HostedMacAccount.file(root).exists() && HostedMacAccount.seedRecord(root).exists());
        HostedData.erase(HostedRun.data(root), f -> 0L);
        assertTrue(HostedMacAccount.remove(root));
        assertFalse(HostedMacAccount.file(root).exists() || HostedMacAccount.seedRecord(root).exists());
    }

    @Test
    public void eraseKeepsBothFilesWhileTheSetIsThereAndDeletesThemElse() throws Exception {
        kept();
        placed();
        assertFalse(HostedMacAccount.erase(root));
        assertTrue(HostedMacAccount.file(root).exists() && HostedMacAccount.seedRecord(root).exists());
        new File(HostedRun.image(root), "data.seed").delete();
        assertTrue(HostedMacAccount.erase(root));
        assertFalse(HostedMacAccount.file(root).exists() || HostedMacAccount.seedRecord(root).exists());
    }
}
