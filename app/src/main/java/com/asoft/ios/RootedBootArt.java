package com.asoft.ios;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The picture in the middle of the rooted mode's boot screen for iOS 27: the story of BootStory (a seed dropped into a
 * glass robot, asleep, grows into a tree, the robot goes), or on the way back the clip of boot-back.pack (the robot comes
 * back, throws the tree out, cheers). macOS has its own: the glass robot asleep, its body widens into a notebook's display
 * with the tree for a wallpaper, and the robot goes while the display stays (boot-mac-rooted.pack); on the way back the
 * display turns into the robot's body again and it throws the tree out (boot-mac-back.pack). The pack is read from the apk and its frames decoded off the drawing thread. Only the
 * pack of the case is loaded. It runs in RootedBootScreen's process, which has no Context and no Looper.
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
    /** The most bitmaps held at once: the frames wanted, the one before and one to spare; a software canvas has read a bitmap when it is posted. */
    private static final int SLOTS = 5;
    static final String GUEST_MAC = "hostedmac";

    private final AtomicInteger state = new AtomicInteger(LOADING);
    private final boolean back;
    private final boolean mac;
    private final long startedAt;
    private final BootScene scene = new BootScene();
    private final BootFrames.Worker worker;
    private volatile BootStory story;
    private volatile BootClip clip;
    private volatile BootFrames frames;
    private volatile BootPack pack;

    private RootedBootArt(final String apk, boolean back, boolean mac, long now) {
        this.back = back;
        this.mac = mac;
        this.startedAt = now;
        this.worker = new BootFrames.Worker(new Runnable() {
            @Override
            public void run() {
                load(apk);
            }
        });
    }

    /**
     * The story is wanted for iOS 27 and for macOS ({@code guestWord} is the stage's {@code bin/guest.set}: macOS's word),
     * each with its own pack.
     */
    static boolean wanted(String guestWord) {
        return true;
    }

    /** Starts loading; returns at once. Null where the story is not wanted. Never throws. */
    static RootedBootArt start(String apk, boolean back, String guestWord, long nowMs) {
        if (!wanted(guestWord)) {
            return null;
        }
        try {
            RootedBootArt art = new RootedBootArt(apk, back, GUEST_MAC.equals(guestWord), nowMs);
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
            BootVideo.useApk(apk);
            BootPack pack = BootPack.parse(readEntry(apk, back
                    ? (mac ? RootedBootFrame.PACK_MAC_BACK_ENTRY : RootedBootFrame.PACK_BACK_ENTRY)
                    : (mac ? RootedBootFrame.PACK_MAC_ROOTED_ENTRY : RootedBootFrame.PACK_ROOTED_ENTRY)));
            if (pack == null) {
                throw new IllegalStateException("the picture pack is missing or not valid");
            }
            BootStory madeStory = null;
            BootClip madeClip = null;
            if (back) {
                // one part and a last frame: the clip plays by the clock from the screen's first picture
                if (pack.parts() != 1) {
                    throw new IllegalStateException("the way back's pack has " + pack.parts() + " parts");
                }
                madeClip = new BootClip(0, pack.firstFrame(0), pack.frameCount(0), pack.durationMs(0), pack.frames() - 1);
            } else {
                madeStory = new BootStory(pack, BootStory.ROOTED_HOLD_MS, true);
            }
            BootFrames made2 = new BootFrames(new BootPack[] {pack}, worker, 0, SLOTS);
            worker.use(made2);
            story = madeStory;
            clip = madeClip;
            frames = made2;
            this.pack = pack;
            if (state.compareAndSet(LOADING, READY)) {
                log("the story's pack is loaded: " + pack.frames() + " frames");
            }
        } catch (Throwable t) {
            fail("the story's pack could not be loaded: " + t);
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
     * the picture stays; {@code shownMs}: since the screen came up (the way back's clip runs by it). Never throws.
     */
    void step(long nowMs, float ring, boolean frozen, long shownMs) {
        int s = state.get();
        if (s == LOADING && nowMs - startedAt > LOAD_MS) {
            fail("the story's pack took more than " + LOAD_MS + " ms");
            return;
        }
        if (s != READY) {
            return;
        }
        try {
            BootFrames fr = frames;
            if (back) {
                BootClip c = clip;
                c.set(shownMs / (double) c.durationMs());
                fr.choose(c.frameA(), c.frameB(), c.frameAhead(), nowMs, scene, c.fraction());
                scene.setSleeping(false, nowMs, 0);
            } else {
                BootStory st = story;
                st.tick(nowMs, ring, frozen);
                fr.choose(st.frameA(), st.frameB(), st.frameAhead(), nowMs, scene, st.fraction());
                // the sleeping robot's letters run by the clock
                scene.setSleeping(st.sleeping(), nowMs, BootZ.lid(st.position()));
            }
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

    /** The layout of macOS's picture for a panel of {@code width} x {@code height}; null for iOS 27 (the painter's own numbers). */
    BootLayout layout(int width, int height) {
        if (!mac) {
            return null;
        }
        BootPack p = pack;
        return BootLayout.mac(width, height, false, scene.param(), p == null ? null : p.box(), p == null ? null : p.hole(), false);
    }

    /** True for macOS's story. */
    boolean mac() {
        return mac;
    }

    /** True where today's logo is to be drawn, with its pop: the story failed. */
    boolean logoWanted() {
        return state.get() == FAILED;
    }

    /** The way back's clip is loaded and {@code shownMs} is past its end (its last frame stays); false while it loads. */
    boolean clipOver(long shownMs) {
        BootClip c = clip;
        return back && state.get() == READY && c != null && shownMs >= c.durationMs();
    }

    /** True while the picture moves fast (30 pictures a second are wanted). */
    boolean fast(long shownMs) {
        if (state.get() != READY) {
            return false;
        }
        BootFrames fr = frames;
        boolean moves = back ? shownMs < clip.durationMs() : story.moving();
        return moves || (fr != null && fr.starved());
    }

    /**
     * True while the picture only creeps (the playhead with the ring, or the sleeping robot's letters): not fast, but it
     * wants {@link #creepMs} between two pictures.
     */
    boolean creeping() {
        return state.get() == READY && !back && (story.creeping() || story.sleeping());
    }

    /** The time between two pictures while {@link #creeping}: 50 ms while the letters show, else 100 ms. */
    long creepMs() {
        return state.get() == READY && !back && story.sleeping() ? BootZ.REDRAW_MS : CREEP_MS;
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
