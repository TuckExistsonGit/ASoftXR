package com.asoft.ios;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** Frame pacing and the lock to the panel's refresh (HostedPacing): both off by default, and only passed to an engine that knows them. */
public class HostedPacingTest {
    @Test
    public void bothSwitchesAreOffByDefaultAndGiveTheEngineNothing() {
        assertEquals(0, HostedPacing.clamp(0));
        assertTrue(HostedPacing.sets(0, false, true, true).isEmpty());
        assertEquals("Frame pacing: Off…", HostedPacing.pacingMenu(0));
        assertEquals("Lock to the panel's refresh: Off…", HostedPacing.lockMenu(false));
        assertEquals("frame pacing: off, lock to the panel's refresh: off", HostedPacing.note(0, false, true, true));
    }

    @Test
    public void thePacingModesAreOneAndTwo() {
        assertEquals(Arrays.asList("asoft-pacing=1"), HostedPacing.sets(1, false, true, true));
        assertEquals(Arrays.asList("asoft-pacing=2"), HostedPacing.sets(2, false, true, true));
        // anything else is off
        assertEquals(0, HostedPacing.clamp(3));
        assertEquals(0, HostedPacing.clamp(-1));
        assertTrue(HostedPacing.sets(7, false, true, true).isEmpty());
        assertEquals("Frame pacing: 2…", HostedPacing.pacingMenu(2));
        assertEquals(HostedPacing.MODES.length, HostedPacing.pacingChoices().length);
        assertArrayEquals(new int[] {0, 1, 2}, HostedPacing.MODES);
    }

    @Test
    public void theLockIsOneSetting() {
        assertEquals(Arrays.asList("asoft-vsync-lock=1"), HostedPacing.sets(0, true, true, true));
        assertEquals(Arrays.asList("asoft-pacing=1", "asoft-vsync-lock=1"), HostedPacing.sets(1, true, true, true));
        assertEquals("Lock to the panel's refresh: On…", HostedPacing.lockMenu(true));
    }

    @Test
    public void anEngineThatDoesNotKnowASettingIsNotGivenIt() {
        assertTrue(HostedPacing.sets(2, true, false, false).isEmpty());
        assertEquals(Arrays.asList("asoft-vsync-lock=1"), HostedPacing.sets(2, true, false, true));
        assertEquals(Arrays.asList("asoft-pacing=2"), HostedPacing.sets(2, true, true, false));
        assertTrue(HostedPacing.note(2, true, false, false), HostedPacing.note(2, true, false, false).contains("not passed"));
        assertFalse(HostedPacing.note(2, true, true, true).contains("not passed"));
    }

    @Test
    public void theSettingsPassTheEnginesCommandLineCheck() {
        List<String> cmd = HostedRun.command("/x/libxnuhost.so", new File("/i"), new File("/d"), new File("/s"), 4096,
                HostedPacing.sets(2, true, true, true));
        assertTrue(cmd.contains("asoft-pacing=2"));
        assertTrue(cmd.contains("asoft-vsync-lock=1"));
    }

    @Test
    public void runtimeJsonSaysWhichSettingsTheEngineKnows() {
        String none = "{\"engine\":{\"file\":\"libxnuhost.so\"}}";
        assertFalse(HostedRun.engineKnows(none, HostedPacing.KEY_PACING));
        assertFalse(HostedRun.engineKnows("not json", HostedPacing.KEY_PACING));
        String some = "{\"engine\":{\"settings\":[\"depac\",\"asoft-pacing\"]}}";
        assertTrue(HostedRun.engineKnows(some, HostedPacing.KEY_PACING));
        assertFalse(HostedRun.engineKnows(some, HostedPacing.KEY_LOCK));
        assertTrue(HostedRun.engineKnows(some, "depac"));
    }

    @Test
    public void theChoiceIsToldWithWhenItTakesEffect() {
        assertEquals("Frame pacing: 1.", HostedPacing.chosen("Frame pacing", "1", false));
        assertEquals("Frame pacing: 1 from its next start.", HostedPacing.chosen("Frame pacing", "1", true));
    }

    @Test
    public void theRepositoryRuntimeJsonNamesOnlySettingsThisAppKnows() throws IOException {
        File f = new File("src/main/assets/hosted/runtime.json");
        if (!f.isFile()) {
            f = new File("app/src/main/assets/hosted/runtime.json");
        }
        String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        Object root = MiniJson.parse(json);
        Object engine = ((java.util.Map<?, ?>) root).get("engine");
        Object l = ((java.util.Map<?, ?>) engine).get("settings");
        List<String> allowed = new ArrayList<>(Arrays.asList("depac", "depac-map", "kgsl-import", HostedRun.KEY_GPU, HostedRun.KEY_ASOFT_GPU,
                HostedRun.KEY_ASOFT_GPU_LIB, HostedPacing.KEY_PACING, HostedPacing.KEY_LOCK, HostedCacheFile.KEY, HostedCacheFile.KEY_TABLE, HostedCameraWire.KEY));
        if (l instanceof List) {
            for (Object o : (List<?>) l) {
                assertTrue(String.valueOf(o), allowed.contains(MiniJson.str(o)));
            }
        }
    }

    @Test
    public void thePinnedEngineListsEverySettingTheAppPasses() throws IOException {
        File f = new File("src/main/assets/hosted/runtime.json");
        if (!f.isFile()) {
            f = new File("app/src/main/assets/hosted/runtime.json");
        }
        String json = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        for (String key : new String[] {"depac", "depac-map", HostedRun.KEY_GPU, HostedRun.KEY_ASOFT_GPU, HostedRun.KEY_ASOFT_GPU_LIB, HostedCameraWire.KEY,
                HostedPacing.KEY_PACING, HostedPacing.KEY_LOCK, HostedCacheFile.KEY, HostedCacheFile.KEY_TABLE}) {
            assertTrue(key, HostedRun.engineKnows(json, key));
        }
    }
}