package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * The setup of watchOS and iOS 16 (setup/hosted-watch.json, setup/hosted16.json: written by tools/guests-setup/gen_guest_pins.py):
 * the plan reads, its pins fit each other, the seed job's placeholders and files are the ones the scripts need, and the job scripts
 * that are copies of iOS 27's say so.
 */
public class HostedGuestSetupTest {
    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static HostedSetupPlan watch() throws IOException {
        return HostedSetupPlan.parse(text("../setup/hosted-watch.json"));
    }

    private static HostedSetupPlan ios16() throws IOException {
        return HostedSetupPlan.parse(text("../setup/hosted16.json"));
    }

    @Test
    public void theWatchPlanReads() throws IOException {
        HostedSetupPlan p = watch();
        assertEquals(HostedSystem.WATCHOS, p.system);
        assertEquals("hosted-watch.json", p.system.planFile());
        assertEquals("24S118", p.build);
        assertEquals(6, p.members.size());
        HostedSetupPlan.Member os = p.memberByRole("os");
        assertTrue(os.aea);
        assertEquals("os.img", os.to);
        assertEquals(8965324800L, p.file("os.img").size);
        // the kernelcache is of iOS 27.0.1's IPSW, with its own address
        HostedSetupPlan.Member kc = p.memberByRole("kernelcache");
        assertTrue(kc.input);
        assertNotNull(kc.url);
        assertTrue(kc.url.contains("iPhone18,2_27.0.1_24A446"));
        assertEquals("24A446", p.kernelKit.build);
        assertEquals("oneios/userland/image-hook-watchos", p.seed.hook);
        assertEquals(p.manifest.hookSha256, p.kit.file(p.seed.hook).sha256);
        HostedSetupPlan.FileSpec id = p.file("identity.adt");
        assertEquals("seed", id.by);
        assertEquals("devicetree", id.from);
        assertEquals(1, p.images().size());
        assertEquals(1, p.kernelKit.place.size());
        assertEquals("xnuhost.conf", p.kernelKit.place.get(0).to);
        assertTrue(p.manifest.kernelList());
        assertTrue(p.manifest.hooked());
    }

    @Test
    public void theIos16PlanReads() throws IOException {
        HostedSetupPlan p = ios16();
        assertEquals(HostedSystem.IOS16, p.system);
        assertEquals("hosted16.json", p.system.planFile());
        HostedSetupPlan.Member os = p.memberByRole("os");
        assertTrue(os.udif);
        assertFalse(os.aea);
        assertEquals(0, os.method);
        assertEquals(5635047424L, p.file("os.img").size);
        assertTrue(os.bytes != p.file("os.img").size);
        assertEquals(8, p.memberByRole("systemos").method);
        assertEquals(3, p.images().size());
        assertEquals("oneios/userland/image-hook-ios16", p.seed.hook);
        assertNull(p.memberByRole("os").url);
        assertEquals("seed", p.file("identity.adt").by);
    }

    @Test
    public void thePlanOfAnotherSystemIsNotTakenForThis() throws IOException {
        assertTrue(watch().system != ios16().system);
    }

    @Test
    public void aUdifMemberMustBeStoredAndNotEncrypted() throws IOException {
        String t = text("../setup/hosted16.json").replace("\"udif\": true,", "\"udif\": true,\n   \"aea\": true,");
        try {
            HostedSetupPlan.parse(t);
            fail("an AEA UDIF member");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("UDIF"));
        }
    }

    @Test
    public void theWatchSeedJobGetsItsPlaceholdersAndFiles() throws IOException {
        HostedSetupPlan p = watch();
        Map<String, String> v = HostedSeedJob.vars(p);
        assertEquals("24S118", v.get("BUILD"));
        assertEquals("27.2", v.get("VERSION"));
        assertEquals("2", v.get("SCALE"));
        assertEquals("16847", v.get("ENTRIES"));
        assertEquals("true", v.get("DIRTY"));
        assertEquals(p.manifest.commit, v.get("COMMIT"));
        String script = HostedSeedJob.fill(text("../setup/phone/jobs/hostedwatch-seed.sh"), v);
        assertFalse(script, script.contains("{BUILD}") || script.contains("{ENTRIES}") || script.contains("{DIRTY}"));
    }

    @Test
    public void theIos16SeedJobHasItsOwnPlaceholders() throws IOException {
        HostedSetupPlan p = ios16();
        Map<String, String> v = HostedSeedJob.vars(p);
        assertEquals("16.7.16", v.get("VERSION"));
        assertEquals("3", v.get("SCALE"));
        assertEquals("false", v.get("DIRTY"));
    }

    @Test
    public void theNativeKernelJobWorksOnIos27sBuildWithTheSystemsOwnName() throws IOException {
        for (HostedSetupPlan p : new HostedSetupPlan[] {watch(), ios16()}) {
            java.util.List<String> a = HostedKernelJob.toolArgs(p, new File("kit"), new File("kit.sums"), new File("k.im4p"), new File("work"));
            assertEquals("kernel", a.get(0));
            assertEquals(p.system.id, a.get(a.indexOf("--tag") + 1));
            // (the plan's build is the guest's own: the prelink data, the profile and the reviewed records are iOS 27.0.1's)
            assertEquals("24A446", a.get(a.indexOf("--build") + 1));
            assertEquals(p.kernelKit.decodedSha256, a.get(a.indexOf("--kc-sha") + 1));
            assertEquals("oneios/kernel/unixnu/profiles/os/ios-27.0.1-24A446/profile.toml", a.get(a.indexOf("--profile") + 1));
            assertEquals("reviewed-24A446-v54.json", a.get(a.indexOf("--reviewed") + 1));
            assertEquals("lead,user", a.get(a.indexOf("--reviewed-dirs") + 1));
            assertNotNull(p.kernelKit.kit.file("oneios/kernel/prelink/pairs-24A446.json"));
            assertNotNull(p.kernelKit.kit.file(a.get(a.indexOf("--profile") + 1)));
            assertNotNull(p.kernelKit.kit.file("oneios/kernel/prelink/" + a.get(a.indexOf("--reviewed") + 1)));
        }
    }

    @Test
    public void theSetsHaveRoomNumbers() throws IOException {
        // the watch: the download (5.1 GB), the image's net (3.9 GB), the seed 1.5, kit 0.1, kernel 0.6, manifest 0.05
        HostedSetupPlan w = watch();
        assertEquals(3.94, HostedSetupWords.addGB(HostedSystem.WATCHOS, w, "decrypt"), 0.02);
        assertTrue(HostedSetupWords.addGB(HostedSystem.WATCHOS, w, "fetch") > 5.0);
        // iOS 16: the raw image is 5.6 GB while the 4.7 GB UDIF file is still there
        HostedSetupPlan p = ios16();
        assertEquals(5.64, HostedSetupWords.addGB(HostedSystem.IOS16, p, "decrypt"), 0.02);
        assertTrue(HostedSetupWords.addGB(HostedSystem.IOS16, p, "fetch") > 7.4);
    }

    @Test
    public void everySystemWithASetupHasItsPlanFile() {
        for (HostedSystem s : HostedSystem.ALL) {
            assertTrue(s.planFile(), new File("../setup/" + s.planFile()).isFile());
        }
    }

    @Test
    public void everySystemsPlanIsFoundByItsFileNameAndIsForThatSystem() throws IOException {
        // (watchOS's id is hostedwatch but its file is hosted-watch.json: hasPlan once looked for hostedwatch.json)
        String[] want = {"setup/hosted27.json", "setup/hostedmac.json", "setup/hosted-watch.json", "setup/hosted16.json", "setup/hosted7.json", "setup/hosted-duo.json", "setup/hosted-vision.json"};
        for (int i = 0; i < HostedSystem.ALL.length; i++) {
            HostedSystem s = HostedSystem.ALL[i];
            assertEquals(want[i], PhoneSetupHosted.planAsset(s));
            File f = new File("../" + PhoneSetupHosted.planAsset(s));
            assertTrue(f.getPath(), f.isFile());
            assertEquals(s, HostedSetupPlan.parse(text(f.getPath())).system);
        }
    }

    @Test
    public void onlyMacosAsksForAnAccount() {
        for (HostedSystem s : HostedSystem.ALL) {
            assertEquals(s.id, s.mac(), PhoneSetupHosted.accountNeeded(s, false));
            assertFalse(s.id, PhoneSetupHosted.accountNeeded(s, true));
        }
        // the decision an own system gives (prestart's: KEPT) never makes the start ask
        for (HostedSystem s : new HostedSystem[] {HostedSystem.WATCHOS, HostedSystem.IOS16}) {
            HostedSetupStart.Outcome o = HostedSetupStart.check(() -> null,
                    () -> new HostedMacAccount.Decision(HostedMacAccount.Kind.KEPT, null, null), () -> { }, () -> Long.MAX_VALUE, () -> 0L, s);
            assertTrue(s.id + " " + o.kind, o.kind != HostedSetupStart.Kind.ASK);
        }
    }

    @Test
    public void theSetupWordsOfTheOwnSystemsDoNotSpeakOfAMac() throws IOException {
        for (HostedSystem s : new HostedSystem[] {HostedSystem.WATCHOS, HostedSystem.IOS16}) {
            String[] all = {HostedSetupWords.storeNote(s, 5L << 30), HostedSetupWords.removeText(s, "9 GB", true, 5L << 30),
                    HostedSetupWords.removeText(s, "9 GB", false, 0), HostedSetupWords.details(s, null), HostedSetupWords.noSetup(s)};
            for (String w : all) {
                assertFalse(s.id + ": " + w, w.contains("Mac") || w.contains("account"));
            }
        }
    }

    @Test
    public void theKernelsBuildIsThePrelinkedOneNotTheGuestsOwn() throws IOException {
        assertEquals("24A446", watch().kernelBuild());
        assertEquals("24A446", ios16().kernelBuild());
        assertEquals("24S118", watch().build);
        assertEquals("20H392", ios16().build);
        // iOS 27 and macOS have no other build for their kernel
        assertEquals("24A446", HostedSetupPlan.parse(text("../setup/hosted27.json")).kernelBuild());
        assertEquals("26B131", HostedSetupPlan.parse(text("../setup/hostedmac.json")).kernelBuild());
    }

    /**
     * macOS, iOS 16 and watchOS get no helper kit: the plan's kit has no url, the setup and the update have no kit step, and the seed's
     * recipe is what it was when the kit was a download (its file pins are still in it), so a set that is made stays current.
     */
    @Test
    public void theHelperKitOfMacWatchAndIos16IsNotFetchedAndTheRecipeIsTheSame() throws IOException {
        String[][] files = {{"hostedmac.json", "hostedmac-seed.sh"}, {"hosted-watch.json", "hostedwatch-seed.sh"}, {"hosted16.json", "hosted16-seed.sh"}};
        for (String[] f : files) {
            String t = text("../setup/" + f[0]);
            HostedSetupPlan p = HostedSetupPlan.parse(t);
            assertFalse(f[0], p.needKit().fetched());
            assertFalse(f[0], p.needKit().files.isEmpty());
            assertFalse(f[0], PhoneSetupHosted.kitFetched(p));
            assertNull(f[0], PhoneSetupHosted.localKit(new File("build/none"), p));
            for (String[] s : HostedSetupWords.steps(p.system, p)) {
                assertFalse(f[0], s[0].equals("kit"));
            }
            assertEquals(f[0], java.util.Arrays.asList("seed", "kernel", "manifest"),
                    new HostedUpdate.Action(true, true, false, null, p.system).steps());
            // the same plan with the kit as a download: the same recipe
            String withUrl = t.replace(" \"kit\": {\n", " \"kit\": {\n  \"url\": \"https://example.com/kit.tar\",\n  \"size\": 10240,\n  \"sha256\": \""
                    + "ab".repeat(32) + "\",\n");
            HostedSetupPlan q = HostedSetupPlan.parse(withUrl);
            assertTrue(f[0], q.needKit().fetched());
            String script = text("../setup/phone/jobs/" + f[1]);
            assertEquals(f[0], HostedSeedJob.recipe(script, q), HostedSeedJob.recipe(script, p));
            // a size or a hash without the url is a mistake
            try {
                HostedSetupPlan.parse(t.replace(" \"kit\": {\n", " \"kit\": {\n  \"size\": 10240,\n"));
                fail(f[0]);
            } catch (IOException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("no url"));
            }
        }
        // iOS 27's is a download, and its update still has the kit step
        HostedSetupPlan i27 = HostedSetupPlan.parse(text("../setup/hosted27.json"));
        assertTrue(i27.needKit().fetched());
        assertEquals(java.util.Arrays.asList("kit", "seed", "manifest"), new HostedUpdate.Action(false, true, false, null, HostedSystem.IOS27).steps());
    }

    @Test
    public void aKernelOf24A446IsAcceptedForWatchAndIos16AndRefusedByTheirOwnBuild() throws IOException {
        File dir = java.nio.file.Files.createTempDirectory("kb").toFile();
        try {
            java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(9 << 20).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            h.putInt(0, 0xfeedfacf);
            h.putInt(4, 0x0100000c);
            h.putInt(12, 0xc);
            byte[] b = h.array();
            byte[] tag = "xnu-12377.1.9~1/RELEASE_ARM64E 24A446 ".getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(tag, 0, b, 100, tag.length);
            File k = new File(dir, "kernel.kc");
            Files.write(k.toPath(), b);
            for (HostedSetupPlan p : new HostedSetupPlan[] {watch(), ios16()}) {
                assertNull(p.system.id, HostedKernelImport.problem(k, p.kernelBuild(), () -> false, p.system));
                String why = HostedKernelImport.problem(k, p.build, () -> false, p.system);
                assertTrue(p.system.id + ": " + why, why != null && why.contains("does not name the build " + p.build));
            }
        } finally {
            HostedSetupCore.deleteTree(dir);
        }
    }

    @Test
    public void theNativeSeedHookArgsOfWatchAndIos16() throws IOException {
        File dt = new File("build/dt.bin");
        for (HostedSetupPlan p : new HostedSetupPlan[] {watch(), ios16()}) {
            boolean w = p.system.watch();
            java.util.List<String> a = HostedSeedJob.hookToolArgs(p, new File("os.img"), w ? null : new File("systemos.img"), dt, new File("kit"), new File("work"));
            assertEquals("seed-hook", a.get(0));
            assertEquals(w ? "watchos" : "ios16", a.get(a.indexOf("--kind") + 1));
            assertEquals(p.system.id, a.get(a.indexOf("--tag") + 1));
            assertEquals(p.build, a.get(a.indexOf("--build") + 1));
            assertEquals(p.version, a.get(a.indexOf("--version") + 1));
            assertEquals(String.valueOf(p.seed.entries), a.get(a.indexOf("--entries") + 1));
            assertEquals(String.valueOf(p.seed.epoch), a.get(a.indexOf("--epoch") + 1));
            assertEquals(String.valueOf(p.manifest.dirty), a.get(a.indexOf("--dirty") + 1));
            assertEquals(p.manifest.commit, a.get(a.indexOf("--commit") + 1));
            assertEquals(p.seed.hook, a.get(a.indexOf("--hook") + 1));
            assertEquals(w ? "userland/image-hook-watchos" : "userland/image-hook-ios16", a.get(a.indexOf("--hook-label") + 1));
            assertEquals("strict", a.get(a.indexOf("--seed-check") + 1));
            assertEquals(w, !a.contains("--systemos"));
            assertTrue(a.contains("--devicetree"));
            assertFalse(a.contains("--device-name"));
            assertEquals(2, java.util.Collections.frequency(a, "--overlay-file"));
            assertEquals(w ? "2" : "3", a.get(a.indexOf("--scale") + 1));
            Files.write(new File("build/hookargs-" + (w ? "watch" : "ios16") + ".txt").toPath(),
                    (String.join("\n", a) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }
}
