package com.asoft.ios;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The picture in the middle of the rooted mode's boot screen for iOS 27: the story of BootStory (a seed dropped into a
 * glass robot grows into a tree, the robot goes; the way back in reverse), with its packs read from the apk and its frames
 * decoded off the drawing thread. It runs in RootedBootScreen's process, which has no Context and no Looper.
 *
 * <p>It must never cost the screen anything. Any failure (a pack that is missing or bad, a frame that cannot be made, running
 * out of memory, a load that takes too long) makes {@link #logoWanted} true, and the screen draws today's logo with today's
 * pop. While the packs load, neither is drawn. Nothing here throws.
 */
final class RootedBootArt {
    private static final String TAG = "rooted-bootscreen: ";
    private static final int LOADING = 0, READY = 1, FAILED = 2;
    /** The packs get this long to load; then the logo is drawn instead, for good. */
    private static final long LOAD_MS = 3000;
    /** The time between two pictures while the playhead only creeps with the ring. */
    static final long CREEP_MS = 100;
    private static final long MAX_PACK_BYTES = 64L << 20;
    // The robot's shut eyes in the rooted pack's last still, in the packs' own 720 units
    private static final int EYES_X = 250, EYES_Y = 280, EYES_W = 220, EYES_H = 55;
    private static final String GUEST_MAC = "hostedmac";

    private final AtomicInteger state = new AtomicInteger(LOADING);
    private final boolean back;
    private final long startedAt;
    private final BootScene scene = new BootScene();
    private final BootFrames.Worker worker;
    private volatile BootStory story;
    private volatile BootFrames frames;

    private RootedBootArt(final String apk, boolean back, long now) {
        this.back = back;
        this.startedAt = now;
        this.worker = new BootFrames.Worker(new Runnable() {
            @Override
            public void run() {
                load(apk);
            }
        });
    }

    /**
     * The story is iOS 27's: a session of another system ({@code guestWord} is the stage's {@code bin/guest.set}: macOS's
     * word) keeps today's logo.
     */
    static boolean wanted(String guestWord) {
        return !GUEST_MAC.equals(guestWord);
    }

    /** Starts loading; returns at once. Null where the story is not wanted. Never throws. */
    static RootedBootArt start(String apk, boolean back, String guestWord, long nowMs) {
        if (!wanted(guestWord)) {
            return null;
        }
        try {
            RootedBootArt art = new RootedBootArt(apk, back, nowMs);
            art.worker.start();
            return art;
        } catch (Throwable t) {
            log("the story could not start: " + t);
            return null;
        }
    }

    private static void log(String text) {
        try {
            System.err.println(TAG + text);
        } catch (Throwable ignored) {
            // nothing more can be said
        }
    }

    // ---- loading (on the worker thread) --------------------------------------------------------------------------

    private void load(String apk) {
        try {
            BootPack seed = BootPack.parse(readEntry(apk, RootedBootFrame.PACK_ENTRY), 1);
            BootPack rooted = BootPack.parse(readEntry(apk, RootedBootFrame.PACK_ROOTED_ENTRY), 2);
            if (seed == null || rooted == null) {
                throw new IllegalStateException("a picture pack is missing or not valid");
            }
            BootStory made = new BootStory(rooted, seed, back);
            BootFrames.Overlay eyes = new BootFrames.Overlay(BootStory.ROOTED, rooted.frames() - 1, EYES_X, EYES_Y,
                    EYES_W, EYES_H);
            // index 0 is the pack of the tree's growth, 1 the rooted one (BootStory.SEED, BootStory.ROOTED)
            BootFrames made2 = new BootFrames(new BootPack[] {seed, rooted}, eyes, worker, 0);
            worker.use(made2);
            story = made;
            frames = made2;
            if (state.compareAndSet(LOADING, READY)) {
                log("the story's packs are loaded: " + seed.frames() + " + " + rooted.frames() + " frames");
            }
        } catch (Throwable t) {
            fail("the story's packs could not be loaded: " + t);
        }
    }

    private void fail(String why) {
        if (state.getAndSet(FAILED) != FAILED) {
            log(why + "; the logo is drawn instead");
        }
    }

    /**
     * An entry of the apk in a direct buffer, so its megabytes stay out of the Java heap. The packs are stored in the apk
     * (not compressed); a compressed one reads as well. Null for an entry that is missing or does not fit.
     */
    static ByteBuffer readEntry(String apk, String name) throws IOException {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) {
                return null;
            }
            long size = entry.getSize();
            if (size <= 0 || size > MAX_PACK_BYTES) {
                return null;
            }
            ByteBuffer buffer = ByteBuffer.allocateDirect((int) size);
            byte[] chunk = new byte[65536];
            try (InputStream in = zip.getInputStream(entry)) {
                int n;
                while ((n = in.read(chunk)) > 0) {
                    if (n > buffer.remaining()) {
                        return null;
                    }
                    buffer.put(chunk, 0, n);
                }
            }
            if (buffer.hasRemaining()) {
                return null;
            }
            buffer.flip();
            return buffer;
        }
    }

    // ---- the drawing thread --------------------------------------------------------------------------------------

    /**
     * Moves the story to {@code nowMs} and takes its frames. {@code ring}: the ring's value; {@code frozen}: a failed start,
     * the picture stays; {@code shownMs}: since the screen came up; {@code returnStep}: the return's last step read (the way
     * back). Never throws.
     */
    void step(long nowMs, float ring, boolean frozen, long shownMs, int returnStep) {
        int s = state.get();
        if (s == LOADING && nowMs - startedAt > LOAD_MS) {
            fail("the story's packs took more than " + LOAD_MS + " ms");
            return;
        }
        if (s != READY) {
            return;
        }
        try {
            BootStory st = story;
            BootFrames fr = frames;
            if (back) {
                st.tickBack(nowMs, shownMs, returnStep);
            } else {
                st.tick(nowMs, ring, frozen);
            }
            fr.choose(st.frameA(), st.frameB(), st.frameAhead(), nowMs, scene, st.fraction());
            if (fr.broken()) {
                fail("frames could not be decoded");
            }
        } catch (Throwable t) {
            fail("the story failed: " + t);
        }
    }

    /** The scene for the painter; null where today's logo is wanted (a failure, or another system). Blank while loading. */
    BootPainter.Scene scene() {
        return state.get() == FAILED ? null : scene;
    }

    /** True where today's logo is to be drawn, with its pop: the story failed. */
    boolean logoWanted() {
        return state.get() == FAILED;
    }

    /** True while the picture moves fast (30 pictures a second are wanted). */
    boolean fast(long shownMs) {
        if (state.get() != READY) {
            return false;
        }
        BootFrames fr = frames;
        return story.moving(shownMs) || (fr != null && fr.starved());
    }

    /** True while the playhead creeps with the ring (about 10 pictures a second). */
    boolean creeping() {
        return state.get() == READY && !back && story.creeping();
    }

    /** Ends the thread and frees the bitmaps. */
    void close() {
        try {
            worker.end();
        } catch (Throwable t) {
            log("closing failed: " + t);
        }
    }
}
