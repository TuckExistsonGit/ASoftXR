package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The Metal-to-Vulkan layer of drawing through the phone's own Vulkan driver (G1, HostedGate): libreims_vgpu.so, the library the GPU
 * process (HostedRun.GPU_HOST, beside the engine in every build) loads. A release does not carry it (it is about 20 MB): the first
 * start that draws that way downloads it from the release that setup/hosted27.json's "vulkanLayer" (url, size, SHA-256) names, into
 * a folder of the app's files folder, checks size and SHA-256 against runtime.json's "vulkan_layer" and only then gives it its name;
 * the engine hands its path to the GPU process (asoft-gpu-lib=PATH, the process's --lib). Android runs no program from an app's
 * files folder, but a program it runs may load a library from there: that is why the process stays in the APK and only the layer
 * is downloaded. The file is made read-only before it is named, as Android asks of code an app loads from its own files.
 *
 * A debug build carries the layer as the asset hosted/libreims_vgpu.so (pull-g1.sh) and copies it from there instead; it never
 * downloads. A layer that cannot be had never stops a start: that start draws on the CPU with the warning
 * (HostedGate.VULKAN_LAYER_MISSING) and the next one tries again.
 *
 * The core (Pins, parse, pinned, downloadUrl, current, obtain) has no Android classes, so the JVM tests run it
 * (HostedVulkanLayerTest); ensure() is the phone's side.
 */
final class HostedVulkanLayer {
    private HostedVulkanLayer() {}

    /** runtime.json's entry, setup/hosted27.json's entry, and the file's name (the same in both and on the phone). */
    static final String KEY = "vulkan_layer", ENTRY = "vulkanLayer", FILE = HostedRun.VULKAN_LAYER;
    static final String HOSTED_JSON = "setup/hosted27.json";
    /** Where a debug build carries the layer, as an asset (a release has none). */
    static final String ASSET = "hosted/" + FILE;
    /** The folder of the app's files folder that holds it. */
    static final String DIR = "gpu-layer";
    /** The words of the download's errors (HostedKit.open: a 404 is "not published yet"). */
    static final String NOUN = "GPU library of drawing through the phone's Vulkan driver",
            NOT_PUBLISHED = "The GPU library of drawing through this phone's Vulkan driver is not published yet",
            NOT_PUBLISHED_TAIL = " This build knows where it will be, but nobody has uploaded it yet; iOS 27 is drawn by the CPU meanwhile.";

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    /** What runtime.json pins for the layer, or why the entry cannot be used (then nothing else is set). */
    static final class Pins {
        /** Words for the log; null when the entry is whole. */
        final String problem;
        final long size;
        final String sha256;

        Pins(String problem, long size, String sha256) {
            this.problem = problem;
            this.size = size;
            this.sha256 = sha256;
        }

        static Pins problem(String why) {
            return new Pins(why, 0, "");
        }
    }

    /** runtime.json's "vulkan_layer": null when there is none (or runtime.json cannot be read); Pins with a problem when it is wrong. */
    static Pins parse(String runtimeJson) {
        Object root = runtimeJson == null ? null : MiniJson.parse(runtimeJson);
        Object e = root instanceof Map ? ((Map<?, ?>) root).get(KEY) : null;
        if (e == null) {
            return null;
        }
        if (!(e instanceof Map)) {
            return Pins.problem(KEY + " is not an object");
        }
        Map<?, ?> m = (Map<?, ?>) e;
        if (!FILE.equals(MiniJson.str(m, "file"))) {
            return Pins.problem(KEY + " names the file \"" + MiniJson.str(m, "file") + "\", not " + FILE);
        }
        Object sz = m.get("size");
        if (!(sz instanceof Double) || (Double) sz < 1 || (Double) sz != Math.rint((Double) sz) || (Double) sz > 1e15) {
            return Pins.problem(KEY + "'s size is not a whole number of bytes, 1 or more");
        }
        String sha = MiniJson.str(m, "sha256");
        if (!SHA256.matcher(sha).matches()) {
            return Pins.problem(KEY + "'s sha256 is not 64 lower-case hex digits");
        }
        return new Pins(null, (long) (double) (Double) sz, sha);
    }

    /** runtime.json pins a whole layer (the gate's question: HostedRun.vulkanCarried). */
    static boolean pinned(String runtimeJson) {
        Pins p = parse(runtimeJson);
        return p != null && p.problem == null;
    }

    /**
     * Where a release gets the layer: the "vulkanLayer" entry of setup/hosted27.json (@hostedJson), which pins the same size and
     * SHA-256 as runtime.json's "vulkan_layer" (@p). IOException with the reason when the entry is missing, is not an http(s)
     * address, or pins another file than @p (then nothing is downloaded: the bytes would be refused anyway).
     */
    static String downloadUrl(String hostedJson, Pins p) throws IOException {
        Object root = MiniJson.parse(hostedJson);
        Object e = root instanceof Map ? ((Map<?, ?>) root).get(ENTRY) : null;
        if (!(e instanceof Map)) {
            throw new IOException(HOSTED_JSON + " has no \"" + ENTRY + "\" entry");
        }
        Map<?, ?> m = (Map<?, ?>) e;
        String url = MiniJson.str(m, "url");
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IOException(HOSTED_JSON + "'s " + ENTRY + " url \"" + url + "\" is not an http(s) address");
        }
        Object sz = m.get("size");
        if (!(sz instanceof Double) || (Double) sz != p.size || !p.sha256.equals(MiniJson.str(m, "sha256"))
                || !FILE.equals(MiniJson.str(m, "file"))) {
            throw new IOException(HOSTED_JSON + "'s " + ENTRY + " pins another file than runtime.json's " + KEY);
        }
        return url;
    }

    /** The layer's place in @filesDir (the app's files folder). */
    static File file(File filesDir) {
        return new File(new File(filesDir, DIR), FILE);
    }

    /** @f is the pinned layer: a file of the pinned size and SHA-256. Hashes it: not on the UI thread. */
    static boolean current(File f, Pins p) {
        if (p == null || p.problem != null || !f.isFile() || f.length() != p.size) {
            return false;
        }
        String got = HostedRun.sha256(f);
        return got != null && got.equals(p.sha256);
    }

    /**
     * What a start does about the layer at @target: nothing when the pins are no good (NOTHING) or the file is already the pinned
     * one (IN_PLACE); else it copies the build's own copy (@asset, a debug build's) when there is one, otherwise downloads (@net),
     * into a file beside @target whose size and SHA-256 are checked as pinned before it is made read-only and renamed to @target
     * (LAID). A source that cannot be read, or that is not the pinned file, is never an exception: the reason goes to @log, @target
     * stays as it was, and the result is UNAVAILABLE. Only a folder that cannot be made or a rename that fails is an IOException.
     */
    static HostedAddon.Result obtain(File target, Pins p, HostedAddon.Source asset, HostedAddon.Source net, Consumer<String> log)
            throws IOException {
        if (p == null || p.problem != null) {
            return HostedAddon.Result.NOTHING;
        }
        if (current(target, p)) {
            return HostedAddon.Result.IN_PLACE;
        }
        HostedAddon.Source source = asset != null ? asset : net;
        if (source == null) {
            return HostedAddon.Result.UNAVAILABLE;
        }
        File dir = target.getAbsoluteFile().getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("the folder " + dir.getPath() + " cannot be made");
        }
        File part = new File(dir, FILE + ".part");
        try {
            unlock(part);
            part.delete();
            try {
                copyChecked(source, part, p);
            } catch (IOException | RuntimeException e) {
                log.accept(e.getMessage());
                return HostedAddon.Result.UNAVAILABLE;
            }
            if (!part.setReadOnly()) {
                throw new IOException(part.getPath() + " cannot be made read-only");
            }
            // a layer of an older pin is replaced in one rename (read-only, so its write bit first: Windows refuses otherwise)
            unlock(target);
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return HostedAddon.Result.LAID;
        } finally {
            unlock(part);
            part.delete();
        }
    }

    private static void unlock(File f) {
        if (f.exists()) {
            f.setWritable(true, true);
        }
    }

    /** @source's bytes into @to, which must be the pinned file (one byte more than pinned is enough to know it is not). */
    private static void copyChecked(HostedAddon.Source source, File to, Pins p) throws IOException {
        long n = 0;
        String got;
        try (InputStream in = source.open(); FileOutputStream out = new FileOutputStream(to)) {
            if (in == null) {
                throw new IOException("the layer cannot be read");
            }
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            int r;
            while (n <= p.size && (r = in.read(buf, 0, (int) Math.min(buf.length, p.size + 1 - n))) > 0) {
                d.update(buf, 0, r);
                out.write(buf, 0, r);
                n += r;
            }
            out.getFD().sync();
            got = hex(d.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("no SHA-256: " + e.getMessage());
        }
        if (n != p.size || !got.equals(p.sha256)) {
            throw new IOException("the layer is not the pinned one: its SHA-256 is " + got.substring(0, 8) + " (" + n
                    + " bytes), runtime.json records " + p.sha256.substring(0, 8) + " (" + p.size + " bytes)");
        }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(String.format(Locale.ROOT, "%02x", x));
        }
        return s.toString();
    }

    // ---- Android part

    /**
     * The pinned layer in the app's files folder, got now if it is not there yet (a debug build copies its asset, a release
     * downloads it; @downloading runs once before a download starts, for the user's notice); null when it cannot be had (the app's
     * log says why; the caller draws on the CPU with the warning). Not on the UI thread: it hashes 20 MB and may download them.
     */
    static File ensure(Context c, Runnable downloading) {
        Pins pins = parse(HostedRun.runtimeJson(c));
        if (pins == null || pins.problem != null) {
            AppLog.note(c, "hosted: vulkan layer: " + (pins == null ? "runtime.json records none" : "the pins are malformed: " + pins.problem));
            return null;
        }
        File target = file(c.getFilesDir());
        InputStream asset = openAsset(c);
        try {
            HostedAddon.Source own = asset == null ? null : () -> asset;
            HostedAddon.Source net = null;
            if (own == null) {
                try (InputStream s = c.getAssets().open(HOSTED_JSON)) {
                    String url = downloadUrl(new String(Io.readAll(s), StandardCharsets.UTF_8), pins);
                    net = () -> {
                        AppLog.note(c, "hosted: vulkan layer: this build carries none, fetching it (" + pins.size + " bytes) from " + url);
                        if (downloading != null) {
                            downloading.run();
                        }
                        return HostedKit.open(url, NOUN, NOT_PUBLISHED, NOT_PUBLISHED_TAIL);
                    };
                } catch (IOException | RuntimeException e) {
                    AppLog.note(c, "hosted: vulkan layer: not fetched: " + e.getMessage());
                }
            }
            HostedAddon.Result r = obtain(target, pins, own, net, why -> AppLog.note(c, "hosted: vulkan layer: not had: " + why));
            if (r == HostedAddon.Result.LAID) {
                AppLog.note(c, "hosted: vulkan layer: " + target.getPath() + " (" + pins.size + " bytes, SHA-256 " + pins.sha256.substring(0, 8)
                        + ") from " + (own != null ? "this build's asset" : "the download"));
            }
            return r == HostedAddon.Result.LAID || r == HostedAddon.Result.IN_PLACE ? target : null;
        } catch (IOException e) {
            AppLog.note(c, "hosted: vulkan layer: not laid: " + e.getMessage());
            return null;
        } finally {
            if (asset != null) {
                try {
                    asset.close();
                } catch (IOException ignored) {
                    // nothing left to do with it
                }
            }
        }
    }

    /** This build's own copy of the layer (a debug build's), open; null when it carries none. */
    private static InputStream openAsset(Context c) {
        try {
            return c.getAssets().open(ASSET);
        } catch (IOException e) {
            return null;
        }
    }
}
