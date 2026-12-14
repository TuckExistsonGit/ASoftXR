package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** The files an old version's QEMU systems left, found and deleted by name (OldQemuInstall). A temporary folder stands for files/. */
public class OldQemuInstallTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final long MIB = 1L << 20;

    private File files() throws IOException {
        return tmp.newFolder("files");
    }

    private static File put(File files, String rel, long bytes) throws IOException {
        File f = new File(files, rel);
        f.getParentFile().mkdirs();
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.setLength(bytes);
        }
        return f;
    }

    private static List<String> names(OldQemuInstall.Found f, File files) {
        List<String> l = new ArrayList<>();
        for (File p : f.paths) {
            l.add(files.toPath().relativize(p.toPath()).toString().replace('\\', '/'));
        }
        return l;
    }

    @Test
    public void nothingOnAFreshApp() throws IOException {
        File files = files();
        put(files, "hosted27/image/os.img", 50 * MIB);
        put(files, "helper/Image.gz", 10 * MIB);
        put(files, "run/app.log", 1000);
        assertTrue(OldQemuInstall.findAll(files).isEmpty());
        assertNull(OldQemuInstall.find(new File(files, "missing"), OldQemuInstall.System.IOS26));
    }

    @Test
    public void crumbsAreNotAnInstall() throws IOException {
        File files = files();
        put(files, "setup/ios16/ipsw.done", 13);
        put(files, "ios26-user.thumb.jpg", 20_000);
        assertTrue(OldQemuInstall.findAll(files).isEmpty());
    }

    @Test
    public void ios16IsItsFolderItsPartsItsSetupAndItsUserDisk() throws IOException {
        File files = files();
        put(files, "ios16/disk.qcow2", 3 * MIB);
        put(files, "ios16/payload.bin", 2 * MIB);
        put(files, "ios16.part/x", MIB);
        put(files, "setup/ios16/ipsw", 4 * MIB);
        put(files, "ios16-user.qcow2", 2 * MIB);
        put(files, "ios16-user.thumb.jpg", 5000);
        put(files, "ios16-user.q1.leds", 1);
        // other systems' and the app's own files beside them
        put(files, "ios26-user.qcow2", 99);
        put(files, "hosted16/os.img", 5 * MIB);
        put(files, "helper/Image.gz", 5 * MIB);
        OldQemuInstall.Found f = OldQemuInstall.find(files, OldQemuInstall.System.IOS16);
        assertNotNull(f);
        List<String> n = names(f, files);
        assertTrue(n.toString(), n.contains("ios16"));
        assertTrue(n.contains("ios16.part"));
        assertTrue(n.contains("setup/ios16"));
        assertTrue(n.contains("ios16-user.qcow2"));
        assertTrue(n.contains("ios16-user.thumb.jpg"));
        assertTrue(n.contains("ios16-user.q1.leds"));
        assertFalse(n.contains("ios26-user.qcow2"));
        assertFalse(n.contains("hosted16"));
        assertFalse(n.contains("helper"));
        assertTrue(f.bytes >= 12 * MIB);
        // only iOS 16 is there
        assertEquals(1, OldQemuInstall.findAll(files).size());
    }

    @Test
    public void ios26AndWatchShareTheSetupFolderAndItGoesWithTheSecond() throws IOException {
        File files = files();
        put(files, "ios26/root26s-aod.qcow2", 8 * MIB);
        put(files, "ios26-user.qcow2", 3 * MIB);
        put(files, "ios26-2x-user.qcow2", 2 * MIB);
        put(files, "dtree-root26v-smp4-19m2-aod", 4000);
        put(files, "helper-jobs/ios26-screen/user.qcow2", MIB);
        put(files, "setup/a26/iphone/ipsw", 6 * MIB);
        put(files, "setup/a26/root26r.qcow2", 5 * MIB);
        put(files, "setup/a26/cloudos/kernel", 4 * MIB);
        put(files, "setup/a26/phone/logs/ios26-rootfs.txt", 100);
        put(files, "setup/a26/phone/logs/watch-prep.txt", 100);
        put(files, "watchos/rootw-phone.qcow2", 7 * MIB);
        put(files, "watch-user.qcow2", 2 * MIB);
        put(files, "dtree-w-3g-19m2", 3000);
        put(files, "setup/a26/watchos/ipsw", 3 * MIB);
        List<OldQemuInstall.Found> all = OldQemuInstall.findAll(files);
        assertEquals(2, all.size());
        assertEquals(OldQemuInstall.System.IOS26, all.get(0).system);
        assertEquals(OldQemuInstall.System.WATCHOS, all.get(1).system);
        // the watch stays, so iOS 26 leaves the shared cloudOS files alone
        OldQemuInstall.Found i26 = all.get(0);
        List<String> n = names(i26, files);
        assertFalse(n.contains("setup/a26"));
        assertTrue(n.contains("ios26"));
        assertTrue(n.contains("setup/a26/iphone"));
        assertTrue(n.contains("setup/a26/root26r.qcow2"));
        assertTrue(n.contains("setup/a26/phone/logs/ios26-rootfs.txt"));
        assertFalse(n.contains("setup/a26/phone/logs/watch-prep.txt"));
        assertTrue(n.contains("ios26-2x-user.qcow2"));
        assertTrue(n.contains("dtree-root26v-smp4-19m2-aod"));
        assertTrue(n.contains("helper-jobs/ios26-screen"));
        assertFalse(n.contains("watchos"));

        OldQemuInstall.Result r = OldQemuInstall.delete(files, OldQemuInstall.System.IOS26);
        assertTrue(r.reason(), r.ok());
        assertTrue(r.freedBytes >= 25 * MIB);
        assertFalse(new File(files, "ios26").exists());
        assertFalse(new File(files, "ios26-user.qcow2").exists());
        assertFalse(new File(files, "setup/a26/iphone").exists());
        assertTrue(new File(files, "setup/a26/cloudos/kernel").isFile());
        assertTrue(new File(files, "setup/a26/watchos/ipsw").isFile());
        assertTrue(new File(files, "watchos/rootw-phone.qcow2").isFile());
        assertTrue(new File(files, "watch-user.qcow2").isFile());
        assertNull(OldQemuInstall.find(files, OldQemuInstall.System.IOS26));

        // now the watch is the last of the two: the setup folder goes with it
        OldQemuInstall.Found w = OldQemuInstall.find(files, OldQemuInstall.System.WATCHOS);
        assertNotNull(w);
        assertTrue(names(w, files).contains("setup/a26"));
        OldQemuInstall.Result r2 = OldQemuInstall.delete(files, OldQemuInstall.System.WATCHOS);
        assertTrue(r2.reason(), r2.ok());
        assertFalse(new File(files, "setup").exists());
        assertFalse(new File(files, "watchos").exists());
        assertFalse(new File(files, "watch-user.qcow2").exists());
        assertTrue(OldQemuInstall.findAll(files).isEmpty());
        assertTrue(files.isDirectory());
    }

    @Test
    public void aDeleteTouchesNothingButItsOwnNames() throws IOException {
        File files = files();
        put(files, "ios16/disk.qcow2", 3 * MIB);
        put(files, "ios16-user.qcow2", 2 * MIB);
        // look-alikes and the hosted route's and the helper's files
        put(files, "ios16-userdata/x", 5 * MIB);
        put(files, "ios160/x", 5 * MIB);
        put(files, "my-ios16/x", 5 * MIB);
        put(files, "hosted16/os.img", 5 * MIB);
        put(files, "hosted27/image/os.img", 5 * MIB);
        put(files, "hostedwatch/os.img", 5 * MIB);
        put(files, "helper/Image.gz", 5 * MIB);
        put(files, "lib/libz.so.1", 5 * MIB);
        put(files, "run/app.log", 5 * MIB);
        put(files, "setup/hosted27/inputs/ipsw", 5 * MIB);
        put(files, "setup/ios16/ipsw", 5 * MIB);
        OldQemuInstall.Result r = OldQemuInstall.delete(files, OldQemuInstall.System.IOS16);
        assertTrue(r.reason(), r.ok());
        for (String keep : new String[] {"ios16-userdata/x", "ios160/x", "my-ios16/x", "hosted16/os.img", "hosted27/image/os.img",
                "hostedwatch/os.img", "helper/Image.gz", "lib/libz.so.1", "run/app.log", "setup/hosted27/inputs/ipsw"}) {
            assertTrue(keep, new File(files, keep).isFile());
        }
        assertFalse(new File(files, "ios16").exists());
        assertFalse(new File(files, "setup/ios16").exists());
        // setup/ stays: another's is in it
        assertTrue(new File(files, "setup").isDirectory());
        // a second delete finds nothing and does nothing
        assertTrue(OldQemuInstall.delete(files, OldQemuInstall.System.IOS16).ok());
    }

    @Test
    public void aPathOutsideTheAppsFilesIsRefused() throws IOException {
        File files = files();
        File outside = tmp.newFolder("outside");
        File secret = put(outside, "keep.txt", 10);
        File root = files.getCanonicalFile();
        assertTrue(OldQemuInstall.within(root, new File(files, "ios16")));
        assertTrue(OldQemuInstall.within(root, new File(files, "setup/ios16")));
        assertFalse(OldQemuInstall.within(root, secret));
        assertFalse(OldQemuInstall.within(root, new File(files, "../outside/keep.txt")));
        assertFalse(OldQemuInstall.within(root, new File(files, "..")));
        assertFalse(OldQemuInstall.within(root, root));
        assertTrue(secret.isFile());
    }

    @Test
    public void aLinkOutIsRemovedAsALinkAndNeverFollowed() throws IOException {
        File files = files();
        File outside = tmp.newFolder("outside");
        File secret = put(outside, "keep.txt", 3 * MIB);
        put(files, "ios16/disk.qcow2", 2 * MIB);
        try {
            Files.createSymbolicLink(new File(files, "ios16-user.qcow2").toPath(), secret.toPath());
            Files.createSymbolicLink(new File(files, "ios16.part").toPath(), outside.toPath());
        } catch (UnsupportedOperationException | IOException | SecurityException e) {
            Assume.assumeNoException("this machine cannot make symbolic links", e);
        }
        OldQemuInstall.Result r = OldQemuInstall.delete(files, OldQemuInstall.System.IOS16);
        assertTrue(r.reason(), r.ok());
        assertTrue(secret.isFile());
        assertEquals(3 * MIB, secret.length());
        assertFalse(Files.isSymbolicLink(new File(files, "ios16.part").toPath()));
        assertFalse(Files.isSymbolicLink(new File(files, "ios16-user.qcow2").toPath()));
        assertFalse(new File(files, "ios16").exists());
    }

    @Test
    public void aFailureIsSaidWithItsReason() {
        List<String> why = new ArrayList<>();
        why.add("a: busy");
        why.add("b: busy");
        why.add("c: read-only");
        why.add("d: x");
        OldQemuInstall.Result r = new OldQemuInstall.Result(0, why);
        assertFalse(r.ok());
        assertEquals("a: busy\nb: busy\nc: read-only\n and 1 more", r.reason());
        assertTrue(new OldQemuInstall.Result(5, new ArrayList<>()).ok());
    }

    @Test
    public void hardLinksCountOnlyWhenEveryLinkGoes() throws IOException {
        File files = files();
        File a = put(files, "a", MIB), b = put(files, "b", MIB);
        OldQemuInstall.Sizer linked = f -> {
            OldQemuInstall.Stat s = OldQemuInstall.plain(f);
            // a and b are two names of one file with two links
            return s == null || s.dir ? s : new OldQemuInstall.Stat("one", 2, s.bytes, false);
        };
        List<File> both = new ArrayList<>();
        both.add(a);
        both.add(b);
        assertEquals(MIB, OldQemuInstall.size(both, linked));
        List<File> one = new ArrayList<>();
        one.add(a);
        assertEquals(0, OldQemuInstall.size(one, linked));
        assertEquals(2 * MIB, OldQemuInstall.size(both));
    }

    /** The hosted systems' folders (HostedRun.root: files/<id>, their work under it) are never an old install's, in any case. */
    @Test
    public void theHostedSystemsFoldersAreNeverOldInstalls() throws IOException {
        File files = files();
        for (HostedSystem s : HostedSystem.EVERY) {
            put(files, s.id + "/image/os.img", 20 * MIB);
            put(files, s.id + "/setup/ipsw/x", 20 * MIB);
            put(files, s.id + "/data.img", 20 * MIB);
            put(files, s.id + "-user.qcow2", 20 * MIB);
        }
        assertTrue(OldQemuInstall.findAll(files).isEmpty());
        for (OldQemuInstall.System old : OldQemuInstall.System.values()) {
            for (File p : OldQemuInstall.pathsOf(files, old)) {
                for (HostedSystem s : HostedSystem.EVERY) {
                    assertFalse(p.getPath(), p.getName().startsWith(s.id));
                }
            }
        }
        // and what a delete of each old system leaves alone
        for (OldQemuInstall.System old : OldQemuInstall.System.values()) {
            assertTrue(OldQemuInstall.delete(files, old).ok());
        }
        for (HostedSystem s : HostedSystem.EVERY) {
            assertTrue(s.id, new File(files, s.id + "/image/os.img").isFile());
        }
    }
}