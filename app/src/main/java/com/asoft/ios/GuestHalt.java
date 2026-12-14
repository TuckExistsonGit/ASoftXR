package com.asoft.ios;

import java.util.List;

/**
 * A guest that was asked to shut down or restart and then panicked on its way out. macOS 27.2.1 under xnuhost does: launchd
 * prints "Will be calling reboot(2) with flags: 0x8" (0x0 for a restart), the kernel unmounts and prints
 * "IOServicePH::systemHalt", and then a kernel bug (vnode_rele_ext usecount -1) panics it, so xnuhost says "stopping: the guest
 * halted on cpuN" and exits 4. That end is the guest's own shutdown, not a crash. A panic without the systemHalt line before
 * it (the guest never got to the end of a requested shutdown) stays a crash. Pure (GuestHaltTest); the hosted service
 * (HostedService, xnuhost's log) and the rooted screens (RootedBootStage, the session's log) both read the log lines with it.
 */
final class GuestHalt {
    private GuestHalt() {}

    enum Kind { NONE, SHUTDOWN, RESTART }

    private static final String REBOOT = "Will be calling reboot(2) with flags: 0x";
    private static final String HALT = "IOServicePH::systemHalt";
    /** BSD's RB_HALT: launchd's flags for a power off; a restart has it clear. */
    private static final int RB_HALT = 0x8;

    /** The flags of launchd's "Will be calling reboot(2) with flags: 0xN" in @text; -1 when @text has no such line. */
    static int rebootFlags(String text) {
        if (text == null) {
            return -1;
        }
        int at = text.indexOf(REBOOT);
        if (at < 0) {
            return -1;
        }
        int i = at + REBOOT.length(), v = 0, digits = 0;
        while (i < text.length() && digits < 8 && Character.digit(text.charAt(i), 16) >= 0) {
            v = v * 16 + Character.digit(text.charAt(i), 16);
            i++;
            digits++;
        }
        return digits == 0 ? -1 : v;
    }

    /** @text is the kernel's note that the system halt ran (after the unmount of the non-system volumes). */
    static boolean isSystemHalt(String text) {
        return text != null && text.contains(HALT);
    }

    /** What the log said so far: the last reboot(2) flags (-1 none) and whether systemHalt came; the kind of end that is. */
    static Kind kind(int rebootFlags, boolean systemHalt) {
        if (rebootFlags < 0 || !systemHalt) {
            return Kind.NONE;
        }
        return (rebootFlags & RB_HALT) != 0 ? Kind.SHUTDOWN : Kind.RESTART;
    }

    /** The kind of end the guest's log lines (oldest first) show: reboot(2), then systemHalt; NONE for anything else. */
    static Kind scan(List<String> lines) {
        int flags = -1;
        boolean halted = false;
        if (lines != null) {
            for (String l : lines) {
                int f = rebootFlags(l);
                if (f >= 0) {
                    flags = f;
                    halted = false;
                } else if (flags >= 0 && isSystemHalt(l)) {
                    halted = true;
                }
            }
        }
        return kind(flags, halted);
    }

    /** The words for such an end of the system called @name ("macOS shut down"); "" for NONE. */
    static String endText(Kind k, String name) {
        switch (k) {
            case SHUTDOWN:
                return name + " shut down";
            case RESTART:
                return name + " restarted: the app does not start it again by itself";
            default:
                return "";
        }
    }

    /** An engine exit code 4 (the guest kernel panicked) after a requested halt is the guest's own end. */
    static boolean normalEnd(int rawStatus, List<String> lines) {
        return rawStatus >= 0 && (rawStatus & 0x7f) == 0 && ((rawStatus >> 8) & 0xff) == 4 && scan(lines) != Kind.NONE;
    }
}
