package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** watchOS, the hosted mode's third system: its own folder, preferences, arguments and set, on the one engine; the others unchanged. */
public class HostedWatchTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final File IMAGE = new File("/f/image"), DATA = new File("/f/run/data"), SESSION = new File("/f/run/session");

    // -- the system

    @Test
    public void ownFolderPrefsAndRam() {
        HostedSystem w = HostedSystem.WATCHOS;
        assertSame(w, HostedSystem.of("hostedwatch"));
        assertEquals("hostedwatch", w.id);
        assertEquals("hostedwatch", w.prefs);
        assertEquals(3072, w.ramMiB);
        assertEquals(3072, HostedPrefs.clampRam(w.ramMiB));
        assertEquals("hosted_hostedwatch", w.channelId());
        assertTrue(w.watch());
        assertFalse(w.ios27());
        for (HostedSystem o : new HostedSystem[] {HostedSystem.IOS27, HostedSystem.MACOS}) {
            assertNotEquals(o.id, w.id);
            assertNotEquals(o.prefs, w.prefs);
            assertFalse(o.watch());
        }
        assertEquals(Arrays.asList(HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16, HostedSystem.VISIONOS), Arrays.asList(HostedSystem.ALL));
        // visionOS is started like the watch but has no setup: EVERY has it, ALL does not
        assertEquals(Arrays.asList(HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16, HostedSystem.VISIONOS),
                Arrays.asList(HostedSystem.EVERY));
        assertNull(HostedSystem.of("hostedwatch2"));
        // watchOS has a setup since guests-setup (the PC script still works): a setup target names it
        assertEquals(w, SetupService.hostedTarget(w.id));
        assertEquals(new File("/files/hostedwatch"), new File("/files", w.id));
    }

    @Test
    public void iosAndMacArgumentsAreTheOnesBefore() {
        for (HostedSystem s : new HostedSystem[] {HostedSystem.IOS27, HostedSystem.MACOS}) {
            for (List<String> sets : Arrays.asList(Collections.<String>emptyList(), Arrays.asList("render=fast", "wifi-dns=8.8.8.8"),
                    Arrays.asList("render=fast", "keyboard=1", "mouse=1"))) {
                assertEquals(s.id, HostedRun.command("/lib/libxnuhost.so", IMAGE, DATA, SESSION, 4096, sets),
                        HostedRun.command(s, "/lib/libxnuhost.so", IMAGE, DATA, SESSION, 4096, sets));
            }
        }
    }

    // -- the arguments

    @Test
    public void watchArgumentsWithoutTheAddon() throws IOException {
        File image = tmp.newFolder("image2d");
        assertEquals(Arrays.asList("/lib/libxnuhost.so", "--session-abi", "1", "--mode", "overlay", "--image", image.getPath(),
                "--data", DATA.getPath(), "--session", SESSION.getPath(), "--ram", "3072M", "--display", "shm", "--no-input",
                "--set", "input-socket=1", "--set", "cpus=4", "--set", "clusters=EEPPPP", "--set", "baseband=off", "--set", "gpu=2d"),
                HostedRun.command(HostedSystem.WATCHOS, "/lib/libxnuhost.so", image, DATA, SESSION, HostedSystem.WATCHOS.ramMiB, null));
    }

    @Test
    public void watchArgumentsWithTheAddonLeaveTheGpuAtAuto() throws IOException {
        File image = tmp.newFolder("imageAddon");
        assertTrue(new File(image, "kernel.kc.gpuaddon").createNewFile());
        List<String> c = HostedRun.command(HostedSystem.WATCHOS, "/lib/libxnuhost.so", image, DATA, SESSION, 3072, null);
        assertFalse(c.contains("gpu=2d"));
        assertFalse(c.contains("asoft-pressure=0"));
        assertTrue(c.containsAll(Arrays.asList("cpus=4", "clusters=EEPPPP", "baseband=off", "input-socket=1")));
        // no Wi-Fi and no Actuator argument: the PC runs that boot the watch had neither
        for (String x : c) {
            assertFalse(x, x.startsWith("wifi") || x.contains("actuator"));
        }
    }

    @Test
    public void theWatchGetsThePhonesZoneAsABootArgument() throws IOException {
        assertEquals("boot-args-add=asoft-timezone=Europe/Istanbul", HostedRun.watchZoneSet("Europe/Istanbul"));
        assertEquals("boot-args-add=asoft-timezone=America/Argentina/Buenos_Aires", HostedRun.watchZoneSet("America/Argentina/Buenos_Aires"));
        assertEquals("boot-args-add=asoft-timezone=Etc/GMT+3", HostedRun.watchZoneSet("Etc/GMT+3"));
        assertEquals("boot-args-add=asoft-timezone=UTC", HostedRun.watchZoneSet("UTC"));
        for (String bad : new String[] {null, "", "GMT+03:00", "../etc", "/abs", "a//b", "Europe/", "Europe Istanbul", "x\0y",
                "Europe/" + new String(new char[80]).replace('\0', 'x')}) {
            assertNull(String.valueOf(bad), HostedRun.watchZoneSet(bad));
        }
        // it goes through the run line like any set, once, behind its own --set; no other system's list has it
        File image = tmp.newFolder("tz");
        String zone = HostedRun.watchZoneSet("Europe/Istanbul");
        List<String> c = HostedRun.command(HostedSystem.WATCHOS, "/e", image, DATA, SESSION, 3072, Collections.singletonList(zone));
        assertEquals(1, Collections.frequency(c, zone));
        assertEquals("--set", c.get(c.indexOf(zone) - 1));
        for (String x : HostedRun.command("/e", image, DATA, SESSION, 4096, null)) {
            assertFalse(x, x.contains("timezone"));
        }
    }

    @Test
    public void devArgsBootArgsAddJoinTheZone() {
        List<String> cmd = Arrays.asList("/e", "--session-abi", "1", "--set", "boot-args-add=asoft-timezone=Europe/Istanbul", "--set",
                "gpu=2d", "--set", "boot-args-add=oneios-ubt=healthlited oneios-ubt-at=60", "--set", "frames=1");
        assertEquals(Arrays.asList("/e", "--session-abi", "1", "--set", "boot-args-add=asoft-timezone=Europe/Istanbul oneios-ubt=healthlited oneios-ubt-at=60",
                "--set", "gpu=2d", "--set", "frames=1"), HostedRun.joinBootArgsAdd(cmd));
        // one or none: the very list
        List<String> one = Arrays.asList("/e", "--set", "boot-args-add=asoft-timezone=UTC", "--set", "gpu=2d");
        assertSame(one, HostedRun.joinBootArgsAdd(one));
        assertEquals(Arrays.asList("/e"), HostedRun.joinBootArgsAdd(Arrays.asList("/e")));
    }

    @Test
    public void theConfNamesTheCrashingProcesses() throws IOException {
        String conf = read(repo("tools/watch/xnuhost.conf"));
        assertTrue(conf.contains(" sheng-exc-name=healthlited,identityservices,UserEventAgent,ClockFace,backboardd"));
        assertTrue(conf.contains(" asoft-memlimit=backboardd:900,*:96 "));
    }

    @Test(expected = IllegalArgumentException.class)
    public void watchSetsAreChecked() throws IOException {
        HostedRun.command(HostedSystem.WATCHOS, "/e", tmp.newFolder("i3"), DATA, SESSION, 3072, Collections.singletonList("runtime=/x"));
    }

    @Test
    public void cpuDrawingPassesGpu2dOnceEvenWhenTheSetHasTheMetalAddon() throws IOException {
        File with = tmp.newFolder("addon");
        Files.write(new File(with, HostedRun.WATCH_ADDON).toPath(), new byte[4]);
        File without = tmp.newFolder("noaddon");
        for (HostedSystem s : new HostedSystem[] {HostedSystem.WATCHOS, HostedSystem.IOS16}) {
            // the add-on keeps the guest's 3D unless the gate says CPU drawing
            assertFalse(HostedRun.command(s, "/e", with, DATA, SESSION, 3072, null).contains("gpu=2d"));
            assertFalse(HostedRun.command(s, "/e", with, DATA, SESSION, 3072, null, false).contains("gpu=2d"));
            for (File image : new File[] {with, without}) {
                List<String> cmd = HostedRun.command(s, "/e", image, DATA, SESSION, 3072, null, true);
                assertEquals(1, Collections.frequency(cmd, "gpu=2d"));
            }
            assertEquals(1, Collections.frequency(HostedRun.command(s, "/e", without, DATA, SESSION, 3072, null), "gpu=2d"));
        }
        assertTrue(HostedRun.watchSets(with, true).contains("gpu=2d"));
        assertFalse(HostedRun.watchSets(with).contains("gpu=2d"));
    }

    @Test
    public void ownCommandLineOfTheEngine() {
        // the one engine runs the watch too: its command line is the same file, the lean arguments after it
        assertTrue(HostedRun.ownCmdline(String.join("\0", "/lib/arm64/libxnuhost.so", "--session-abi", "1", "--mode", "overlay")));
        assertFalse(HostedRun.ownCmdline(String.join("\0", "/lib/arm64/libxnuhostwatch.so", "--session-abi", "1", "--mode", "overlay")));
    }

    // -- the set

    private static final String MANIFEST_FILE = "{\"path\":\"%s\",\"size\":%d,\"role\":\"%s\"}";

    private File set(String... roles) throws IOException {
        File dir = tmp.newFolder();
        StringBuilder b = new StringBuilder("{\"format\":1,\"os\":\"watchOS\",\"version\":\"27.2\",\"build\":\"24S118\",\"device\":\"Watch7,1\",\"files\":[");
        for (int i = 0; i < roles.length; i++) {
            Files.write(new File(dir, "f" + i).toPath(), new byte[10 + i]);
            b.append(i > 0 ? "," : "").append(String.format(MANIFEST_FILE, "f" + i, 10 + i, roles[i]));
        }
        b.append("]}");
        Files.write(new File(dir, "manifest.json").toPath(), b.toString().getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    @Test
    public void aWatchSetHasOneOsVolume() throws IOException {
        File oneVolume = set("os", "kernel", "data-seed", "hashes", "identity", "conf");
        HostedImage.Check w = HostedImage.check(oneVolume, HostedSystem.WATCHOS);
        assertTrue(w.problem, w.ok);
        assertEquals("watchOS 27.2 (24S118) for Watch7,1", w.name);
        // the same set is not whole for iOS 27 and macOS: they need SystemOS and AppOS
        assertFalse(HostedImage.check(oneVolume, HostedSystem.IOS27).ok);
        assertFalse(HostedImage.check(oneVolume, HostedSystem.MACOS).ok);
        assertFalse(HostedImage.check(oneVolume).ok);
        assertFalse(HostedImage.check(set("os", "data-seed"), HostedSystem.WATCHOS).ok);
        assertTrue(HostedImage.check(set("os", "systemos", "app", "kernel", "data-seed"), HostedSystem.IOS27).ok);
        assertTrue(HostedImage.check(set("os", "systemos", "app", "kernel", "data-seed"), HostedSystem.MACOS).ok);
    }

    // -- the files of the repository

    private static List<String> words(String line) {
        return Arrays.asList(line.split(" "));
    }

    private static File repo(String path) {
        File f = new File("..", path);
        return f.isFile() ? f : new File(path);
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void runtimeJsonPinsOneEngineForEverySystem() throws IOException {
        String json = read(repo("app/src/main/assets/hosted/runtime.json"));
        Map<?, ?> root = (Map<?, ?>) MiniJson.parse(json);
        assertEquals("libxnuhost.so", MiniJson.str((Map<?, ?>) root.get("engine"), "file"));
        // no engine of its own for the watch or iOS 16
        assertNull(root.get("engine_watch"));
        assertNull(root.get("engine_16"));
    }

    @Test
    public void theSetsConfOnlyHasKeysTheWatchEngineKnows() throws IOException {
        // config.c of the one engine (watch-engine e382534 ported) reads each of these from an image set's xnuhost.conf (and takes none of the others
        // from there): width, height, hz, ppi, scale, boot-args
        List<String> known = Arrays.asList("width", "height", "hz", "ppi", "scale", "display2", "boot-args");
        java.util.Map<String, String> kv = new java.util.HashMap<>();
        for (String line : read(repo("tools/watch/xnuhost.conf")).split("\n")) {
            if (line.trim().isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            assertTrue(line, eq > 0);
            assertTrue(line, known.contains(line.substring(0, eq)));
            kv.put(line.substring(0, eq), line.substring(eq + 1));
        }
        assertEquals("352", kv.get("width"));
        assertEquals("430", kv.get("height"));
        assertEquals("60", kv.get("hz"));
        assertEquals("326", kv.get("ppi"));
        assertEquals("2", kv.get("scale"));
        assertEquals("off", kv.get("display2"));         // the one engine's defaults (a second scanout, the pressure bridge) are not this system's
        // the boot arguments of the PC runs that boot it, with nothing the engine adds itself (asoft-display-ppi comes from ppi=)
        assertTrue(kv.get("boot-args").startsWith("debug=0x14e serial=3 -v "));
        assertTrue(kv.get("boot-args").contains(" oneios-data-wait=3000 "));
        assertTrue(kv.get("boot-args").endsWith(" sheng-exc-name=healthlited,identityservices,UserEventAgent,ClockFace,backboardd"));
        assertTrue(words(kv.get("boot-args")).contains("asoft-memlimit=backboardd:900,*:96"));
        assertFalse(kv.get("boot-args").contains("asoft-display-ppi"));
        // the line replaces the engine's default list (config.c of e382534): every word of that list must be in it, the 3D ones too
        List<String> words = Arrays.asList(kv.get("boot-args").split(" "));
        assertTrue(words.contains("vgpu-3d=1"));
        assertTrue(words.contains("droidvm-gpu-metal=1"));
        for (String w : ("debug=0x14e serial=3 -v kt_fixed_zones=120 -no_slto_panic ml-timeout-lock-panic-scale=40 tlto_us=0 sheng-smp=1 "
                + "armcpu-self-ipi=1 armcpu-spi-ipi=1 use_contiguous_hint=0 interrupt-masked-debug-mode=0 "
                + "sched_preemption_disable_debug_mode=0 wdt=-1 native-source-storage=1 vgpu-3d=1 droidvm-gpu-metal=1").split(" ")) {
            assertTrue(w, words.contains(w));
        }
    }

    // -- the Graphics choice: the phone's GPU is the default (release 0.2.0)

    @Test
    public void aWatchStartDrawsOnTheGpuOnlyWhenEverythingIsThere() {
        // (gateCpu, wantMetal, kernelWaits, addonThere)
        assertEquals(HostedAddonWatch.Draw.METAL, HostedAddonWatch.draw(false, true, false, true));
        assertEquals(HostedAddonWatch.Draw.CPU_CHOSEN, HostedAddonWatch.draw(false, false, false, true));
        assertEquals(HostedAddonWatch.Draw.CPU_CHOSEN, HostedAddonWatch.draw(true, false, true, false));
        assertEquals(HostedAddonWatch.Draw.CPU_GATE, HostedAddonWatch.draw(true, true, true, false));
        assertEquals(HostedAddonWatch.Draw.CPU_KERNEL, HostedAddonWatch.draw(false, true, true, true));
        assertEquals(HostedAddonWatch.Draw.CPU_ADDON, HostedAddonWatch.draw(false, true, false, false));
        // the two the user did not choose are said in the words of CPU drawing, never silently; the user's own choice and the gate's case need none
        String why = "The watch's kernel is older than the one the phone's GPU needs in this version.";
        assertEquals(why + " watchOS will be drawn by the CPU only, so it will open slower, and nothing that needs 3D will work.",
                HostedAddonWatch.fallbackWarning(HostedAddonWatch.Draw.CPU_KERNEL, why));
        String addon = HostedAddonWatch.fallbackWarning(HostedAddonWatch.Draw.CPU_ADDON, null);
        assertTrue(addon, addon.startsWith("The phone's GPU plug-in for the watch could not be had") && addon.contains("drawn by the CPU only"));
        assertNull(HostedAddonWatch.fallbackWarning(HostedAddonWatch.Draw.METAL, why));
        assertNull(HostedAddonWatch.fallbackWarning(HostedAddonWatch.Draw.CPU_CHOSEN, why));
        assertNull(HostedAddonWatch.fallbackWarning(HostedAddonWatch.Draw.CPU_GATE, why));
    }

    @Test
    public void theAddonIsInTheSetOrTheLineSaysCpuDrawing() throws IOException {
        File image = tmp.newFolder("graphics");
        List<String> twoD = HostedRun.command(HostedSystem.WATCHOS, "/e", image, DATA, SESSION, 3072, null, true);
        assertTrue(twoD.contains("gpu=2d"));
        assertEquals(twoD, HostedRun.command(HostedSystem.WATCHOS, "/e", image, DATA, SESSION, 3072, null, false)); // no add-on: 2D whatever
        assertTrue(new File(image, HostedRun.WATCH_ADDON).createNewFile());
        assertFalse(HostedRun.command(HostedSystem.WATCHOS, "/e", image, DATA, SESSION, 3072, null, false).contains("gpu=2d"));
        assertEquals(twoD, HostedRun.command(HostedSystem.WATCHOS, "/e", image, DATA, SESSION, 3072, null, true));       // CPU drawing wins
    }

    @Test
    public void onlyAMetalStartGetsTheDisplayReadyWord() throws IOException {
        assertEquals(Collections.singletonList("boot-args-add=asoft-display-ready=1"), HostedRun.watchMetalWords());
        // the set's own line (the CPU drawing start's) does not have it, and keeps the words of the engine's default list
        String conf = read(repo("setup/phone/watch/xnuhost.conf"));
        String line = "";
        for (String l : conf.split("\n")) {
            if (l.startsWith("boot-args=")) {
                line = l;
            }
        }
        assertFalse(line.contains("asoft-display-ready"));
        assertFalse(line.contains("bigalloc"));
        assertEquals(conf, read(repo("tools/watch/xnuhost.conf")));
    }

    @Test
    public void theWatchAddonIsPinnedAndItsKernelIsTheKernelKitOnes() throws IOException {
        String runtime = read(repo("app/src/main/assets/hosted/runtime.json"));
        HostedAddon.Pins p = HostedAddonWatch.pins(runtime);
        assertNotNull(p);
        assertNull(p.problem, p.problem);
        assertEquals(9903776L, p.size);
        assertTrue(p.sha256.startsWith("20947581"));
        assertEquals("e12c6bc188a820352ef300f00d95af2bea5df3d9 addons/NativeAdrenoMetal.bundle/NativeAdrenoMetal\n"
                + "6dc5f1375da68d03a30c726ce4a6f712e7406ba4 addons/NativeAdrenoMetal.bundle/libvulkan_freedreno.dylib\n", HostedAddon.listText(p));
        assertEquals("https://github.com/alpersamur3/asoft-ios-android/releases/download/kits-0.2.0/hostedwatch-gpu-addon-24S118.bin",
                HostedAddon.downloadUrl(read(repo("setup/hosted-watch.json")), p, HostedAddonWatch.HOSTED_JSON));
        // the other systems' entries are their own
        assertFalse(HostedAddon.parse(runtime).sha256.equals(p.sha256));
        assertFalse(HostedAddon16.pins(runtime).sha256.equals(p.sha256));
        // the kernel kit pins kernel k16 (78b0da6e: 35a68fb6's k15 + 0133, the Digital Crown and IOSurfaceRoot for NanoSettings, + the 10-bit scan-out), and carries the set's conf as the repository has it
        HostedSetupPlan plan = HostedSetupPlan.load(repo("setup/hosted-watch.json"));
        assertTrue(plan.system.watch());
        assertTrue(plan.kernelKit.kernel.sha256.startsWith("78b0da6e"));
        assertTrue(plan.kernelKit.kit.sha256.startsWith("80b50d9f"));
    }
}
