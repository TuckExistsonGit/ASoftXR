package com.asoft.ios;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * What the tests of macOS's hosted setup share (setup/hostedmac.json is not read by them: it is another agent's file, and its own test
 * is skipped until it is there). A macOS plan is made here from the reference set's manifest (phone-setup1, a test resource that holds
 * only names, sizes and hashes): the same facts, in the shape the plan has. referenceTree() has the reference's real sizes, for the
 * manifest test; Small is a set of tiny fake files with that plan's structure, for the steps: an IPSW as a zip, the images already
 * decrypted, a device tree that is an IM4P, the two kits as tars, a made kernel.
 */
final class HostedMacFixture {
    private HostedMacFixture() {}

    static final File REFERENCE = new File("src/test/resources/hostedmac-reference-manifest.json");
    /** Where the reference's manifest says the IPSW was (the PC's own copy); the plan's source is Apple's address, and so is its manifest's. */
    static final String REFERENCE_URL = "file:///mnt/d/macos27/UniversalMac_27.2.1_26B131_Restore.ipsw";
    static final String APPLE_URL = "https://updates.cdn-apple.com/2026FallFCS/c202a724-db7e-4d56-917b-110aa0226507/UniversalMac_27.2.1_26B131_Restore.ipsw";
    static final String BUILD = "26B131";
    static final String KERNEL_KIT_NAME = "hostedmac-kernel-kit-26B131.tar", HELPER_KIT_NAME = "hostedmac-kit-26B131.tar";
    static final String FAKE384 = repeat("ab", 48), FAKE64 = repeat("cd", 32);

    static final String[] HELPER_PATHS = {"oneios/scripts/image/imagetool.py", "oneios/scripts/image/setup_seed.py"};
    static final String[] KERNEL_PATHS = {"bin/oneios-tool", "kernel/xnu.macho", "oneios/kernel/prelink/pairs-26B131.json",
            "oneios/kernel/prelink/stubs-26B131.json", "oneios/external/XnuPrelink/kc_image.py", "macos/kernel.kc.gpuaddon", "macos/xnuhost.conf",
            "macos/owner-trust.json"};
    /** The set's files that the kernel step places, as the plan's kernelKit.place says it (the kit's file, the place in the set, role, format). */
    static final String[][] PLACE = {{"macos/kernel.kc.gpuaddon", "kernel.kc.gpuaddon", "kernel-addon", "gpu-addon"},
            {"macos/xnuhost.conf", "xnuhost.conf", "config", "xnuhost-conf"},
            {"macos/owner-trust.json", "overlay/userland/owner-trust.json", "owner-trust", null}};

    static String repeat(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append(s);
        }
        return b.toString();
    }

    static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1] instanceof Long || kv[i + 1] instanceof Integer ? (Object) ((Number) kv[i + 1]).doubleValue() : kv[i + 1]);
        }
        return m;
    }

    /** The reference manifest's text with the PC's IPSW path replaced by Apple's address, which is what a plan's manifest source says. */
    static String referenceText() throws IOException {
        String s = new String(Files.readAllBytes(REFERENCE.toPath()), StandardCharsets.UTF_8);
        if (!s.contains(REFERENCE_URL)) {
            throw new IllegalStateException("the reference has no " + REFERENCE_URL);
        }
        return s.replace(REFERENCE_URL, APPLE_URL);
    }

    static Map<?, ?> referenceDoc() throws IOException {
        return (Map<?, ?>) MiniJson.parse(referenceText());
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> referenceEntry(Map<?, ?> doc, String path) {
        for (Object o : (List<Object>) doc.get("files")) {
            if (path.equals(((Map<String, Object>) o).get("path"))) {
                return (Map<String, Object>) o;
            }
        }
        throw new IllegalArgumentException(path);
    }

    /** A kit's block of the plan with fake pins (the manifest does not depend on them). */
    static Map<String, Object> fakeKit(String name, String[] paths) {
        List<Object> files = new ArrayList<>();
        for (String p : paths) {
            files.add(obj("path", p, "size", 100L, "sha256", FAKE64));
        }
        return obj("url", "https://example.invalid/" + name, "size", 1000L, "sha256", FAKE64, "files", files);
    }

    /** The place list of the kernel kit, as the plan's JSON has it. */
    static List<Object> placeList() {
        List<Object> place = new ArrayList<>();
        for (String[] p : PLACE) {
            Map<String, Object> m = obj("file", p[0], "to", p[1], "role", p[2]);
            if (p[3] != null) {
                m.put("format", p[3]);
            }
            place.add(m);
        }
        return place;
    }

    /**
     * The plan of macOS 27.2.1 as a tree, made from the reference manifest: its head (as the manifest block), its image, trust and
     * identity files with their pins and entries, the members that make them, a kit and a kernel kit with fake pins.
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> referenceTree() throws IOException {
        Map<?, ?> ref = referenceDoc();
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("format", 1.0);
        tree.put("system", "hostedmac");
        tree.put("about", "macOS 27.2.1 for the hosted XNU mode (a test plan made from the reference manifest)");
        for (String k : new String[] {"id"}) {
            tree.put(k, ref.get(k));
        }
        tree.put("title", "macOS 27.2.1 (VirtualMac2,1, 26B131) for the hosted XNU mode");
        for (String k : new String[] {"os", "version", "build", "device", "board", "arch", "chip_id", "board_id"}) {
            tree.put(k, ref.get(k));
        }
        Map<String, Object> rs = (Map<String, Object>) ref.get("source");
        List<Object> members = new ArrayList<>(), files = new ArrayList<>();
        Map<String, Object> hashLists = new LinkedHashMap<>();
        for (Object o : (List<Object>) ref.get("files")) {
            Map<String, Object> f = (Map<String, Object>) o;
            if ("hashes".equals(f.get("role"))) {
                hashLists.put((String) f.get("path"), f);
            }
        }
        for (Object o : (List<Object>) ref.get("files")) {
            Map<String, Object> f = (Map<String, Object>) o;
            Map<String, Object> src = (Map<String, Object>) f.get("source");
            if (src == null) {
                continue;
            }
            String member = (String) src.get("member");
            boolean aea = member.endsWith(".aea");
            Map<String, Object> m = obj("name", member, "role", f.get("role"), "component", src.get("component"), "bytes",
                    aea ? 4096L : (long) (double) (Double) f.get("size"), "method", 0L, "crc32", "00000000");
            if (!aea) {
                m.put("sha384", FAKE384);
            } else {
                m.put("aea", Boolean.TRUE);
            }
            m.put("to", f.get("path"));
            members.add(m);
            Map<String, Object> spec = obj("path", f.get("path"), "role", f.get("role"), "size", f.get("size"), "sha256", f.get("sha256"));
            Map<String, Object> hl = (Map<String, Object>) hashLists.get(f.get("hashes"));
            if (hl != null) {
                spec.put("hashes", obj("path", hl.get("path"), "size", hl.get("size"), "sha256", hl.get("sha256")));
            }
            Map<String, Object> entry = new LinkedHashMap<>(f);
            for (String k : new String[] {"path", "size", "sha256", "role"}) {
                entry.remove(k);
            }
            spec.put("entry", entry);
            files.add(spec);
        }
        members.add(obj("name", "kernelcache.release.vma2", "role", "kernelcache", "component", "KernelCache", "bytes", 23221549L, "method", 0L,
                "crc32", "00000000", "sha384", FAKE384, "input", Boolean.TRUE));
        members.add(obj("name", "Firmware/all_flash/DeviceTree.vma2macosap.im4p", "role", "devicetree", "component", "DeviceTree", "bytes", 6587L,
                "method", 0L, "crc32", "00000000", "sha384", FAKE384, "input", Boolean.TRUE));
        members.add(obj("name", "BuildManifest.plist", "role", "buildmanifest", "component", "", "bytes", 5000L, "method", 0L, "crc32", "00000000",
                "sha256", FAKE64, "input", Boolean.TRUE));
        members.add(obj("name", "Restore.plist", "role", "restore", "component", "", "bytes", 1000L, "method", 0L, "crc32", "00000000",
                "sha256", FAKE64, "input", Boolean.TRUE));
        Map<String, Object> id = referenceEntry(ref, "identity.adt");
        files.add(obj("path", "identity.adt", "role", "identity", "size", id.get("size"), "sha256", id.get("sha256"), "from", "devicetree", "entry",
                obj("format", "device-tree")));
        tree.put("source", obj("url", APPLE_URL, "bytes", rs.get("ipsw_size"), "sha256", rs.get("ipsw_sha256"), "members", members));
        tree.put("chunk", 1048576L * 1.0);
        Map<String, Object> manifest = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : ref.entrySet()) {
            if (!"files".equals(e.getKey())) {
                manifest.put((String) e.getKey(), e.getValue());
            }
        }
        tree.put("manifest", manifest);
        tree.put("seed", obj("epoch", 1791936000L, "entries", 19289L, "plainSha256", FAKE64, "plainBytes", 1138000000L, "changed", 2L, "added", 9L,
                "addedNoLogin", 7L, "addedWallpaper", 5L, "reference", obj("account", REFERENCE_ACCOUNT(), "seedSha256", referenceEntry(ref, "data.seed").get("sha256"),
                        "seedBytes", referenceEntry(ref, "data.seed").get("size"))));
        tree.put("kit", fakeKit(HELPER_KIT_NAME, HELPER_PATHS));
        Map<String, Object> kk = fakeKit(KERNEL_KIT_NAME, KERNEL_PATHS);
        kk.put("kernelcache", obj("member", "kernelcache.release.vma2", "decodedSha256", FAKE64));
        kk.put("result", obj("kernel", obj("size", referenceEntry(ref, "kernel.kc").get("size"), "sha256", referenceEntry(ref, "kernel.kc").get("sha256"))));
        kk.put("place", placeList());
        tree.put("kernelKit", kk);
        tree.put("files", files);
        return tree;
    }

    /** account.json of the PC's set (asoft / ASoftware, password asoft), as the old script derived it: PBKDF2 50000 x SHA-512, loginwindow's XOR form. */
    static Map<String, Object> REFERENCE_ACCOUNT() {
        return obj("format", 1L, "name", "asoft", "realname", "ASoftware", "guid", "10EECE6C-D44F-B2E1-491D-DD5410049153", "salt",
                "480fb0dc34bed4292f09bc5957ef112faf448599e314e0802fa280f74defabd1", "iterations", 50000L, "entropy",
                "bda65c9f37a225a9c01fc273d075cdaf4164c66dbd3afd7b2de35f47170ff262878f542d14fefc512a5f964e026c9e79a579a9537e94db39726a66cc3118b7a9b5ee9605c9310b6940e809f92df8951b1ed0ca185f0184a7e676f16075327e045cd64906f310636c47b68a2be1052233da05acadf4c143fa0619aabd4e677e8c",
                "kcpassword", "1cfa3d45a6bcddeaa3b91f7d");
    }

    static List<Object> list(Object... items) {
        List<Object> l = new ArrayList<>();
        for (Object o : items) {
            l.add(o);
        }
        return l;
    }

    static HostedSetupPlan plan(Map<String, Object> tree) throws IOException {
        return HostedSetupPlan.parse(HostedManifest.dumps(tree));
    }

    /** The measured pieces of the reference manifest, as the steps would give them for it: the seed, the kernel and the placed files. */
    static HostedManifest.Facts referenceFacts(Map<?, ?> ref, HostedSetupPlan plan) {
        HostedManifest.FileFact seed = null, kernel = null;
        Map<String, Object> seedInfo = new LinkedHashMap<>();
        List<HostedManifest.FileFact> placed = new ArrayList<>();
        for (Object o : (List<?>) ref.get("files")) {
            Map<?, ?> f = (Map<?, ?>) o;
            String role = MiniJson.str(f, "role"), path = MiniJson.str(f, "path");
            HostedManifest.FileFact fact = new HostedManifest.FileFact(path, (long) MiniJson.num(f, "size", -1), MiniJson.str(f, "sha256"));
            if ("data-seed".equals(role)) {
                seed = fact;
                boolean after = false;
                for (Map.Entry<?, ?> e : f.entrySet()) {
                    if (after) {
                        seedInfo.put(String.valueOf(e.getKey()), e.getValue());
                    }
                    after |= "role".equals(e.getKey());
                }
            } else if ("kernel".equals(role)) {
                kernel = fact;
            } else if (plan.kernelKit.placeFor(path) != null) {
                placed.add(fact);
            }
        }
        return new HostedManifest.Facts(seed, seedInfo, kernel, null, new ArrayList<>(), null, null, placed);
    }

    // -- bytes ----------------------------------------------------------------------------------------------------

    static byte[] digest(String algorithm, byte[] b) {
        try {
            return MessageDigest.getInstance(algorithm).digest(b);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        return HostedHashList.hex(b);
    }

    static byte[] random(long seed, int size) {
        byte[] b = new byte[size];
        new Random(seed).nextBytes(b);
        return b;
    }

    /** An image: noise, with NXSB at byte 32 as an APFS container has it. */
    static byte[] image(long seed, int size) {
        byte[] b = random(seed, size);
        System.arraycopy("NXSB".getBytes(StandardCharsets.US_ASCII), 0, b, 32, 4);
        return b;
    }

    private static void der(ByteArrayOutputStream o, int tag, byte[] content) {
        o.write(tag);
        if (content.length < 0x80) {
            o.write(content.length);
        } else {
            o.write(0x84);
            o.write(content.length >> 24);
            o.write(content.length >> 16);
            o.write(content.length >> 8);
            o.write(content.length);
        }
        o.write(content, 0, content.length);
    }

    /** An IM4P whose payload is @payload as it is (no compression: the real one is LZFSE, which a JVM has no decoder for). */
    static byte[] im4p(byte[] payload) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        der(body, 0x16, "IM4P".getBytes(StandardCharsets.US_ASCII));
        der(body, 0x16, "dtre".getBytes(StandardCharsets.US_ASCII));
        der(body, 0x16, "DeviceTree".getBytes(StandardCharsets.US_ASCII));
        der(body, 0x04, payload);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        der(out, 0x30, body.toByteArray());
        return out.toByteArray();
    }

    // -- a set of tiny files ----------------------------------------------------------------------------------------

    /**
     * The plan's files at small sizes, with real contents and pins: the zip of the IPSW (the members that are fetched), the three
     * images (written where the decrypt leaves them, so that no AEA container is needed), the device tree as an IM4P, the two kits as
     * tars and a kernel the job would make. Everything the plan pins is computed here from those bytes.
     */
    static final class Small {
        final File dir;
        final byte[] os = image(1, (2 << 20) + 300_017), systemos = image(2, (1 << 20) + 700_003), app = image(3, 1 << 20);
        final byte[] identity = random(4, 5000), deviceTree = im4p(identity);
        final byte[] kernelcache = random(5, 20_000);
        final Map<String, byte[]> trust = new LinkedHashMap<>();
        final HostedK2Fixture.Kit helper, kernelKit;
        final byte[] kernel;
        final File kernelFile;
        final byte[] seed = random(6, 10240 + 512 * 30);
        final File zip;
        final Map<String, Object> tree;
        HostedSetupPlan plan;

        Small(File dir) throws Exception {
            this(dir, 0);
        }

        /** @variant 1 and up: another kernel and another GPU add-on, as a later build's kit would have (an update has something to do). */
        Small(File dir, int variant) throws Exception {
            this.dir = dir;
            dir.mkdirs();
            trust.put("trust/static.trustcache", random(10, 3000));
            trust.put("trust/system.trustcache", random(11, 700));
            trust.put("trust/app.trustcache", random(12, 400));
            trust.put("trust/os.root_hash", random(13, 229));
            trust.put("trust/system.root_hash", random(14, 229));
            trust.put("trust/app.root_hash", random(15, 229));
            helper = new HostedK2Fixture.Kit(new File(dir, "helperwork"), HELPER_PATHS, new String[0]);
            kernelKit = new HostedK2Fixture.Kit(new File(dir, "kernelwork"), KERNEL_PATHS, new String[0]);
            if (variant > 0) {
                kernelKit.files.put("macos/kernel.kc.gpuaddon", random(100 + variant, 3000));
                kernelKit.pack(new File(dir, "kernelwork"));
            }
            kernelFile = HostedK2Fixture.kernel(new File(dir, "made/kernel.kc"), (9 << 20) + variant * 4096, BUILD);
            kernel = Files.readAllBytes(kernelFile.toPath());
            zip = new File(dir, "test_Restore.ipsw");
            tree = referenceTree();
            retarget();
            plan = plan(tree);
        }

        /** The member of the plan's tree with @role. */
        @SuppressWarnings("unchecked")
        private Map<String, Object> member(String role) {
            for (Object o : (List<Object>) ((Map<String, Object>) tree.get("source")).get("members")) {
                if (role.equals(((Map<String, Object>) o).get("role"))) {
                    return (Map<String, Object>) o;
                }
            }
            throw new IllegalArgumentException(role);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> file(String path) {
            for (Object o : (List<Object>) tree.get("files")) {
                if (path.equals(((Map<String, Object>) o).get("path"))) {
                    return (Map<String, Object>) o;
                }
            }
            throw new IllegalArgumentException(path);
        }

        private byte[] contentOf(String to) {
            switch (to) {
                case "os.img": return os;
                case "systemos.img": return systemos;
                case "app.img": return app;
                default: return trust.get(to);
            }
        }

        /** Writes the zip and rewrites the tree's pins for the bytes above. */
        @SuppressWarnings("unchecked")
        private void retarget() throws Exception {
            // the zip: the members that are fetched (the two AEA images are not: they are written decrypted)
            Map<String, byte[]> inZip = new LinkedHashMap<>();
            Map<String, Object> source = (Map<String, Object>) tree.get("source");
            for (Object o : (List<Object>) source.get("members")) {
                Map<String, Object> m = (Map<String, Object>) o;
                String role = (String) m.get("role"), to = (String) m.get("to");
                if (Boolean.TRUE.equals(m.get("aea"))) {
                    continue;
                }
                byte[] content = to != null ? contentOf(to) : "kernelcache".equals(role) ? kernelcache : "devicetree".equals(role) ? deviceTree
                        : ("plist " + role + "\n").getBytes(StandardCharsets.US_ASCII);
                inZip.put((String) m.get("name"), content);
            }
            try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip))) {
                for (Map.Entry<String, byte[]> e : inZip.entrySet()) {
                    ZipEntry ze = new ZipEntry(e.getKey());
                    ze.setMethod(ZipEntry.DEFLATED);
                    z.putNextEntry(ze);
                    z.write(e.getValue());
                    z.closeEntry();
                }
            }
            try (ZipFile zf = new ZipFile(zip)) {
                for (Object o : (List<Object>) source.get("members")) {
                    Map<String, Object> m = (Map<String, Object>) o;
                    byte[] content = inZip.get((String) m.get("name"));
                    if (content == null) {
                        continue;
                    }
                    ZipEntry ze = zf.getEntry((String) m.get("name"));
                    CRC32 crc = new CRC32();
                    crc.update(content);
                    m.put("bytes", (double) content.length);
                    m.put("method", 8.0);
                    m.put("zipBytes", (double) ze.getCompressedSize());
                    m.put("crc32", String.format("%08x", crc.getValue()));
                    m.remove("sha384");
                    m.remove("sha256");
                    if ("buildmanifest".equals(m.get("role")) || "restore".equals(m.get("role"))) {
                        m.put("sha256", hex(digest("SHA-256", content)));
                    } else {
                        m.put("sha384", hex(digest("SHA-384", content)));
                    }
                }
            }
            // the files of the set
            for (String img : new String[] {"os.img", "systemos.img", "app.img"}) {
                byte[] content = contentOf(img);
                File tmp = new File(dir, "pin-" + img);
                Files.write(tmp.toPath(), content);
                File lst = new File(dir, "pin-" + img + ".hashes");
                HostedHashList.write(tmp, lst, HostedSetupPlan.CHUNK, d -> { }, () -> false);
                Map<String, Object> f = file(img);
                f.put("size", (double) content.length);
                f.put("sha256", hex(digest("SHA-256", content)));
                f.put("hashes", obj("path", img + ".hashes", "size", lst.length(), "sha256", hex(digest("SHA-256", Files.readAllBytes(lst.toPath())))));
            }
            for (Map.Entry<String, byte[]> e : trust.entrySet()) {
                Map<String, Object> f = file(e.getKey());
                f.put("size", (double) e.getValue().length);
                f.put("sha256", hex(digest("SHA-256", e.getValue())));
            }
            Map<String, Object> id = file("identity.adt");
            id.put("size", (double) identity.length);
            id.put("sha256", hex(digest("SHA-256", identity)));
            // the manifest's own copy of the source, and the pins that depend on the fake kits and the made kernel
            ((Map<String, Object>) tree.get("source")).put("bytes", ((Map<String, Object>) tree.get("source")).get("bytes"));
            tree.put("kit", kitBlock(helper, "https://example.invalid/" + HELPER_KIT_NAME));
            Map<String, Object> kk = kitBlock(kernelKit, "https://example.invalid/" + KERNEL_KIT_NAME);
            kk.put("kernelcache", obj("member", "kernelcache.release.vma2", "decodedSha256", FAKE64));
            kk.put("result", obj("kernel", obj("size", (long) kernel.length, "sha256", hex(digest("SHA-256", kernel)))));
            kk.put("place", placeList());
            tree.put("kernelKit", kk);
        }

        private Map<String, Object> kitBlock(HostedK2Fixture.Kit kit, String url) {
            Map<String, Object> k = new LinkedHashMap<>();
            k.put("url", url);
            k.put("size", (double) kit.tarSize);
            k.put("sha256", kit.tarSha);
            List<Object> files = new ArrayList<>();
            for (Map.Entry<String, byte[]> e : kit.files.entrySet()) {
                files.add(obj("path", e.getKey(), "size", (long) e.getValue().length, "sha256", HostedK2Fixture.sha256(e.getValue())));
            }
            k.put("files", files);
            return k;
        }

        /** Re-reads the plan from the tree (after a test changed it). */
        HostedSetupPlan replan() throws IOException {
            plan = plan(tree);
            return plan;
        }

        /** The images where the decrypt leaves them (and nothing else). */
        void placeImages(File root) throws IOException {
            File image = HostedSetupCore.image(root);
            image.mkdirs();
            Files.write(new File(image, "os.img").toPath(), os);
            Files.write(new File(image, "systemos.img").toPath(), systemos);
        }

        HostedSetupCore.Env env(File root, HostedK2Fixture.Rec rec, java.util.function.Consumer<String> cleared) {
            HostedSetupCore.Env e = new HostedSetupCore.Env(root, plan, rec, () -> false, new IpswFetch[1], null, null, cleared, zip.getPath());
            return e;
        }
    }
}
