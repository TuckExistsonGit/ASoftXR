package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The kernel kit's boot words: given exactly for the kit's kernel with the add-on they were made for (HostedBootWords). */
public class HostedBootWordsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String WORDS = "asoft-jobs-cache=1 launchd_unsecure_cache=1 asoft-vm-16k=1";
    private static final String KIT_KERNEL = "8405eafbdfc0ff44d86700e4a5697387bec687714a5e551af5fa5f140f367d68";
    private static final String OLD_KERNEL = "ce25df67668dc0f51ec3142ab428df209279f7b892f7b4f13620693a2eacf3b6";
    private static final String ADDON = "3f2046ae7bb8012ee03a2d3857f1cc0981c5d405764e1c914e395ffd8b5d46f9";
    private static final String OTHER_ADDON = "9062a8d315b23af7fbab5eeccf7f5c19a021a9a61f8f39f8e72c5eec1c50161c";

    private static HostedSetupPlan real() throws IOException {
        return HostedSetupPlan.load(HostedK2Fixture.PINS);
    }

    private static String file(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    // -- the real pins ---------------------------------------------------------------------------------------

    @Test
    public void theRealPinsNameTheWordsAndThePairTheyAreFor() throws IOException {
        HostedSetupPlan plan = real();
        assertNotNull(plan.kernelKit.bootWords);
        assertEquals(WORDS, plan.kernelKit.bootWords.words);
        assertEquals(KIT_KERNEL, plan.kernelKit.kernel.sha256);
        assertEquals(ADDON, plan.kernelKit.bootWords.gpuAddon);
    }

    @Test
    public void theWordsAreForTheAddonThatEveryPinNames() throws IOException {
        // setup/hosted27.json's gpuAddon, runtime.json's gpu_addon and the words' add-on are one file: a new add-on without new
        // words (or the other way) fails here and not on a phone
        HostedSetupPlan plan = real();
        Map<?, ?> top = (Map<?, ?>) MiniJson.parse(file("../setup/hosted27.json"));
        assertEquals(plan.kernelKit.bootWords.gpuAddon, MiniJson.str((Map<?, ?>) top.get("gpuAddon"), "sha256"));
        HostedAddon.Pins pins = HostedAddon.parse(file("../app/src/main/assets/hosted/runtime.json"));
        assertNotNull(pins);
        assertNull(pins.problem, pins.problem);
        assertEquals(plan.kernelKit.bootWords.gpuAddon, pins.sha256);
        assertNotNull(HostedBootWords.runtimeLine(plan, pins.sha256));
    }

    private static final String[] OTHERS = {"../setup/hosted16.json", "../setup/hosted-watch.json", "../setup/hostedmac.json"};

    @Test
    public void theOtherSystemsHaveThePagesWordForTheirKernelAlone() throws IOException {
        for (String name : OTHERS) {
            HostedSetupPlan plan = HostedSetupPlan.load(new File(name));
            assertFalse(plan.system.ios27());
            assertNotNull(name, plan.kernelKit.bootWords);
            assertEquals(name, "asoft-vm-16k=1", plan.kernelKit.bootWords.words);
            assertNull(name, plan.kernelKit.bootWords.gpuAddon);
            String kernel = plan.kernelKit.kernel.sha256;
            // whatever add-on is there, or none: only the kernel counts
            assertEquals("asoft-vm-16k=1", HostedBootWords.words(plan, kernel, null));
            assertEquals("asoft-vm-16k=1", HostedBootWords.words(plan, kernel, ADDON));
            assertEquals("", HostedBootWords.words(plan, KIT_KERNEL, null));
            assertEquals("", HostedBootWords.words(plan, null, null));
            // the set on disk: the kit's kernel in its manifest, and the kernel an older set has
            assertEquals(name, "asoft-vm-16k=1", HostedBootWords.forSet(plan, set(manifest(kernel), null, null), null));
            assertEquals("", HostedBootWords.forSet(plan, set(manifest(OLD_KERNEL), null, null), null));
            assertEquals("", HostedBootWords.forSet(plan, set(null, null, null), null));
            // the rooted lines: iOS 27's is not theirs, macOS has its own, the watch and iOS 16 have no rooted mode
            assertNull(HostedBootWords.runtimeLine(plan, ADDON));
            assertEquals(plan.system.mac() ? "  \"boot_words_mac\": {\"kernel\": \"" + kernel + "\", \"words\": \"asoft-vm-16k=1\"}" : null,
                    HostedBootWords.macRuntimeLine(plan));
        }
        assertNull(HostedBootWords.macRuntimeLine(real()));
        assertNull(HostedBootWords.macRuntimeLine(null));
    }

    @Test
    public void onlyIos27sWordsNameAnAddon() throws IOException {
        for (String name : OTHERS) {
            Map<String, Object> d = tree(name);
            HostedK2Fixture.block(HostedK2Fixture.block(d, "kernelKit"), "bootWords").put("gpuAddon", ADDON);
            assertThrows(name, IOException.class, () -> HostedSetupPlan.parse(HostedManifest.dumps(d)));
            // a plan of before, without words, is still read and gives none
            Map<String, Object> old = tree(name);
            HostedK2Fixture.block(old, "kernelKit").remove("bootWords");
            HostedSetupPlan plan = HostedSetupPlan.parse(HostedManifest.dumps(old));
            assertNull(plan.kernelKit.bootWords);
            assertEquals("", HostedBootWords.words(plan, plan.kernelKit.kernel.sha256, null));
            assertNull(HostedBootWords.macRuntimeLine(plan));
        }
        Map<String, Object> ios = HostedK2Fixture.tree();
        HostedK2Fixture.block(HostedK2Fixture.block(ios, "kernelKit"), "bootWords").remove("gpuAddon");
        assertThrows(IOException.class, () -> HostedSetupPlan.parse(HostedManifest.dumps(ios)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> tree(String path) throws IOException {
        return (Map<String, Object>) MiniJson.parse(file(path));
    }

    // -- the pair ----------------------------------------------------------------------------------------------

    @Test
    public void theWordsComeForTheKitsKernelWithItsAddonOnly() throws IOException {
        HostedSetupPlan plan = real();
        assertEquals(WORDS, HostedBootWords.words(plan, KIT_KERNEL, ADDON));
        assertEquals(WORDS, HostedBootWords.words(plan, KIT_KERNEL.toUpperCase(java.util.Locale.ROOT), ADDON));
        // a set made with the old kit, with another add-on, with a kernel nobody pinned, or with no add-on or kernel: none
        assertEquals("", HostedBootWords.words(plan, OLD_KERNEL, ADDON));
        assertEquals("", HostedBootWords.words(plan, KIT_KERNEL, OTHER_ADDON));
        assertEquals("", HostedBootWords.words(plan, "00" + KIT_KERNEL.substring(2), ADDON));
        assertEquals("", HostedBootWords.words(plan, null, ADDON));
        assertEquals("", HostedBootWords.words(plan, KIT_KERNEL, null));
        assertEquals("", HostedBootWords.words(null, KIT_KERNEL, ADDON));
    }

    private HostedSetupPlan planWith(String kernelSha, String addon) throws IOException {
        Map<String, Object> d = HostedK2Fixture.tree();
        Map<String, Object> kk = HostedK2Fixture.block(d, "kernelKit");
        HostedK2Fixture.block(HostedK2Fixture.block(kk, "result"), "kernel").put("sha256", kernelSha);
        HostedK2Fixture.block(kk, "bootWords").put("gpuAddon", addon);
        return HostedSetupPlan.parse(HostedManifest.dumps(d));
    }

    private static String manifest(String kernelSha) {
        return "{\"format\":1,\"files\":[{\"path\":\"kernel.kc\",\"size\":95780864,\"sha256\":\"" + kernelSha
                + "\",\"role\":\"kernel\",\"hashes\":\"kernel.kc.hashes\"}]}";
    }

    private File set(String manifestText, byte[] addonBytes, HostedAddon.Pins pins) throws IOException {
        File dir = tmp.newFolder();
        if (manifestText != null) {
            Files.write(new File(dir, "manifest.json").toPath(), manifestText.getBytes(StandardCharsets.UTF_8));
        }
        if (addonBytes != null) {
            Files.write(new File(dir, HostedAddon.ADDON).toPath(), addonBytes);
            Files.write(new File(dir, HostedAddon.LIST).toPath(), HostedAddon.listText(pins).getBytes(StandardCharsets.UTF_8));
        }
        return dir;
    }

    @Test
    public void aSetOnDiskGetsTheWordsOnlyWithTheKitsKernelAndTheCurrentAddon() throws IOException {
        byte[] bytes = "an add-on".getBytes(StandardCharsets.US_ASCII);
        String sha = HostedK2Fixture.sha256(bytes);
        HostedAddon.Pins pins = new HostedAddon.Pins(null, bytes.length, sha,
                Collections.singletonList(new HostedAddon.Entry("788d93b89ab87778b76d1158c10e2c95df02c0b6", "a/b")));
        HostedSetupPlan plan = planWith(KIT_KERNEL, sha);
        assertEquals(WORDS, HostedBootWords.forSet(plan, set(manifest(KIT_KERNEL), bytes, pins), pins));
        // the old kit's kernel in the set's manifest (an update not made yet): none
        assertEquals("", HostedBootWords.forSet(plan, set(manifest(OLD_KERNEL), bytes, pins), pins));
        // another add-on beside the kernel, or none, or no manifest: none
        assertEquals("", HostedBootWords.forSet(plan, set(manifest(KIT_KERNEL), "other".getBytes(StandardCharsets.US_ASCII), pins), pins));
        assertEquals("", HostedBootWords.forSet(plan, set(manifest(KIT_KERNEL), null, pins), pins));
        assertEquals("", HostedBootWords.forSet(plan, set(null, bytes, pins), pins));
        // words made for another add-on than the one pinned: none
        assertEquals("", HostedBootWords.forSet(planWith(KIT_KERNEL, ADDON), set(manifest(KIT_KERNEL), bytes, pins), pins));
        assertEquals("", HostedBootWords.forSet(plan, set(manifest(KIT_KERNEL), bytes, pins), null));
        assertEquals("", HostedBootWords.forSet(plan, set(manifest(KIT_KERNEL), bytes, pins), HostedAddon.Pins.problem("x")));
    }

    // -- the plan's own checks ---------------------------------------------------------------------------------

    @Test
    public void thePlanRefusesWordsThatAreNotNameValueWords() throws IOException {
        for (String bad : new String[] {"", "a b", "x=1;rm", "-x=1", "x=1 y", "a=1 b=2 c=3 d=4 e=5", "x=$(id)", "X=1", "x=" + "1234567890123456" + "7"}) {
            Map<String, Object> d = HostedK2Fixture.tree();
            HostedK2Fixture.block(HostedK2Fixture.block(d, "kernelKit"), "bootWords").put("words", bad);
            assertThrows("'" + bad + "'", IOException.class, () -> HostedSetupPlan.parse(HostedManifest.dumps(d)));
        }
        Map<String, Object> d = HostedK2Fixture.tree();
        HostedK2Fixture.block(HostedK2Fixture.block(d, "kernelKit"), "bootWords").put("gpuAddon", "9062a8d3");
        assertThrows(IOException.class, () -> HostedSetupPlan.parse(HostedManifest.dumps(d)));
    }

    // -- the rooted side's line ---------------------------------------------------------------------------------

    @Test
    public void theRuntimeJsonCarriesTheLineOnlyForThePinnedAddon() throws Exception {
        HostedSetupPlan plan = real();
        String line = HostedBootWords.runtimeLine(plan, ADDON);
        assertEquals("  \"boot_words\": {\"kernel\": \"" + KIT_KERNEL + "\", \"gpu_addon\": \"" + ADDON + "\", \"words\": \"" + WORDS + "\"}", line);
        assertNull(HostedBootWords.runtimeLine(plan, OTHER_ADDON));
        assertNull(HostedBootWords.runtimeLine(plan, null));
        assertNull(HostedBootWords.runtimeLine(null, ADDON));
        String json = RootedRuntime.json("bfdc036caa18", line);
        assertTrue(json, json.contains(",\n" + line + "\n}\n"));
        // still the runtime.json the rooted side reads, and without the line what it always was
        assertEquals("bin/xnuhost", RootedSet.runtime(json).xnuhost);
        assertEquals(RootedRuntime.json("bfdc036caa18"), RootedRuntime.json("bfdc036caa18", null));
        assertFalse(RootedRuntime.json("bfdc036caa18").contains(HostedBootWords.JSON_KEY));
        // with macOS's line after it: both are there, each on its own line
        String mac = HostedBootWords.macRuntimeLine(HostedSetupPlan.load(new File("../setup/hostedmac.json")));
        String both = RootedRuntime.json("bfdc036caa18", RootedRuntime.lines(line, mac));
        assertTrue(both, both.contains(",\n" + line + ",\n" + mac + "\n}\n"));
        assertEquals("bin/xnuhost", RootedSet.runtime(both).xnuhost);
        assertEquals(mac, RootedRuntime.lines(null, mac));
    }

    // -- the rootless command ----------------------------------------------------------------------------------

    private static String bootArgsAdd(List<String> cmd) {
        for (int i = 0; i + 1 < cmd.size(); i++) {
            if (cmd.get(i).equals("--set") && cmd.get(i + 1).startsWith("boot-args-add=oneios-actuator=0")) {
                return cmd.get(i + 1);
            }
        }
        return null;
    }

    @Test
    public void theRootlessCommandAddsTheWordsAfterWarmAndBeforeTheLocaleWords() {
        File f = new File("x");
        String locale = HostedRun.localeWords("Europe/Istanbul", "TR", true);
        List<String> c = HostedRun.command("/e", f, f, f, 4096, null, locale, WORDS);
        assertEquals("boot-args-add=oneios-actuator=0 asoft-warm=0 " + WORDS + " " + locale, bootArgsAdd(c));
        assertEquals("boot-args-add=oneios-actuator=0 asoft-warm=0 " + WORDS, bootArgsAdd(HostedRun.command("/e", f, f, f, 4096, null, "", WORDS)));
        // none: the command as it was
        for (String none : new String[] {"", null, "  "}) {
            assertEquals(HostedRun.command("/e", f, f, f, 4096, null, locale), HostedRun.command("/e", f, f, f, 4096, null, locale, none));
        }
        assertEquals("boot-args-add=oneios-actuator=0 asoft-warm=0", bootArgsAdd(HostedRun.command("/e", f, f, f, 4096, null, "", "")));
        // the other systems' commands never carry them: macOS takes the 6-argument command, iOS 16 and watchOS their own
        assertFalse(String.join(" ", HostedRun.command("/e", f, f, f, 4096, null)).contains("jobs-cache"));
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS16, HostedSystem.WATCHOS, HostedSystem.MACOS}) {
            assertFalse(s.name, String.join(" ", HostedRun.command(s, "/e", f, f, f, s.ramMiB, null)).contains("jobs-cache"));
        }
        for (String bad : new String[] {"a b", "x=1;y", "Z=1", "x=$(id)", "--set"}) {
            assertThrows(bad, IllegalArgumentException.class, () -> HostedRun.command("/e", f, f, f, 4096, null, "", bad));
            assertThrows(bad, IllegalArgumentException.class, () -> HostedRun.macCommand("/e", f, f, f, 4096, null, "", bad, ""));
            assertThrows(bad, IllegalArgumentException.class, () -> HostedRun.kitSets(bad));
        }
        // macOS's word: after the actuator's, before the plug-in's cache cap and the locale words; none is the command as it was
        String cap = RamCaps.SHADER_CAP_WORD + "=64";
        List<String> mac = HostedRun.macCommand("/e", f, f, f, 4096, null, locale, "asoft-vm-16k=1", cap);
        assertEquals("boot-args-add=oneios-actuator=0 asoft-vm-16k=1" + " " + cap + " " + locale, bootArgsAdd(mac));
        for (String none : new String[] {"", null, "  "}) {
            assertEquals(HostedRun.macCommand("/e", f, f, f, 4096, null, locale, cap), HostedRun.macCommand("/e", f, f, f, 4096, null, locale, none, cap));
        }
        assertEquals(java.util.Arrays.asList("boot-args-add=a=1", "boot-args-add=b=2"), HostedRun.kitSets("a=1 b=2"));
        assertEquals(Collections.emptyList(), HostedRun.kitSets(null));
        assertEquals(Collections.emptyList(), HostedRun.kitSets(""));
    }
}
