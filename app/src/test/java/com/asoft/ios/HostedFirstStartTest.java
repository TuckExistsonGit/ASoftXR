package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The first-start note: shown while Metal will be used and no Metal start has made the shader cache. */
public class HostedFirstStartTest {
    @Test
    public void showsOnlyForMetalWithoutCache() {
        assertTrue(HostedFirstStart.show(true, false));
        assertFalse(HostedFirstStart.show(true, true));
        assertFalse(HostedFirstStart.show(false, false));
        assertFalse(HostedFirstStart.show(false, true));
    }

    @Test
    public void textPerSystem() {
        assertEquals(R.string.first_start_shaders_watch, HostedFirstStart.text(HostedSystem.WATCHOS, true, false));
        assertEquals(R.string.first_start_shaders_ios16, HostedFirstStart.text(HostedSystem.IOS16, true, false));
        assertEquals(0, HostedFirstStart.text(HostedSystem.WATCHOS, true, true));
        assertEquals(0, HostedFirstStart.text(HostedSystem.IOS16, false, false));
        assertEquals(0, HostedFirstStart.text(HostedSystem.IOS27, true, false));
    }
}
