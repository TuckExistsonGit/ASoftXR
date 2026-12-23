package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The "duo" block of the iPhone Duo's plan (setup/hosted-duo.json): what the Duo's start needs beside the image set and iOS 27
 * does not have. HostedDuoSetup makes it on the phone.
 *
 *   files     files of the kernel kit that are copied as they are: cfg/duo.conf (the engine's settings), the code map and the CSSC
 *             islands of the shared cache in cfg/, the cache file's table and the Metal add-on's CDHash list in image/
 *   identity  cfg/identity.adt, reduced from the device tree the fetch brought (HostedDuoIdentity); Apple's bytes, so it is
 *             pinned here and never shipped
 *   gpuAddon  image/kernel.kc.gpuaddon: the kit's Metal add-on and, added on the phone, the launchd job cache of the phone's own
 *             os.img with the listed jobs made on-demand (LaunchdJobs)
 *   madeFor   what the PC made the tables from: the build, the image and its chunk hash list, the shared cache's uuid, the engine's
 *             text fixup and the kernel. All of it must be this plan's own set, or the plan is refused when it is read
 *
 * None of these files is in image/manifest.json: the engine looks for the ones beside the kernel by name.
 */
final class HostedDuoPlan {
    /** One file of the kit and its place under files/hostedduo ("cfg/duo.conf"); @kind says what it is (KINDS). */
    static final class Item {
        final HostedSetupPlan.KitFile pin;
        final String to, kind;

        Item(HostedSetupPlan.KitFile pin, String to, String kind) {
            this.pin = pin;
            this.to = to;
            this.kind = kind;
        }
    }

    static final String CONF = "conf", CODE_MAP = "code-map", ISLANDS = "islands", CACHE_TABLE = "cache-table", CDHASHES = "cdhashes";
    /** Every kind, each exactly once in a plan, and the only place each may go to. */
    static final String[][] KINDS = {
            {CONF, HostedDuo.CFG + "/" + HostedDuo.CONF},
            {CODE_MAP, HostedDuo.CFG + "/" + HostedDuo.CODE_MAP},
            {ISLANDS, HostedDuo.CFG + "/" + HostedDuo.ISLANDS},
            {CACHE_TABLE, "image/" + HostedDuo.CACHE_TABLE},
            {CDHASHES, "image/" + HostedAddon.LIST},
    };
    static final String ADDON_TO = "image/" + HostedAddon.ADDON, IDENTITY_TO = HostedDuo.CFG + "/" + HostedDuo.IDENTITY;

    /** Which pins the device step made its files by (recipe()): what a later build's update compares. */
    static final String RECORD = HostedDuo.CFG + "/device.made";

    final List<Item> files;
    /** What the tables were made for: the OS build, the image's name in the set, its hash list's SHA-256, the cache's uuid, the engine's fixup id. */
    final String madeBuild, madeImage, madeHashes, cacheUuid, fixup;
    /** The role of the input the identity is made from, and what it must be. */
    final String identityFrom;
    final HostedSetupPlan.KitFile identity;
    /** The add-on in the kit, the job list in the kit, and launchd's job cache in the OS volume. */
    final HostedSetupPlan.KitFile addonBase, jobs;
    final String jobCache;
    /** Apple's job cache as os.img has it, the changed one, and the finished add-on of the PC (its zlib streams: only a note when they differ). */
    final HostedSetupPlan.KitFile jobCachePin, jobsMadePin, addonReference;

    private HostedDuoPlan(List<Item> files, String[] made, String identityFrom, HostedSetupPlan.KitFile identity, HostedSetupPlan.KitFile addonBase,
            HostedSetupPlan.KitFile jobs, String jobCache, HostedSetupPlan.KitFile jobCachePin, HostedSetupPlan.KitFile jobsMadePin,
            HostedSetupPlan.KitFile addonReference) {
        this.files = Collections.unmodifiableList(files);
        this.madeBuild = made[0];
        this.madeImage = made[1];
        this.madeHashes = made[2];
        this.cacheUuid = made[3];
        this.fixup = made[4];
        this.identityFrom = identityFrom;
        this.identity = identity;
        this.addonBase = addonBase;
        this.jobs = jobs;
        this.jobCache = jobCache;
        this.jobCachePin = jobCachePin;
        this.jobsMadePin = jobsMadePin;
        this.addonReference = addonReference;
    }

    Item item(String kind) {
        for (Item i : files) {
            if (i.kind.equals(kind)) {
                return i;
            }
        }
        throw new IllegalStateException(kind);
    }

    /** One SHA-256 over all that the device step's files are made of: another one means that a build makes them differently. */
    String recipe() throws IOException {
        StringBuilder b = new StringBuilder("asoft hostedduo device 1\n");
        for (Item i : files) {
            b.append(i.to).append(' ').append(i.pin.sha256).append('\n');
        }
        for (HostedSetupPlan.KitFile f : new HostedSetupPlan.KitFile[] {identity, addonBase, jobs, jobCachePin, jobsMadePin}) {
            b.append(f.path).append(' ').append(f.sha256).append('\n');
        }
        return HostedSetupCore.digestOf(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), "SHA-256");
    }

    /**
     * Why the device step's files under @root are not this build's, in words; null when they are. By the step's record; a set from before the
     * record is told by the files themselves, all but the plug-in's (its packing differs from phone to phone, so nothing pins it).
     */
    String problem(File root) throws IOException {
        File record = new File(root, RECORD);
        if (record.isFile() && record.length() < 200) {
            String made = new String(java.nio.file.Files.readAllBytes(record.toPath()), java.nio.charset.StandardCharsets.US_ASCII).trim();
            return made.equals(recipe()) ? null : "the files beside the kernel were made by another version's list";
        }
        for (Item i : files) {
            if (!is(new File(root, i.to), i.pin)) {
                return i.to + " is not this version's";
            }
        }
        return is(new File(root, IDENTITY_TO), identity) ? null : IDENTITY_TO + " is not this version's";
    }

    private static boolean is(File f, HostedSetupPlan.KitFile pin) throws IOException {
        return f.isFile() && f.length() == pin.size && HostedSetupCore.digest(f, "SHA-256").equals(pin.sha256);
    }

    /** Every file this block makes, as paths under files/hostedduo (a Cancel deletes them, verify knows the ones in image/). */
    static List<String> made() {
        List<String> out = new ArrayList<>();
        for (String[] k : KINDS) {
            out.add(k[1]);
        }
        out.add(IDENTITY_TO);
        out.add(ADDON_TO);
        out.add(RECORD);
        return out;
    }

    static List<File> made(File root) {
        List<File> out = new ArrayList<>();
        for (String p : made()) {
            out.add(new File(root, p));
        }
        return out;
    }

    // -- reading (the errors carry no file name: HostedSetupPlan puts its own before them) ------------------------

    private static IOException bad(String what) {
        return new IOException("hosted27.json: \"duo\": " + what);
    }

    private static Map<?, ?> object(Map<?, ?> m, String key) throws IOException {
        Object o = m.get(key);
        if (!(o instanceof Map)) {
            throw bad("it has no \"" + key + "\"");
        }
        return (Map<?, ?>) o;
    }

    private static String hex(Map<?, ?> m, String key, int len, String what) throws IOException {
        String s = MiniJson.str(m, key).toLowerCase(Locale.ROOT);
        if (!s.matches("[0-9a-f]{" + len + "}")) {
            throw bad(what + "'s \"" + key + "\" is not " + len + " hex digits");
        }
        return s;
    }

    private static HostedSetupPlan.KitFile pin(Map<?, ?> m, String name, String what) throws IOException {
        double n = MiniJson.num(m, "size", -1);
        if (n < 1 || n != Math.rint(n) || n > 1e9) {
            throw bad(what + " has no size");
        }
        return new HostedSetupPlan.KitFile(name, (long) n, hex(m, "sha256", 64, what));
    }

    private static HostedSetupPlan.KitFile kitFile(HostedSetupPlan.Kit kit, String path) throws IOException {
        HostedSetupPlan.KitFile f = kit.file(path);
        if (f == null) {
            throw bad("\"" + path + "\" is not a file of the kernel kit");
        }
        return f;
    }

    /** The block @o of a plan whose other blocks are read already; an IOException says what does not fit. */
    static HostedDuoPlan read(Object o, String build, List<HostedSetupPlan.Member> members, List<HostedSetupPlan.FileSpec> files,
            HostedSetupPlan.KernelKit kk) throws IOException {
        if (!(o instanceof Map)) {
            throw bad("it is not an object");
        }
        if (kk == null) {
            throw bad("the plan has no \"kernelKit\" that its files could come from");
        }
        Map<?, ?> m = (Map<?, ?>) o;
        List<Item> items = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Object list = m.get("files");
        for (Object x : list instanceof List ? (List<?>) list : new ArrayList<>()) {
            Map<?, ?> f = x instanceof Map ? (Map<?, ?>) x : Collections.emptyMap();
            String kind = MiniJson.str(f, "kind"), to = MiniJson.str(f, "to"), place = null;
            for (String[] k : KINDS) {
                if (k[0].equals(kind)) {
                    place = k[1];
                }
            }
            if (place == null || !place.equals(to) || !seen.add(kind)) {
                throw bad("a file of the kind \"" + kind + "\" to \"" + to + "\" is unknown, listed twice or not at its place");
            }
            items.add(new Item(kitFile(kk.kit, MiniJson.str(f, "file")), to, kind));
        }
        if (items.size() != KINDS.length) {
            throw bad("it lists " + seen + ", not one file of each kind");
        }

        // the tables are bound to one image: the plan's own, by the SHA-256 of its chunk hash list, and to the plan's kernel
        Map<?, ?> made = object(m, "madeFor");
        String[] of = {MiniJson.str(made, "build"), MiniJson.str(made, "image"), hex(made, "hashes", 64, "madeFor"),
                hex(made, "cacheUuid", 32, "madeFor"), hex(made, "fixup", 16, "madeFor")};
        HostedSetupPlan.FileSpec image = null;
        for (HostedSetupPlan.FileSpec f : files) {
            if (f.path.equals(of[1])) {
                image = f;
            }
        }
        if (!of[0].equals(build) || image == null || image.hashes == null || !image.hashes.sha256.equals(of[2])) {
            throw bad("the tables were made for build " + of[0] + " and another " + of[1] + " than this plan's");
        }
        if (!kk.kernel.sha256.equals(hex(made, "kernel", 64, "madeFor"))) {
            throw bad("the tables were made for another kernel than the kernel kit's result");
        }

        Map<?, ?> id = object(m, "identity");
        String from = MiniJson.str(id, "from");
        boolean input = false;
        for (HostedSetupPlan.Member mem : members) {
            input |= mem.role.equals(from) && mem.input;
        }
        if (!input || !IDENTITY_TO.equals(MiniJson.str(id, "to"))) {
            throw bad("identity must be made of one of the plan's inputs and go to " + IDENTITY_TO);
        }

        Map<?, ?> g = object(m, "gpuAddon");
        String cache = MiniJson.str(g, "cache");
        if (!ADDON_TO.equals(MiniJson.str(g, "to")) || !cache.startsWith("/") || !HostedImage.safePath(cache.substring(1))) {
            throw bad("gpuAddon must go to " + ADDON_TO + " and name the job cache by its full path");
        }
        return new HostedDuoPlan(items, of, from, pin(id, IDENTITY_TO, "identity"), kitFile(kk.kit, MiniJson.str(g, "base")),
                kitFile(kk.kit, MiniJson.str(g, "jobs")), cache, pin(object(g, "cachePin"), cache, "gpuAddon.cachePin"),
                pin(object(g, "editedPin"), "xpc/launchd.plist", "gpuAddon.editedPin"), pin(object(g, "reference"), ADDON_TO, "gpuAddon.reference"));
    }

    @Override
    public String toString() {
        return Arrays.asList(madeBuild, madeImage, cacheUuid).toString();
    }
}
