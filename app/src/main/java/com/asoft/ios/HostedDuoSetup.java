package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The step "device" of the iPhone Duo's setup: the files of HostedDuoPlan, made between the seed and the kernel (the kernel kit that
 * this step unpacks stays for the kernel step). Every file is checked before it gets its name, so a stop leaves an old one or a whole
 * new one; a run after a stop makes them again (seconds). Nothing is fetched here but the kernel kit, when the phone has it no more.
 *
 * Plain Java but for reader(): HostedDuoSetupTest and the PC harness run it.
 */
final class HostedDuoSetup {
    private HostedDuoSetup() {}

    static final String MARK = "device";
    private static final long PLIST_MAX = 32 << 20;

    /** Copies the file @path of the first APFS volume in @image to @out (the phone's: the setup's native tool). */
    interface ImageReader {
        void copy(HostedSetupCore.Env e, File image, String path, File out) throws IOException;
    }

    static void run(HostedSetupCore.Env e, ImageReader reader) throws IOException {
        run(e, reader, e.root);
    }

    /** As above with the files put under @to: files/hostedduo in a setup, an update's stage (HostedUpdate) laid out the same way. */
    static void run(HostedSetupCore.Env e, ImageReader reader, File to) throws IOException {
        HostedSetupPlan plan = e.plan;
        HostedDuoPlan d = plan.needDuo();
        String step = HostedSetupCore.step(plan, MARK);
        // (a set whose files are being replaced must not keep the word of the ones before)
        new File(to, HostedDuoPlan.RECORD).delete();
        File image = HostedSetupCore.image(e.root);
        HostedSetupCore.stopCheck(e);
        e.progress.step(step, 0, "Checking what the iPhone Duo's files are for");
        checkImage(e, d);

        HostedKit.run(e, HostedKit.device(e, 60));
        File kit = HostedKit.kernelDir(e.root);
        for (HostedDuoPlan.Item i : d.files) {
            checkTable(new File(kit, i.pin.path), i, d);
        }
        HostedSetupCore.stopCheck(e);

        e.progress.step(step, 65, "Making the iPhone Duo's identity");
        byte[] identity = identity(e, d);

        e.progress.step(step, 75, "Making the GPU plug-in's file");
        byte[] addon = addon(e, d, kit, reader);

        e.progress.step(step, 90, "Putting the files in place");
        for (HostedDuoPlan.Item i : d.files) {
            HostedSetupCore.stopCheck(e);
            put(Files.readAllBytes(new File(kit, i.pin.path).toPath()), new File(to, i.to));
        }
        put(identity, new File(to, HostedDuoPlan.IDENTITY_TO));
        put(addon, new File(to, HostedDuoPlan.ADDON_TO));
        put((d.recipe() + "\n").getBytes(StandardCharsets.US_ASCII), new File(to, HostedDuoPlan.RECORD));
        e.progress.log("the iPhone Duo's own files: " + HostedDuoPlan.made().size() + " in " + e.root.getName() + "/cfg and " + image.getName());
        e.progress.step(step, 100, "The iPhone Duo's own files are made");
    }

    /**
     * The set's image is the one the tables were made for: its chunk hash list, which the hashes step made of the image's bytes, has
     * the SHA-256 the plan names. A list that is gone sends the run back to the hashes step.
     */
    static void checkImage(HostedSetupCore.Env e, HostedDuoPlan d) throws IOException {
        File list = new File(HostedSetupCore.image(e.root), d.madeImage + ".hashes");
        if (!list.isFile()) {
            e.clearDone.accept(HostedSetupCore.HASHES_MARK);
            e.clearDone.accept(HostedSetupCore.VERIFY_MARK);
            throw new HostedSetupCore.Refetch(list.getName() + " is not there any more: it is made again");
        }
        String got = HostedSetupCore.digest(list, "SHA-256");
        if (!got.equals(d.madeHashes)) {
            throw new IOException("the iPhone Duo's tables were made for another " + d.madeImage + " than this phone has (its hash list is "
                    + got.substring(0, 16) + "..., the tables' " + d.madeHashes.substring(0, 16) + "...)");
        }
    }

    /** What a table says of itself is what the plan says it was made for (the bytes are pinned already). */
    static void checkTable(File f, HostedDuoPlan.Item i, HostedDuoPlan d) throws IOException {
        String no = null;
        if (i.kind.equals(HostedDuoPlan.CACHE_TABLE)) {
            Map<String, String> h = HostedDuo.tableHead(f);
            for (String[] w : new String[][] {{"build", d.madeBuild}, {"image", d.madeImage}, {"image-hashes", d.madeHashes},
                    {"cache-uuid", d.cacheUuid}, {"fixup", d.fixup}}) {
                if (no == null && !w[1].equals(h.get(w[0]))) {
                    no = "its " + w[0] + " is " + h.get(w[0]) + ", the plan says " + w[1];
                }
            }
        } else if (i.kind.equals(HostedDuoPlan.ISLANDS)) {
            byte[] h = head(f, 56);
            if (h.length < 56 || !magic(h, "XISL", 1)) {
                no = "it is no table of islands";
            } else if (!HostedHashList.hex(Arrays.copyOfRange(h, 40, 56)).equals(d.cacheUuid)) {
                no = "it was made for another shared cache";
            }
        } else if (i.kind.equals(HostedDuoPlan.CODE_MAP) && !magic(head(f, 32), "DPCM", 1)) {
            no = "it is no code map";
        }
        if (no != null) {
            throw new IOException(i.pin.path + " of the kernel kit does not fit this set: " + no);
        }
    }

    /** @h starts with the four letters @name and the little-endian version @v. */
    private static boolean magic(byte[] h, String name, int v) {
        if (h.length < 8) {
            return false;
        }
        return new String(h, 0, 4, StandardCharsets.ISO_8859_1).equals(name) && h[4] == v && h[5] == 0 && h[6] == 0 && h[7] == 0;
    }

    private static byte[] head(File f, int n) throws IOException {
        byte[] b = new byte[n];
        int have = 0;
        try (FileInputStream in = new FileInputStream(f)) {
            int r;
            while (have < n && (r = in.read(b, have, n - have)) > 0) {
                have += r;
            }
        }
        return Arrays.copyOf(b, have);
    }

    /** cfg/identity.adt's bytes from the device tree in inputs/, checked against the pin; a tree that is gone is fetched again. */
    private static byte[] identity(HostedSetupCore.Env e, HostedDuoPlan d) throws IOException {
        HostedSetupPlan.Member m = e.plan.memberByRole(d.identityFrom);
        File in = new File(HostedSetupCore.inputs(e.root), m.leaf());
        if (!in.isFile() || in.length() != m.bytes) {
            in.delete();
            e.clearDone.accept(HostedSetupCore.FETCH_MARK);
            throw new HostedSetupCore.Refetch(m.leaf() + " is not there at its size any more: it is downloaded again");
        }
        File work = work(e), tree = new File(work, "devicetree");
        try {
            Unpack.im4p(in, tree);
            byte[] made = HostedDuoIdentity.make(Files.readAllBytes(tree.toPath()));
            must(made, d.identity, "the identity made of " + m.leaf());
            return made;
        } finally {
            HostedSetupCore.deleteTree(work);
        }
    }

    /** image/kernel.kc.gpuaddon's bytes: the kit's add-on and the job cache of this phone's os.img, changed as the kit's list says. */
    private static byte[] addon(HostedSetupCore.Env e, HostedDuoPlan d, File kit, ImageReader reader) throws IOException {
        File os = new File(HostedSetupCore.image(e.root), "os.img"), work = work(e), plist = new File(work, "launchd.plist");
        try {
            reader.copy(e, os, d.jobCache, plist);
            if (!plist.isFile() || plist.length() > PLIST_MAX) {
                throw new IOException(d.jobCache + " could not be read from " + os.getName());
            }
            byte[] cache = Files.readAllBytes(plist.toPath()), list = Files.readAllBytes(new File(kit, d.jobs.path).toPath());
            must(cache, d.jobCachePin, d.jobCache);
            LaunchdJobs.Result r = LaunchdJobs.edit(cache, new String(list, StandardCharsets.UTF_8));
            must(r.plist, d.jobsMadePin, "launchd's changed job cache");
            String note = LaunchdJobs.note(d.jobs.path.substring(d.jobs.path.lastIndexOf('/') + 1), list, cache, r);
            byte[] addon = LaunchdJobs.addon(Files.readAllBytes(new File(kit, d.addonBase.path).toPath()), r.plist, note);
            // the changed cache is pinned; how this phone's zlib packs it is not (the kernel reads what is inside)
            e.progress.log("the Metal add-on: " + addon.length + " bytes, " + r.changes + " jobs started only when asked for; "
                    + (HostedSetupCore.digestOf(addon, "SHA-256").equals(d.addonReference.sha256) ? "the PC build's file" : "packed differently from the PC build's file"));
            return addon;
        } finally {
            HostedSetupCore.deleteTree(work);
        }
    }

    private static File work(HostedSetupCore.Env e) throws IOException {
        File work = new File(e.root, "setup/device");
        HostedSetupCore.deleteTree(work);
        if (!work.mkdirs()) {
            throw new IOException("the folder " + work.getPath() + " cannot be made");
        }
        return work;
    }

    private static void must(byte[] b, HostedSetupPlan.KitFile pin, String what) throws IOException {
        String got = HostedSetupCore.digestOf(b, "SHA-256");
        if (b.length != pin.size || !got.equals(pin.sha256)) {
            throw new IOException(what + " is " + b.length + " bytes with SHA-256 " + got.substring(0, 16) + "..., not the " + pin.size + " bytes with "
                    + pin.sha256.substring(0, 16) + "... that this build expects");
        }
    }

    /** @b as @to, through a .part beside it and on the disk before it gets the name. */
    private static void put(byte[] b, File to) throws IOException {
        File dir = to.getParentFile(), part = new File(to.getPath() + ".part");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("the folder " + dir.getPath() + " cannot be made");
        }
        try {
            try (FileOutputStream o = new FileOutputStream(part)) {
                o.write(b);
                o.getFD().sync();
            }
            Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            part.delete();
        }
    }

    /** The reader that runs the setup's native tool @exe ("asoft-setup image apfs-copy"): the phone's, and the PC harness' with a Linux build of it. */
    static ImageReader reader(String exe) {
        return (e, image, path, out) -> {
            List<String> args = new ArrayList<>(Arrays.asList("image", "apfs-copy", image.getPath(), path, out.getPath()));
            NativeTool.Result r = NativeTool.run(exe, args, out.getParentFile(), new NativeTool.Listener() {
                @Override
                public void progress(int pct, String text) {
                }

                @Override
                public void line(String text) {
                    e.progress.log(text);
                }
            }, e.cancelled);
            if (r.rc != 0) {
                throw new IOException(path + " could not be read from " + image.getName() + ": " + String.join(" | ", r.tail));
            }
        };
    }

    static ImageReader reader(Context c) {
        return reader(NativeTool.path(c));
    }
}
