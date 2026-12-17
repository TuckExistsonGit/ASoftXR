package com.asoft.ios;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Test;

/** PhoneSetupHosted.membersLeft: whether the fetch step would go to the network (the Wi-Fi-only wait asks it). */
public class SetupMembersLeftTest {
    private final List<File> roots = new ArrayList<>();

    /** A new temporary root, deleted (sparse files and all) after the test. */
    private File newRoot() throws IOException {
        File root = Files.createTempDirectory("members").toFile();
        roots.add(root);
        return root;
    }

    @After
    public void deleteRoots() {
        for (File r : roots) {
            deleteTree(r);
        }
        roots.clear();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteTree(k);
            }
        }
        f.delete();
    }

    private static HostedSetupPlan plan(String file) throws IOException {
        return HostedSetupPlan.parse(new String(Files.readAllBytes(new File("../setup/" + file).toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n"));
    }

    /** A sparse file of @size bytes (the images are gigabytes; the check reads sizes only). */
    private static void sparse(File f, long size) throws IOException {
        f.getParentFile().mkdirs();
        try (SeekableByteChannel c = Files.newByteChannel(f.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, StandardOpenOption.SPARSE)) {
            if (size > 0) {
                c.position(size - 1);
                c.write(ByteBuffer.wrap(new byte[1]));
            }
        }
    }

    private static void inPlace(File root, HostedSetupPlan plan, HostedSetupPlan.Member m) throws IOException {
        if (m.converted()) {
            sparse(new File(HostedSetupCore.image(root), m.to), plan.file(m.to).size);
        } else {
            sparse(m.to != null ? new File(HostedSetupCore.image(root), m.to) : new File(HostedSetupCore.inputs(root), m.leaf()), m.bytes);
        }
    }

    @Test
    public void nothingThereMeansADownloadIsLeft() throws IOException {
        File root = newRoot();
        for (String p : new String[] {"hosted-watch.json", "hosted16.json"}) {
            assertTrue(PhoneSetupHosted.membersLeft(root, plan(p)));
        }
    }

    @Test
    public void everyMemberInPlaceMeansNoneIsLeft() throws IOException {
        for (String p : new String[] {"hosted-watch.json", "hosted16.json"}) {
            HostedSetupPlan plan = plan(p);
            File root = newRoot();
            try {
                for (HostedSetupPlan.Member m : plan.members) {
                    inPlace(root, plan, m);
                }
            } catch (IOException | UnsupportedOperationException e) {
                assumeNoException(e);
            }
            assertFalse(p, PhoneSetupHosted.membersLeft(root, plan));
        }
    }

    @Test
    public void aMemberDownloadedAndCheckedCountsWithItsOkMarkerAlone() throws IOException {
        HostedSetupPlan plan = plan("hosted-watch.json");
        File root = newRoot();
        HostedSetupPlan.Member last = plan.members.get(plan.members.size() - 1);
        try {
            for (HostedSetupPlan.Member m : plan.members) {
                if (m != last) {
                    inPlace(root, plan, m);
                }
            }
            File got = new File(HostedSetupCore.ipsw(root), last.leaf());
            sparse(got, last.bytes);
            // the file without its marker is not a checked download
            assertTrue(PhoneSetupHosted.membersLeft(root, plan));
            assertTrue(new File(got.getPath() + ".ok").createNewFile());
        } catch (IOException | UnsupportedOperationException e) {
            assumeNoException(e);
        }
        assertFalse(PhoneSetupHosted.membersLeft(root, plan));
        // a file of another size is a part of one
        new File(HostedSetupCore.ipsw(root), last.leaf()).delete();
        try {
            sparse(new File(HostedSetupCore.ipsw(root), last.leaf()), Math.max(1, last.bytes - 1));
        } catch (IOException | UnsupportedOperationException e) {
            assumeNoException(e);
        }
        assertTrue(PhoneSetupHosted.membersLeft(root, plan));
    }
}
