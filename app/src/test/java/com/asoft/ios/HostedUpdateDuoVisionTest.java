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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.asoft.ios.HostedCurrency.Part;
import com.asoft.ios.HostedCurrency.Result;
import com.asoft.ios.HostedCurrency.State;
import com.asoft.ios.HostedUpdate.Action;

/**
 * The update of the iPhone Duo's set and of visionOS's (HostedUpdate; the rest of its rules are HostedUpdateTest's): the files that belong to
 * a kernel, the Duo's in cfg/ and beside the image and visionOS's GPU plug-in, are compared and replaced with it, in one go.
 */
public class HostedUpdateDuoVisionTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final int KERNEL_BYTES = 9 << 20;
    private static final byte[] INPUT = new byte[3000];

    private File root, image;
    private HostedK2Fixture.Kit kernelKit;
    private HostedK2Fixture.KernelMade made;
    private HostedSetupPlan duo;
    private final List<String> order = new ArrayList<>(), fetched = new ArrayList<>(), cleared = new ArrayList<>();

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File f, byte[] b) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), b);
    }

    private static void write(File f, String s) throws IOException {
        write(f, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] read(File f) throws IOException {
        return Files.readAllBytes(f.toPath());
    }

    /** The Duo's real plan with small images and inputs, and a kernel kit of a few bytes a file. */
    @Before
    @SuppressWarnings("unchecked")
    public void make() throws Exception {
        root = tmp.newFolder("hostedduo");
        image = HostedSetupCore.image(root);
        Map<String, Object> t = (Map<String, Object>) MiniJson.parse(text("../setup/hosted-duo.json"));
        Map<String, Object> kc = HostedK2Fixture.block(HostedK2Fixture.block(t, "kernelKit"), "kernelcache");
        List<String> paths = new ArrayList<>();
        for (Object f : (List<Object>) HostedK2Fixture.block(t, "kernelKit").get("files")) {
            paths.add((String) ((Map<String, Object>) f).get("path"));
        }
        kernelKit = new HostedK2Fixture.Kit(tmp.newFolder(), paths.toArray(new String[0]), new String[0]);
        made = new HostedK2Fixture.KernelMade(tmp.newFolder(), KERNEL_BYTES, "24C69");
        HostedK2Fixture.useKernelKit(t, kernelKit, "https://example.invalid/duo-kit.tar", made);
        HostedK2Fixture.block(t, "kernelKit").put("kernelcache", kc);
        HostedK2Fixture.block(HostedK2Fixture.block(t, "duo"), "madeFor").put("kernel", HostedK2Fixture.sha256(made.kernelBytes));
        for (Object o : (List<Object>) t.get("files")) {
            Map<String, Object> f = (Map<String, Object>) o;
            if (f.get("hashes") != null) {
                f.put("size", (double) (1 << 20));
                ((Map<String, Object>) f.get("hashes")).put("size", (double) HostedHashList.listSize(1 << 20, HostedSetupPlan.CHUNK));
            }
        }
        for (Object o : (List<Object>) HostedK2Fixture.block(t, "source").get("members")) {
            Map<String, Object> m = (Map<String, Object>) o;
            if ("app".equals(m.get("role"))) {
                m.put("bytes", (double) (1 << 20));
            } else if ("kernelcache".equals(m.get("role")) || "devicetree".equals(m.get("role"))) {
                m.put("bytes", (double) INPUT.length);
                m.put("sha384", HostedSetupCore.digestOf(INPUT, "SHA-384"));
            }
        }
        duo = HostedK2Fixture.plan(t);
        assertEquals(HostedSystem.DUO, duo.system);
    }

    private HostedSetupCore.Env env() throws IOException {
        HostedSetupCore.Env e = new HostedSetupCore.Env(root, duo, new HostedK2Fixture.Rec(), () -> false, new IpswFetch[1], null, null, cleared::add, "unused");
        e.kernelKitUrl = kernelKit.tar.getPath();
        e.kernelJob = (env, kit, to) -> {
            order.add("kernel");
            write(new File(to, "kernel.kc"), made.kernelBytes);
            write(new File(to, "kernel.kc.hashes"), made.hashesBytes);
        };
        e.deviceJob = (env, to) -> {
            order.add("device");
            assertEquals(HostedUpdate.stage(root), to);
            for (String p : HostedDuoPlan.made()) {
                write(new File(to, p), p.equals(HostedDuoPlan.RECORD) ? duo.needDuo().recipe() + "\n" : "new " + p);
            }
        };
        e.downloader = (env, want, url) -> {
            for (HostedSetupPlan.Member m : want) {
                fetched.add(m.role);
                write(new File(HostedSetupCore.ipsw(root), m.leaf()), INPUT);
            }
        };
        return e;
    }

    /** A Duo set of an earlier version: its kernel is another one, and so are the files beside it. */
    private void oldDuo() throws Exception {
        Random r = new Random(3);
        for (HostedSetupPlan.FileSpec f : duo.files) {
            byte[] b = new byte[(int) f.size];
            r.nextBytes(b);
            write(new File(image, f.path), b);
            if (f.hashes != null) {
                write(new File(image, f.hashes.path), new byte[(int) f.hashes.size]);
            }
        }
        write(new File(image, "data.seed"), new byte[20480]);
        File k = HostedK2Fixture.kernel(new File(image, "kernel.kc"), KERNEL_BYTES, "24C69");
        byte[] b = read(k);
        b[5000] ^= 1;
        Files.write(k.toPath(), b);
        HostedHashList.write(k, new File(image, "kernel.kc.hashes"), HostedSetupPlan.CHUNK, d -> { }, () -> false);
        write(new File(image, "overlay/userland/xnuhost.conf"), "overlay\n");
        File keep = HostedSeedJob.keep(root);
        write(new File(keep, "seed.json"), "{\"format\": \"tar\", \"root\": \"/private/var\", \"entries\": 20862, \"added\": 64, \"changed\": 1}\n");
        write(new File(keep, "hook-info.json"), "{\"tool\": \"userland/roottweak\", \"build\": \"24C69\"}\n");
        for (String p : HostedDuoPlan.made()) {
            write(new File(root, p), "old " + p);
        }
        HostedSetupCore.manifest(env());
        HostedSetupCore.recordMadeKernel(root, HostedCurrency.read(image).kernel.sha256);
    }

    private Result found() throws IOException {
        return HostedCurrency.beside(HostedCurrency.check(HostedCurrency.read(image), duo, null, HostedSetupCore.madeKernel(root), null, null),
                duo.needDuo().problem(root));
    }

    @Test
    public void theDuosKernelAndItsOwnFilesAreReplacedTogetherAndTheDataStays() throws Exception {
        oldDuo();
        File store = new File(HostedRun.data(root), HostedData.STORE);
        write(store, "the user's Duo");
        byte[] seed = read(new File(image, "data.seed"));
        assertEquals(State.OLD, found().kernel.state);
        Action a = HostedUpdate.decide(found(), duo, true, HostedSystem.DUO);
        assertEquals(Arrays.asList("device", "kernel", "manifest"), a.steps());
        assertTrue(a.seedHeld);
        // both inputs are gone from the phone: both are named in the size and fetched
        assertEquals(2L * INPUT.length, HostedUpdate.inputFetchBytes(root, duo, a));

        HostedUpdate.run(env(), a, () -> true);

        assertEquals(Arrays.asList("device", "kernel"), order);
        assertTrue(fetched.toString(), fetched.contains("kernelcache") && fetched.contains("devicetree") && fetched.size() == 2);
        assertArrayEquals(made.kernelBytes, read(new File(image, "kernel.kc")));
        for (String p : HostedDuoPlan.made()) {
            assertNotEquals(p, "old " + p, new String(read(new File(root, p)), StandardCharsets.UTF_8));
        }
        assertArrayEquals(seed, read(new File(image, "data.seed")));
        assertEquals("the user's Duo", new String(read(store), StandardCharsets.UTF_8));
        assertEquals(HostedK2Fixture.sha256(made.kernelBytes), HostedSetupCore.madeKernel(root));
        assertEquals(State.CURRENT, found().kernel.state);
        assertFalse(HostedUpdate.stage(root).exists());
        assertTrue(cleared.isEmpty());
        // a new set of files for the same kernel is an update too
        write(new File(root, HostedDuoPlan.RECORD), "0000\n");
        assertEquals(State.OLD, found().kernel.state);
    }

    @Test
    public void aFailedDeviceStepLeavesTheDuoAsItWas() throws Exception {
        oldDuo();
        HostedSetupCore.Env e = env();
        e.deviceJob = (env, to) -> {
            write(new File(to, "cfg/duo.conf"), "half");
            throw new IOException("no");
        };
        Action a = HostedUpdate.decide(found(), duo, true, HostedSystem.DUO);
        assertThrows(IOException.class, () -> HostedUpdate.run(e, a, () -> true));
        for (String p : HostedDuoPlan.made()) {
            assertEquals("old " + p, new String(read(new File(root, p)), StandardCharsets.UTF_8));
        }
        assertFalse(HostedUpdate.stage(root).exists());
        assertTrue(order.isEmpty());
    }

    @Test
    public void aKillWhileTheDuosFilesMoveIsFinished() throws Exception {
        oldDuo();
        File stage = HostedUpdate.stage(root);
        write(new File(stage, "cfg/duo.conf"), "new conf");
        write(new File(stage, "image/kernel.kc.cachetab"), "new table");
        write(new File(stage, "image/manifest.json"), read(new File(image, "manifest.json")));
        HostedUpdate.begin(root, new Action(true, false, false, found(), HostedSystem.DUO));
        // cfg/duo.conf had moved already when the app was killed
        Files.delete(new File(root, "cfg/duo.conf").toPath());
        Files.move(new File(stage, "cfg/duo.conf").toPath(), new File(root, "cfg/duo.conf").toPath());
        assertEquals(HostedUpdate.FINISHED, HostedUpdate.settle(root));
        assertEquals("new conf", new String(read(new File(root, "cfg/duo.conf")), StandardCharsets.UTF_8));
        assertEquals("new table", new String(read(new File(image, "kernel.kc.cachetab")), StandardCharsets.UTF_8));
        assertFalse(stage.exists());
    }

    @Test
    public void aDuoFromBeforeTheRecordIsToldByItsFiles() throws Exception {
        HostedDuoPlan d = duo.needDuo();
        for (HostedDuoPlan.Item i : d.files) {
            write(new File(root, i.to), kernelKit.files.get(i.pin.path));
        }
        // (the identity is Apple's bytes: the test has none, and says so)
        assertTrue(d.problem(root).startsWith(HostedDuoPlan.IDENTITY_TO));
        write(new File(root, "cfg/duo.conf"), "another");
        assertTrue(d.problem(root).startsWith("cfg/duo.conf"));
        write(new File(root, HostedDuoPlan.RECORD), d.recipe() + "\n");
        assertNull(d.problem(root));
    }

    @Test
    public void visionosPlugInIsComparedWithItsKernel() throws Exception {
        HostedSetupPlan p = HostedSetupPlan.parse(text("../setup/hosted-vision.json"));
        StringBuilder files = new StringBuilder();
        for (HostedSetupPlan.Place x : p.kernelKit.place) {
            HostedSetupPlan.KitFile f = p.kernelKit.kit.file(x.file);
            files.append(files.length() == 0 ? "" : ",").append("{\"path\":\"").append(x.to).append("\",\"role\":\"").append(x.role).append("\",\"size\":")
                    .append(f.size).append(",\"sha256\":\"").append(f.sha256).append("\"}");
        }
        String addon = p.gpuAddon().pins.sha256;
        files.append(",{\"path\":\"kernel.kc.gpuaddon\",\"role\":\"gpu-addon\",\"size\":").append(p.gpuAddon().pins.size).append(",\"sha256\":\"")
                .append(addon).append("\"}");
        String m = "{\"files\":[" + files + "]}";
        assertNull(HostedCurrency.placedProblem(HostedCurrency.parse(m), p));
        String no = HostedCurrency.placedProblem(HostedCurrency.parse(m.replace(addon, addon.replace(addon.charAt(0), addon.charAt(0) == '0' ? '1' : '0'))), p);
        assertTrue(no, no.startsWith("kernel.kc.gpuaddon beside the kernel"));
        assertNotNull(HostedCurrency.placedProblem(HostedCurrency.parse("{\"files\":[]}"), p));

        Part seed = new Part(State.CURRENT, ""), own = new Part(State.OWN, "mine");
        Result current = new Result(new Part(State.CURRENT, "k"), seed);
        assertEquals(State.OLD, HostedCurrency.beside(current, no).kernel.state);
        assertEquals(State.CURRENT, HostedCurrency.beside(current, null).kernel.state);
        // a kernel the user brought stays theirs, whatever is beside it
        assertEquals(State.OWN, HostedCurrency.beside(new Result(own, seed), no).kernel.state);
        Action a = HostedUpdate.decide(HostedCurrency.beside(current, no), p, true, HostedSystem.VISIONOS);
        assertEquals(Arrays.asList("kernel", "manifest"), a.steps());
        String line = HostedUpdate.cardLine(a, p, true, 0);
        assertEquals("About a minute, with an 18 MB download. Your Apple Vision Pro's data stays.", line);
        // the rooms come from Apple again when its seed is made again
        Action s = HostedUpdate.decide(new Result(new Part(State.CURRENT, "k"), new Part(State.OLD, "s")), p, false, HostedSystem.VISIONOS);
        assertEquals(p.rooms.download, HostedUpdate.inputFetchBytes(root, p, s));
        assertTrue(HostedUpdate.cardLine(s, p, false, p.rooms.download).contains("MB from Apple"));
    }

    @Test
    public void everySystemOfTheSharedCardOffersItsUpdate() {
        for (HostedSystem s : new HostedSystem[] {HostedSystem.WATCHOS, HostedSystem.IOS16, HostedSystem.IOS7, HostedSystem.DUO, HostedSystem.VISIONOS}) {
            assertTrue(s.name, s.cardUpdates());
        }
        assertFalse(HostedSystem.IOS27.cardUpdates());
    }
}
