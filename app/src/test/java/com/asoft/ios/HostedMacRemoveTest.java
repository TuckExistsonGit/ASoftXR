package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class HostedMacRemoveTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void textWithDataNamesTheSizeAndTheLoss() {
        String t = HostedMacRemove.text("14 GB", 3_000_000_000L, "");
        assertTrue(t.contains("(14 GB)"));
        assertTrue(t.contains(HostedData.size(3_000_000_000L) + " of data"));
        assertTrue(t.contains("cannot be undone"));
        assertTrue(t.contains("about 14 GB to download"));
        assertFalse(t.contains("iPhone"));
        assertFalse(t.contains("iOS"));
        assertFalse(t.contains("SpringBoard"));
    }

    @Test
    public void textWithoutDataSaysThereIsNone() {
        String t = HostedMacRemove.text("2 GB", 0, "");
        assertTrue(t.contains("There is no Mac data on it."));
        assertFalse(t.contains("cannot be undone"));
        assertFalse(t.contains("iOS"));
    }

    @Test
    public void anUnknownSizeLeavesNoParenthesis() {
        for (long data : new long[] {0, 5_000_000_000L}) {
            String t = HostedMacRemove.text(null, data, "");
            assertFalse(t.contains("()"));
            assertFalse(t.contains("null"));
            assertTrue(t.startsWith("Everything of macOS on this phone goes:"));
        }
    }

    @Test
    public void theExtraComesAfterABlankLine() {
        String t = HostedMacRemove.text("1 GB", 0, "Note.");
        assertTrue(t.endsWith("\n\nNote."));
        assertFalse(HostedMacRemove.text("1 GB", 0, "").endsWith("\n"));
    }

    @Test
    public void doneSaysWhatHappened() {
        assertEquals("macOS was removed from this phone.", HostedMacRemove.done(-1, 0));
        assertEquals("macOS was removed from this phone (" + HostedData.size(5_000_000L) + " freed).", HostedMacRemove.done(5_000_000L, 0));
        assertEquals("Not everything could be removed: 1 file is still in macOS's folder.", HostedMacRemove.done(10, 1));
        assertEquals("Not everything could be removed: 3 files are still in macOS's folder.", HostedMacRemove.done(10, 3));
    }

    @Test
    public void deleteAllRemovesATree() throws Exception {
        File root = tmp.newFolder("mac");
        File deep = new File(root, "a/b/c");
        assertTrue(deep.mkdirs());
        Files.write(new File(deep, "f.bin").toPath(), new byte[] {1, 2, 3});
        Files.write(new File(root, "top.txt").toPath(), new byte[] {4});
        assertEquals(0, HostedMacRemove.deleteAll(root));
        assertFalse(root.exists());
    }

    @Test
    public void deleteAllOfAMissingFileIsZero() {
        assertEquals(0, HostedMacRemove.deleteAll(new File(tmp.getRoot(), "nothing")));
    }

    @Test
    public void deleteAllDoesNotFollowALink() throws Exception {
        File outside = tmp.newFolder("outside");
        File keep = new File(outside, "keep.txt");
        Files.write(keep.toPath(), new byte[] {9});
        File root = tmp.newFolder("mac2");
        Path link = new File(root, "link").toPath();
        try {
            Files.createSymbolicLink(link, outside.toPath());
        } catch (Exception | Error e) {
            Assume.assumeNoException(e);
        }
        assertEquals(0, HostedMacRemove.deleteAll(root));
        assertFalse(root.exists());
        assertTrue(outside.isDirectory());
        assertTrue(keep.isFile());
    }
}
