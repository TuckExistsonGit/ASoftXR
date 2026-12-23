package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the phone fetches from Apple for the hosted XNU mode and the image set it makes of it: setup/hosted27.json,
 * read and checked here once so that the steps (HostedSetupCore) can trust it. The file pins one build (iOS 27.0.1,
 * iPhone18,2): the IPSW's URL, the 13 members the phone takes out of it (size, CRC-32 and a SHA-384 or SHA-256 each;
 * the two AEA images have none of their own), and the files of the set with their size and SHA-256, the three images
 * with the SHA-256 of their chunk hash list too (HostedHashList).
 *
 * The file also carries what the later steps need to finish the set on the phone (K2): "manifest" (the constants of
 * manifest.json, in its order, and files[].entry, what the manifest lists for each of these files), "seed" (the
 * constants of the seed job) and "kit" (the OneiOS files and signed binaries the job runs, as one tar and one pin each).
 * A plan without them still reads (the four K1 steps do not need them); the steps that do, ask for them (need*).
 *
 * The same reader reads setup/hostedmac.json (macOS 27.2.1): the file's "system" says which HostedSystem the plan is for (absent:
 * iOS 27), and what differs for macOS is a few optional parts, each said where it is read: files[].from (a file made from an input
 * member's IM4P payload), a manifest with no kernel hash list and no tweaks, a seed block without a UI scale and with the account the
 * job makes, and kernelKit.place (files of the kernel kit that go into the set as they are).
 *
 * Every check is on the file's own consistency, so a pin that was mistyped is caught on the first read and not after
 * 11 GB: hex lengths, paths, roles, that every member lands somewhere and every file comes from a member. No Android
 * classes (MiniJson, not org.json): it runs on a PC JVM for the tests.
 */
final class HostedSetupPlan {
    static final int CHUNK = 1 << 20;
    /** The only format this reader knows. */
    static final int FORMAT = 1;
    /** The roles the steps cannot do without: the three images. */
    static final String[] IMAGE_ROLES = {"os", "systemos", "app"};

    /** The images a system's set has: a watch has one OS volume and no cryptexes. */
    static String[] imageRoles(HostedSystem system) {
        // (iOS 7's set is not made of members: the native tool makes it from the file system, so no member lands in it)
        return system.ios7() ? new String[0] : system.watch() || system.vision() ? new String[] {"os"} : IMAGE_ROLES;
    }

    /** One member of the IPSW's zip. */
    static final class Member {
        /** Its name in the zip ("Firmware/043-69297-793.dmg.trustcache"). */
        final String name;
        final String role;
        final String component;
        /** Its size once unpacked (the zip entry's own size; an AEA member is the encrypted file's). */
        final long bytes;
        /** 0 stored, 8 deflated. */
        final int method;
        /** Its size inside the zip when deflated, else 0. */
        final long zipBytes;
        /** Eight hex digits, lower case. */
        final String crc32;
        /** SHA-384 of the unpacked bytes (hex), or null. */
        final String sha384;
        /** SHA-256 of the unpacked bytes (hex), or null. */
        final String sha256;
        /** An AEA image: no hash of its own, the decrypted image is pinned in files. */
        final boolean aea;
        /** Where it goes in the image set, or null for an input. */
        final String to;
        /** Kept for the later steps and not part of the set (kernel, device tree, the two plists). */
        final boolean input;
        /**
         * A UDIF disk image (iOS 16's OS volume: stored in the zip, LZFSE, stored and zero chunks inside) that is turned into the raw
         * APFS image of @to by the decrypt step (HostedUdif). Like an AEA member it is not placed as it is: @bytes is the file's size,
         * the set's file has the raw image's.
         */
        final boolean udif;
        /** The IPSW this member is fetched from when it is not the plan's (watchOS and iOS 16 read iOS 27.0.1's kernelcache), else null. */
        final String url;

        Member(String name, String role, String component, long bytes, int method, long zipBytes, String crc32, String sha384,
                String sha256, boolean aea, String to, boolean input) {
            this(name, role, component, bytes, method, zipBytes, crc32, sha384, sha256, aea, to, input, false, null);
        }

        Member(String name, String role, String component, long bytes, int method, long zipBytes, String crc32, String sha384,
                String sha256, boolean aea, String to, boolean input, boolean udif, String url) {
            this.udif = udif;
            this.url = url;
            this.name = name;
            this.role = role;
            this.component = component;
            this.bytes = bytes;
            this.method = method;
            this.zipBytes = zipBytes;
            this.crc32 = crc32;
            this.sha384 = sha384;
            this.sha256 = sha256;
            this.aea = aea;
            this.to = to;
            this.input = input;
        }

        /** The name without its folder: what the member is called once it is fetched. */
        String leaf() {
            return name.substring(name.lastIndexOf('/') + 1);
        }

        /** "SHA-384" or "SHA-256", whichever the pin is; null for an AEA member. */
        String algorithm() {
            return sha384 != null ? "SHA-384" : sha256 != null ? "SHA-256" : null;
        }

        /** Not placed as fetched: a later step makes the set's file of it (decrypted, or converted from UDIF). */
        boolean converted() {
            return aea || udif;
        }

        /** The pinned digest of the unpacked bytes (hex), or null. */
        String digest() {
            return sha384 != null ? sha384 : sha256;
        }

        /** What the member takes from the download: its zip size when deflated, else its own. */
        long downloadBytes() {
            return method == 8 ? zipBytes : bytes;
        }
    }

    /** A chunk hash list's pins. */
    static final class Hashes {
        final String path;
        final long size;
        final String sha256;

        Hashes(String path, long size, String sha256) {
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /** One file of the image set. */
    static final class FileSpec {
        final String path;
        final String role;
        final long size;
        final String sha256;
        /** Its chunk hash list (the three images), else null. */
        final Hashes hashes;
        /**
         * What manifest.json lists for it after path, size, sha256 and role (which are the fields above), in the manifest's
         * order (source, format, read_only, hashes, apfs), as MiniJson read it; null when the plan has none.
         */
        final Map<String, Object> entry;
        /**
         * The role of the input member whose IM4P payload this file is (macOS's identity.adt, from the device tree), or null: a file
         * that no member goes to. It is made at the start of the decrypt step (HostedSetupCore.fromInputs) and checked like the others.
         */
        final String from;
        /**
         * "seed" for a file made by the seed job of the payload of the input member @from (watchOS's and iOS 16's identity.adt:
         * make-identity.py reduces the device tree), else null: a file made at the start of the decrypt (macOS) or fetched.
         */
        final String by;

        FileSpec(String path, String role, long size, String sha256, Hashes hashes) {
            this(path, role, size, sha256, hashes, null);
        }

        FileSpec(String path, String role, long size, String sha256, Hashes hashes, Map<String, Object> entry) {
            this(path, role, size, sha256, hashes, entry, null);
        }

        FileSpec(String path, String role, long size, String sha256, Hashes hashes, Map<String, Object> entry, String from) {
            this(path, role, size, sha256, hashes, entry, from, null);
        }

        FileSpec(String path, String role, long size, String sha256, Hashes hashes, Map<String, Object> entry, String from, String by) {
            this.by = by;
            this.path = path;
            this.role = role;
            this.size = size;
            this.sha256 = sha256;
            this.hashes = hashes;
            this.entry = entry == null ? null : Collections.unmodifiableMap(entry);
            this.from = from;
        }
    }

    /** The keys of manifest.json up to "tweaks", in the order Python's json.dumps writes them (files come after). */
    static final String[] MANIFEST_KEYS = {"format", "name", "id", "os", "version", "build", "device", "board", "arch", "chip_id",
            "board_id", "profile", "source", "stage", "chunk", "data", "kernel", "tweaks"};
    /** The only value besides "" that the seed job's ROOTTWEAK_ARGS knows (the job script refuses any other). */
    static final String NO_AWAKE = "--no-awake";
    /** iOS 27.3's: the hook's tables name iOS 27.0.1, and this lets it work on another version. */
    static final String NO_AWAKE_ANY = NO_AWAKE + " --any-version";
    /** The Duo's: navd stays on, which its Maps widget on the inner screen asks for without a pause. */
    static final String DUO_ARGS = NO_AWAKE_ANY + " --keep com.apple.navd";

    /** Whether the seed job knows @args for @system: the Duo's (27.3) are DUO_ARGS, iOS 27.0.1's the ones without --any-version. */
    private static boolean knownArgs(Object args, HostedSystem system) {
        return args instanceof String && (system.duo() ? args.equals(DUO_ARGS) : args.equals("") || args.equals(NO_AWAKE));
    }

    /** The constants of manifest.json: what is the same in every set of this build; the job and the measured files add the rest. */
    static final class ManifestPins {
        /** format ... kernel in manifest.json's order (MiniJson's values: numbers are Double); "tweaks" is not in it. */
        final Map<String, Object> head;
        /**
         * data.seed's and the kernel's names in the set. @kernel is null for a plan whose manifest says "kernel": null (macOS's,
         * as the reference set's does): the kernel is kernel.kc all the same (kernelPath) and has no hash list.
         */
        final String dataSeed, kernel;
        /**
         * tweaks: hook, hook_sha256, commit, dirty (the manifest's "info" is the job's hook-info.json). All null for a plan whose
         * manifest says "tweaks": null: no hook ran.
         */
        final String hook, hookSha256, commit;
        final boolean dirty;

        ManifestPins(Map<String, Object> head, String dataSeed, String kernel, String hook, String hookSha256, String commit,
                boolean dirty) {
            this.head = Collections.unmodifiableMap(head);
            this.dataSeed = dataSeed;
            this.kernel = kernel;
            this.hook = hook;
            this.hookSha256 = hookSha256;
            this.commit = commit;
            this.dirty = dirty;
        }

        /** The kernel's name in the set: the pin's, else kernel.kc. */
        String kernelPath() {
            return kernel != null ? kernel : HostedKernelImport.KERNEL;
        }

        /** The kernel has a chunk hash list in the set (iOS 27's does; the reference macOS set has none). */
        boolean kernelList() {
            return kernel != null;
        }

        /** A hook made the seed (tweaks is a block); false for "tweaks": null. */
        boolean hooked() {
            return hook != null;
        }

        /**
         * The set is laid out and written as the PC's reference set of a system with no kernel list is (macOS, phone-setup1): the files
         * the IPSW makes sorted, then the kernel and the files that come after it in the order the PC wrote them, indent 1 and no
         * newline at the end. iOS 27's is sorted whole with indent 2 and a newline, as its OneiOS tool writes it.
         */
        boolean referenceStyle() {
            return kernel == null;
        }
    }

    /** The seed job's constants (the job script's placeholders). */
    static final class Seed {
        /** The profile's [data] epoch: every member the hook added gets this mtime. */
        final long epoch;
        /** 2 or 3: the UI scale the image is made for; 0 for a system that has none (macOS). */
        final int scale;
        /** What tree-copy of /private/var must report. */
        final long entries;
        /** "" or "--no-awake" (the SpringBoard keys that keep the guest's display awake are left out); "" for macOS. */
        final String roottweakArgs;
        /** What the job gives for each known roottweakArgs (reproduced on a PC); empty when the plan pins none. */
        final List<Expect> expect;
        /**
         * macOS's seed is made for an account the user writes, so what it must be is pinned by counts and not by a hash: the plain seed
         * (the template's copy of /private/var) by SHA-256 and size, and what the setup skip adds to it: @changed entries it changes,
         * @added it adds with the automatic login and @addedNoLogin without (kcpassword and the loginwindow preference are the two
         * more), and @addedWallpaper more when the account names a wallpaper. The reference account and its seed (the PC's set) are the
         * one account whose seed is a known one. All -1 and null for iOS 27.
         */
        final String plainSha256;
        final long plainBytes, changed, added, addedNoLogin, addedWallpaper;
        final HostedMacAccount referenceAccount;
        final String referenceSeedSha256;
        final long referenceSeedBytes;
        /** watchOS's and iOS 16's: the hook's place in the kit (oneios/userland/image-hook-watchos); null for the others. */
        final String hook;

        Seed(long epoch, int scale, long entries, String roottweakArgs, List<Expect> expect) {
            this(epoch, scale, entries, roottweakArgs, expect, null, -1, -1, -1, -1, -1, null, null, -1, null);
        }

        Seed(long epoch, int scale, long entries, String roottweakArgs, List<Expect> expect, String plainSha256, long plainBytes, long changed,
                long added, long addedNoLogin, long addedWallpaper, HostedMacAccount referenceAccount, String referenceSeedSha256,
                long referenceSeedBytes) {
            this(epoch, scale, entries, roottweakArgs, expect, plainSha256, plainBytes, changed, added, addedNoLogin, addedWallpaper,
                    referenceAccount, referenceSeedSha256, referenceSeedBytes, null);
        }

        Seed(long epoch, int scale, long entries, String roottweakArgs, List<Expect> expect, String plainSha256, long plainBytes, long changed,
                long added, long addedNoLogin, long addedWallpaper, HostedMacAccount referenceAccount, String referenceSeedSha256,
                long referenceSeedBytes, String hook) {
            this.hook = hook;
            this.epoch = epoch;
            this.scale = scale;
            this.entries = entries;
            this.roottweakArgs = roottweakArgs;
            this.expect = Collections.unmodifiableList(expect);
            this.plainSha256 = plainSha256;
            this.plainBytes = plainBytes;
            this.changed = changed;
            this.added = added;
            this.addedNoLogin = addedNoLogin;
            this.addedWallpaper = addedWallpaper;
            this.referenceAccount = referenceAccount;
            this.referenceSeedSha256 = referenceSeedSha256;
            this.referenceSeedBytes = referenceSeedBytes;
        }

        /** The seed of watchOS or iOS 16: a hook of the kit runs on the copy, the answer is pinned by @expect (one entry, roottweakArgs ""). */
        static Seed guest(long epoch, int scale, long entries, String hook, List<Expect> expect) {
            return new Seed(epoch, scale, entries, "", expect, null, -1, -1, -1, -1, -1, null, null, -1, hook);
        }

        /** The entries and counts seed.json must say for an account that logs in by itself or not and names a wallpaper or not; null for iOS 27. */
        long[] counts(boolean autoLogin, boolean wallpaper) {
            if (plainSha256 == null) {
                return null;
            }
            long a = (autoLogin ? added : addedNoLogin) + (wallpaper ? addedWallpaper : 0);
            return new long[] {entries + a, a, changed};
        }

        /** The pinned result for @args ("" or "--no-awake"), or null. */
        Expect expectFor(String args) {
            for (Expect x : expect) {
                if (x.roottweakArgs.equals(args)) {
                    return x;
                }
            }
            return null;
        }
    }

    /**
     * What the seed job gives for one roottweakArgs: the seed's size and SHA-256 and every overlay file (paths as the set
     * has them, "overlay/userland/..."). The app compares the phone's result with it and only says so: a difference is a
     * note in the log, never a stop.
     */
    static final class Expect {
        final String roottweakArgs;
        final String seedSha256;
        final long seedBytes;
        final List<KitFile> overlay;
        /**
         * What seed.json must say (macOS pins them: the seed's root and its entries, added and changed counts, which the answer check
         * compares); null and -1 where the plan pins none (iOS 27's check is a sanity band).
         */
        final String root;
        final long entries, added, changed;

        Expect(String roottweakArgs, String seedSha256, long seedBytes, List<KitFile> overlay) {
            this(roottweakArgs, seedSha256, seedBytes, overlay, null, -1, -1, -1);
        }

        Expect(String roottweakArgs, String seedSha256, long seedBytes, List<KitFile> overlay, String root, long entries, long added,
                long changed) {
            this.roottweakArgs = roottweakArgs;
            this.seedSha256 = seedSha256;
            this.seedBytes = seedBytes;
            this.overlay = Collections.unmodifiableList(overlay);
            this.root = root;
            this.entries = entries;
            this.added = added;
            this.changed = changed;
        }
    }

    /** One file of the kit tar. */
    static final class KitFile {
        final String path;
        final long size;
        final String sha256;

        KitFile(String path, long size, String sha256) {
            this.path = path;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /**
     * The kit: one tar of the OneiOS files and signed iOS binaries the seed job runs, and a pin for each file in it.
     *
     * A helper kit without a url is not fetched (macOS, iOS 16 and watchOS since 0.2.0): the setup's own tool does what the files in
     * it did, so nothing of it is downloaded, unpacked or checked and the setup has no kit step. Its file pins stay as constants: they
     * are part of the seed's recipe (HostedSeedJob.recipe), which must not change for a set that is already made, and the hook among
     * them is the one the manifest's tweaks.hook_sha256 names.
     */
    static final class Kit {
        final String url;
        final long size;
        final String sha256;
        final List<KitFile> files;

        Kit(String url, long size, String sha256, List<KitFile> files) {
            this.url = url;
            this.size = size;
            this.sha256 = sha256;
            this.files = Collections.unmodifiableList(files);
        }

        /** The kit is a tar the setup gets (a download, a file in import/ or the build's own); false: its files are constants only. */
        boolean fetched() {
            return url != null;
        }

        KitFile file(String path) {
            for (KitFile f : files) {
                if (f.path.equals(path)) {
                    return f;
                }
            }
            return null;
        }
    }

    /**
     * What makes the kernel collection on the phone (the "kernelKit" block): one tar, the kernelcache member the job reads
     * and what the job must give back. The tar is the kit's shape (HostedKit takes it): OneiOS's prelink tool built for the
     * helper VM, the hosted kernel xnu.macho (built with a stand-in where UniXNU links Apple's corecrypto, so it holds none),
     * the prelink's data files. The result is pinned byte for byte: the kernel collection, its chunk hash list and the one
     * line the audit leaves.
     */
    static final class KernelKit {
        /** The tar and its files, as for the kit. */
        final Kit kit;
        /** The IPSW member (its plan name) whose IM4P the job decodes: the kernelcache. */
        final String member;
        /** SHA-256 of the decoded kernelcache (what OneiOS's profile pins and the job checks). */
        final String decodedSha256;
        /**
         * The collection the job must make, its hash list and the audit summary (size and SHA-256 each). A system whose set has no kernel
         * hash list (macOS) pins none: @hashes is null, and the job makes none. @summary is null where the job leaves no audit line.
         */
        final KitFile kernel, hashes, summary;
        /** Files of the kit that go into the set as they are (macOS: the GPU add-on, xnuhost.conf, owner-trust.json); empty for iOS 27. */
        final List<Place> place;
        /**
         * The build the prelink job works on when it is not the plan's: watchOS and iOS 16 are linked against iOS 27.0.1's kernelcache
         * (24A446: the job's BUILD, the kit's prelink data and profile). Null: the plan's build.
         */
        final String build;
        /** The guest boot words that only this kernel reads (iOS 27's: with the Metal add-on of {@link BootWords#gpuAddon}); null when it has none. */
        final BootWords bootWords;

        KernelKit(Kit kit, String member, String decodedSha256, KitFile kernel, KitFile hashes, KitFile summary) {
            this(kit, member, decodedSha256, kernel, hashes, summary, new ArrayList<>());
        }

        KernelKit(Kit kit, String member, String decodedSha256, KitFile kernel, KitFile hashes, KitFile summary, List<Place> place) {
            this(kit, member, decodedSha256, kernel, hashes, summary, place, null);
        }

        KernelKit(Kit kit, String member, String decodedSha256, KitFile kernel, KitFile hashes, KitFile summary, List<Place> place, String build) {
            this(kit, member, decodedSha256, kernel, hashes, summary, place, build, null);
        }

        KernelKit(Kit kit, String member, String decodedSha256, KitFile kernel, KitFile hashes, KitFile summary, List<Place> place, String build,
                BootWords bootWords) {
            this.build = build;
            this.bootWords = bootWords;
            this.kit = kit;
            this.member = member;
            this.decodedSha256 = decodedSha256;
            this.kernel = kernel;
            this.hashes = hashes;
            this.summary = summary;
            this.place = Collections.unmodifiableList(place);
        }

        /** The placement that makes @to in the set, or null. */
        Place placeFor(String to) {
            for (Place p : place) {
                if (p.to.equals(to)) {
                    return p;
                }
            }
            return null;
        }
    }

    /**
     * Boot words that only this kernel kit reads: given exactly when the set's kernel is the kit's result and, for iOS 27 (whose
     * Metal add-on needs some of them), the add-on is the pinned one with this SHA-256 (HostedBootWords). A set made with another
     * kit never gets them.
     */
    static final class BootWords {
        /** Space-separated name=value words. */
        final String words;
        /** SHA-256 of the add-on iOS 27's words were made for (the plan's gpuAddon and runtime.json's gpu_addon pin the same one); null for another system. */
        final String gpuAddon;

        BootWords(String words, String gpuAddon) {
            this.words = words;
            this.gpuAddon = gpuAddon;
        }
    }

    /**
     * One file of the kernel kit that is copied into the set under another name: they change with the kernel, not with the seed, so
     * they come with the kernel step (HostedSetupCore.placeKitFiles) and not with the seed job. The manifest lists it as @to with the
     * kit file's size and SHA-256 (what was placed), @role and, when there is one, @format.
     */
    static final class Place {
        /** The path in the kernel kit, and the path in the set. */
        final String file, to;
        final String role;
        /** The manifest entry's "format", or null for none (the owner-trust file has none in the reference). */
        final String format;

        Place(String file, String to, String role, String format) {
            this.file = file;
            this.to = to;
            this.role = role;
            this.format = format;
        }
    }

    final String url;
    final long ipswBytes;
    final String id, version, build, device;
    /** The system the plan is for ("system" in the file, hosted27 when absent), and the OS's name in the file ("iOS", "macOS"). */
    final HostedSystem system;
    final String os;
    final int chunk;
    final List<Member> members;
    final List<FileSpec> files;
    /** The constants `asoft-setup ios7-image` is run with: the volume's uuid and the set's id (iOS 7 only, else null). */
    static final class Image {
        final String volumeUuid, setId;

        Image(String volumeUuid, String setId) {
            this.volumeUuid = volumeUuid;
            this.setId = setId;
        }
    }

    final Image image;

    Image needImage() throws IOException {
        if (image == null) {
            throw bad(fileName(), "it has no \"image\" block");
        }
        return image;
    }

    /** The K2 blocks; null when the file has none (needManifest(), needSeed() and needKit() say so in words). */
    final ManifestPins manifest;
    final Seed seed;
    final Kit kit;
    /**
     * visionOS's "gpuAddon": its Metal plug-in, downloaded apart from the kernel kit (GPL and LGPL code), which the set needs
     * (visionOS has no CPU drawing). "package" is the download: a .tar.gz of the plug-in file and the licence texts that go with
     * it (watchOS's and iOS 16's plug-ins are bare files, with no room for texts). The pair is pinned in one place: "kernel" is the SHA-256 of the kernel collection the
     * plug-in was tested with and must be kernelKit.result's, so an update that changes one has to change the other (parse refuses
     * the plan otherwise). Null for every other system (watchOS's and iOS 16's plug-ins are optional and pinned by runtime.json).
     */
    static final class GpuAddon {
        /** The download: its url, size and SHA-256, and every file in it (the plug-in and the licence texts). */
        final Kit pack;
        /** The plug-in file's size and SHA-256 and the CDHash list written beside it (kernel.kc.gpuaddon.cdhashes). */
        final HostedAddon.Pins pins;
        final String kernel;

        GpuAddon(Kit pack, HostedAddon.Pins pins, String kernel) {
            this.pack = pack;
            this.pins = pins;
            this.kernel = kernel;
        }
    }

    /** The texts a plug-in package must hold beside the plug-in. */
    static final String NOTICES = "NOTICES-visionos-metal.txt";
    static final String[] PLUGIN_TEXTS = {NOTICES, "LICENSE-GPL-2.0", "LICENSE-GPL-3.0", "LICENSE-LGPL-3.0"};

    /** Set by parse for visionOS. */
    private GpuAddon gpuAddon;

    GpuAddon gpuAddon() {
        return gpuAddon;
    }

    /**
     * The files that go into the set beside kernel.kc, which the manifest lists: the kernel kit's (KernelKit.place) and, for a plan
     * with a plug-in of its own (gpuAddon), the plug-in and its CDHash list (HostedAddonVision puts them there; no kit file).
     */
    List<Place> setPlaces() {
        List<Place> out = new ArrayList<>();
        if (kernelKit != null) {
            out.addAll(kernelKit.place);
        }
        if (gpuAddon != null) {
            out.add(new Place(null, HostedAddon.ADDON, "gpu-addon", null));
            out.add(new Place(null, HostedAddon.LIST, "gpu-addon-cdhashes", null));
        }
        return out;
    }

    /** The one of {@link #setPlaces()} that makes @to, or null. */
    Place setPlaceFor(String to) {
        for (Place p : setPlaces()) {
            if (p.to.equals(to)) {
                return p;
            }
        }
        return null;
    }

    /** The plan's "gpuAddon" (visionOS): the entry as HostedAddon reads one, with its address and the kernel it belongs to. */
    private static GpuAddon gpuAddonPin(String json, Map<?, ?> top, KernelKit kk) throws IOException {
        String what = "\"gpuAddon\"";
        Map<?, ?> m = object(top.get("gpuAddon"), what);
        HostedAddon.Pins pins = HostedAddon.parse(json, "gpuAddon");
        if (pins == null || pins.problem != null) {
            throw bad(pins == null ? what + " is missing" : pins.problem);
        }
        Kit pack = kit(m.get("package"), "gpuAddon.package", "plug-in package file");
        KitFile inside = pack.file(HostedAddon.ADDON);
        if (inside == null || inside.size != pins.size || !inside.sha256.equals(pins.sha256)) {
            throw bad(what + "'s package does not hold the " + HostedAddon.ADDON + " that the entry pins");
        }
        for (String t : PLUGIN_TEXTS) {
            if (pack.file(t) == null) {
                throw bad(what + "'s package lacks " + t + " (the plug-in is not given out without its licence texts)");
            }
        }
        String kernel = hex(m, "kernel", 64, what, true);
        if (kk == null || !kk.kernel.sha256.equals(kernel)) {
            throw bad(what + " belongs to the kernel " + kernel.substring(0, 8) + ", kernelKit makes "
                    + (kk == null ? "none" : kk.kernel.sha256.substring(0, 8)) + ": the plug-in and the kernel are pinned together");
        }
        for (Place p : kk.place) {
            if (p.to.equals(HostedAddon.ADDON) || p.to.equals(HostedAddon.LIST)) {
                throw bad("\"kernelKit.place\" has " + p.to + ", which \"gpuAddon\" brings");
            }
        }
        return new GpuAddon(pack, pins, kernel);
    }

    /** The kernel job's pins; null when the file has none (needKernelKit() says so). */
    final KernelKit kernelKit;
    /** The iPhone Duo's own files (the "duo" block, HostedDuoPlan); null for every other system. */
    final HostedDuoPlan duo;
    /** visionOS's synthetic rooms (the plan's "rooms" block, HostedRooms); null for every other system. */
    RoomsPin rooms;

    /** Which recipe names the rooms' bytes, and the certificate the asset server is asked through: files beside the plan, pinned. */
    static final class RoomsPin {
        /** The recipe's file under assets/setup, and the certificate's under assets/setup/phone/vision. */
        final String recipe, rootCa;
        final String sha256, rootCaSha256;
        /** What the phone fetches for the rooms, and what they are once unpacked. */
        final long download, bytes;

        RoomsPin(String recipe, String sha256, String rootCa, String rootCaSha256, long download, long bytes) {
            this.recipe = recipe;
            this.sha256 = sha256;
            this.rootCa = rootCa;
            this.rootCaSha256 = rootCaSha256;
            this.download = download;
            this.bytes = bytes;
        }
    }

    private static RoomsPin roomsPin(Map<?, ?> top, HostedSystem system) throws IOException {
        if (!system.vision()) {
            if (top.containsKey("rooms")) {
                throw bad("only visionOS's plan has \"rooms\"");
            }
            return null;
        }
        String what = "\"rooms\"";
        Map<?, ?> m = object(top.get("rooms"), what);
        return new RoomsPin(path(m, "recipe", what), hex(m, "sha256", 64, what, true), path(m, "rootCa", what),
                hex(m, "rootCaSha256", 64, what, true), whole(m, "download", what), whole(m, "bytes", what));
    }

    private HostedSetupPlan(HostedSystem system, String os, String url, long ipswBytes, String id, String version, String build,
            String device, int chunk, List<Member> members, List<FileSpec> files, ManifestPins manifest, Seed seed, Kit kit,
            KernelKit kernelKit, Image image, HostedDuoPlan duo) {
        this.image = image;
        this.duo = duo;
        this.system = system;
        this.os = os;
        this.url = url;
        this.ipswBytes = ipswBytes;
        this.id = id;
        this.version = version;
        this.build = build;
        this.device = device;
        this.chunk = chunk;
        this.members = Collections.unmodifiableList(members);
        this.files = Collections.unmodifiableList(files);
        this.manifest = manifest;
        this.seed = seed;
        this.kit = kit;
        this.kernelKit = kernelKit;
    }

    /**
     * The build the kernel collection names: the kernel kit's (watchOS and iOS 16 are prelinked against iOS 27.0.1's kernelcache,
     * 24A446), else the plan's own.
     */
    String kernelBuild() {
        return kernelKit != null && kernelKit.build != null && !kernelKit.build.isEmpty() ? kernelKit.build : build;
    }

    /** The file's name, as the errors say it: "hosted27.json", "hostedmac.json". */
    String fileName() {
        return system.planFile();
    }

    ManifestPins needManifest() throws IOException {
        if (manifest == null) {
            throw bad(fileName(), "it has no \"manifest\" block (the pins of this build are older than the manifest step)");
        }
        return manifest;
    }

    Seed needSeed() throws IOException {
        if (seed == null) {
            throw bad(fileName(), "it has no \"seed\" block");
        }
        return seed;
    }

    Kit needKit() throws IOException {
        if (kit == null) {
            throw bad(fileName(), "it has no \"kit\" block");
        }
        return kit;
    }

    KernelKit needKernelKit() throws IOException {
        if (kernelKit == null) {
            throw bad(fileName(), "it has no \"kernelKit\" block");
        }
        return kernelKit;
    }

    HostedDuoPlan needDuo() throws IOException {
        if (duo == null) {
            throw bad(fileName(), "it has no \"duo\" block");
        }
        return duo;
    }

    /** The member that goes to @to in the set, or null. */
    Member memberFor(String to) {
        for (Member m : members) {
            if (to.equals(m.to)) {
                return m;
            }
        }
        return null;
    }

    Member memberByRole(String role) {
        for (Member m : members) {
            if (m.role.equals(role)) {
                return m;
            }
        }
        return null;
    }

    FileSpec file(String path) {
        for (FileSpec f : files) {
            if (f.path.equals(path)) {
                return f;
            }
        }
        return null;
    }

    /** The files with a chunk hash list: the three images, in the file's order. */
    List<FileSpec> images() {
        List<FileSpec> out = new ArrayList<>();
        for (FileSpec f : files) {
            if (f.hashes != null) {
                out.add(f);
            }
        }
        return out;
    }

    /** Bytes the 13 members take from the download (zip sizes: the deflated ones are smaller than they unpack to). */
    long downloadBytes() {
        long n = 0;
        for (Member m : members) {
            n += m.downloadBytes();
        }
        return n;
    }

    /** "iOS 27.0.1 (24A446) for iPhone18,2" or "macOS 27.2.1 (26B131) for VirtualMac2,1", for the screens. */
    String title() {
        return os + " " + version + " (" + build + ") for " + device;
    }

    // -- reading ----------------------------------------------------------------------------------------------

    static HostedSetupPlan load(File f) throws IOException {
        if (!f.isFile() || f.length() > (4 << 20)) {
            throw bad(f.getPath() + " is not there or is too big to be the plan");
        }
        return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    private static IOException bad(String what) {
        return bad("hosted27.json", what);
    }

    private static IOException bad(String file, String what) {
        return new IOException(file + ": " + what);
    }

    /** Whether @s (already lower-cased) is exactly @len hex digits; Character.digit would take other scripts' digits too. */
    private static boolean isHex(String s, int len) {
        if (s == null || s.length() != len) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) {
                return false;
            }
        }
        return true;
    }

    /** A string field that must be there; @what says whose it is. */
    private static String text(Map<?, ?> m, String key, String what) throws IOException {
        String s = MiniJson.str(m, key);
        if (s.isEmpty()) {
            throw bad(what + " has no \"" + key + "\"");
        }
        return s;
    }

    /** A whole number field (not a fraction, not negative, within a double's exact range). */
    private static long whole(Map<?, ?> m, String key, String what) throws IOException {
        Object o = m.get(key);
        if (!(o instanceof Double)) {
            throw bad(what + " has no number \"" + key + "\"");
        }
        double d = (Double) o;
        if (d != Math.rint(d) || d < 0 || d > 9007199254740992.0) {
            throw bad(what + ": \"" + key + "\" is not a whole number of bytes (" + o + ")");
        }
        return (long) d;
    }

    /** A hex field of exactly @len digits, lower-cased; null when the key is absent and @required is false. */
    private static String hex(Map<?, ?> m, String key, int len, String what, boolean required) throws IOException {
        if (!m.containsKey(key)) {
            if (required) {
                throw bad(what + " has no \"" + key + "\"");
            }
            return null;
        }
        String s = MiniJson.str(m, key);
        if (!isHex(s.toLowerCase(Locale.ROOT), len)) {
            throw bad(what + ": \"" + key + "\" is not " + len + " hex digits (\"" + s + "\")");
        }
        return s.toLowerCase(Locale.ROOT);
    }

    private static String path(Map<?, ?> m, String key, String what) throws IOException {
        String p = text(m, key, what);
        if (!HostedImage.safePath(p)) {
            throw bad(what + ": \"" + p + "\" is not a safe relative path");
        }
        return p;
    }

    private static Map<?, ?> object(Object o, String what) throws IOException {
        if (!(o instanceof Map)) {
            throw bad(what + " is not an object");
        }
        return (Map<?, ?>) o;
    }

    private static List<?> array(Object o, String what) throws IOException {
        if (!(o instanceof List) || ((List<?>) o).isEmpty()) {
            throw bad(what + " is not a list with something in it");
        }
        return (List<?>) o;
    }

    /** The plan of @json, every consistency check made; an IOException says what is wrong. */
    static HostedSetupPlan parse(String json) throws IOException {
        Object root = MiniJson.parse(json);
        if (!(root instanceof Map)) {
            throw bad("it is not a JSON object");
        }
        Map<?, ?> top = (Map<?, ?>) root;
        if (MiniJson.num(top, "format", -1) != FORMAT) {
            throw bad("format " + (int) MiniJson.num(top, "format", -1) + " is not the one this app reads (" + FORMAT + ")");
        }
        String sys = MiniJson.str(top, "system");
        HostedSystem system = sys.isEmpty() ? HostedSystem.IOS27 : HostedSystem.of(sys);
        if (system == null) {
            throw bad("system \"" + sys + "\" is not one this app knows");
        }
        String os = MiniJson.str(top, "os");
        if (os.isEmpty() && system.ios27()) {
            os = "iOS";
        }
        try {
            HostedSetupPlan p = read(top, system, os);
            if (system.vision()) {
                p.gpuAddon = gpuAddonPin(json, top, p.kernelKit);
            }
            return p;
        } catch (IOException e) {
            // (the helpers below say "hosted27.json:"; the file of another system is called after it)
            String own = "hosted27.json: ";
            if (!system.ios27() && e.getMessage() != null && e.getMessage().startsWith(own)) {
                throw bad(system.planFile(), e.getMessage().substring(own.length()));
            }
            throw e;
        }
    }

    private static HostedSetupPlan read(Map<?, ?> top, HostedSystem system, String os) throws IOException {
        if (os.isEmpty()) {
            throw bad("the plan has no \"os\"");
        }
        String id = text(top, "id", "the plan"), version = text(top, "version", "the plan"),
                build = text(top, "build", "the plan"), device = text(top, "device", "the plan");
        if (whole(top, "chunk", "the plan") != CHUNK) {
            throw bad("chunk is not " + CHUNK);
        }
        Map<?, ?> source = object(top.get("source"), "\"source\"");
        String url = text(source, "url", "\"source\"");
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw bad("the IPSW's url \"" + url + "\" is not an http(s) address");
        }
        long ipswBytes = whole(source, "bytes", "\"source\"");
        if (ipswBytes <= 0) {
            throw bad("the IPSW's size is 0");
        }

        List<Member> members = new ArrayList<>();
        Set<String> names = new HashSet<>(), leaves = new HashSet<>(), roles = new HashSet<>(), targets = new HashSet<>();
        for (Object o : array(source.get("members"), "\"source.members\"")) {
            Map<?, ?> m = object(o, "a member");
            String name = path(m, "name", "a member");
            String what = "member " + name;
            String role = text(m, "role", what);
            if (!names.add(name)) {
                throw bad(what + " is listed twice");
            }
            if (!roles.add(role)) {
                throw bad("two members have the role " + role);
            }
            String leaf = name.substring(name.lastIndexOf('/') + 1);
            if (!leaves.add(leaf)) {
                throw bad(what + ": another member is called " + leaf + " too (they are fetched into one folder)");
            }
            long bytes = whole(m, "bytes", what);
            if (bytes <= 0) {
                throw bad(what + " has no size");
            }
            long method = whole(m, "method", what);
            if (method != 0 && method != 8) {
                throw bad(what + ": zip method " + method + " is neither stored (0) nor deflated (8)");
            }
            long zipBytes = m.containsKey("zipBytes") ? whole(m, "zipBytes", what) : 0;
            if (method == 8 && zipBytes <= 0) {
                throw bad(what + " is deflated and has no zipBytes");
            }
            if (method == 0 && zipBytes != 0) {
                throw bad(what + " is stored and has zipBytes");
            }
            String crc = hex(m, "crc32", 8, what, true);
            String sha384 = hex(m, "sha384", 96, what, false), sha256 = hex(m, "sha256", 64, what, false);
            boolean aea = MiniJson.bool(m, "aea"), input = MiniJson.bool(m, "input"), udif = MiniJson.bool(m, "udif");
            String memberUrl = m.containsKey("url") ? text(m, "url", what) : null;
            if (memberUrl != null && !memberUrl.startsWith("https://") && !memberUrl.startsWith("http://")) {
                throw bad(what + ": its url \"" + memberUrl + "\" is not an http(s) address");
            }
            if (udif && (aea || input || method != 0)) {
                throw bad(what + " is a UDIF image: it must be stored, not AEA and not an input");
            }
            if (name.endsWith(".aea") != aea) {
                throw bad(what + (aea ? " has aea:true but is not an .aea file" : " is an .aea file without aea:true"));
            }
            if (!aea && sha384 == null && sha256 == null) {
                throw bad(what + " has neither sha384 nor sha256");
            }
            String to = m.containsKey("to") ? path(m, "to", what) : null;
            if ((to == null) == !input) {
                throw bad(what + " must go either to a place in the set (\"to\") or be an input, not both and not neither");
            }
            if (to != null && !targets.add(to)) {
                throw bad("two members go to " + to);
            }
            if (aea && to == null) {
                throw bad(what + " is an AEA image and must go to the set");
            }
            members.add(new Member(name, role, MiniJson.str(m, "component"), bytes, (int) method, zipBytes, crc, sha384, sha256,
                    aea, to, input, udif, memberUrl));
        }

        List<FileSpec> files = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        // (iOS 7's plan pins no file of the set: its tool writes the manifest)
        for (Object o : system.ios7() && !top.containsKey("files") ? new ArrayList<Object>() : array(top.get("files"), "\"files\"")) {
            Map<?, ?> f = object(o, "a file");
            String path = path(f, "path", "a file");
            String what = "file " + path;
            if (!paths.add(path)) {
                throw bad(what + " is listed twice");
            }
            String role = text(f, "role", what);
            long size = whole(f, "size", what);
            String sha = hex(f, "sha256", 64, what, true);
            Hashes hashes = null;
            if (f.containsKey("hashes")) {
                Map<?, ?> h = object(f.get("hashes"), what + "'s \"hashes\"");
                String hp = path(h, "path", what + "'s hash list");
                long hs = whole(h, "size", what + "'s hash list");
                hashes = new Hashes(hp, hs, hex(h, "sha256", 64, what + "'s hash list", true));
            }
            Map<String, Object> entry = null;
            if (f.containsKey("entry")) {
                // (what it holds is checked with the other K2 blocks, after the pairs: checkEntry)
                entry = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : object(f.get("entry"), what + "'s \"entry\"").entrySet()) {
                    entry.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            String from = f.containsKey("from") ? text(f, "from", what) : null;
            String by = f.containsKey("by") ? text(f, "by", what) : null;
            if (by != null && (!by.equals("seed") || from == null)) {
                throw bad(what + ": \"by\" is only \"seed\", and for a file that is made from a member (\"from\")");
            }
            if (from != null && hashes != null) {
                throw bad(what + " is made from a member's payload and cannot have a hash list");
            }
            files.add(new FileSpec(path, role, size, sha, hashes, entry, from, by));
        }

        // the pairs: every member that lands in the set has its file, and every file has its member
        Map<String, FileSpec> byPath = new LinkedHashMap<>();
        Set<String> listPaths = new HashSet<>();
        for (FileSpec f : files) {
            byPath.put(f.path, f);
            if (f.hashes == null) {
                continue;
            }
            if (!f.hashes.path.equals(f.path + ".hashes")) {
                throw bad("file " + f.path + ": its hash list is called " + f.hashes.path + ", not " + f.path + ".hashes");
            }
            if (!listPaths.add(f.hashes.path) || paths.contains(f.hashes.path)) {
                throw bad(f.hashes.path + " is named twice");
            }
            long want = HostedHashList.listSize(f.size, CHUNK);
            if (f.hashes.size != want) {
                throw bad("file " + f.path + ": its hash list is pinned at " + f.hashes.size + " bytes, a list of " + f.size
                        + " bytes in chunks of " + CHUNK + " is " + want);
            }
        }
        Set<String> unmade = new LinkedHashSet<>(byPath.keySet());
        for (FileSpec f : files) {
            if (f.from == null) {
                continue;
            }
            Member src = null;
            for (Member m : members) {
                if (m.role.equals(f.from)) {
                    src = m;
                }
            }
            if (src == null || !src.input) {
                throw bad("file " + f.path + " is made from the member of the role " + f.from + ", which is not one of the plan's inputs");
            }
            unmade.remove(f.path);
        }
        for (Member m : members) {
            if (m.to == null) {
                continue;
            }
            FileSpec f = byPath.get(m.to);
            if (f == null) {
                throw bad("member " + m.name + " goes to " + m.to + ", which has no entry in \"files\"");
            }
            if (!f.role.equals(m.role)) {
                throw bad(m.to + " has the role " + f.role + ", its member " + m.name + " " + m.role);
            }
            if (!m.converted() && f.size != m.bytes) {
                throw bad(m.to + " is pinned at " + f.size + " bytes, its member " + m.name + " unpacks to " + m.bytes);
            }
            unmade.remove(m.to);
        }
        if (!unmade.isEmpty()) {
            throw bad("no member makes " + unmade.iterator().next());
        }
        // the three images are what the steps are for, and each needs its hash list pin
        for (String role : imageRoles(system)) {
            String to = null;
            for (Member m : members) {
                if (m.role.equals(role)) {
                    to = m.to;
                }
            }
            if (to == null) {
                throw bad("no member of the role " + role + " goes to the set");
            }
            if (byPath.get(to).hashes == null) {
                throw bad(to + " is an image and has no hash list pin");
            }
        }

        // the K2 blocks: all optional, each checked when it is there
        ManifestPins manifest = top.containsKey("manifest")
                ? manifestPins(top.get("manifest"), id, version, build, device, url, ipswBytes, MiniJson.str(source, "sha256"), system) : null;
        Seed seed = top.containsKey("seed") ? seed(top.get("seed"), system) : null;
        Kit kit = top.containsKey("kit") ? kit(top.get("kit"), "kit", "kit file") : null;
        KernelKit kernelKit = top.containsKey("kernelKit") ? kernelKit(top.get("kernelKit"), build, members, system) : null;
        // (the Duo needs its block: without it the setup would end with a set that cannot start)
        if (system.duo() != top.containsKey("duo")) {
            throw bad(system.duo() ? "it has no \"duo\" block" : "it has a \"duo\" block, which only the iPhone Duo's plan has");
        }
        HostedDuoPlan duo = system.duo() ? HostedDuoPlan.read(top.get("duo"), build, members, files, kernelKit) : null;
        for (FileSpec f : files) {
            if (f.entry != null) {
                checkEntry(f);
            }
        }
        if (manifest != null) {
            for (FileSpec f : files) {
                if (f.entry == null) {
                    throw bad("file " + f.path + " has no \"entry\" (the manifest lists it)");
                }
                for (String own : new String[] {f.path, f.hashes == null ? null : f.hashes.path}) {
                    if (own != null && (own.equals(manifest.dataSeed) || own.equals(manifest.kernelPath()) || own.equals(manifest.kernelPath() + ".hashes")
                            || own.equals(HostedImage.MANIFEST) || own.startsWith("overlay/"))) {
                        throw bad(own + " is a name that a later step makes (the seed, the kernel, the manifest or overlay/)");
                    }
                }
            }
            if (kit != null && manifest.hooked()) {
                HostedSetupPlan.KitFile hook = kit.file(seed != null && seed.hook != null ? seed.hook : HOOK_IN_KIT);
                if (hook == null || !hook.sha256.equals(manifest.hookSha256)) {
                    throw bad("the kit's " + HOOK_IN_KIT + " is not the hook the manifest's tweaks.hook_sha256 names");
                }
            }
            if (system.own() && (seed == null || seed.hook == null || kit == null || kernelKit == null || !manifest.hooked()
                    || !manifest.kernelList())) {
                throw bad(system.name + "'s plan needs a seed with a hook, a kit, a kernel kit, a hooked manifest and a kernel hash list");
            }
            if (kernelKit != null) {
                for (Place p : kernelKit.place) {
                    String why = null;
                    if (byPath.containsKey(p.to) || p.to.equals(manifest.dataSeed) || p.to.equals(manifest.kernelPath())
                            || p.to.equals(manifest.kernelPath() + ".hashes") || p.to.equals(HostedImage.MANIFEST)) {
                        why = "is a file that another step makes";
                    } else if (!HostedManifest.pathOk(p.to)) {
                        why = "is not a path xnuhost accepts";
                    }
                    if (why != null) {
                        throw bad("\"kernelKit.place\": " + p.to + " " + why);
                    }
                }
            }
        }
        Image image = null;
        if (top.containsKey("image")) {
            Map<?, ?> m = object(top.get("image"), "\"image\"");
            image = new Image(text(m, "volumeUuid", "\"image\""), text(m, "setId", "\"image\""));
            if (!uuid(image.volumeUuid)) {
                throw bad("\"image\".volumeUuid is not a uuid");
            }
        }
        if (system.ios7()) {
            boolean rootfs = false;
            for (Member m : members) {
                rootfs |= HostedIos7.ROOT_ROLE.equals(m.role) && m.input;
            }
            if (!rootfs || image == null || kit == null || !kit.fetched() || kernelKit == null || manifest != null || seed != null
                    || !files.isEmpty()) {
                throw bad(system.name + "'s plan needs the input member \"" + HostedIos7.ROOT_ROLE + "\", an \"image\" block, a kit "
                        + "with a url and a kernel kit, and no manifest, seed or files");
            }
        }
        HostedSetupPlan p = new HostedSetupPlan(system, os, url, ipswBytes, id, version, build, device, CHUNK, members, files, manifest, seed, kit, kernelKit,
                image, duo);
        p.rooms = roomsPin(top, system);
        return p;
    }

    /** The hook's place in the kit: the file whose SHA-256 is the manifest's tweaks.hook_sha256. */
    static final String HOOK_IN_KIT = "oneios/userland/image-hook";

    /** @o's keys, in order, are exactly @expected (the writer writes a block in the order it is pinned in). */
    private static void keysAre(Map<?, ?> o, String what, String... expected) throws IOException {
        List<String> got = new ArrayList<>();
        for (Object k : o.keySet()) {
            got.add(String.valueOf(k));
        }
        if (!got.equals(java.util.Arrays.asList(expected))) {
            throw bad(what + " has the keys " + got + ", it must have exactly the keys " + java.util.Arrays.asList(expected) + " in that order");
        }
    }

    private static boolean uuid(String s) {
        return s.length() == 36 && s.matches("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}");
    }

    /** What the manifest lists for a file after path, size, sha256 and role: an image has its list and its APFS volume. */
    private static void checkEntry(FileSpec f) throws IOException {
        String what = "file " + f.path + "'s \"entry\"";
        Map<String, Object> m = f.entry;
        // path, size, sha256 and role are the file's own pins: the writer writes them first and the entry holds the rest
        for (String k : new String[] {"path", "size", "sha256", "role"}) {
            if (m.containsKey(k)) {
                throw bad(what + " has \"" + k + "\": the writer takes that from the file's own pins");
            }
        }
        text(m, "format", what);
        if (f.hashes == null) {
            if (m.containsKey("hashes") || m.containsKey("apfs")) {
                throw bad(what + " names a hash list or an APFS container, and the file has no hash list pin");
            }
            return;
        }
        if (!f.hashes.path.equals(MiniJson.str(m, "hashes"))) {
            throw bad(what + " names the hash list \"" + MiniJson.str(m, "hashes") + "\", the file's is " + f.hashes.path);
        }
        // xnuhost reads the first APFS volume's uuid of every image (imageset.c)
        Map<?, ?> apfs = object(m.get("apfs"), what + "'s \"apfs\"");
        Map<?, ?> volume = object(array(apfs.get("volumes"), what + "'s apfs volumes").get(0), "the first APFS volume of " + f.path);
        if (!uuid(text(volume, "uuid", "the first APFS volume of " + f.path))) {
            throw bad("the first APFS volume of " + f.path + " has no uuid");
        }
    }

    private static ManifestPins manifestPins(Object o, String id, String version, String build, String device, String url, long ipswBytes,
            String ipswSha256, HostedSystem system) throws IOException {
        Map<?, ?> m = object(o, "\"manifest\"");
        String what = "\"manifest\"";
        keysAre(m, what, MANIFEST_KEYS);
        if (whole(m, "format", what) != FORMAT) {
            throw bad(what + " is of format " + MiniJson.num(m, "format", -1) + ", not " + FORMAT);
        }
        if (!"oneios-image".equals(MiniJson.str(m, "name"))) {
            throw bad(what + ": name must be oneios-image (xnuhost refuses another)");
        }
        for (String[] same : new String[][] {{"id", id}, {"version", version}, {"build", build}, {"device", device}}) {
            if (!same[1].equals(MiniJson.str(m, same[0]))) {
                throw bad(what + " says " + same[0] + " \"" + MiniJson.str(m, same[0]) + "\", the plan \"" + same[1] + "\"");
            }
        }
        if (build.length() > 15) {
            throw bad("the build " + build + " is longer than xnuhost keeps (15)");
        }
        for (String k : new String[] {"os", "board", "arch", "stage"}) {
            text(m, k, what);
        }
        whole(m, "chip_id", what);
        whole(m, "board_id", what);
        Map<?, ?> profile = object(m.get("profile"), what + "'s profile");
        keysAre(profile, what + "'s profile", "name", "file", "sha256");
        text(profile, "name", what + "'s profile");
        text(profile, "file", what + "'s profile");
        hex(profile, "sha256", 64, what + "'s profile", true);
        Map<?, ?> source = object(m.get("source"), what + "'s source");
        keysAre(source, what + "'s source", "ipsw_url", "ipsw_size", "ipsw_sha256");
        if (!url.equals(MiniJson.str(source, "ipsw_url")) || whole(source, "ipsw_size", what + "'s source") != ipswBytes
                || !ipswSha256.equalsIgnoreCase(MiniJson.str(source, "ipsw_sha256"))) {
            throw bad(what + "'s source is not the IPSW the plan's \"source\" names");
        }
        if (whole(m, "chunk", what) != CHUNK) {
            throw bad(what + ": chunk is not " + CHUNK);
        }
        Map<?, ?> data = object(m.get("data"), what + "'s data");
        keysAre(data, what + "'s data", "seed", "volume_uuid", "volume_name", "case_sensitive", "store_gib");
        String seedName = text(data, "seed", what + "'s data");
        if (!HostedManifest.pathOk(seedName)) {
            throw bad(what + "'s data.seed \"" + seedName + "\" is not a path xnuhost accepts");
        }
        if (!uuid(text(data, "volume_uuid", what + "'s data"))) {
            throw bad(what + "'s data.volume_uuid is not a uuid");
        }
        if (text(data, "volume_name", what + "'s data").length() > 31) {
            throw bad(what + "'s data.volume_name is longer than xnuhost keeps (31)");
        }
        if (!(data.get("case_sensitive") instanceof Boolean)) {
            throw bad(what + "'s data.case_sensitive is not true or false");
        }
        long gib = whole(data, "store_gib", what + "'s data");
        if (gib < 1 || gib > 4096) {
            throw bad(what + "'s data.store_gib " + gib + " is not between 1 and 4096");
        }
        // (macOS's reference set has "kernel": null and "tweaks": null: kernel.kc, no hash list for it, no hook)
        String kernel = null;
        if (system.full() || m.get("kernel") != MiniJson.JNULL) {
            kernel = text(m, "kernel", what);
            if (!HostedManifest.pathOk(kernel) || !HostedManifest.pathOk(kernel + ".hashes")) {
                throw bad(what + "'s kernel \"" + kernel + "\" is not a path xnuhost accepts");
            }
        }
        String hook = null, hookSha = null, commit = null;
        boolean dirty = false;
        if (system.full() || m.get("tweaks") != MiniJson.JNULL) {
            Map<?, ?> tweaks = object(m.get("tweaks"), what + "'s tweaks");
            keysAre(tweaks, what + "'s tweaks", "hook", "hook_sha256", "commit", "dirty");
            hook = text(tweaks, "hook", what + "'s tweaks");
            hookSha = hex(tweaks, "hook_sha256", 64, what + "'s tweaks", true);
            // (the Duo's reference set was made without a commit: its manifest says "")
            commit = system.duo() && "".equals(tweaks.get("commit")) ? "" : hex(tweaks, "commit", 40, what + "'s tweaks", true);
            if (!(tweaks.get("dirty") instanceof Boolean)) {
                throw bad(what + "'s tweaks.dirty is not true or false");
            }
            dirty = (Boolean) tweaks.get("dirty");
        }
        Map<String, Object> head = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!"tweaks".equals(e.getKey())) {
                head.put(String.valueOf(e.getKey()), e.getValue());
            }
        }
        return new ManifestPins(head, seedName, kernel, hook, hookSha, commit, dirty);
    }

    private static Seed seed(Object o, HostedSystem system) throws IOException {
        String what = "\"seed\"";
        Map<?, ?> m = object(o, what);
        boolean ios = system.full();
        long epoch = whole(m, "epoch", what), entries = whole(m, "entries", what);
        long scale = 0;
        Object args = "";
        if (epoch <= 0 || entries <= 0) {
            throw bad(what + " has no epoch or no entries");
        }
        if (system.own()) {
            return guestSeed(m, epoch, entries, system);
        }
        if (!ios) {
            return macSeed(m, epoch, entries, system);
        }
        if (ios) {
            scale = whole(m, "scale", what);
            if (scale != 2 && scale != 3) {
                throw bad(what + ": scale " + scale + " is not 2 or 3");
            }
            args = m.get("roottweakArgs");
            if (!knownArgs(args, system)) {
                throw bad(what + ": roottweakArgs must be " + (system.duo() ? "\"" + DUO_ARGS + "\"" : "\"\" or \"" + NO_AWAKE + "\"")
                        + " (the only ones the job script knows)");
            }
        }
        List<Expect> expect = new ArrayList<>();
        if (m.containsKey("expect")) {
            Set<String> seen = new HashSet<>();
            for (Object o2 : array(m.get("expect"), "\"seed.expect\"")) {
                Map<?, ?> x = object(o2, "a seed.expect entry");
                Object xa = x.get("roottweakArgs");
                if (!knownArgs(xa, system)) {
                    throw bad("a seed.expect entry has roottweakArgs that is not " + (system.duo() ? "\"" + DUO_ARGS + "\"" : "\"\" or \"" + NO_AWAKE + "\""));
                }
                String w = "seed.expect for \"" + xa + "\"";
                if (!seen.add((String) xa)) {
                    throw bad(w + " is listed twice");
                }
                String sha = hex(x, "seedSha256", 64, w, true);
                long bytes = whole(x, "seedBytes", w);
                if (bytes <= 0) {
                    throw bad(w + " has no seedBytes");
                }
                List<KitFile> files = new ArrayList<>();
                Set<String> paths = new HashSet<>();
                for (Object f : array(x.get("overlay"), w + "'s overlay")) {
                    Map<?, ?> fm = object(f, "an overlay file of " + w);
                    String p = path(fm, "path", "an overlay file of " + w);
                    if (!p.startsWith("overlay/")) {
                        throw bad(w + ": " + p + " is not under overlay/");
                    }
                    if (!paths.add(p)) {
                        throw bad(w + ": " + p + " is listed twice");
                    }
                    files.add(new KitFile(p, whole(fm, "size", w + ": " + p), hex(fm, "sha256", 64, w + ": " + p, true)));
                }
                expect.add(new Expect((String) xa, sha, bytes, files));
            }
        }
        return new Seed(epoch, (int) scale, entries, (String) args, expect);
    }

    /**
     * watchOS's and iOS 16's seed block: the UI scale, the hook of the kit (its path, whose SHA-256 is the manifest's
     * tweaks.hook_sha256), the commit and dirty flag the reference manifest names, and in expect the seed and the overlay files the job
     * gives for the reference set, byte for byte (the hook's report, hook-info.json, becomes tweaks.info).
     */
    private static Seed guestSeed(Map<?, ?> m, long epoch, long entries, HostedSystem system) throws IOException {
        String what = "\"seed\"";
        // visionOS: "rooms" is how many folders and files the rooms and the flag add to the copy's and the hook's
        long rooms = 0;
        if (system.vision()) {
            keysAre(m, what, "epoch", "scale", "entries", "rooms", "hook", "commit", "dirty", "expect");
            rooms = whole(m, "rooms", what);
        } else {
            keysAre(m, what, "epoch", "scale", "entries", "hook", "commit", "dirty", "expect");
        }
        long scale = whole(m, "scale", what);
        if (scale != 2 && scale != 3) {
            throw bad(what + ": scale " + scale + " is not 2 or 3");
        }
        String hook = path(m, "hook", what);
        hex(m, "commit", 40, what, true);
        if (!(m.get("dirty") instanceof Boolean)) {
            throw bad(what + ".dirty is not true or false");
        }
        Map<?, ?> x = object(m.get("expect"), what + "'s expect");
        String w = "seed.expect";
        keysAre(x, w, "seedSha256", "seedBytes", "entries", "added", "changed", "overlay");
        String sha = hex(x, "seedSha256", 64, w, true);
        long bytes = whole(x, "seedBytes", w), total = whole(x, "entries", w), added = whole(x, "added", w), changed = whole(x, "changed", w);
        if (bytes <= 0 || added <= 0 || total != entries + added + rooms) {
            throw bad(w + " does not fit the seed's entries (" + entries + " copied, " + added + " added, " + total + " in the seed)");
        }
        List<KitFile> files = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        for (Object f : array(x.get("overlay"), w + "'s overlay")) {
            Map<?, ?> fm = object(f, "an overlay file of " + w);
            String p = path(fm, "path", "an overlay file of " + w);
            if (!p.startsWith("overlay/") || !paths.add(p)) {
                throw bad(w + ": " + p + " is not under overlay/ or is listed twice");
            }
            files.add(new KitFile(p, whole(fm, "size", w + ": " + p), hex(fm, "sha256", 64, w + ": " + p, true)));
        }
        List<Expect> expect = new ArrayList<>();
        expect.add(new Expect("", sha, bytes, files, "/private/var", total, added, changed));
        return Seed.guest(epoch, (int) scale, entries, hook, expect);
    }

    /**
     * macOS's seed block: the plain seed's pins, the counts the setup skip adds, and the reference account with the seed it gives. The
     * account's own name and password are the user's (HostedMacAccount), so there is no user, password, scale, expect or overlay here. The
     * reference becomes the one entry of expect, so that the currency check and the log's note can use it as iOS 27's.
     */
    private static Seed macSeed(Map<?, ?> m, long epoch, long entries, HostedSystem system) throws IOException {
        String what = "\"seed\"";
        for (String k : new String[] {"scale", "roottweakArgs", "overlay", "expect", "user", "password"}) {
            if (m.containsKey(k)) {
                throw bad(what + " has \"" + k + "\", which " + system.name + "'s seed does not (its account is the user's)");
            }
        }
        String plain = hex(m, "plainSha256", 64, what, true);
        long plainBytes = whole(m, "plainBytes", what), changed = whole(m, "changed", what), added = whole(m, "added", what),
                noLogin = whole(m, "addedNoLogin", what), wallpaper = whole(m, "addedWallpaper", what);
        if (plainBytes <= 0 || noLogin > added) {
            throw bad(what + " has counts that cannot be a seed (" + plainBytes + " bytes, " + added + " added, " + noLogin + " without the login)");
        }
        Map<?, ?> ref = object(m.get("reference"), what + "'s reference");
        HostedMacAccount account;
        try {
            account = HostedMacAccount.fromMap(object(ref.get("account"), what + "'s reference.account"));
        } catch (IOException e) {
            throw bad(what + "'s reference.account: " + e.getMessage());
        }
        if (!account.autoLogin()) {
            throw bad(what + "'s reference.account has no kcpassword: the reference seed logs in by itself");
        }
        if (account.wallpaper != null) {
            throw bad(what + "'s reference.account names a wallpaper: the reference seed has macOS's own");
        }
        String refSha = hex(ref, "seedSha256", 64, what + "'s reference", true);
        long refBytes = whole(ref, "seedBytes", what + "'s reference");
        if (refBytes <= 0) {
            throw bad(what + "'s reference has no seedBytes");
        }
        List<Expect> expect = new ArrayList<>();
        expect.add(new Expect("", refSha, refBytes, new ArrayList<>(), "/private/var", entries + added, added, changed));
        return new Seed(epoch, 0, entries, "", expect, plain, plainBytes, changed, added, noLogin, wallpaper, account, refSha, refBytes);
    }

    /** The longest name a kit file may have: the in.tar of the job (ustar) holds it as kit/PATH in at most 100 bytes. */
    static final int KIT_PATH_MAX = 96;

    private static Kit kit(Object o, String key, String label) throws IOException {
        String what = "\"" + key + "\"";
        Map<?, ?> m = object(o, what);
        String url = null, sha = null;
        long size = 0;
        if (key.equals("kit") && !m.containsKey("url")) {
            // a helper kit that is not fetched (Kit.fetched): the files' pins alone
            if (m.containsKey("size") || m.containsKey("sha256")) {
                throw bad(what + " has a size or a sha256 but no url");
            }
        } else {
            url = text(m, "url", what);
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                throw bad(what + "'s url \"" + url + "\" is not an http(s) address");
            }
            size = whole(m, "size", what);
            if (size <= 0) {
                throw bad(what + " has no size");
            }
            sha = hex(m, "sha256", 64, what, true);
        }
        List<KitFile> files = new ArrayList<>();
        Set<String> paths = new HashSet<>();
        for (Object f : array(m.get("files"), "\"" + key + ".files\"")) {
            Map<?, ?> k = object(f, "a " + label);
            String path = path(k, "path", "a " + label);
            String w = label + " " + path;
            if (path.getBytes(StandardCharsets.UTF_8).length > KIT_PATH_MAX) {
                throw bad(w + " has a name longer than " + KIT_PATH_MAX + " bytes (the job's tar holds it as kit/NAME)");
            }
            if (!paths.add(path)) {
                throw bad(w + " is listed twice");
            }
            files.add(new KitFile(path, whole(k, "size", w), hex(k, "sha256", 64, w, true)));
        }
        for (String p : paths) {
            for (int i = p.indexOf('/'); i >= 0; i = p.indexOf('/', i + 1)) {
                if (paths.contains(p.substring(0, i))) {
                    throw bad(label + " " + p.substring(0, i) + " is a file and a folder (" + p + " is below it)");
                }
            }
        }
        return new Kit(url, size, sha, files);
    }

    /**
     * The files the kernel job's script refuses to start without, for @build, of @system (the plan names them so that a mistake shows on
     * the first read). macOS's list is the two the job cannot work without; the prelink's data files it needs are pinned in the kit
     * like any other file, and the job's own check ("the kit has no ...") names the one that is missing.
     */
    static String[] kernelKitRequired(HostedSystem system, String build) {
        return system.full() || system.own() ? kernelKitRequired(build, system.duo() ? "ios-27.3-" : "ios-27.0.1-") : new String[] {"kernel/xnu.macho"};
    }

    /**
     * The files the kernel job refuses to start without, for @build (the plan names them so that a mistake shows on the first read).
     * bin/oneios-tool is not one of them: the job's steps are the app's own tool (tools/setup-native kernel.rs), so a kit need not
     * carry the helper VM's 13.8 MB program; a kit that still has it is taken as before.
     */
    static String[] kernelKitRequired(String build) {
        return kernelKitRequired(build, "ios-27.0.1-");
    }

    /** As above with the name of the kernel profile's folder before the build (HostedKernelJob.profile). */
    private static String[] kernelKitRequired(String build, String profile) {
        return new String[] {"kernel/xnu.macho", "oneios/kernel/prelink/pairs-" + build + ".json",
                "oneios/kernel/prelink/stubs-" + build + ".json", "oneios/kernel/prelink/reviewed-" + build + "-v54.json",
                "oneios/kernel/unixnu/profiles/os/" + profile + build + "/profile.toml", "oneios/external/XnuPrelink/fileset_match.py",
                "oneios/external/XnuPrelink/kc_image.py", "oneios/external/XnuPrelink/fileset_shape.py"};
    }

    private static KitFile result(Map<?, ?> r, String key) throws IOException {
        String what = "\"kernelKit.result." + key + "\"";
        Map<?, ?> m = object(r.get(key), what);
        long size = whole(m, "size", what);
        if (size <= 0) {
            throw bad(what + " has no size");
        }
        return new KitFile(key, size, hex(m, "sha256", 64, what, true));
    }

    private static KitFile optionalResult(Map<?, ?> r, String key) throws IOException {
        return r.containsKey(key) ? result(r, key) : null;
    }

    private static KernelKit kernelKit(Object o, String build, List<Member> members, HostedSystem system) throws IOException {
        String what = "\"kernelKit\"";
        Map<?, ?> m = object(o, what);
        Kit kit = kit(o, "kernelKit", "kernel kit file");
        String prelinkBuild = null;
        if (system.own()) {
            prelinkBuild = text(m, "build", what);
            if (!prelinkBuild.matches("[0-9]+[A-Z][0-9]+[a-z]?")) {
                throw bad(what + "'s build \"" + prelinkBuild + "\" is not a build number");
            }
        }
        for (String need : kernelKitRequired(system, prelinkBuild != null ? prelinkBuild : build)) {
            if (kit.file(need) == null) {
                throw bad(what + " has no file " + need + " (the job script needs it)");
            }
        }
        Map<?, ?> kc = object(m.get("kernelcache"), what + "'s kernelcache");
        String member = text(kc, "member", what + "'s kernelcache");
        Member found = null;
        for (Member mem : members) {
            if (mem.name.equals(member)) {
                found = mem;
            }
        }
        if (found == null || !"kernelcache".equals(found.role) || !found.input) {
            throw bad(what + "'s kernelcache member \"" + member + "\" is not the plan's kernelcache input");
        }
        String decoded = hex(kc, "decodedSha256", 64, what + "'s kernelcache", true);
        Map<?, ?> r = object(m.get("result"), what + "'s result");
        // (macOS's set has no kernel hash list, and its job may leave no audit line: both are pinned when the job makes them)
        boolean ios = system.full() || system.own();
        KitFile kernel = result(r, "kernel"), hashes = ios ? result(r, "hashes") : optionalResult(r, "hashes"),
                summary = ios ? result(r, "summary") : optionalResult(r, "summary");
        if (kernel.size < HostedKernelImport.MIN_BYTES || kernel.size > HostedKernelImport.MAX_BYTES) {
            throw bad(what + "'s kernel is " + kernel.size + " bytes, outside what a kernel collection is");
        }
        long list = HostedHashList.listSize(kernel.size, CHUNK);
        if (hashes != null && hashes.size != list) {
            throw bad(what + "'s hash list is pinned at " + hashes.size + " bytes, a list of " + kernel.size + " bytes in chunks of " + CHUNK
                    + " is " + list);
        }
        if (summary != null && summary.size > 4096) {
            throw bad(what + "'s audit summary is " + summary.size + " bytes, it is one line");
        }
        List<Place> place = new ArrayList<>();
        if (m.containsKey("place")) {
            Set<String> files = new HashSet<>(), targets = new HashSet<>();
            for (Object po : array(m.get("place"), what + "'s place")) {
                Map<?, ?> pm = object(po, "a kernelKit.place entry");
                String file = path(pm, "file", "a kernelKit.place entry"), to = path(pm, "to", "a kernelKit.place entry");
                String w = "kernelKit.place " + to;
                if (kit.file(file) == null) {
                    throw bad(w + ": " + file + " is not a file of the kernel kit");
                }
                if (!files.add(file) || !targets.add(to)) {
                    throw bad(w + ": the file or its place is listed twice");
                }
                String format = pm.containsKey("format") ? text(pm, "format", w) : null;
                place.add(new Place(file, to, text(pm, "role", w), format));
            }
        }
        BootWords bootWords = null;
        if (m.containsKey("bootWords")) {
            Map<?, ?> bm = object(m.get("bootWords"), what + "'s bootWords");
            String words = text(bm, "words", what + "'s bootWords");
            if (!words.matches("[a-z][a-z0-9_-]*=[A-Za-z0-9]{1,16}( [a-z][a-z0-9_-]*=[A-Za-z0-9]{1,16}){0," + (system.duo() ? 7 : 3) + "}")) {
                throw bad(what + "'s bootWords.words \"" + words + "\" is not one to " + (system.duo() ? "eight" : "four") + " name=value words");
            }
            // iOS 27's words belong to the kernel and one Metal add-on; another system's to the kernel alone
            if (!system.ios27() && bm.containsKey("gpuAddon")) {
                throw bad(what + "'s bootWords name a gpuAddon: only iOS 27's words belong to one");
            }
            bootWords = new BootWords(words, system.ios27() ? hex(bm, "gpuAddon", 64, what + "'s bootWords", true) : null);
        }
        return new KernelKit(kit, member, decoded, new KitFile("kernel.kc", kernel.size, kernel.sha256),
                hashes == null ? null : new KitFile("kernel.kc.hashes", hashes.size, hashes.sha256),
                summary == null ? null : new KitFile("kernel.kc.binds.summary", summary.size, summary.sha256), place, prelinkBuild,
                bootWords);
    }
}
