package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class HomeGroupsTest {
    private static final HomeGroups ALL = new HomeGroups(Arrays.asList(HomeSystem.Device.IPHONE, HomeSystem.Device.MAC, HomeSystem.Device.WATCH,
            HomeSystem.Device.IPHONE_NOTCH, HomeSystem.Device.IPHONE_HOME, HomeSystem.Device.DUO, HomeSystem.Device.VISION));

    @Test
    public void theThreeIphonesAreOneDeviceAndTheDuoIsItsOwn() {
        assertEquals(5, ALL.size());
        assertEquals(Arrays.asList(0, 3, 4), ALL.of.get(0));
        assertEquals(Collections.singletonList(5), ALL.of.get(3));
        assertEquals(3, ALL.versions(0));
        assertEquals(1, ALL.versions(1));
    }

    @Test
    public void everySystemIsFoundAgainByItsDeviceAndVersion() {
        for (int i = 0; i < 7; i++) {
            assertEquals(i, ALL.system(ALL.group(i), ALL.rank(i)));
        }
        assertEquals(2, ALL.rank(4));
        assertEquals(4, ALL.group(6));
    }

    @Test
    public void oneIphoneOrNothingHasNoVersions() {
        assertEquals(1, new HomeGroups(Collections.singletonList(HomeSystem.Device.IPHONE)).versions(0));
        assertEquals(0, new HomeGroups(Collections.emptyList()).size());
    }

    @Test
    public void aDeviceOpensOnTheVersionLookedAtLastElseTheNewestSetUp() {
        java.util.List<String> n = Arrays.asList("iOS 27", "iOS 16", "iOS 7");
        assertEquals(2, HomeGroups.start(n, Arrays.asList(true, true, false), "iOS 7"));
        assertEquals(1, HomeGroups.start(n, Arrays.asList(false, true, true), null));
        assertEquals(1, HomeGroups.start(n, Arrays.asList(false, true, true), "iOS 26"));
        assertEquals(0, HomeGroups.start(n, Arrays.asList(false, false, false), null));
    }

    @Test
    public void theListBesideTheDeviceSaysTheNumber() {
        assertEquals("27", HomeGroups.version("iOS 27"));
        assertEquals("macOS", HomeGroups.version("macOS"));
    }

    @Test
    public void theNextVersionShowsUnderTheDeviceAtEveryStageHeight() {
        for (float h : new float[] {440f, 600f, 1050f}) {
            StageGeometry.Box b = StageGeometry.boxes(new float[] {0.5f}, new boolean[] {true}, 1080f, h)[0];
            float step = StageGeometry.versionStep(b.h, 10f);
            StageGeometry.Pose p = StageGeometry.versionPose(1, 0f, step);
            float top = h / 2 + p.dx - b.h * p.scale / 2;
            assertTrue(p.visible && p.alpha < 0.8f);
            assertEquals(b.y + b.h + 10f, top, 0.5f);
            assertTrue("shows " + (h - top), h - top > 0.05f * h);
            assertFalse(StageGeometry.versionPose(2, 0f, step).visible);
            assertEquals(0f, StageGeometry.versionPose(1, 1f, step).dx, 0.001f);
        }
    }
}
