package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.Log;

/**
 * The decoded frames of the boot screens' animation: a few bitmaps that are used again, filled by a thread that is not
 * the drawing one. Both screens use it (BootView, RootedBootArt); it has no Context. The owner supplies the thread
 * through {@link Poster}: it must call {@link #decode} on it, in order.
 *
 * <p>A frame is named by an id: its pack (the packs given at the start), its number in that pack, and whether the shut
 * eyes of {@link Overlay} are laid over it. The overlay is painted into the bitmap when the frame is decoded, so a frame
 * with it is still one opaque picture and the cross-fade of two of them is still a true lerp.
 *
 * <p>Any failure of a frame (also running out of memory) only counts: after {@link #MAX_FAILS} in a row {@link #broken}
 * says the pictures are not to be relied on, and the owner draws without them.
 */
final class BootFrames {
    /** Asks the owner's thread to call {@link BootFrames#decode} with {@code id}. */
    interface Poster {
        void post(int id);
    }

    /** A rectangle of one frame laid over others (pack units of 720): the robot's shut eyes. */
    static final class Overlay {
        final int pack, frame, x, y, width, height;

        Overlay(int pack, int frame, int x, int y, int width, int height) {
            this.pack = pack;
            this.frame = frame;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    static final int MAX_FAILS = 8;
    private static final String TAG = "boot-frames";
    private static final int SLOTS = 8;
    private static final int LAYER = 1 << 16;
    private static final int PACK_SHIFT = 17;

    /** The id of frame {@code frame} of pack {@code pack}, with the overlay laid over it when {@code overlaid}. */
    static int id(int pack, int frame, boolean overlaid) {
        return (pack << PACK_SHIFT) | (overlaid ? LAYER : 0) | frame;
    }

    static int packOf(int id) {
        return id >> PACK_SHIFT;
    }

    static int frameOf(int id) {
        return id & (LAYER - 1);
    }

    static boolean overlaid(int id) {
        return (id & LAYER) != 0;
    }

    /** One bitmap of the set, and which frame it holds. Under {@link #lock}, but for the pixels. */
    private static final class Slot {
        Bitmap bitmap;
        int id = -1;
        boolean ready;
        boolean decoding;
        long drawnAt;
    }

    private final BootPack[] packs;
    private final Overlay overlay;
    private final Poster poster;
    private final long recentMs;
    private final Object lock = new Object();
    private final Slot[] slots = new Slot[SLOTS];
    private final int[] pending = new int[8];
    private int pendingCount;
    private final int[] wanted = {-1, -1, -1};
    private int keep = -1;
    private volatile boolean starved;
    private volatile boolean released;
    private volatile int fails;
    private volatile Runnable late;

    // the thread's own
    private final byte[] scratch;
    private final BitmapFactory.Options options = new BitmapFactory.Options();
    private Bitmap eyes;
    private boolean eyesTried;

    /**
     * {@code recentMs}: a bitmap is not written to for this long after it was drawn (a hardware canvas reads it a frame or
     * two later; a software one has read it when the picture is posted, so 0).
     */
    BootFrames(BootPack[] packs, Overlay overlay, Poster poster, long recentMs) {
        this.packs = packs.clone();
        this.overlay = overlay;
        this.poster = poster;
        this.recentMs = recentMs;
        int longest = 1;
        for (BootPack p : packs) {
            longest = Math.max(longest, p.longestFrame());
        }
        scratch = new byte[longest];
    }

    /** Run (from the decoding thread) when a frame came that the drawing was waiting for. */
    void onLate(Runnable late) {
        this.late = late;
    }

    /** True while the picture drawn last was not the one wanted (a frame is late). */
    boolean starved() {
        return starved;
    }

    /** True when the pictures cannot be relied on: too many frames in a row could not be made. */
    boolean broken() {
        return fails >= MAX_FAILS;
    }

    // ---- the drawing thread --------------------------------------------------------------------------------------

    /**
     * Takes frames {@code a} and {@code b} for the picture now ({@code into}): where {@code a} is not here yet, the
     * picture before stays. Asks for {@code a}, {@code b} and {@code c} (the one after {@code b}, or -1) where they are
     * missing, and protects them from being written over.
     */
    void choose(int a, int b, int c, long now, BootScene into, float fraction) {
        synchronized (lock) {
            wanted[0] = a;
            wanted[1] = b;
            wanted[2] = c;
        }
        Bitmap first = take(a, now);
        if (first != null) {
            synchronized (lock) {
                keep = a;
            }
            starved = false;
        } else {
            // the decoder is late: the picture before stays
            int before;
            synchronized (lock) {
                before = keep;
            }
            first = take(before, now);
            starved = true;
        }
        Bitmap second = b != a ? take(b, now) : null;
        into.set(first, second, fraction);
        ask(a);
        if (b != a) {
            ask(b);
        }
        if (c >= 0 && c != b) {
            ask(c);
        }
    }

    private Bitmap take(int id, long now) {
        if (id < 0) {
            return null;
        }
        synchronized (lock) {
            for (Slot s : slots) {
                if (s != null && s.ready && s.id == id) {
                    s.drawnAt = now;
                    return s.bitmap;
                }
            }
        }
        return null;
    }

    private void ask(int id) {
        synchronized (lock) {
            if (released) {
                return;
            }
            for (Slot s : slots) {
                if (s != null && s.id == id && s.ready) {
                    return;
                }
            }
            for (int i = 0; i < pendingCount; i++) {
                if (pending[i] == id) {
                    return;
                }
            }
            if (pendingCount == pending.length) {
                return;
            }
            pending[pendingCount++] = id;
        }
        poster.post(id);
    }

    // ---- the decoding thread -------------------------------------------------------------------------------------

    /** Decodes frame {@code id} into a bitmap of the set, if it is still wanted. Only from the owner's thread. */
    void decode(int id) {
        Slot slot;
        Bitmap reuse;
        synchronized (lock) {
            removePending(id);
            if (released || !isWanted(id)) {
                return;
            }
            for (Slot s : slots) {
                if (s != null && s.ready && s.id == id) {
                    return;
                }
            }
            slot = pickSlot(SystemClock.elapsedRealtime());
            if (slot == null) {
                return;
            }
            slot.decoding = true;
            slot.ready = false;
            slot.id = -1;
            reuse = slot.bitmap;
        }
        Bitmap out = null;
        try {
            out = decodeInto(id, reuse);
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.i(TAG, "frame " + id + " could not be decoded: " + e);
            out = null;
        }
        synchronized (lock) {
            slot.decoding = false;
            if (out != null) {
                out.setHasAlpha(false);
                if (reuse != null && out != reuse) {
                    reuse.recycle();
                }
                slot.bitmap = out;
                slot.id = id;
                slot.ready = true;
                slot.drawnAt = 0;
                fails = 0;
            } else {
                fails++;
            }
        }
        Runnable wake = late;
        if (starved && wake != null) {
            wake.run();
        }
    }

    private Bitmap decodeInto(int id, Bitmap reuse) {
        BootPack p = packs[packOf(id)];
        int n = p.readFrame(frameOf(id), scratch);
        Bitmap out = decodeBytes(n, reuse);
        if (out != null && overlaid(id)) {
            Bitmap cut = eyes();
            if (cut == null) {
                fails = MAX_FAILS;
                return null;
            }
            new Canvas(out).drawBitmap(cut, overlay.x, overlay.y, null);
        }
        return out;
    }

    private Bitmap decodeBytes(int n, Bitmap reuse) {
        options.inMutable = true;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inBitmap = reuse;
        Bitmap out = null;
        try {
            out = BitmapFactory.decodeByteArray(scratch, 0, n, options);
        } catch (IllegalArgumentException e) {
            out = null;
        }
        if (out == null && reuse != null) {
            options.inBitmap = null;
            out = BitmapFactory.decodeByteArray(scratch, 0, n, options);
        }
        options.inBitmap = null;
        return out;
    }

    /** The robot's shut eyes: the overlay's rectangle of its still, cut out once. */
    private Bitmap eyes() {
        if (eyes != null || eyesTried || overlay == null) {
            return eyes;
        }
        eyesTried = true;
        try {
            int n = packs[overlay.pack].readFrame(overlay.frame, scratch);
            Bitmap still = decodeBytes(n, null);
            if (still != null) {
                int w = Math.min(overlay.width, still.getWidth() - overlay.x);
                int h = Math.min(overlay.height, still.getHeight() - overlay.y);
                if (w > 0 && h > 0) {
                    eyes = Bitmap.createBitmap(still, overlay.x, overlay.y, w, h);
                }
                if (eyes != still) {
                    still.recycle();
                }
            }
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.i(TAG, "the shut eyes could not be cut: " + e);
            eyes = null;
        }
        return eyes;
    }

    private boolean isWanted(int id) {
        for (int w : wanted) {
            if (w == id) {
                return true;
            }
        }
        return false;
    }

    /** Under lock: a slot to write into, or null when every one is in use. */
    private Slot pickSlot(long now) {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null) {
                slots[i] = new Slot();
                return slots[i];
            }
        }
        Slot best = null;
        for (Slot s : slots) {
            if (s.decoding) {
                continue;
            }
            if (s.id < 0) {
                return s;
            }
            boolean inUse = isWanted(s.id) || s.id == keep || now - s.drawnAt < recentMs;
            if (!inUse && (best == null || s.drawnAt < best.drawnAt)) {
                best = s;
            }
        }
        return best;
    }

    private void removePending(int id) {
        for (int i = 0; i < pendingCount; i++) {
            if (pending[i] == id) {
                pending[i] = pending[--pendingCount];
                return;
            }
        }
    }

    /** Frees the bitmaps. From the decoding thread, as its last work (it is the one that writes to them). */
    void release() {
        synchronized (lock) {
            released = true;
            for (int i = 0; i < slots.length; i++) {
                Slot s = slots[i];
                if (s != null && s.bitmap != null) {
                    s.bitmap.recycle();
                    s.bitmap = null;
                }
                slots[i] = null;
            }
            pendingCount = 0;
        }
        if (eyes != null) {
            eyes.recycle();
            eyes = null;
        }
    }

    /** Stops asking: for the owner that is going. */
    void stop() {
        synchronized (lock) {
            released = true;
        }
    }

    /** A decoding thread of a plain {@link Thread}, for a process with no Looper (RootedBootArt). */
    static final class Worker implements Poster {
        private static final Object END = new Object();
        private final java.util.concurrent.LinkedBlockingQueue<Object> queue = new java.util.concurrent.LinkedBlockingQueue<>();
        private final Thread thread;
        private volatile BootFrames frames;

        /** {@code first} runs on the thread before anything else (the packs are loaded there). */
        Worker(final Runnable first) {
            thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        first.run();
                        while (true) {
                            Object work = queue.take();
                            if (work instanceof Integer) {
                                BootFrames f = frames;
                                if (f != null) {
                                    f.decode((Integer) work);
                                }
                            } else {
                                return;
                            }
                        }
                    } catch (InterruptedException e) {
                        // ended
                    } catch (Throwable t) {
                        Log.i(TAG, "the decoding thread ended: " + t);
                    } finally {
                        BootFrames f = frames;
                        if (f != null) {
                            f.release();
                        }
                    }
                }
            }, "asoft-boot-frames");
            thread.setDaemon(true);
        }

        void start() {
            thread.start();
        }

        /** Where decoded frames go; set by the loading step. */
        void use(BootFrames frames) {
            this.frames = frames;
        }

        @Override
        public void post(int id) {
            queue.add(id);
        }

        /** Ends the thread after the work queued, freeing the bitmaps. */
        void end() {
            BootFrames f = frames;
            if (f != null) {
                f.stop();
            }
            queue.clear();
            queue.add(END);
        }
    }
}
