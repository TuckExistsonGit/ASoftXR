package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;

import org.junit.Test;

/** The macOS seed job's arguments for the native tool (HostedSeedJob.macToolArgs) and the pins the proofs used. */
public class HostedSeedNativeTest {
    private static String value(List<String> args, String key) {
        int i = args.indexOf(key);
        assertTrue(key + " is not an argument: " + args, i >= 0 && i + 1 < args.size());
        return args.get(i + 1);
    }

    @Test
    public void theToolGetsTheMacPinsAndPaths() throws Exception {
        HostedSetupPlan mac = HostedSetupPlan.load(new File(HostedK2Fixture.PINS.getParentFile(), "hostedmac.json"));
        List<String> a = HostedSeedJob.macToolArgs(mac, new File("os.img"), new File("account.json"), new File("seedwork"));
        assertEquals("seed-mac", a.get(0));
        assertEquals("hostedmac", value(a, "--tag"));
        assertEquals("26B131", value(a, "--build"));
        assertEquals("27.2.1", value(a, "--version"));
        assertEquals("1791936000", value(a, "--epoch"));
        assertEquals("19289", value(a, "--entries"));
        assertEquals("69ac5b88409d19c6c5526cc30517406410a267a96ffdeb099205b4ae778e4b80", value(a, "--plain-sha"));
        assertEquals("os.img", value(a, "--os"));
        assertEquals("account.json", value(a, "--account"));
        assertEquals("seedwork", value(a, "--work"));
    }

    @Test
    public void everyArgumentIsOneTheNativeJobDeclares() throws Exception {
        String rs = new String(java.nio.file.Files.readAllBytes(new File("../tools/setup-native/src/seedmac.rs").toPath()), "UTF-8");
        for (String k : new String[] {"tag", "build", "version", "epoch", "entries", "plain_sha", "os", "account", "work"}) {
            assertTrue(k, rs.contains("pub " + k + ": "));
        }
    }

    @Test
    public void theIos27HookJobGetsTheScriptsPlaceholders() throws Exception {
        HostedSetupPlan p = HostedSetupPlan.load(HostedK2Fixture.PINS);
        List<String> a = HostedSeedJob.hookToolArgs(p, new File("os.img"), new File("kit"), new File("seedwork"));
        assertEquals("seed-hook", a.get(0));
        assertEquals("hosted27", value(a, "--tag"));
        assertEquals("24A446", value(a, "--build"));
        assertEquals("27.0.1", value(a, "--version"));
        assertEquals("1790621655", value(a, "--epoch"));
        assertEquals("20798", value(a, "--entries"));
        assertEquals("3", value(a, "--scale"));
        assertTrue(a.toString(), a.contains("--roottweak-args=--no-awake"));
        assertEquals("ASoftware iPhone", value(a, "--device-name"));
        assertEquals("ASoftware-iPhone", value(a, "--host-name"));
        assertEquals(HostedSeedJob.HOOK_OVERLAY.length, java.util.Collections.frequency(a, "--overlay-file"));
    }

    @Test
    public void everyHookArgumentIsOneTheNativeJobDeclares() throws Exception {
        String rs = new String(java.nio.file.Files.readAllBytes(new File("../tools/setup-native/src/seedhook.rs").toPath()), "UTF-8");
        for (String k : new String[] {"tag", "build", "version", "epoch", "entries", "os", "work", "kit", "scale", "roottweak_args", "commit", "device_name",
                "host_name", "overlay_files"}) {
            assertTrue(k, rs.contains("pub " + k + ": "));
        }
    }
}
