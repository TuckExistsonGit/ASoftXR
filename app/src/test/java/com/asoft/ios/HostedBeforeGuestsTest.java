package com.asoft.ios;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/**
 * What iOS 27's and macOS's hosted runs were before watchOS and iOS 16 became the third and fourth system: xnuhost's argument
 * list for each, the folder and preference names, the fixed RAM, the notification channel and the words keyed per system. Written
 * against the code of the 0.2.0 base (b198630) and kept as it is: a later commit that changes any of these fails here.
 */
public class HostedBeforeGuestsTest {
    private static List<String> expected(String ram) {
        return Arrays.asList("/lib/libxnuhost.so", "--session-abi", "1", "--mode", "overlay", "--image", new File("/f/image").getPath(),
                "--data", new File("/f/run/data").getPath(), "--session", new File("/f/run/session").getPath(), "--ram", ram,
                "--display", "shm", "--no-input", "--set", "input-socket=1", "--set", "wifi=user",
                "--set", "boot-args-add=oneios-actuator=0");
    }

    private static List<String> expectedWith(String ram, String... sets) {
        java.util.ArrayList<String> l = new java.util.ArrayList<>(expected(ram));
        for (String s : sets) {
            l.add("--set");
            l.add(s);
        }
        return l;
    }

    @Test
    public void iosArgumentList() {
        assertEquals(expected("4096M"), HostedRun.command("/lib/libxnuhost.so", new File("/f/image"), new File("/f/run/data"),
                new File("/f/run/session"), 4096, Collections.<String>emptyList()));
        assertEquals(expectedWith("6144M", "render=fast", "wifi-dns=8.8.8.8"), HostedRun.command("/lib/libxnuhost.so", new File("/f/image"),
                new File("/f/run/data"), new File("/f/run/session"), 6144, Arrays.asList("render=fast", "wifi-dns=8.8.8.8")));
    }

    @Test
    public void ios27ArgumentListWithItsBootWords() {
        // iOS 27's own start: the guest's boot words, and asoft-warm=0 beside the Actuator word (the add-on's read-ahead)
        assertEquals(expectedWithAdd("4096M", "boot-args-add=oneios-actuator=0 asoft-warm=0 asoft_tz=Europe/Istanbul asoft_region=TR asoft_clock=24"),
                HostedRun.command("/lib/libxnuhost.so", new File("/f/image"), new File("/f/run/data"), new File("/f/run/session"), 4096,
                        Collections.<String>emptyList(), "asoft_tz=Europe/Istanbul asoft_region=TR asoft_clock=24"));
    }

    private static List<String> expectedWithAdd(String ram, String add) {
        java.util.ArrayList<String> l = new java.util.ArrayList<>(expected(ram));
        l.set(l.size() - 1, add);
        return l;
    }

    @Test
    public void macArgumentList() {
        // macOS: the same function with its fixed RAM and its sets (keyboard, mouse; the set's own xnuhost.conf does the rest)
        assertEquals(4096, HostedPrefs.clampRam(HostedSystem.MACOS.ramMiB));
        assertEquals(expectedWith("4096M", "render=fast", "keyboard=1", "mouse=1"), HostedRun.command("/lib/libxnuhost.so",
                new File("/f/image"), new File("/f/run/data"), new File("/f/run/session"), HostedSystem.MACOS.ramMiB,
                Arrays.asList("render=fast", "keyboard=1", "mouse=1")));
    }

    @Test
    public void foldersPrefsAndNames() {
        assertEquals("hosted27", HostedSystem.IOS27.id);
        assertEquals("hosted27", HostedSystem.IOS27.prefs);
        assertEquals(4096, HostedSystem.IOS27.ramMiB);
        assertEquals("iOS 27", HostedSystem.IOS27.name);
        assertEquals("iPhone", HostedSystem.IOS27.device);
        assertEquals("about 250", HostedSystem.IOS27.taskProcesses);
        assertEquals("hosted", HostedSystem.IOS27.channelId());
        assertEquals("image_stamp", HostedSystem.IOS27.keyed("image_stamp"));
        assertEquals("hostedmac", HostedSystem.MACOS.id);
        assertEquals("hostedmac", HostedSystem.MACOS.prefs);
        assertEquals(4096, HostedSystem.MACOS.ramMiB);
        assertEquals("macOS", HostedSystem.MACOS.name);
        assertEquals("Mac", HostedSystem.MACOS.device);
        assertEquals("about 500", HostedSystem.MACOS.taskProcesses);
        assertEquals("hosted_hostedmac", HostedSystem.MACOS.channelId());
        assertEquals("image_stamp_hostedmac", HostedSystem.MACOS.keyed("image_stamp"));
        assertEquals(new File("/files/hosted27"), new File("/files", HostedSystem.IOS27.id));
    }

    @Test
    public void ownCommandLines() {
        String ios = String.join("\0", expected("4096M"));
        assertEquals(true, HostedRun.ownCmdline(ios));
        assertEquals(false, HostedRun.ownCmdline("/lib/other.so\0--session-abi\0" + "1\0--mode\0overlay"));
    }

    @Test
    public void imageRolesOfTheTwoSystems() {
        assertEquals(Arrays.asList("os", "systemos", "app", "kernel", "data-seed"), Arrays.asList(HostedImage.REQUIRED_ROLES));
    }
}
