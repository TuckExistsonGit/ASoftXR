package com.asoft.ios;

import java.util.List;

/**
 * A guest's first start, read from the engine's log: iOS then makes its app database (lsd) once, which takes minutes, and its own
 * screen shows only Apple's logo meanwhile. The boot screen says so and stays over the logo until the work is done.
 *
 * <p>The kernel looks for the database at every boot and says when there is none (patch 0060, "lsd builds the database"): iOS 27,
 * iPhone Duo, watchOS and iOS 16. A start that was cut leaves lsd's temporary file ("...-v2(c7d04aa2~).csstore") and the next one
 * makes the database again, so a boot that names lsd's files and no finished database counts as well. macOS has no such line; its new Data store is a first start too, and nothing is held for it. The
 * end is read from the kernel's CPU line, every 10 s with the busiest processes: lsd was in it and is no longer. A foldable guest
 * keeps the logo on the open panel for about another minute, until iOS switches the other panel off: that is its end.
 * The console can lose lines, so a picture that moves (Apple's logo takes about ten frames in all) is an end too.
 * Pure: BootFirstRunTest runs it on a PC JVM. One thread writes, any reads.
 */
final class BootFirstRun {
    /** No CPU line has named lsd for this long: the log tells nothing any more, and nothing is waited for. */
    static final long SILENT_MS = 90_000;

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
    /** The engine's lines of a guest with two panels; the second one comes when iOS has settled on the panel it uses. */
    private static final String FOLD = "xnuhost I fold: ", SETTLED = "fold: iOS switched the ", OFF = " panel off";

    private volatile boolean first, builds, seen, ended;
    private volatile int reports;
    /** The writer's own: lsd's files were named; a finished database was among them. */
    private boolean files, whole, fold;

    /** Reads new log lines, oldest first. */
    void follow(List<String> lines) {
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            if (line.contains(NEW_BOOT)) {
                first = builds = seen = ended = files = whole = fold = false;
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
            } else if (line.contains(FOLD)) {
                fold = true;
                ended |= seen && line.contains(SETTLED) && line.contains(OFF);
            } else if (line.contains(SWAP)) {
                ended |= frames(line) >= MOVING;
            } else if (builds && !ended && line.contains(CPU)) {
                if (line.contains(LSD)) {
                    seen = true;
                    reports++;
                } else if (seen && !fold) {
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

    /** How many CPU lines named lsd so far: a caller that sees it grow knows that lsd works now. */
    int reports() {
        return reports;
    }

    /**
     * Whether the boot screen stays over the first picture: as long as lsd works, however long that takes. @silentMs: the time since
     * the last CPU line with lsd in it, or since the first picture when that is later (a log that went silent holds nobody).
     */
    boolean holds(long silentMs) {
        return building() && silentMs < SILENT_MS;
    }

    /** The boot screen's line: the stage's own, or the first start's from launchd on (stage 6), when the long part begins. */
    String caption(int stage, String stageCaption, boolean held) {
        if (!first || stage < 6) {
            return stageCaption;
        }
        return "First start: this takes a few minutes. Later starts are much faster." + (held ? " Tap to look." : "");
    }
}
