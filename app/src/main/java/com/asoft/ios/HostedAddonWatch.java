package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * watchOS's GPU plug-in (the Metal add-on), laid beside the kernel of the watch's set the way iOS 27's is (HostedAddon: the same files,
 * the same pins, checks and atomic laying; only the entry, the setup file and the folder differ). It is for the user's choice
 * "Graphics: Phone GPU" (the default, HostedPrefs.watchMetal; CPU drawing is the other choice): nothing is fetched or laid while the choice is off.
 *
 * Pins: runtime.json's "gpu_addon_watch" (size, SHA-256, the CDHash list); where a release gets the bytes: setup/hosted-watch.json's
 * "gpuAddon" (url, size, SHA-256: the same file). A debug build carries the file as the asset hosted/kernel.kc.gpuaddon.watch
 * (pull-gpuaddonwatch.sh) instead and never downloads. A plug-in that cannot be had never stops a start: the watch then starts as the
 * 2D baseline (HostedRun.watchSets leaves gpu=2d in unless {@link #usable}).
 *
 * The kernel must be the one this build pins (the kernel kit's: the display-ready patch 0164 is what lifts the cover in a Metal
 * run), so nothing is laid while the set waits for its kernel update.
 */
final class HostedAddonWatch {
    private HostedAddonWatch() {}

    /** The runtime.json entry. */
    static final String KEY = "gpu_addon_watch";
    static final String HOSTED_JSON = "setup/hosted-watch.json";
    /** Where a debug build carries the add-on, as an asset (a release has none). */
    static final String ASSET = "hosted/kernel.kc.gpuaddon.watch";
    static final String NOUN = "watchOS GPU plug-in", NOT_PUBLISHED = "The watchOS GPU plug-in is not published yet",
            NOT_PUBLISHED_TAIL = " This build knows where it will be, but nobody has uploaded it yet; the watch is drawn by the CPU meanwhile.";

    /** runtime.json's watchOS pins; null when it has none. */
    static HostedAddon.Pins pins(String runtimeJson) {
        return HostedAddon.parse(runtimeJson, KEY);
    }

    /**
     * Whether a Metal start may leave gpu=2d out: the pins are whole and the files beside the kernel are exactly the pinned ones
     * (a stale add-on, or one without its list, never runs: the engine would trust a list nobody checked against it).
     */
    static boolean usable(File imageDir, HostedAddon.Pins p) {
        return p != null && p.problem == null && HostedAddon.state(imageDir, p) == HostedAddon.State.CURRENT;
    }

    /** How a watch start draws, and the log's words for it (HostedService). */
    enum Draw {
        METAL("the phone's GPU through Metal (the default): the pinned add-on is in the set, the guest is offered 3D (engine log: gpuaddon lines)"),
        CPU_CHOSEN("CPU drawing (the user's choice): 2D only"),
        CPU_GATE("CPU drawing: this phone's GPU cannot be used (HostedGate): 2D only"),
        CPU_KERNEL("CPU drawing: the set's kernel is older than the Metal path needs (it waits for its update): 2D only, with the warning"),
        CPU_ADDON("CPU drawing: the Metal add-on could not be had: 2D only, with the warning");

        final String line;

        Draw(String line) {
            this.line = line;
        }
    }

    /**
     * What a watch start does, from the user's choice (@wantMetal, the default), the phone (@gateCpu: its GPU cannot be used), the
     * set's kernel (@kernelWaits: an update is to come) and the add-on (@addonThere: laid as pinned). The first reason that applies wins;
     * the last two are the ones the app must say in words (fallbackWarning).
     */
    static Draw draw(boolean gateCpu, boolean wantMetal, boolean kernelWaits, boolean addonThere) {
        if (!wantMetal) {
            return Draw.CPU_CHOSEN;
        }
        if (gateCpu) {
            return Draw.CPU_GATE;
        }
        if (kernelWaits) {
            return Draw.CPU_KERNEL;
        }
        return addonThere ? Draw.METAL : Draw.CPU_ADDON;
    }

    /**
     * The warning of a start that drew on the CPU although the phone's GPU was chosen and usable, in the words of CPU drawing
     * (HostedGate.cpuDrawWarning: what is wrong, then what it means); null for the other starts (the phone's own case has the gate's
     * question and card note, the user's choice needs none). @kernelWhy: PhoneSetupHosted.metalNeedsKernel's words.
     */
    static String fallbackWarning(Draw d, String kernelWhy) {
        if (d == Draw.CPU_KERNEL) {
            return HostedGate.cpuDrawWarning(HostedSystem.WATCHOS, kernelWhy);
        }
        if (d == Draw.CPU_ADDON) {
            return HostedGate.cpuDrawWarning(HostedSystem.WATCHOS, "The phone's GPU plug-in for the watch could not be had (the app's log says why).");
        }
        return null;
    }

    /**
     * Whether choosing Metal means a download: the pins are whole, the add-on is not in the set as pinned and this build does not
     * carry it (a debug build's asset). The picker names the download only then (UpdateState.fetches is the same idea for the kernel kit).
     */
    static boolean downloadNeeded(boolean pinsWhole, boolean inSet, boolean carried) {
        return pinsWhole && !inSet && !carried;
    }

    /** {@link #downloadNeeded} for this phone now. Reads the add-on's files (12 MB hashed): not on the UI thread. */
    static boolean downloadNeeded(Context c) {
        HostedAddon.Pins p = pins(HostedRun.runtimeJson(c));
        boolean whole = p != null && p.problem == null;
        if (!whole) {
            return false;
        }
        boolean carried;
        try (InputStream ignored = c.getAssets().open(ASSET)) {
            carried = true;
        } catch (IOException e) {
            carried = false;
        }
        return downloadNeeded(true, usable(HostedRun.image(HostedRun.root(c, HostedSystem.WATCHOS)), p), carried);
    }

    /** The add-on's size in whole megabytes for the picker's words (0 when the pins are not whole). */
    static int sizeMB(Context c) {
        HostedAddon.Pins p = pins(HostedRun.runtimeJson(c));
        return p == null || p.problem != null ? 0 : (int) Math.round(p.size / 1e6);
    }

    /**
     * Makes the add-on ready for a Metal start of the watch: true when it is there as pinned afterwards. Not on the UI thread (12 MB
     * are read, copied or downloaded). Never an exception and never a refusal: every reason it is not ready goes to the app's
     * log and the start goes on as 2D.
     */
    static boolean prepare(Context c) {
        HostedAddon.Pins pins = pins(HostedRun.runtimeJson(c));
        if (pins == null) {
            AppLog.note(c, "hosted: watch gpu add-on: runtime.json records none");
            return false;
        }
        if (pins.problem != null) {
            AppLog.note(c, "hosted: watch gpu add-on: not laid, the pins are malformed: " + pins.problem);
            return false;
        }
        File root = HostedRun.root(c, HostedSystem.WATCHOS);
        File image = HostedRun.image(root);
        if (!new File(image, HostedKernelImport.KERNEL).isFile()) {
            AppLog.note(c, "hosted: watch gpu add-on: no kernel in the image set, nothing laid");
            return false;
        }
        if (PhoneSetupHosted.updateState(c, HostedSystem.WATCHOS).needed()) {
            AppLog.note(c, "hosted: watch gpu add-on: the set waits for its kernel update (or starts without it): 2D");
            return false;
        }
        if (usable(image, pins)) {
            AppLog.note(c, "hosted: watch gpu add-on: already in place");
            return true;
        }
        File tmp = HostedAddon.tmpDir(root);
        HostedSetupCore.deleteTree(tmp);
        InputStream asset = null;
        try {
            try {
                asset = c.getAssets().open(ASSET);
            } catch (IOException e) {
                asset = null;
            }
            final InputStream own = asset;
            HostedAddon.Source net = null;
            if (own == null) {
                try (InputStream s = c.getAssets().open(HOSTED_JSON)) {
                    String url = HostedAddon.downloadUrl(new String(Io.readAll(s), StandardCharsets.UTF_8), pins, HOSTED_JSON);
                    AppLog.note(c, "hosted: watch gpu add-on: this build carries none, fetching it (" + pins.size + " bytes) from " + url);
                    net = () -> HostedKit.open(url, NOUN, NOT_PUBLISHED, NOT_PUBLISHED_TAIL);
                } catch (IOException | RuntimeException e) {
                    AppLog.note(c, "hosted: watch gpu add-on: not fetched: " + e.getMessage());
                }
            }
            HostedAddon.Result r = HostedAddon.obtain(image, tmp, pins, own == null ? null : () -> own, net,
                    why -> AppLog.note(c, "hosted: watch gpu add-on: not fetched, the watch is drawn by the CPU: " + why));
            AppLog.note(c, r == HostedAddon.Result.LAID ? "hosted: watch gpu add-on: laid beside the kernel (" + pins.size + " bytes, SHA-256 "
                    + pins.sha256.substring(0, 8) + ", " + pins.entries.size() + " CDHashes)"
                    : r == HostedAddon.Result.UNAVAILABLE ? "hosted: watch gpu add-on: not had, nothing laid" : "hosted: watch gpu add-on: already in place");
        } catch (IOException | RuntimeException e) {
            AppLog.note(c, "hosted: watch gpu add-on: could not be laid: " + e.getMessage());
        } finally {
            HostedSetupCore.deleteTree(tmp);
            if (asset != null) {
                try {
                    asset.close();
                } catch (IOException ignored) {
                    // nothing left to do with it
                }
            }
        }
        return usable(image, pins);
    }
}
