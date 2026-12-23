package com.asoft.ios;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * iOS 7.1.2's own setup steps. Its set is not decrypted and seeded as iOS 16's is: the native tool opens Apple's disk image with the
 * user's key (root) and makes the whole set from that file system and our kit (image); the kernel is made as iOS 16's is
 * (HostedSetupCore.kernel), and the manifest step adds it and the kit's conf to the tool's manifest, as tools/ios7/make-ios7-set.py does
 * on a PC. The steps: fetch, kit, root, image, kernel, manifest. No Android classes (HostedIos7SetupTest).
 */
final class HostedIos7 {
    private HostedIos7() {}

    /** The native tool (NativeTool.run of asoft-setup; a test's own). */
    interface Tool {
        NativeTool.Result run(List<String> args, File dir, NativeTool.Listener l, BooleanSupplier cancelled) throws IOException;
    }

    /** The member of the IPSW that is iOS's file system, encrypted. */
    static final String ROOT_ROLE = "rootfs";
    static final String CONF = "xnuhost.conf";
    static final String PATCHES = "patches-11D257.json";
    static final String KERNEL_HASHES = HostedKernelImport.KERNEL + ".hashes";

    /** The IPSW picked on the setup page: a copy of the app's own in import/, deleted once the fetch is done. */
    static final String PICKED = "picked.ipsw";

    static File rootFs(File root) {
        return new File(root, "setup/root.hfsx");
    }

    static File dmg(File root, HostedSetupPlan plan) throws IOException {
        return new File(HostedSetupCore.inputs(root), plan.memberByRole(ROOT_ROLE).leaf());
    }

    /** The tool wrote the set: it writes its manifest last. */
    static boolean imageMade(File root) {
        return new File(HostedRun.image(root), HostedImage.MANIFEST).isFile();
    }

    /**
     * An IPSW in import/ that is Apple's file by its length (the fetch then checks the member's size, CRC-32 and SHA-256), or null.
     * The root file system is taken from it; the kernelcache is another IPSW's and comes from Apple.
     */
    static File localIpsw(File root, HostedSetupPlan plan) {
        File[] all = HostedKernelImport.importDir(root).listFiles();
        if (all == null) {
            return null;
        }
        Arrays.sort(all);
        for (File f : all) {
            if (f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".ipsw") && f.length() == plan.ipswBytes) {
                return f;
            }
        }
        return null;
    }

    // -- the steps ------------------------------------------------------------------------------------------------

    /** The members the setup still needs: the disk image is not fetched again once its file system, or the set, is there. */
    static List<HostedSetupPlan.Member> wanted(File root, HostedSetupPlan plan) {
        List<HostedSetupPlan.Member> out = new ArrayList<>();
        for (HostedSetupPlan.Member m : plan.members) {
            if (!ROOT_ROLE.equals(m.role) || !rootFs(root).isFile() && !imageMade(root)) {
                out.add(m);
            }
        }
        return out;
    }

    static void fetch(HostedSetupCore.Env e) throws IOException {
        HostedSetupCore.fetch(e, wanted(e.root, e.plan));
        new File(HostedKernelImport.importDir(e.root), PICKED).delete();
    }

    private static HostedSetupCore.Refetch again(HostedSetupCore.Env e, String why, String... marks) {
        for (String m : marks) {
            e.clearDone.accept(m);
        }
        return new HostedSetupCore.Refetch(why);
    }

    /** Runs the tool for @step; its progress is the step's. A failure throws with the tool's last lines. */
    static void tool(HostedSetupCore.Env e, String step, List<String> args) throws IOException {
        if (e.tool == null) {
            throw new IOException("the setup tool cannot run here");
        }
        List<String> said = new ArrayList<>();
        NativeTool.Result r = e.tool.run(args, new File(e.root, "setup"), new NativeTool.Listener() {
            @Override
            public void progress(int pct, String text) {
                e.progress.step(HostedSetupCore.step(e.plan, step), pct, text);
            }

            @Override
            public void line(String text) {
                said.add(text);
                e.progress.log(text);
            }
        }, e.cancelled);
        if (r.rc != 0) {
            String tail = String.join(" | ", r.tail.isEmpty() ? said : r.tail);
            throw new IOException((r.killed() ? "the phone ended the setup tool (its memory killer)" : "the setup tool failed (" + r.rc + ")")
                    + (tail.isEmpty() ? "" : ": " + tail));
        }
    }

    /** Apple's disk image into its HFS+ file system, with the user's key; the image and the key go once that is whole. */
    static void root(HostedSetupCore.Env e) throws IOException {
        File out = rootFs(e.root), dmg = dmg(e.root, e.plan);
        if (!out.isFile()) {
            if (!dmg.isFile() || dmg.length() != e.plan.memberByRole(ROOT_ROLE).bytes) {
                throw again(e, dmg.getName() + " is gone: it is fetched again", "fetch");
            }
            out.getParentFile().mkdirs();
            File part = new File(out.getPath() + ".part");
            part.delete();
            File key = Ios7Key.forTool(e.root);
            try {
                tool(e, "root", Arrays.asList("ios7-root", "--dmg", dmg.getPath(), "--key-file", key.getPath(), "--out", out.getPath()));
            } catch (IOException ex) {
                part.delete();
                // (the tool's own words for a key that opens nothing: ios7_dmg.rs)
                if (String.valueOf(ex.getMessage()).contains("the key is not this image's")) {
                    Ios7Key.forget(e.root);
                    throw new IOException(Ios7Key.WRONG);
                }
                throw ex;
            }
            if (!out.isFile()) {
                throw new IOException("the setup tool left no " + out.getName());
            }
        }
        Ios7Key.forget(e.root);
        dmg.delete();
    }

    /** The whole set but the kernel, from the file system and the kit (asoft-setup ios7-image), and the kit's conf beside it. */
    static void image(HostedSetupCore.Env e) throws IOException {
        File fs = rootFs(e.root), kit = HostedKit.dir(e.root), image = HostedSetupCore.image(e.root);
        File patches = new File(kit, PATCHES), slots = new File(kit, "slots"), conf = new File(kit, CONF);
        if (!patches.isFile() || !new File(slots, "slot0").isFile() || !conf.isFile()) {
            throw again(e, "the kit's files are gone: it is taken again", "kit");
        }
        if (!fs.isFile()) {
            throw again(e, fs.getName() + " is gone: it is made again", "root", "fetch");
        }
        image.mkdirs();
        new File(image, "data.container.new").delete();
        HostedSetupPlan.Image pins = e.plan.needImage();
        tool(e, "image", Arrays.asList("ios7-image", "--root", fs.getPath(), "--patches", patches.getPath(), "--slots", slots.getPath(),
                "--out", image.getPath(), "--volume-uuid", pins.volumeUuid, "--set-id", pins.setId,
                "--kit-sha256", e.plan.needKit().sha256));
        if (!imageMade(e.root)) {
            throw new IOException("the setup tool left no " + HostedImage.MANIFEST);
        }
        File part = new File(image, CONF + ".part");
        Files.copy(conf.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING);
        Files.move(part.toPath(), new File(image, CONF).toPath(), StandardCopyOption.REPLACE_EXISTING);
        fs.delete();
    }

    // -- manifest -------------------------------------------------------------------------------------------------

    private static Map<String, Object> entry(File image, File stage, String path, String role, String... more) throws IOException {
        File f = new File(stage != null && new File(stage, path).isFile() ? stage : image, path);
        if (!f.isFile()) {
            throw new IOException(path + " is missing: an earlier step did not make it");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", path);
        out.put("size", f.length());
        out.put("sha256", HostedSetupCore.digest(f, "SHA-256"));
        out.put("role", role);
        for (int i = 0; i + 1 < more.length; i += 2) {
            out.put(more[i], more[i + 1]);
        }
        return out;
    }

    /**
     * The tool's manifest with the kernel, its hash list and the conf added, byte for byte as tools/ios7/make-ios7-set.py writes it.
     * @doc is changed; entries of those three that are there already (the step ran before) are replaced.
     */
    static String withKernel(File image, Map<String, Object> doc) throws IOException {
        return withKernel(image, null, doc);
    }

    /** As above with @stage's files, where it has them, in the place of @image's (an update: Ios7Update). */
    static String withKernel(File image, File stage, Map<String, Object> doc) throws IOException {
        Object files = doc.get("files");
        if (!(files instanceof List)) {
            throw new IOException(HostedImage.MANIFEST + " lists no files");
        }
        List<Object> all = new ArrayList<>();
        for (Object o : (List<?>) files) {
            String path = o instanceof Map ? MiniJson.str((Map<?, ?>) o, "path") : null;
            if (path == null) {
                throw new IOException(HostedImage.MANIFEST + " has an entry with no path");
            }
            if (path.equals(HostedKernelImport.KERNEL) || path.equals(KERNEL_HASHES) || path.equals(CONF)) {
                continue;
            }
            all.add(o);
        }
        Map<String, Object> kernel = entry(image, stage, HostedKernelImport.KERNEL, "kernel", "format", "kernel-collection");
        kernel.put("read_only", true);
        kernel.put("hashes", KERNEL_HASHES);
        all.add(kernel);
        all.add(entry(image, stage, KERNEL_HASHES, "hashes", "format", "oneios-hash-list-1"));
        all.add(entry(image, stage, CONF, "conf"));
        doc.put("kernel", HostedKernelImport.KERNEL);
        doc.put("files", all);
        return HostedManifest.dumps(doc) + "\n";
    }

    static void manifest(HostedSetupCore.Env e) throws IOException {
        File image = HostedSetupCore.image(e.root), out = new File(image, HostedImage.MANIFEST);
        String step = HostedSetupCore.step(e.plan, "manifest");
        HostedSetupCore.stopCheck(e);
        if (!out.isFile()) {
            throw again(e, "the image set is gone: it is made again", "image", "root", "fetch");
        }
        e.progress.step(step, 0, "Checking the files for the manifest");
        Map<String, Object> doc = HostedSetupCore.readObject(out);
        if (!e.plan.build.equals(MiniJson.str(doc, "build"))) {
            throw new IOException(HostedImage.MANIFEST + " is not of build " + e.plan.build);
        }
        // what the tool wrote is on the disk as it says
        Object files = doc.get("files");
        List<?> listed = files instanceof List ? (List<?>) files : new ArrayList<>();
        int n = 0;
        for (Object o : listed) {
            Map<?, ?> m = o instanceof Map ? (Map<?, ?>) o : new LinkedHashMap<>();
            String path = MiniJson.str(m, "path"), sha = MiniJson.str(m, "sha256");
            if (path == null || !HostedManifest.pathOk(path)) {
                throw new IOException(HostedImage.MANIFEST + " lists a path xnuhost does not accept");
            }
            if (path.equals(HostedKernelImport.KERNEL) || path.equals(KERNEL_HASHES) || path.equals(CONF)) {
                continue;
            }
            HostedSetupCore.stopCheck(e);
            e.progress.step(step, 90 * n++ / Math.max(1, listed.size()), "Checking " + path);
            File f = new File(image, path);
            if (!f.isFile() || f.length() != (long) MiniJson.num(m, "size", -1) || !HostedSetupCore.digest(f, "SHA-256").equals(sha)) {
                e.clearDone.accept("image");
                e.clearDone.accept("root");
                e.clearDone.accept("fetch");
                out.delete();
                throw new HostedSetupCore.Refetch(path + " is not what the set's manifest says: the set is made again");
            }
        }
        byte[] text = withKernel(image, doc).getBytes(StandardCharsets.UTF_8);
        File part = new File(out.getPath() + ".part");
        try (OutputStream o = new FileOutputStream(part)) {
            o.write(text);
        }
        Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        HostedImage.Check check = HostedImage.check(image, e.plan.system);
        if (!check.ok) {
            throw new IOException("The set is not whole: " + check.problem);
        }
        // the helper files have done their work
        HostedSetupCore.deleteTree(HostedKit.dir(e.root));
        HostedKit.tar(e.root).delete();
        e.progress.step(step, 100, "The image set is made");
    }

    // -- what it leaves, and the room it needs --------------------------------------------------------------------

    /** What a Cancel deletes besides the work and inputs folders: the files of the set the tool and the last step make. */
    static List<File> own(File root) {
        File image = HostedRun.image(root);
        List<File> out = new ArrayList<>();
        for (String n : new String[] {"os.img", "os.img.hashes", Ios7Update.UNDO, "data.seed", "data.container", "trust", "overlay", CONF, HostedImage.MANIFEST}) {
            out.add(new File(image, n));
            out.add(new File(image, n + ".part"));
        }
        out.add(new File(image, "data.container.new"));
        return out;
    }

    /**
     * GB (10^9) of each step: {what it needs on top at its worst, what it leaves behind (less than nothing when it frees more)}.
     * Measured on a PC with the phone's commands (du of the sparse files): the disk image's member is 1.47 GB and comes deflated (both
     * copies are there while it is inflated), the file system is 2.15 GB on the disk, the set 1.50 GB without the kernel. The most at
     * once is 3.8 GB, while the set is made beside the file system.
     */
    private static final Object[][] ROOM = {
            {"fetch", 3.0, 1.5},
            {"kit", 0.05, 0.03},
            {"root", 2.2, 0.7},
            {"image", 1.6, -0.6},
            {"kernel", 0.6, 0.1},
            {"manifest", 0.05, 0.0},
    };

    static double addGB(String step) {
        for (Object[] r : ROOM) {
            if (r[0].equals(step)) {
                return (Double) r[1];
            }
        }
        return 0.1;
    }

    /** GB that must be free when @from is the next step: the highest point of it and the steps after it. */
    static double peakGB(String from) {
        double held = 0, peak = 0;
        boolean on = false;
        for (Object[] r : ROOM) {
            on |= r[0].equals(from);
            if (on) {
                peak = Math.max(peak, held + (Double) r[1]);
                held += (Double) r[2];
            }
        }
        return peak;
    }
}
