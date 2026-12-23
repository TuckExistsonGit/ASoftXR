package com.asoft.ios;

import java.util.List;

/**
 * A guest's first start, read from the engine's log: iOS then makes its app database (lsd) once, which takes minutes, and its own
 * screen shows only Apple's logo meanwhile. The boot screen says so and stays over the logo until the work is done.
 *
 * <p>The kernel looks for the database at every boot and says when there is none (patch 0060, "lsd builds the database"): iOS 27,
 * iPhone Duo, watchOS and iOS 16. A start that was cut leaves lsd's temporary file ("...-v2(c7d04aa2~).csstore") and the next one
 * makes the database again, so a boot that names lsd's files and no finished database counts as well. macOS has no such line; its new Data store is a first start too, and nothing is held for it. The
 * end is read from the kernel's CPU line, every 10 s with the busiest processes: lsd was in it and is no longer.
 * The console can lose lines, so a picture that moves (Apple's logo takes about ten frames in all) is an end too.
 * Pure: BootFirstRunTest runs it on a PC JVM. One thread writes, any reads.
 */
final class BootFirstRun {
    /** After the first picture: this long without lsd in any CPU line, and nothing is waited for. */
    static final long UNSEEN_MS = 90_000;
    /** After the first picture the boot screen never stays longer than this, whatever the log says. */
    static final long HOLD_MAX_MS = 360_000;

    private static final String NEW_BOOT = "xnuhost: session ABI ";
    private static final String NO_DATABASE = "(lsd builds the database)";
    private static final String FILES = "oneios-ls-state: lsd ", DATABASE = "(the database)", UNFINISHED = "~).csstore";
    /** The kernel's next line after lsd's files. */
    private static final String FILES_END = "oneios-icons-state: ";
    private static final String NEW_STORE = "OneiOS Data: first start";
    private static final String CPU = "oneios-cpu: 10 s: ";
    private static final String LSD = " lsd[";
    /** The display driver names the frames 1 to 5, 9, 17, 33, 65 and so on. */
    private static final String SWAP = "oneios-display: swap ";
    private static final int MOVING = 33;

    private volatile boolean first, builds, seen, ended;
    /** The writer's own: lsd's files were named; a finished database was among them. */
    private boolean files, whole;

    /** Reads new log lines, oldest first. */
    void follow(List<String> lines) {
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            if (line.contains(NEW_BOOT)) {
                first = builds = seen = ended = files = whole = false;
            } else if (line.contains(NO_DATABASE)) {
                first = builds = true;
            } else if (line.contains(FILES)) {
                files = true;
                whole |= line.contains(DATABASE) && !line.contains(UNFINISHED);
            } else if (line.contains(FILES_END)) {
                if (files && !whole) {
                    first = builds = true;
                }
            } else if (line.contains(NEW_STORE)) {
                first = true;
            } else if (line.contains(SWAP)) {
                ended |= frames(line) >= MOVING;
            } else if (builds && !ended && line.contains(CPU)) {
                if (line.contains(LSD)) {
                    seen = true;
                } else if (seen) {
                    ended = true;
                }
            }
        }
    }

    /** The number in "swap <n> accepted"; 0 for the driver's other lines. */
    private static int frames(String line) {
        int at = line.indexOf(SWAP) + SWAP.length(), end = line.indexOf(" accepted", at);
        try {
            return end < 0 ? 0 : Integer.parseInt(line.substring(at, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** This boot is the first one of its data. */
    boolean first() {
        return first;
    }

    /** iOS makes its app database in this boot and is not known to be done. */
    boolean building() {
        return builds && !ended;
    }

    /** Whether the boot screen stays although the first picture came @sinceMs ago. */
    boolean holds(long sinceMs) {
        return building() && sinceMs < (seen ? HOLD_MAX_MS : UNSEEN_MS);
    }

    /** The boot screen's line: the stage's own, or the first start's from launchd on (stage 6), when the long part begins. */
    String caption(int stage, String stageCaption, boolean held) {
        if (!first || stage < 6) {
            return stageCaption;
        }
        return "First start: setting up the apps. This takes a few minutes, once; later starts are much faster."
                + (held ? " Tap to look." : "");
    }
}
