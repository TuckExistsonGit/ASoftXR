package com.asoft.ios;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * visionOS's GPU plug-in (the Metal add-on, GPL and LGPL code among it), downloaded apart from the kernel kit and laid beside the
 * kernel as HostedAddon lays iOS 27's: the same two files and the same checks. Unlike the other systems' plug-ins it is part of
 * the set and REQUIRED: visionOS has no CPU drawing, so the setup does not finish without it, the manifest lists both files and
 * a set without them is not whole. And unlike theirs its download is a package (.tar.gz): the plug-in file and the licence texts
 * that go with it, which stay on the phone in {@link #licences}.
 *
 * Pins: setup/hosted-vision.json's "gpuAddon" (HostedSetupPlan.GpuAddon: the file's size, SHA-256 and CDHash list, the package's
 * url, size, SHA-256 and files, and the SHA-256 of the kernel collection the plug-in was tested with, which the plan's reader
 * holds equal to the kernel kit's result). A debug build carries the package as an asset (pull-gpuaddonvision.sh); a release
 * downloads it from the url.
 *
 * The setup puts it in place in its kernel step, and the manifest step looks again (HostedSetupCore). A kernel the user brought
 * is not the plan's: the pinned plug-in is not laid beside it; a pair in import/ or the pair already there is taken.
 */
final class HostedAddonVision {
    private HostedAddonVision() {}

    static final String NOUN = "visionOS GPU plug-in files", NOT_PUBLISHED = "The visionOS GPU plug-in files are not published yet",
            NOT_PUBLISHED_TAIL = " This build knows where they will be, but nobody has uploaded them yet, and visionOS cannot be "
                    + "drawn without them: the setup is not finished. Or copy the package under its name into the import folder "
                    + "and tap Resume.";

    /** Why a setup without the plug-in is not finished, in front of what went wrong. */
    private static final String REQUIRED = "visionOS's GPU plug-in (" + HostedAddon.ADDON + ") is not in place, and visionOS draws "
            + "with it only, so the setup is not finished. Tap Resume to get it again. ";

    /** Where the package's licence texts stay: beside the set, not in it (the set's files are listed). */
    static File licences(File root) {
        return new File(root, "licences");
    }

    /** The package in import/ under the name the release gives it, or null. */
    static String localPackage(File root, HostedSetupPlan plan) {
        if (plan.gpuAddon() == null) {
            return null;
        }
        String url = plan.gpuAddon().pack.url;
        File f = new File(HostedKernelImport.importDir(root), url.substring(url.lastIndexOf('/') + 1));
        return f.isFile() ? f.getPath() : null;
    }

    /**
     * The plug-in and its list in @image (the set's image folder, or an update's stage), beside the kernel that is there. With the
     * plan's kernel: the pinned pair, fetched again when it is missing, half or another file (from import/ when the file there is
     * the pinned one, else Env.gpuAddonSource, else the plan's url). With a kernel of the user's own: the pair in import/, else
     * the pair that is there. @consume: the copies in import/ go once the pair is in place. Does nothing for a plan without
     * "gpuAddon" or a folder without a kernel. IOException in words when the pair cannot be had.
     */
    static void place(HostedSetupCore.Env e, File image, boolean consume) throws IOException {
        HostedSetupPlan.GpuAddon g = e.plan.gpuAddon();
        File kernel = new File(image, HostedKernelImport.KERNEL);
        if (g == null || !kernel.isFile()) {
            return;
        }
        HostedSetupCore.stopCheck(e);
        File imp = HostedKernelImport.importDir(e.root);
        File brought = new File(imp, HostedAddon.ADDON), broughtList = new File(imp, HostedAddon.LIST);
        if (!g.kernel.equals(HostedRun.sha256(kernel))) {
            own(e, image, brought, broughtList, consume);
            return;
        }
        if (HostedAddon.state(image, g.pins) != HostedAddon.State.CURRENT) {
            e.progress.step(HostedSetupCore.step(e.plan, "kernel"), -1, "Getting visionOS's GPU plug-in");
            File tmp = HostedAddon.tmpDir(e.root);
            try {
                if (brought.isFile() && brought.length() == g.pins.size && g.pins.sha256.equals(HostedRun.sha256(brought))) {
                    HostedAddon.lay(image, tmp, g.pins, () -> new FileInputStream(brought));
                } else {
                    HostedKit.Spec s = HostedKit.gpuAddon(e);
                    HostedKit.run(e, s);
                    keepTexts(e, s.dir);
                    HostedAddon.lay(image, tmp, g.pins, () -> new FileInputStream(new File(s.dir, HostedAddon.ADDON)));
                    HostedSetupCore.deleteTree(s.dir);
                }
            } catch (IOException ex) {
                HostedSetupCore.stopCheck(e);
                throw new IOException(REQUIRED + ex.getMessage());
            } finally {
                HostedSetupCore.deleteTree(tmp);
            }
            e.progress.log(HostedAddon.ADDON + ": " + g.pins.size + " bytes, SHA-256 " + g.pins.sha256 + " and its "
                    + g.pins.entries.size() + " CDHashes, beside the kernel it was tested with");
        }
        if (consume) {
            brought.delete();
            broughtList.delete();
        }
    }

    /** {@link #place} beside a kernel that is not the plan's: the pinned plug-in was not tested with it. */
    private static void own(HostedSetupCore.Env e, File image, File brought, File broughtList, boolean consume) throws IOException {
        File addon = new File(image, HostedAddon.ADDON), list = new File(image, HostedAddon.LIST);
        if (brought.isFile() && broughtList.isFile()) {
            Files.copy(broughtList.toPath(), list.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(brought.toPath(), addon.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            e.progress.log(HostedAddon.ADDON + ": taken with its list from the files you brought, for your own kernel");
            if (consume) {
                brought.delete();
                broughtList.delete();
            }
        } else if (brought.isFile() || broughtList.isFile() || !addon.isFile() || !list.isFile()) {
            throw new IOException("The kernel in the set is not the one this version makes, so this version's visionOS GPU plug-in "
                    + "does not belong to it, and visionOS draws with its plug-in only. Copy the plug-in of your kernel into the "
                    + "import folder, both " + HostedAddon.ADDON + " and " + HostedAddon.LIST + ", and tap Resume.");
        }
    }

    /** The package's licence texts (every file but the plug-in) from the unpacked @dir into {@link #licences}. */
    private static void keepTexts(HostedSetupCore.Env e, File dir) throws IOException {
        File to = licences(e.root);
        HostedSetupCore.deleteTree(to);
        for (HostedSetupPlan.KitFile f : e.plan.gpuAddon().pack.files) {
            if (!f.path.equals(HostedAddon.ADDON)) {
                File out = new File(to, f.path);
                out.getParentFile().mkdirs();
                Files.copy(new File(dir, f.path).toPath(), out.toPath());
            }
        }
    }

    /** The plug-in is in the set, in import/ or in an unpacked package at its size (no hash: SetupService asks every second). */
    private static boolean there(File root, HostedSetupPlan plan) {
        long size = plan.gpuAddon().pins.size;
        for (File dir : new File[] {HostedRun.image(root), HostedKernelImport.importDir(root), new File(root, "setup/gpuaddon")}) {
            File f = new File(dir, HostedAddon.ADDON);
            if (f.isFile() && f.length() == size) {
                return true;
            }
        }
        return localPackage(root, plan) != null;
    }

    /** The setup still has the plug-in to get from somewhere outside the phone's files. */
    static boolean downloadLeft(File root, HostedSetupPlan plan) {
        return plan.gpuAddon() != null && !there(root, plan);
    }

    /**
     * Before the big download (HostedKit.preflight): the words when the package would have to be downloaded and the address
     * answers that it is not there; null otherwise.
     */
    static String missing(HostedSetupCore.Env e) throws IOException {
        if (e.plan.gpuAddon() == null || there(e.root, e.plan)) {
            return null;
        }
        return HostedKit.missing(e, HostedKit.gpuAddon(e));
    }

    /**
     * The set of @image lists the plan's kernel and plug-in, and the plug-in or its list is not there as listed: what a finished
     * set that lost them looks like. A set with another kernel or plug-in in its manifest (put there by hand) is not.
     */
    static boolean lost(File image, HostedSetupPlan plan) {
        HostedSetupPlan.GpuAddon g = plan == null ? null : plan.gpuAddon();
        if (g == null) {
            return false;
        }
        File manifest = new File(image, HostedImage.MANIFEST);
        try {
            if (!manifest.isFile() || manifest.length() > (4 << 20)) {
                return false;
            }
            Object root = MiniJson.parse(new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8));
            Object files = root instanceof Map ? ((Map<?, ?>) root).get("files") : null;
            boolean addon = false, kernel = false;
            if (files instanceof List) {
                for (Object o : (List<?>) files) {
                    if (o instanceof Map) {
                        String path = MiniJson.str((Map<?, ?>) o, "path"), sha = MiniJson.str((Map<?, ?>) o, "sha256");
                        addon |= path.equals(HostedAddon.ADDON) && sha.equals(g.pins.sha256);
                        kernel |= path.equals(HostedKernelImport.KERNEL) && sha.equals(g.kernel);
                    }
                }
            }
            return addon && kernel && HostedAddon.state(image, g.pins) != HostedAddon.State.CURRENT;
        } catch (IOException e) {
            return false;
        }
    }
}
