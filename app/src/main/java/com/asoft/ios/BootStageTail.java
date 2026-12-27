package com.asoft.ios;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads how far iOS's boot has got from the engine's log (xnuhost.log) as it grows, for the rootless boot screen. One
 * per screen, used from one thread (not the UI's). It reads only what is new, in bounded pieces, keeps an unfinished
 * last line for the next time, and stops reading once the guest's first picture is in the log; on a first start it reads on until
 * iOS has made its app database ({@link BootFirstRun}).
 *
 * <p>Before a run's spawn the file can still be the run before's log, a whole boot in it: the caller says whether the
 * log is this run's ({@code current}, HostedService.logCurrent) and nothing is read, and the position is put back to
 * the start, until it is.
 */
final class BootStageTail {
    /** One call reads at most this many pieces of {@link RootedBootFrame#take}'s size (1 MiB each), so a huge log is taken over several calls. */
    static final int MAX_PIECES = 4;

    private final File log;
    private final boolean mac;
    private final boolean watch;
    private long position;
    private volatile int stage;
    private boolean done;
    /** What the log says of a first start. */
    final BootFirstRun firstRun = new BootFirstRun();

    BootStageTail(File log) {
        this(log, false);
    }

    /** {@code mac}: macOS's own markers for the stages 8 and 9 (the window server) are read, not iOS's. */
    BootStageTail(File log, boolean mac) {
        this(log, mac, false);
    }

    /** {@code watch}: watchOS's home screen process (Carousel) is read for stage 9. */
    BootStageTail(File log, boolean mac, boolean watch) {
        this.log = log;
        this.mac = mac;
        this.watch = watch;
    }

    /** The stage read so far, 0 to {@link RootedBootStage#TOP}. Any thread. */
    int stage() {
        return stage;
    }

    /** True once the first picture is in the log and no first start is being followed: nothing more is read. */
    boolean finished() {
        return done;
    }

    /**
     * Reads what is new. {@code current}: the log is this run's. Returns true when the stage changed.
     */
    boolean poll(boolean current) {
        if (!current) {
            position = 0;
            return false;
        }
        if (done) {
            return false;
        }
        int before = stage;
        int now = before;
        for (int piece = 0; piece < MAX_PIECES && !done; piece++) {
            List<String> lines = new ArrayList<>();
            long next = RootedBootFrame.take(log, position, lines);
            boolean moved = next != position;
            position = next;
            if (!lines.isEmpty()) {
                // (a new boot inside the same log lowers the stage: the engine's "session ABI" line starts it again)
                now = RootedBootStage.follow(lines, now, mac, watch).stage;
                firstRun.follow(lines);
                done = now >= RootedBootStage.TOP && !firstRun.building();
            }
            if (!moved) {
                break;
            }
        }
        stage = now;
        return now != before;
    }
}
