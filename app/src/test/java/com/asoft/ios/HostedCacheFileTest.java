package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * The cache file tables' pins and their use (HostedCacheFile): which starts get the two settings. The repository's own runtime.json,
 * assets and plans (setup/hosted27.json, hosted16.json, hosted-watch.json) are read, so a change of one without the others fails here.
 */
public class HostedCacheFileTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String WORDS = "asoft-jobs-cache=1 launchd_unsecure_cache=1 asoft-vm-16k=1";

    private static File find(String... names) {
        for (String n : names) {
            if (new File(n).isFile()) {
                return new File(n);
            }
        }
        throw new AssertionError("not found: " + names[0]);
    }

    private static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static String runtime() throws IOException {
        return text(find("src/main/assets/hosted/runtime.json", "app/src/main/assets/hosted/runtime.json"));
    }

    private static File asset() {
        return asset(HostedCacheFile.IOS27);
    }

    private static File asset(HostedCacheFile.Table t) {
        return find("src/main/assets/" + t.asset(), "app/src/main/assets/" + t.asset());
    }

    private static HostedDepac.Subject good() throws IOException {
        return good("hosted27.json");
    }

    private static HostedDepac.Subject good(String plan) throws IOException {
        return HostedDepac.ofSetup(text(find("../setup/" + plan, "setup/" + plan)), "");
    }

    private static HostedSetupPlan plan(String name) throws IOException {
        return HostedSetupPlan.load(find("../setup/" + name, "setup/" + name));
    }

    /** runtime.json whose engine lists @settings, with the repository's table entries. */
    private static String engine(String... settings) throws IOException {
        java.util.Map<?, ?> real = (java.util.Map<?, ?>) MiniJson.parse(runtime());
        java.util.Map<String, Object> top = new java.util.LinkedHashMap<>();
        java.util.Map<String, Object> e = new java.util.LinkedHashMap<>();
        e.put("settings", Arrays.asList((Object[]) settings));
        top.put("engine", e);
        for (HostedCacheFile.Table t : new HostedCacheFile.Table[] {HostedCacheFile.IOS27, HostedCacheFile.IOS16, HostedCacheFile.WATCHOS}) {
            top.put(t.entry, real.get(t.entry));
        }
        return HostedManifest.dumps(top);
    }

    private static String knowing() throws IOException {
        return engine(HostedCacheFile.KEY, HostedCacheFile.KEY_TABLE);
    }

    @Test
    public void theRepositoryPinsATableForThisSetAndItsAssetIsThatFile() throws IOException {
        HostedCacheFile.Pin pin = HostedCacheFile.parse(runtime());
        assertNotNull(pin);
        assertNull(pin.problem, pin.problem);
        assertEquals(pin.size, asset().length());
        assertEquals(pin.sha256, HostedRun.sha256(asset()));
        // made for the image the setup installs; the table says the same of itself
        assertNull(HostedCacheFile.mismatch(pin, good()));
        String head = text(asset()).substring(0, 200);
        assertTrue(head, head.contains("build 24A446\n"));
    }

    /** iOS 16's and the watch's table: pinned for the image their plan installs, and taken with the word their plan's kernel reads. */
    @Test
    public void theOtherSystemsTablesFitTheirOwnPlansAndNoOther() throws IOException {
        String[] plans = {"hosted27.json", "hosted16.json", "hosted-watch.json"};
        HostedCacheFile.Table[] tables = {HostedCacheFile.IOS27, HostedCacheFile.IOS16, HostedCacheFile.WATCHOS};
        String[] heads = {"build 24A446\n", "build 20H392\n", "build 24S118\n"};
        String[] images = {"\nimage systemos.img\nrole systemos\n", "\nimage systemos.img\nrole systemos\n", "\nimage os.img\nrole os\n"};
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < 3; i++) {
            HostedCacheFile.Table t = tables[i];
            HostedSetupPlan plan = plan(plans[i]);
            assertEquals(t, HostedCacheFile.of(plan.system));
            HostedCacheFile.Pin pin = HostedCacheFile.parse(runtime(), t);
            assertNotNull(t.entry, pin);
            assertNull(pin.problem, pin.problem);
            assertEquals(pin.size, asset(t).length());
            assertEquals(pin.sha256, HostedRun.sha256(asset(t)));
            String head = text(asset(t)).substring(0, 200);
            assertTrue(head, head.contains(heads[i]) && head.contains(images[i]));
            assertTrue(seen.add(pin.sha256) && seen.add(t.file) && seen.add(t.entry));
            // the plan's own word and the real engine: taken; the switch off, or an older set's kernel (no word): not
            String words = plan.kernelKit.bootWords.words;
            assertNull(HostedCacheFile.whyNot(true, words, runtime(), good(plans[i]), t));
            assertNotNull(HostedCacheFile.whyNot(false, words, runtime(), good(plans[i]), t));
            assertNotNull(HostedCacheFile.whyNot(true, "", runtime(), good(plans[i]), t));
            // another system's set never fits this table
            for (int k = 0; k < 3; k++) {
                if (k != i) {
                    assertNotNull(plans[k], HostedCacheFile.whyNot(true, words, runtime(), good(plans[k]), t));
                }
            }
            // the same build with other image bytes: not
            HostedDepac.Subject s = good(plans[i]);
            s.files.put(t.role, "00" + pin.image.substring(2));
            assertNotNull(HostedCacheFile.whyNot(true, words, runtime(), s, t));
            // laid under its own name, from its own bytes only
            File to = HostedCacheFile.tableFile(tmp.newFolder(), t);
            assertEquals(t.file, to.getName());
            HostedCacheFile.lay(pin, to, () -> Files.newInputStream(asset(t).toPath()));
            assertEquals(pin.sha256, HostedRun.sha256(to));
        }
        // the Duo's is a file of its set (HostedDuo.cacheFile)
        assertNull(HostedCacheFile.of(HostedSystem.DUO));
        // iOS 7 has 4 KiB pages only; visionOS's set says its page size itself
        assertNull(HostedCacheFile.of(HostedSystem.IOS7));
        assertNull(HostedCacheFile.of(HostedSystem.VISIONOS));
        // macOS has none: its cache files are stored compressed
        assertNull(HostedCacheFile.of(HostedSystem.MACOS));
        assertEquals("the systems of this app", 7, HostedSystem.ALL.length);
    }

    @Test
    public void aWrongEntryIsAProblemAndNoEntryIsNone() {
        assertNull(HostedCacheFile.parse("{\"cache_table\":{}}", HostedCacheFile.IOS16));
        assertNotNull(HostedCacheFile.parse("{\"cache_table_ios16\":{\"file\":\"cachefile-24A446.tab\"}}", HostedCacheFile.IOS16).problem);
        assertNull(HostedCacheFile.parse("{}"));
        assertNotNull(HostedCacheFile.parse("{\"cache_table\":3}").problem);
        assertNotNull(HostedCacheFile.parse("{\"cache_table\":{\"file\":\"x.tab\"}}").problem);
        assertNotNull(HostedCacheFile.parse("{\"cache_table\":{\"file\":\"cachefile-24A446.tab\",\"size\":10,\"sha256\":\"12\"}}").problem);
    }

    @Test
    public void thePinsNameTheWordAndTheEnginesSettings() throws IOException {
        HostedSetupPlan plan = HostedSetupPlan.load(HostedK2Fixture.PINS);
        assertTrue(HostedBootWords.hasVm16k(plan.kernelKit.bootWords.words));
        assertNull(HostedCacheFile.whyNot(true, plan.kernelKit.bootWords.words, runtime(), good()));
    }

    @Test
    public void theTableIsForOneImageOnly() throws IOException {
        HostedCacheFile.Pin pin = HostedCacheFile.parse(runtime());
        HostedDepac.Subject s = good();
        s.build = "24A447";
        assertNotNull(HostedCacheFile.mismatch(pin, s));
        s = good();
        s.device = "iPhone17,1";
        assertNotNull(HostedCacheFile.mismatch(pin, s));
        s = good();
        s.files.put("systemos", "00" + pin.image.substring(2));
        assertNotNull(HostedCacheFile.mismatch(pin, s));
        s.files.remove("systemos");
        assertNotNull(HostedCacheFile.mismatch(pin, s));
        assertNotNull(HostedCacheFile.mismatch(pin, HostedDepac.ofManifest("", "")));
        assertNotNull(HostedCacheFile.mismatch(null, good()));
    }

    @Test
    public void aStartTakesItOnlyWhenEverythingFits() throws IOException {
        assertNull(HostedCacheFile.whyNot(true, WORDS, knowing(), good()));
        // switched off
        assertNotNull(HostedCacheFile.whyNot(false, WORDS, knowing(), good()));
        // the set's kernel is not the kit's (no words), or the kit does not read the 16 KiB word
        for (String words : new String[] {"", null, "asoft-jobs-cache=1", "asoft-vm-16k=0", "xasoft-vm-16k=1"}) {
            assertNotNull(words, HostedCacheFile.whyNot(true, words, knowing(), good()));
        }
        // an engine that knows neither, or one of the two
        assertNotNull(HostedCacheFile.whyNot(true, WORDS, engine(), good()));
        assertNotNull(HostedCacheFile.whyNot(true, WORDS, engine(HostedCacheFile.KEY), good()));
        assertNotNull(HostedCacheFile.whyNot(true, WORDS, engine(HostedCacheFile.KEY_TABLE), good()));
        // another image
        assertNotNull(HostedCacheFile.whyNot(true, WORDS, knowing(), HostedDepac.ofManifest("{}", "")));
    }

    @Test
    public void theSwitchTakesOnlyThePagesWordAway() {
        assertEquals("a=1 b=2", HostedBootWords.withoutVm16k("a=1 asoft-vm-16k=1 b=2"));
        assertEquals("", HostedBootWords.withoutVm16k("asoft-vm-16k=1"));
        assertEquals("", HostedBootWords.withoutVm16k(null));
        assertTrue(HostedBootWords.hasVm16k("asoft-vm-16k=1"));
        assertFalse(HostedBootWords.hasVm16k(HostedBootWords.withoutVm16k(WORDS)));
    }

    @Test
    public void aDevArgsLineOfTheSameKeyWins() {
        File t = new File("/data/x/cachefile.tab");
        List<String> both = HostedCacheFile.sets(t, null);
        assertEquals("asoft-cache-file=2", both.get(0));
        assertEquals("asoft-cache-file-table=" + t.getPath(), both.get(1));
        assertEquals(both.subList(1, 2), HostedCacheFile.sets(t, Arrays.asList("--set", "asoft-cache-file=0")));
        assertEquals(both.subList(0, 1), HostedCacheFile.sets(t, Arrays.asList("--set", "asoft-cache-file-table=/y")));
        assertEquals(Collections.emptyList(), HostedCacheFile.sets(t, Arrays.asList("asoft-cache-file=1", "asoft-cache-file-table=/y")));
        assertNull(HostedCacheFile.sets(new File("/data/a b/t"), null));
    }

    @Test
    public void theTableIsLaidOnlyFromThePinnedBytes() throws IOException {
        HostedCacheFile.Pin pin = HostedCacheFile.parse(runtime());
        File to = HostedCacheFile.tableFile(tmp.newFolder(), HostedCacheFile.IOS27);
        HostedCacheFile.lay(pin, to, () -> Files.newInputStream(asset().toPath()));
        assertEquals(pin.sha256, HostedRun.sha256(to));
        // there already: the source is not opened
        HostedCacheFile.lay(pin, to, () -> {
            throw new IOException("opened");
        });
        File other = HostedCacheFile.tableFile(tmp.newFolder(), HostedCacheFile.IOS27);
        try {
            HostedCacheFile.lay(pin, other, () -> new ByteArrayInputStream(new byte[] {1}));
            fail();
        } catch (IOException expected) {
            assertFalse(other.exists());
            assertFalse(new File(other.getParentFile(), HostedCacheFile.FILE + ".tmp").exists());
        }
    }

    @Test
    public void everySystemsCommandCarriesThemAndWithoutThemIsAsItWas() {
        File f = new File("x");
        List<String> extra = HostedCacheFile.sets(new File("/data/x/cachefile.tab"), null);
        String ios = String.join(" ", HostedRun.command("/e", f, f, f, 4096, extra, "", WORDS));
        assertTrue(ios, ios.contains("asoft-vm-16k=1") && ios.contains("--set asoft-cache-file=2 --set asoft-cache-file-table="));
        // iOS 16 and the watch, as HostedService makes them: the word joins the start's other boot words in one setting, after them
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS}) {
            List<String> sets = new java.util.ArrayList<>(Arrays.asList("boot-args-add=asoft-timezone=Europe/Istanbul"));
            sets.addAll(extra);
            sets.addAll(HostedRun.kitSets("asoft-vm-16k=1"));
            List<String> c = HostedRun.joinBootArgsAdd(HostedRun.command(s, "/e", f, f, f, s.ramMiB, sets));
            int words = 0;
            for (String a : c) {
                words += a.startsWith("boot-args-add=") ? 1 : 0;
            }
            assertEquals(s.name, 1, words);
            String line = String.join(" ", c);
            assertTrue(line, line.contains("--set boot-args-add=asoft-timezone=Europe/Istanbul asoft-vm-16k=1"));
            assertTrue(line, line.contains("--set asoft-cache-file=2 --set asoft-cache-file-table="));
        }
        // macOS: the word alone
        String mac = String.join(" ", HostedRun.macCommand("/e", f, f, f, 4096, null, "", "asoft-vm-16k=1", ""));
        assertTrue(mac, mac.contains("asoft-vm-16k=1") && !mac.contains("cache-file"));
        // a set whose kernel is not the kit's: the commands have neither the word nor the settings
        List<String> others = new java.util.ArrayList<>();
        others.add(String.join(" ", HostedRun.macCommand("/e", f, f, f, 4096, null, "", "")));
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS}) {
            others.add(String.join(" ", HostedRun.command(s, "/e", f, f, f, s.ramMiB, null)));
        }
        for (String c : others) {
            assertFalse(c, c.contains("vm-16k") || c.contains("cache-file"));
        }
    }

    @Test
    public void theRootedRuntimeCarriesTheLineOnlyForTheTableAndAnEngineThatKnows() throws Exception {
        HostedCacheFile.Pin pin = HostedCacheFile.parse(runtime());
        String line = HostedCacheFile.runtimeLine(knowing(), pin.sha256);
        assertEquals("  \"cache_file\": {\"systemos\": \"" + pin.image + "\", \"table\": \"lib/cachefile-24A446.tab\"}", line);
        assertNull(HostedCacheFile.runtimeLine(knowing(), null));
        assertNull(HostedCacheFile.runtimeLine(knowing(), pin.image));
        assertNull(HostedCacheFile.runtimeLine(engine(HostedCacheFile.KEY), pin.sha256));
        String boot = "  \"boot_words\": {}";
        String json = RootedRuntime.json("bfdc036caa18", RootedRuntime.lines(boot, line));
        assertTrue(json, json.contains(",\n" + boot + ",\n" + line + "\n}\n"));
        assertEquals("bin/xnuhost", RootedSet.runtime(json).xnuhost);
        assertNull(RootedRuntime.lines(null, null));
        assertEquals(line, RootedRuntime.lines(null, line));
        assertEquals(boot, RootedRuntime.lines(boot, null));
    }

    @Test
    public void theMenusWords() {
        assertEquals("Fast memory: On\u2026", HostedPrefs.fastMemoryMenu(true));
        assertEquals("Fast memory: Off\u2026", HostedPrefs.fastMemoryMenu(false));
        // every system says what it does itself: macOS has no cache file, so its words do not name one
        for (HostedSystem s : HostedSystem.ALL) {
            String t = HostedPrefs.fastMemoryExplain(s);
            assertTrue(t, t.startsWith(s.name + " uses larger memory pages") && t.endsWith("Turn it off if " + s.name + " does badly on this phone."));
            assertEquals(t, HostedCacheFile.of(s) != null || s.duo(), t.contains("straight from their image"));
            assertTrue(HostedPrefs.fastMemoryLine(s).startsWith(s.name + " starts sooner."));
        }
        assertEquals("iOS 27 uses larger memory pages and reads Apple's system files straight from their image, so it starts sooner. "
                + "Turn it off if iOS 27 does badly on this phone.", HostedPrefs.fastMemoryExplain(HostedSystem.IOS27));
    }
}
