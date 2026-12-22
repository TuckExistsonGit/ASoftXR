package com.asoft.ios;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * iOS 27's cache file (the engine's asoft-cache-file=2): the host maps the clean pages of Apple's shared cache straight from
 * systemos.img, instead of iOS copying them into its own RAM. It needs a table, made on a PC for the bytes of one systemos.img, a
 * kernel with the patches that read it and an engine that knows the two settings. This class holds what runtime.json pins
 * ("cache_table"), decides whether a start takes it, and gives the settings. Any doubt leaves it out with one log line and the
 * start goes on: it only saves time and memory. The engine checks the table against the image again by itself.
 *
 * It goes with the kernel kit's 16 KiB page word (HostedBootWords.VM_16K): that word is how the set's kernel is known to have the
 * patches, and the user's one switch (HostedPrefs.fastMemory) turns both off. The decision is plain data (HostedCacheFileTest);
 * the phone's side (the asset, the copy) is the last part.
 */
final class HostedCacheFile {
    private HostedCacheFile() {}

    /** The table's name where the app puts it, its asset, and runtime.json's entry. */
    static final String FILE = "cachefile-24A446.tab";
    static final String ASSET = "hosted/" + FILE;
    static final String ENTRY = "cache_table";
    /** The engine's two settings (runtime.json's engine.settings lists the ones the pinned engine knows). */
    static final String KEY = "asoft-cache-file", KEY_TABLE = "asoft-cache-file-table";
    /** 2: the engine itself lowers it to 1 on a CPU without pointer authentication. */
    static final String MODE = "2";

    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");

    /** What runtime.json pins for the table, or why the entry cannot be used. */
    static final class Pin {
        /** Words for the log; null when the entry is whole. */
        final String problem;
        final long size;
        final String sha256;
        /** The OS build, the device and the SHA-256 of the systemos image the table was made for. */
        final String build, device, systemos;

        Pin(String problem, long size, String sha256, String build, String device, String systemos) {
            this.problem = problem;
            this.size = size;
            this.sha256 = sha256;
            this.build = build;
            this.device = device;
            this.systemos = systemos;
        }

        static Pin problem(String why) {
            return new Pin(why, 0, "", "", "", "");
        }
    }

    /** The "cache_table" entry of runtime.json: null when there is none; a Pin with a problem when it is there and wrong. */
    static Pin parse(String runtimeJson) {
        Object root = MiniJson.parse(runtimeJson);
        Object e = root instanceof Map ? ((Map<?, ?>) root).get(ENTRY) : null;
        if (e == null) {
            return null;
        }
        if (!(e instanceof Map)) {
            return Pin.problem(ENTRY + " is not an object");
        }
        Map<?, ?> m = (Map<?, ?>) e;
        if (!FILE.equals(MiniJson.str(m, "file"))) {
            return Pin.problem(ENTRY + " names the file \"" + MiniJson.str(m, "file") + "\", not " + FILE);
        }
        Object sz = m.get("size");
        if (!(sz instanceof Double) || (Double) sz < 1 || (Double) sz != Math.rint((Double) sz) || (Double) sz > 1e9) {
            return Pin.problem(ENTRY + "'s size is not a whole number of bytes, 1 or more");
        }
        String sha = MiniJson.str(m, "sha256");
        if (!SHA256.matcher(sha).matches()) {
            return Pin.problem(ENTRY + "'s sha256 is not 64 lower-case hex digits");
        }
        Object made = m.get("made_for");
        if (!(made instanceof Map)) {
            return Pin.problem(ENTRY + " has no made_for: what the table was made for");
        }
        Map<?, ?> mf = (Map<?, ?>) made;
        String build = MiniJson.str(mf, "build"), device = MiniJson.str(mf, "device");
        if (build.isEmpty() || device.isEmpty()) {
            return Pin.problem(ENTRY + "'s made_for names no build or device");
        }
        Object im = mf.get("image_files");
        String systemos = im instanceof Map ? MiniJson.str((Map<?, ?>) im, "systemos") : "";
        if (!SHA256.matcher(systemos).matches()) {
            return Pin.problem(ENTRY + "'s made_for has no SHA-256 of the systemos image");
        }
        return new Pin(null, (long) (double) (Double) sz, sha, build, device, systemos);
    }

    /** Why the table does not fit @s (the set's build, device and images); null: it fits. */
    static String mismatch(Pin pin, HostedDepac.Subject s) {
        if (pin == null) {
            return "this build carries no table";
        }
        if (pin.problem != null) {
            return "the table's entry in runtime.json is wrong (" + pin.problem + ")";
        }
        if (!pin.build.equals(s.build) || !pin.device.equals(s.device)) {
            return "the table was made for iOS build " + pin.build + " on " + pin.device + ", this set is "
                    + (s.build.isEmpty() ? "not known" : s.build + " on " + s.device);
        }
        String have = s.files.get("systemos");
        if (have == null || !have.equalsIgnoreCase(pin.systemos)) {
            return "the table was made for other systemos image bytes than this set has";
        }
        return null;
    }

    /** Why a start takes no cache file, in words for the log; null: it takes it. @kitWords: the words this start gives. */
    static String whyNot(boolean on, String kitWords, String runtimeJson, HostedDepac.Subject s) {
        if (!on) {
            return "turned off in the menu";
        }
        if (!HostedBootWords.hasVm16k(kitWords)) {
            return "the set's kernel is not the kit's that reads it";
        }
        if (!HostedRun.engineKnows(runtimeJson, KEY) || !HostedRun.engineKnows(runtimeJson, KEY_TABLE)) {
            return "this engine does not know the setting";
        }
        return mismatch(parse(runtimeJson), s);
    }

    /** The table's name in the rooted mode's runtime (RootedRuntime.PARTS). */
    static final String ROOTED_NAME = "lib/" + FILE;
    /** The marker of the line in the rooted runtime.json that asoft_session.sh reads (one line, the keys in this order). */
    static final String JSON_KEY = "cache_file";

    /**
     * What the rooted runtime.json carries for the session script: the line {@code "cache_file": {"systemos": S, "table": T}}, one
     * line, or null when the table the runtime carries (@carriedSha256) is not the pinned one or the engine does not know the two
     * settings. The script gives them only with the kit's 16 KiB word and to a set whose list says its systemos.img is S.
     */
    static String runtimeLine(String runtimeJson, String carriedSha256) {
        Pin pin = parse(runtimeJson);
        if (pin == null || pin.problem != null || !pin.sha256.equals(carriedSha256) || !HostedRun.engineKnows(runtimeJson, KEY)
                || !HostedRun.engineKnows(runtimeJson, KEY_TABLE)) {
            return null;
        }
        return "  \"" + JSON_KEY + "\": {\"systemos\": \"" + pin.systemos + "\", \"table\": \"" + ROOTED_NAME + "\"}";
    }

    /**
     * The settings for the table at @table, without a key that a word of @devArgs already sets (the user's choice). Null when the
     * path cannot be a --set value.
     */
    static List<String> sets(File table, List<String> devArgs) {
        String path = table.getPath();
        if (path.isEmpty() || path.matches(".*[\\s\\u0000].*")) {
            return null;
        }
        List<String> s = new ArrayList<>();
        for (String w : new String[] {KEY + "=" + MODE, KEY_TABLE + "=" + path}) {
            String name = w.substring(0, w.indexOf('=') + 1);
            boolean given = false;
            if (devArgs != null) {
                for (String a : devArgs) {
                    given |= a != null && a.startsWith(name);
                }
            }
            if (!given) {
                s.add(w);
            }
        }
        return s;
    }

    /** Where the app puts the table for the engine to read (beside the set, not in it: the set's folder holds what its manifest lists). */
    static File tableFile(File hostedRoot) {
        return new File(new File(hostedRoot, "cachefile"), FILE);
    }

    /**
     * Copies the table from @source to @to when @to is not already the pinned file; the bytes are checked against the pin before
     * they are named. IOException when @source is not the pinned file.
     */
    static void lay(Pin pin, File to, HostedAddon.Source source) throws IOException {
        if (pin == null || pin.problem != null) {
            throw new IOException("no table is pinned");
        }
        if (to.isFile() && to.length() == pin.size && pin.sha256.equals(HostedRun.sha256(to))) {
            return;
        }
        File dir = to.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("the folder " + dir.getPath() + " cannot be made");
        }
        File tmp = new File(dir, FILE + ".tmp");
        try (InputStream in = source.open()) {
            Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (tmp.length() != pin.size || !pin.sha256.equals(HostedRun.sha256(tmp))) {
            tmp.delete();
            throw new IOException("the table in this build is not the one runtime.json pins");
        }
        Files.move(tmp.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    // ---- the phone's side

    /** The set's build, device and images from its manifest.json; empty when it cannot be read. */
    private static HostedDepac.Subject installed(File image) {
        String text = "";
        try {
            File mf = new File(image, HostedImage.MANIFEST);
            if (mf.isFile() && mf.length() < (4 << 20)) {
                text = new String(Files.readAllBytes(mf.toPath()), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            text = "";
        }
        return HostedDepac.ofManifest(text, "");
    }

    /** iOS 27's --set values for this start: the two settings, or none with a line in @note saying why. Not on the UI thread. */
    static List<String> startSets(Context c, boolean on, String kitWords, List<String> devArgs, Consumer<String> note) {
        List<String> none = new ArrayList<>();
        String runtime = HostedRun.runtimeJson(c);
        File root = HostedRun.root(c);
        String why = whyNot(on, kitWords, runtime, installed(HostedRun.image(root)));
        if (why == null) {
            File to = tableFile(root);
            try {
                lay(parse(runtime), to, () -> c.getAssets().open(ASSET));
                List<String> s = sets(to, devArgs);
                if (s != null) {
                    note.accept("cache file: " + (s.isEmpty() ? "the dev-args lines set it" : String.join(" ", s)));
                    return s;
                }
                why = "the table's path cannot be given to the engine";
            } catch (IOException | RuntimeException e) {
                why = "the table could not be put in place: " + e.getMessage();
            }
        }
        note.accept("cache file: not used: " + why);
        return none;
    }
}
