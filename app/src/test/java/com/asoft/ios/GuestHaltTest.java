package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class GuestHaltTest {
    /** The end of C:\asoft-runs\MON2\phone\cmb14-run1\xnuhost-run3.log: macOS Shut Down (flags 0x8). */
    private static final String[] SHUTDOWN = {
        "[295495.273] guest     [System Event] [6773782682580] [INFO] [Subsystem: launchd] [Event: system] Will be calling reboot(2) with flags: 0x8",
        "[295495.273] guest     com.apple.xpc.launchd|2026-12-14 05:19:34.813264 (system) <Notice>: Will be calling reboot(2) with flags: 0x8",
        "[295495.554] guest     apfs_vfsop_unmount:3745: disk6 nx_num_vols_mounted is 0",
        "[295495.556] guest     IOServicePH::systemHalt took 0 ms",
        "[295495.556] guest     Killing all processes ",
        "[295495.720] guest     panic(cpu 6 caller 0xfffffff00a379af0): vnode_rele_ext: vp 0x27ef73d670 usecount -ve : -1.  v_tag = 0, v_type = 8, v_flag = 84801. @vfs_subr.c:2688",
        "[295495.743] xnuhost I stopping: the guest halted on cpu6 (reason 2, code 0)",
        "[296496.341] xnuhost I exit 4",
    };
    /** hp3-run1/xnuhost.log: macOS Restart (flags 0x0), same panic. */
    private static final String[] RESTART = {
        "[  2822.779] guest     com.apple.xpc.launchd|2026-12-10 04:06:42.132840 (system) <Notice>: Will be calling reboot(2) with flags: 0x0",
        "[  2823.307] guest     IOServicePH::systemHalt took 0 ms",
        "[  2823.534] guest     panic(cpu 7 caller 0xfffffff00a381630): vnode_rele_ext: vp 0x2691b69450 usecount -ve : -1.  v_tag = 0, v_type = 8, v_flag = 84801. @vfs_subr.c:2688",
        "[  2823.559] xnuhost I stopping: the guest halted on cpu7 (reason 2, code 0)",
        "[  2824.020] xnuhost I exit 4",
    };
    /** A panic in the middle of the guest's life: no reboot(2), no systemHalt. */
    private static final String[] PANIC_ONLY = {
        "[  100.000] guest     com.apple.xpc.launchd|x <Notice>: hello",
        "[  200.000] guest     panic(cpu 1 caller 0xfffffff00a381630): Kernel data abort",
        "[  200.020] xnuhost I stopping: the guest halted on cpu1 (reason 2, code 0)",
        "[  200.500] xnuhost I exit 4",
    };
    /** The guest began a shutdown and panicked before the kernel's halt: the unmount is what broke, not the end of it. */
    private static final String[] PANIC_BEFORE_HALT = {
        "[  100.000] guest     Will be calling reboot(2) with flags: 0x8",
        "[  100.100] guest     panic(cpu 1 caller 0xfffffff00a381630): something else",
        "[  100.120] xnuhost I stopping: the guest halted on cpu1 (reason 2, code 0)",
        "[  100.500] xnuhost I exit 4",
    };
    /** An iOS guest's clean shutdown: the engine exits 0, no panic. */
    private static final String[] IOS_CLEAN = {
        "[  500.000] guest     Will be calling reboot(2) with flags: 0x8",
        "[  500.200] guest     IOServicePH::systemHalt took 0 ms",
        "[  500.300] xnuhost I stopping: the guest powered off (reason 1, code 0)",
        "[  500.400] xnuhost I exit 0",
    };

    private static int status(int code) {
        return code << 8;
    }

    @Test
    public void flagsAreReadFromLaunchdsLine() {
        assertEquals(8, GuestHalt.rebootFlags(SHUTDOWN[1]));
        assertEquals(0, GuestHalt.rebootFlags(RESTART[0]));
        assertEquals(-1, GuestHalt.rebootFlags(PANIC_ONLY[0]));
        assertEquals(-1, GuestHalt.rebootFlags(null));
        assertEquals(-1, GuestHalt.rebootFlags("Will be calling reboot(2) with flags: 0x"));
    }

    @Test
    public void shutdownEvidenceIsAShutdown() {
        assertEquals(GuestHalt.Kind.SHUTDOWN, GuestHalt.scan(Arrays.asList(SHUTDOWN)));
        assertTrue(GuestHalt.normalEnd(status(4), Arrays.asList(SHUTDOWN)));
        assertEquals("macOS shut down", GuestHalt.endText(GuestHalt.Kind.SHUTDOWN, "macOS"));
    }

    @Test
    public void restartEvidenceIsARestart() {
        assertEquals(GuestHalt.Kind.RESTART, GuestHalt.scan(Arrays.asList(RESTART)));
        assertTrue(GuestHalt.normalEnd(status(4), Arrays.asList(RESTART)));
        assertTrue(GuestHalt.endText(GuestHalt.Kind.RESTART, "macOS").startsWith("macOS restarted"));
    }

    @Test
    public void aPanicWithoutTheHaltStaysACrash() {
        assertEquals(GuestHalt.Kind.NONE, GuestHalt.scan(Arrays.asList(PANIC_ONLY)));
        assertFalse(GuestHalt.normalEnd(status(4), Arrays.asList(PANIC_ONLY)));
        assertEquals(GuestHalt.Kind.NONE, GuestHalt.scan(Arrays.asList(PANIC_BEFORE_HALT)));
        assertFalse(GuestHalt.normalEnd(status(4), Arrays.asList(PANIC_BEFORE_HALT)));
        assertEquals("", GuestHalt.endText(GuestHalt.Kind.NONE, "macOS"));
    }

    @Test
    public void onlyExitCode4IsMapped() {
        List<String> l = Arrays.asList(SHUTDOWN);
        assertFalse(GuestHalt.normalEnd(status(0), l));   // already normal, nothing to map
        assertFalse(GuestHalt.normalEnd(status(5), l));   // the engine faulted
        assertFalse(GuestHalt.normalEnd(9, l));           // SIGKILL
        assertFalse(GuestHalt.normalEnd(-1, l));
        assertFalse(GuestHalt.normalEnd(status(4), null));
    }

    @Test
    public void anIosCleanShutdownIsLeftAlone() {
        assertEquals(GuestHalt.Kind.SHUTDOWN, GuestHalt.scan(Arrays.asList(IOS_CLEAN)));
        assertTrue(HostedRun.cleanExit(status(0)));
        assertFalse(GuestHalt.normalEnd(status(0), Arrays.asList(IOS_CLEAN)));
    }

    @Test
    public void aLaterRebootLineStartsOver() {
        List<String> l = new ArrayList<>(Arrays.asList(SHUTDOWN[1], SHUTDOWN[3]));
        l.add("[1] guest Will be calling reboot(2) with flags: 0x0");
        assertEquals(GuestHalt.Kind.NONE, GuestHalt.scan(l));
    }

    @Test
    public void exitCodeOfStatus() {
        assertEquals(4, HostedRun.exitCodeOf(status(4)));
        assertEquals(-1, HostedRun.exitCodeOf(9));
        assertEquals(-1, HostedRun.exitCodeOf(-1));
    }

    @Test
    public void rootedScreenSaysShutDownNotPanicked() {
        RootedBootStage.Reading r = RootedBootStage.follow(Arrays.asList(SHUTDOWN), 0, true);
        assertFalse(r.panic.isEmpty());
        assertEquals("macOS shut down", r.howEnded());
        RootedBootStage.Reading re = RootedBootStage.follow(Arrays.asList(RESTART), 0, true);
        assertTrue(re.howEnded().startsWith("macOS restarted"));
        RootedBootStage.Reading c = RootedBootStage.follow(Arrays.asList(PANIC_ONLY), 0, true);
        assertTrue(c.howEnded().startsWith("The macOS kernel panicked: "));
        RootedBootStage.Reading b = RootedBootStage.follow(Arrays.asList(PANIC_BEFORE_HALT), 0, true);
        assertTrue(b.howEnded().startsWith("The macOS kernel panicked: "));
    }
}
