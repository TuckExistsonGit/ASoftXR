package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.Log;

/**
 * The decoded frames of the boot screens' animation: a few bitmaps that are used again, filled by a thread that is not
 * the drawing one. Both screens use it (BootView, RootedBootArt); it has no Context. The owner supplies the thread
 * through {@link Poster}: it must call {@link #decode} on it, in order.
 *
 * <p>A frame is named by an id: its pack (the packs given at the start) and its number in that pack. Frames are opaque
 * pictures, so the cross-fade of two of them is a true lerp; the frames of a box pack (BootPack version 2) have alpha and are
 * kept as they are.
 *
 * <p>Any failure of a frame (also running out of memory) only counts: after {@link #MAX_FAILS} in a row {@link #broken}
 * says the pictures are not to be relied on, and the owner draws without them.
 */
final class BootFrames {
    /** Asks the owner's thread to call {@link BootFrames#decode} with {@code id}. */
    interface Poster {
        void post(int id);
    }

    static final int MAX_FAILS = 8;
    private static final String TAG = "boot-frames";
    private static final int PACK_SHIFT = 17;

    /** The id of frame {@code frame} of pack {@code pack}. */
    static int id(int pack, int frame) {
        return (pack << PACK_SHIFT) | frame;
    }

    static int packOf(int id) {
        return id >> PACK_SHIFT;
    }

    static int frameOf(int id) {
        return id & ((1 << PACK_SHIFT) - 1);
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
    private final int[][] boxes;
    private final int maxSlots;
    private final Poster poster;
    private final long recentMs;
    private final Object lock = new Object();
    private final Slot[] slots;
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
    // a video pack: its decoder, the unit's bytes for it, and the pack and frame the decoder stands at (-1: nowhere)
    private BootVideo video;
    private java.nio.ByteBuffer unit;
    private int videoPack = -1, videoAt = -1;

    /**
     * {@code recentMs}: a bitmap is not written to for this long after it was drawn (a hardware canvas reads it a frame or
     * two later; a software one has read it when the picture is posted, so 0). {@code maxSlots}: the most bitmaps held at
     * once (at least 4: the frames wanted and the one before); the least are made, and a free one is used before a new one.
     */
    BootFrames(BootPack[] packs, Poster poster, long recentMs, int maxSlots) {
        this.packs = packs.clone();
        this.boxes = new int[packs.length][];
        for (int i = 0; i < packs.length; i++) {
            boxes[i] = packs[i].box();
        }
        this.maxSlots = Math.max(4, maxSlots);
        this.slots = new Slot[this.maxSlots];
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
        BootPack home = packs[packOf(a)];
        into.setBox(boxes[packOf(a)], home.overRing());
        into.setParams(home.layout(frameOf(a)), home.layout(frameOf(b)));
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
        } catch (RuntimeException | OutOfMemoryError | LinkageError e) {
            Log.i(TAG, "frame " + id + " could not be decoded: " + e);
            out = null;
        }
        synchronized (lock) {
            slot.decoding = false;
            if (out != null) {
                out.setHasAlpha(packs[packOf(id)].overRing());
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
        if (p.video()) {
            return decodeVideo(packOf(id), frameOf(id), reuse);
        }
        int n = p.readFrame(frameOf(id), scratch);
        return decodeBytes(n, reuse);
    }

    /**
     * A frame of a video pack: the decoder goes on from where it stands when the frame is ahead of it with no keyframe
     * between (the usual case: the frames are asked for in their order), else it starts at the last keyframe at or
     * before the frame. The frames on the way are decoded and dropped.
     */
    private Bitmap decodeVideo(int pack, int frame, Bitmap reuse) {
        BootPack p = packs[pack];
        if (video == null) {
            video = new BootVideo(2);
            unit = java.nio.ByteBuffer.allocateDirect(scratch.length);
        }
        Bitmap out = reuse != null && !reuse.isRecycled() && reuse.isMutable() && reuse.getWidth() == p.side()
                && reuse.getHeight() == p.height() ? reuse : Bitmap.createBitmap(p.side(), p.height(), Bitmap.Config.ARGB_8888);
        int key = p.keyAtOrBefore(frame);
        int from = videoPack == pack && videoAt >= 0 && frame > videoAt && key <= videoAt ? videoAt + 1 : key;
        if (from == key) {
            video.flush();
        }
        videoPack = -1;
        videoAt = -1;
        for (int f = from; f <= frame; f++) {
            int n = p.readFrame(f, scratch);
            unit.clear();
            unit.put(scratch, 0, n);
            int r = video.decode(unit, 0, n, f == frame ? out : null, p.videoAlpha());
            if (r != 0) {
                Log.i(TAG, "video frame " + f + " gave " + r);
                if (out != reuse) {
                    out.recycle();
                }
                return null;
            }
        }
        videoPack = pack;
        videoAt = frame;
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

    private boolean isWanted(int id) {
        for (int w : wanted) {
            if (w == id) {
                return true;
            }
        }
        return false;
    }

    /** Under lock: a slot to write into, or null when every one is in use. A free one is used before a new one is made. */
    private Slot pickSlot(long now) {
        Slot best = null;
        int made = 0;
        for (Slot s : slots) {
            if (s == null) {
                continue;
            }
            made++;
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
        if (best != null) {
            return best;
        }
        if (made < slots.length) {
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] == null) {
                    slots[i] = new Slot();
                    return slots[i];
                }
            }
        }
        return null;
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
        if (video != null) {
            video.close();
            video = null;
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
