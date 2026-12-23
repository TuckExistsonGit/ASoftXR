package com.asoft.ios;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * What is iOS 7's own in an update (HostedUpdate has the stage, the journal and the order). Its set is made on the phone from Apple's
 * disk image and this app's kit (the graphics engine, the patch list, xnuhost.conf), so a new kit changes files all over os.img, their
 * signatures and the trust cache. The disk image and its key are gone by then, and are not needed: the setup tool left os.img.undo
 * beside os.img (3 MB: the bytes of Apple's that the changes took the place of), and asoft-setup ios7-update makes from the two the
 * very set that a new setup with the new kit would make, into the stage.
 *
 * The set's manifest says which kit it was made with (setup.kit_sha256); that is compared with the plan's. A set without that record
 * is "not known", never "current"; one without the undo file (made before there was one, or copied in) cannot be made again here: it
 * starts as it is and the panel says so.
 *
 * In HostedUpdate.Action the part called seed is, for iOS 7, everything made from the kit. The Data seed itself never changes: the
 * user's data was started from it, and the kit has no part in it.
 */
final class Ios7Update {
    private Ios7Update() {}

    static final String UNDO = "os.img.undo";
    private static final byte[] UNDO_MAGIC = "asoft ios7 undo 1\n".getBytes(StandardCharsets.US_ASCII);

    // -- the comparison -----------------------------------------------------------------------------------------

    /** The kit the set in @image says it was made with, or null. */
    static String madeWith(File image) {
        try {
            Object setup = HostedSetupCore.readObject(new File(image, HostedImage.MANIFEST)).get("setup");
            String sha = setup instanceof Map ? MiniJson.str((Map<?, ?>) setup, "kit_sha256") : null;
            return sha != null && sha.matches("[0-9a-f]{64}") ? sha : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    static HostedCurrency.Part kit(File image, HostedSetupPlan plan) {
        if (plan == null || plan.kit == null) {
            return new HostedCurrency.Part(HostedCurrency.State.NOT_KNOWN, "this version of the app pins no iOS 7 kit to compare with");
        }
        String made = madeWith(image), now = plan.kit.sha256;
        if (made == null) {
            return new HostedCurrency.Part(HostedCurrency.State.NOT_KNOWN, "the set has no record of the kit it was made with; this version's is "
                    + brief(now));
        }
        return made.equalsIgnoreCase(now) ? new HostedCurrency.Part(HostedCurrency.State.CURRENT, "made with this version's kit, " + brief(now))
                : new HostedCurrency.Part(HostedCurrency.State.OLD, "the set was made with kit " + brief(made) + "; this version's is " + brief(now));
    }

    private static String brief(String sha) {
        return sha.substring(0, 12) + "...";
    }

    /** The set has the file an update goes back to Apple's bytes with (the tool checks all of it before it writes anything). */
    static boolean canUndo(File image) {
        byte[] head = new byte[UNDO_MAGIC.length];
        try (DataInputStream in = new DataInputStream(new FileInputStream(new File(image, UNDO)))) {
            in.readFully(head);
            return Arrays.equals(head, UNDO_MAGIC);
        } catch (IOException e) {
            return false;
        }
    }

    /** What an update of the set in @image would do; seedHeld: its files are not this version's (or not known) and cannot be made again here. */
    static HostedUpdate.Action decide(File image, HostedCurrency.SetFacts set, HostedSetupPlan plan, String ownKernelSha256) {
        // (iOS 16's rule: only a kernel recorded as the user's own is theirs; any other that is not the pinned one counts as made here, and is old)
        HostedCurrency.Part kernel = HostedCurrency.kernel(set, plan, ownKernelSha256, set.kernel == null ? null : set.kernel.sha256),
                kit = kit(image, plan);
        boolean stale = plan != null && plan.kit != null && plan.image != null && kit.stale(), can = canUndo(image);
        return new HostedUpdate.Action(plan != null && plan.kernelKit != null && kernel.stale(), stale && can, stale && !can,
                new HostedCurrency.Result(kernel, kit), HostedSystem.IOS7);
    }

    static List<String> steps(HostedUpdate.Action a) {
        List<String> s = new ArrayList<>();
        if (a.seed) {
            s.add("kit");
            s.add("image");
        }
        if (a.kernel) {
            s.add("kernel");
        }
        if (!s.isEmpty()) {
            s.add("manifest");
        }
        return s;
    }

    // -- the work -------------------------------------------------------------------------------------------------

    /** The files the kit makes, into @stage, from the finished set and this version's kit. */
    static void make(HostedSetupCore.Env e, File stage) throws IOException {
        HostedKit.run(e);
        HostedSetupCore.stopCheck(e);
        File kit = HostedKit.dir(e.root), image = HostedSetupCore.image(e.root);
        HostedSetupPlan.Image pins = e.plan.needImage();
        HostedIos7.tool(e, "image", Arrays.asList("ios7-update", "--set", image.getPath(), "--patches", new File(kit, HostedIos7.PATCHES).getPath(),
                "--slots", new File(kit, "slots").getPath(), "--out", stage.getPath(), "--volume-uuid", pins.volumeUuid, "--set-id", pins.setId,
                "--kit-sha256", e.plan.needKit().sha256));
        for (String n : new String[] {"os.img", "os.img.hashes", UNDO, "trust", "overlay", HostedImage.MANIFEST}) {
            if (!new File(stage, n).exists()) {
                throw new IOException("the setup tool left no " + n);
            }
        }
        Files.copy(new File(kit, HostedIos7.CONF).toPath(), new File(stage, HostedIos7.CONF).toPath());
    }

    /** The manifest of the set as the update will leave it, into @stage: the tool's (or the set's, when only the kernel is new) with the kernel's entries. */
    static void manifest(HostedSetupCore.Env e, File stage) throws IOException {
        HostedSetupCore.stopCheck(e);
        e.progress.step(HostedSetupCore.step(e.plan, "manifest"), 50, "Writing the manifest");
        File image = HostedSetupCore.image(e.root), to = new File(stage, HostedImage.MANIFEST);
        Map<String, Object> doc = HostedSetupCore.readObject(to.isFile() ? to : new File(image, HostedImage.MANIFEST));
        Files.write(to.toPath(), HostedIos7.withKernel(image, stage, doc).getBytes(StandardCharsets.UTF_8));
    }

    /** The kit has done its work. */
    static void done(File root) {
        HostedSetupCore.deleteTree(HostedKit.dir(root));
        HostedKit.tar(root).delete();
    }

    // -- the words ------------------------------------------------------------------------------------------------

    /** The most an update fetches: the kit, the kernel kit and Apple's kernelcache, those that it needs. */
    private static String download(HostedUpdate.Action a, HostedSetupPlan plan, boolean kernelKit, long inputBytes) {
        long n = inputBytes;
        if (plan != null && a.seed && plan.kit != null) {
            n += plan.kit.size;
        }
        if (plan != null && a.kernel && kernelKit && plan.kernelKit != null) {
            n += plan.kernelKit.kit.size;
        }
        return n <= 0 ? "" : ", with a download of up to " + Math.max(1, Math.round(n / 1e6)) + " MB";
    }

    static String cardLine(HostedUpdate.Action a, HostedSetupPlan plan, boolean kernelKit, long inputBytes) {
        return "A few minutes" + download(a, plan, kernelKit, inputBytes) + ". Your iPhone's apps and data stay.";
    }

    static String panelText(HostedUpdate.Action a, HostedSetupPlan plan, String unfinished, boolean kernelKit, long inputBytes) {
        String why = a.seed && a.kernel ? "this version of the app has newer graphics, fixes and kernel for it"
                : a.seed ? "this version of the app has newer graphics and fixes for it" : "this version of the app has another kernel for it";
        return "iOS 7 needs an update before it starts: " + why + ". " + cardLine(a, plan, kernelKit, inputBytes)
                + " Neither Apple's file nor the key is needed again."
                + (unfinished == null || unfinished.isEmpty() ? "" : "\nThe last try did not finish: " + unfinished);
    }

    /** What the panel says of a set that starts and whose files are not known to be this version's, or null. */
    static String note(HostedUpdate.Action a) {
        if (a == null || !a.seedHeld) {
            return null;
        }
        return (a.found.seed.state == HostedCurrency.State.OLD ? "This set was made by an older version of the app"
                : "It is not known which version of the app made this set") + ", and it cannot be updated in place: Remove and Set up make it new "
                + "(your iPhone's data stays).";
    }
}
