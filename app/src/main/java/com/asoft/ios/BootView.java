package com.asoft.ios;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * The boot screen of the rootless iOS 27 (the hosted XNU mode): drawn over HostedScreenView from the app's start of the
 * guest until its first frame, then a round opening grows from the ring's middle and shows iOS, and the view is gone.
 * The mode's other cover (iOS's display is off) is not this: it stays a text.
 *
 * <p>What it shows is {@link BootPainter}'s picture, as on the rooted mode's screen: the ten-part ring, a title, one
 * line for the stage, the seconds. In the ring's middle a frame sequence (BootPack) plays, driven by the ring's value
 * through {@link BootPlay}. The stage is read from the engine's log by {@link BootStageTail} on a thread of this view's
 * own, which also decodes the frames, one at a time, into a few bitmaps that are used again. Nothing here runs on the
 * UI thread but the drawing itself.
 *
 * <p>The opening is made by leaving a disc out of everything the view draws (clipOutPath), not by clearing it:
 * HostedScreenView is a SurfaceView below the window, whose hole is punched into the window, and what this view does
 * not draw lets that hole show. A CLEAR of the disc would need a hardware layer of this view's own, a full-screen
 * buffer for something that only runs for a boot, and a view without a layer (a software canvas) would clear nothing
 * the window can show. clipOutPath is a call of the same canvas for both, and needs no extra memory.
 *
 * <p>When the view is not shown (the screen is left without a small window), it draws and reads nothing: the guest is
 * booting and needs the CPU.
 */
final class BootView extends View implements BootPainter.Scene {
    /** Told when the view has ended its opening and is gone. */
    interface Gone {
        void onGone(BootView view);
    }

    private static final String TAG = "hosted";
    private static final int MSG_LOAD = 1, MSG_TAIL = 2, MSG_DECODE = 3, MSG_RECYCLE = 4;
    /** The log is looked at this often, in ms. */
    private static final long TAIL_MS = 250;
    /** A screen made later than this after the run began was opened again mid-boot: it does not replay the boot. */
    private static final long REOPENED_MS = 2500;
    /** The time between two pictures while something moves fast, during the part-by-part creep, and while all is still. */
    private static final long FAST_MS = 33, CREEP_MS = 100, STILL_MS = 250;
    /** A bitmap is not written to for this long after it was drawn: the renderer reads it a frame or two later. */
    private static final long RECENT_MS = 80;
    private static final int SLOTS = 8;
    private static final int MAX_FAILS = 8;

    /** One bitmap of the set, and which frame it holds. Under {@link #lock}, but for the pixels. */
    private static final class Slot {
        Bitmap bitmap;
        int frame = -1;
        boolean ready;
        boolean decoding;
        long drawnAt;
    }

    private final BootStageTail tail;
    private final Gone gone;
    private final Object lock = new Object();
    private final Slot[] slots = new Slot[SLOTS];
    private final int[] pending = new int[8];
    private int pendingCount;
    private final BootPainter painter = new BootPainter();
    private final BootPainter.Motion motionNow = new BootPainter.Motion();
    private final RootedBootMotion motion = new RootedBootMotion();
    private final Paint scenePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF sceneSquare = new RectF();
    private final Runnable redraw = this::invalidate;
    private final Runnable finishNow = this::finish;

    private HandlerThread thread;
    private Handler bg;
    private volatile boolean finished;
    private volatile BootPack pack;
    private volatile boolean packFailed;
    private volatile boolean tailRead;
    /** The window of frames that are wanted now; the decoder drops a request outside it. */
    private volatile int wantLow, wantHigh;
    private volatile int keepFrame = -1;
    private volatile boolean starved;
    private volatile int fails;

    // UI thread only from here
    private BootPlay play;
    private boolean snapped, snapPlay, reopened;
    private long firstDrawAt, openedAt;
    private boolean small;
    private float cornerRadius = -1f;
    private int cornerSide;
    private RootedBootFrame.Picture picture;
    private int pictureStage = -1;
    private long pictureSeconds = -1;
    private Bitmap frameA, frameB;
    private float frameFraction;

    BootView(Context context, File engineLog, Gone gone) {
        super(context);
        this.tail = new BootStageTail(engineLog);
        this.gone = gone;
        setWillNotDraw(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        motionNow.holeByClip = true;
        motionNow.black = 1f;
    }

    // ---- what the screen asks ------------------------------------------------------------------------------------

    /** iOS drew its first frame: the opening begins (after its short delay) and the view is gone when it is done. */
    void open() {
        if (openedAt != 0 || finished) {
            return;
        }
        openedAt = SystemClock.elapsedRealtime();
        if (bg != null) {
            bg.removeMessages(MSG_TAIL);
        }
        Log.i(TAG, "boot: iOS drew its first frame " + (HostedService.runAgeMs() / 1000) + " s after the start, opening");
        invalidate();
    }

    /** The opening has begun (or is done): iOS's picture is on its way to show. */
    boolean opening() {
        return openedAt != 0;
    }

    /** In the small window (picture-in-picture): the ring and the picture sit in its middle, without texts. */
    void setSmall(boolean small) {
        if (this.small != small) {
            this.small = small;
            invalidate();
        }
    }

    /** Ends the threads and frees the bitmaps; the view is not used afterwards. Safe more than once. */
    void release() {
        if (finished) {
            return;
        }
        finished = true;
        removeCallbacks(redraw);
        removeCallbacks(finishNow);
        shutDown();
    }

    // ---- life ----------------------------------------------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (finished) {
            return;
        }
        if (thread == null) {
            // not a background priority: the guest fills the cores while it boots, and a picture that comes late stutters
            thread = new HandlerThread("asoft-boot", Process.THREAD_PRIORITY_DEFAULT);
            thread.start();
            bg = new Handler(thread.getLooper(), this::handle);
            bg.sendEmptyMessage(MSG_LOAD);
        }
        readCorner(getRootWindowInsets());
        if (isShown()) {
            startWork();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopWork();
        super.onDetachedFromWindow();
        // the view left the window for good (the screen was destroyed, or the opening ended)
        release();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (finished) {
            return;
        }
        if (isVisible) {
            startWork();
        } else {
            stopWork();
        }
    }

    /** Reading the log and drawing begin (again). */
    private void startWork() {
        if (bg != null && openedAt == 0) {
            bg.removeMessages(MSG_TAIL);
            bg.sendEmptyMessage(MSG_TAIL);
        }
        invalidate();
    }

    /** Nothing is read or drawn while the view is not shown. */
    private void stopWork() {
        removeCallbacks(redraw);
        if (bg != null) {
            bg.removeMessages(MSG_TAIL);
        }
    }

    private void shutDown() {
        Handler h = bg;
        HandlerThread t = thread;
        bg = null;
        thread = null;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
            // the bitmaps are freed by the thread that writes to them, as its last work
            h.sendEmptyMessage(MSG_RECYCLE);
        }
        if (t != null) {
            t.quitSafely();
        }
    }

    /** The opening is done: the view leaves the screen. */
    private void finish() {
        if (finished) {
            return;
        }
        finished = true;
        removeCallbacks(redraw);
        setVisibility(View.GONE);
        shutDown();
        ViewGroup parent = getParent() instanceof ViewGroup ? (ViewGroup) getParent() : null;
        if (parent != null) {
            parent.removeView(this);
        }
        Log.i(TAG, "boot: the screen is gone");
        if (gone != null) {
            gone.onGone(this);
        }
    }

    // ---- touches -------------------------------------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // Taken while the screen is up; from the moment the round opening shows, iOS gets them
        return openedAt == 0 || SystemClock.elapsedRealtime() - openedAt < RootedBootMotion.REVEAL_DELAY_MS;
    }

    // ---- the corner ----------------------------------------------------------------------------------------------

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        readCorner(insets);
        return super.onApplyWindowInsets(insets);
    }

    /** The system's own corner radius where it names one (Android 12 and later), else the fallback of RootedBootMotion.corner. */
    private void readCorner(WindowInsets insets) {
        if (Build.VERSION.SDK_INT < 31 || insets == null) {
            return;
        }
        int[] positions = {RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT};
        int most = 0;
        for (int position : positions) {
            RoundedCorner c = insets.getRoundedCorner(position);
            if (c != null) {
                most = Math.max(most, c.getRadius());
            }
        }
        cornerRadius = most;
        cornerSide = Math.min(getWidth(), getHeight());
    }

    // ---- drawing -------------------------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (finished) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        int width = getWidth(), height = getHeight();
        if (firstDrawAt == 0) {
            firstDrawAt = now;
            reopened = HostedService.runAgeMs() > REOPENED_MS;
        }
        int stage = tail.stage();
        if (reopened && !snapped && tailRead) {
            // opened again mid-boot: the ring and the picture stand where the boot is, no replay from zero
            motion.jumpTo(now, stage);
            snapped = true;
            snapPlay = true;
        }
        float ring = motion.ring(now, stage);
        long shownMs = now - firstDrawAt;
        long drawsForMs = openedAt == 0 ? -1 : now - openedAt;
        float opening = RootedBootMotion.reveal(drawsForMs);

        BootPack loaded = pack;
        if (loaded != null && play == null) {
            play = new BootPlay(loaded);
            snapPlay = snapPlay || snapped;
        }
        boolean fast = false;
        frameA = null;
        frameB = null;
        frameFraction = 0f;
        if (play != null && fails < MAX_FAILS) {
            if (snapPlay) {
                play.snapTo(play.targetOf(ring));
                snapPlay = false;
            }
            play.tick(now, ring);
            fast = play.playing();
            chooseFrames(loaded, now);
        }

        BootPainter.Motion m = motionNow;
        m.ring = ring;
        m.logoScale = 1f;
        m.logoAlpha = RootedBootMotion.popAlpha(shownMs - RootedBootMotion.ARRIVE_MS);
        m.opening = opening;
        float edge = RootedBootMotion.edge(shownMs, drawsForMs);
        m.edge = edge * (1f - opening);
        m.arrive = RootedBootMotion.arrive(shownMs);
        m.turn = (now % 9000) * 360f / 9000f;
        int side = Math.min(width, height);
        m.corner = RootedBootMotion.corner(side, (int) cornerRadius, cornerSide > 0 ? cornerSide : side);
        m.small = small;
        painter.paint(canvas, width, height, null, this, pictureFor(stage, now), m);

        if (opening >= 1f) {
            // the layout is not changed from inside a draw
            post(finishNow);
            return;
        }
        fast = fast || motion.moving() || edge > 0f || RootedBootMotion.revealing(drawsForMs)
                || shownMs < RootedBootMotion.ARRIVE_MS + RootedBootMotion.POP_FADE_MS + FAST_MS
                || shownMs < RootedBootMotion.FADE_IN_MS + FAST_MS;
        long delay = fast ? FAST_MS : play != null && !play.whole() ? CREEP_MS : STILL_MS;
        removeCallbacks(redraw);
        postOnAnimationDelayed(redraw, delay);
    }

    private RootedBootFrame.Picture pictureFor(int stage, long now) {
        long seconds = HostedService.runAgeMs() / 1000;
        if (picture == null || stage != pictureStage || seconds != pictureSeconds) {
            picture = RootedBootFrame.picture(BootText.TITLE, BootText.caption(stage), stage, seconds);
            pictureStage = stage;
            pictureSeconds = seconds;
        }
        return picture;
    }

    /** Takes the two frames to draw, and asks for the ones that are not here yet. */
    private void chooseFrames(BootPack loaded, long now) {
        int a = play.frameA(), b = play.frameB();
        int high = Math.min(loaded.frames() - 1, b + 1);
        wantLow = a;
        wantHigh = high;
        Bitmap first = take(a, now);
        if (first != null) {
            keepFrame = a;
            starved = false;
        } else {
            // the decoder is late: the picture before stays
            first = take(keepFrame, now);
            starved = true;
        }
        frameA = first;
        if (b != a) {
            frameB = take(b, now);
            frameFraction = frameB == null ? 0f : play.fraction();
        }
        for (int f = a; f <= high; f++) {
            ask(f);
        }
    }

    /** The bitmap that holds {@code frame} if it is ready, marked as drawn now. */
    private Bitmap take(int frame, long now) {
        if (frame < 0) {
            return null;
        }
        synchronized (lock) {
            for (Slot s : slots) {
                if (s != null && s.ready && s.frame == frame) {
                    s.drawnAt = now;
                    return s.bitmap;
                }
            }
        }
        return null;
    }

    /** Asks the thread for {@code frame}, once, if it is not here. */
    private void ask(int frame) {
        Handler h = bg;
        if (h == null) {
            return;
        }
        synchronized (lock) {
            for (Slot s : slots) {
                if (s != null && s.frame == frame && s.ready) {
                    return;
                }
            }
            for (int i = 0; i < pendingCount; i++) {
                if (pending[i] == frame) {
                    return;
                }
            }
            if (pendingCount == pending.length) {
                return;
            }
            pending[pendingCount++] = frame;
        }
        h.sendMessage(Message.obtain(h, MSG_DECODE, frame, 0));
    }

    /**
     * The scene: frame A opaque under frame B at the fraction, both opaque pictures, so the blend is a true lerp. While
     * the picture fades in over black ({@code share} below 1) the two opacities are chosen so that the result is still
     * {@code share} of the lerp over the ground, which one pass of "A, then B over it" at {@code share} alone would not give.
     */
    @Override
    public void draw(Canvas canvas, float centreX, float centreY, float side, float share) {
        if (frameA == null) {
            return;
        }
        sceneSquare.set(centreX - side / 2f, centreY - side / 2f, centreX + side / 2f, centreY + side / 2f);
        float f = frameB == null ? 0f : frameFraction;
        float alphaB = share * f;
        float alphaA = alphaB >= 1f ? 0f : share * (1f - f) / (1f - alphaB);
        scenePaint.setAlpha(Math.round(255f * Math.min(1f, alphaA)));
        canvas.drawBitmap(frameA, null, sceneSquare, scenePaint);
        if (alphaB > 0f) {
            scenePaint.setAlpha(Math.round(255f * alphaB));
            canvas.drawBitmap(frameB, null, sceneSquare, scenePaint);
        }
    }

    // ---- the thread ----------------------------------------------------------------------------------------------

    private byte[] scratch;
    private final BitmapFactory.Options options = new BitmapFactory.Options();

    private boolean handle(Message msg) {
        switch (msg.what) {
            case MSG_LOAD:
                loadPack();
                return true;
            case MSG_TAIL:
                readTail();
                return true;
            case MSG_DECODE:
                decode(msg.arg1);
                return true;
            case MSG_RECYCLE:
                recycleAll();
                return true;
            default:
                return false;
        }
    }

    private void readTail() {
        if (finished || openedAt != 0 || tail.finished()) {
            return;
        }
        boolean changed = tail.poll(HostedService.logIsThisRuns());
        if (HostedService.logIsThisRuns()) {
            tailRead = true;
        }
        if (changed) {
            Log.i(TAG, "boot: stage " + tail.stage() + " at " + (HostedService.runAgeMs() / 1000) + " s");
        }
        Handler h = bg;
        if (h != null && !finished && !tail.finished()) {
            h.sendEmptyMessageDelayed(MSG_TAIL, TAIL_MS);
        }
    }

    private void loadPack() {
        BootPack p = null;
        AssetManager assets = getContext().getAssets();
        // mapped from the apk (the pack is stored, not compressed): its 5 MB stay out of the Java heap
        try (AssetFileDescriptor fd = assets.openFd(BootPack.ASSET); FileInputStream in = fd.createInputStream()) {
            FileChannel channel = in.getChannel();
            p = BootPack.parse(channel.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getLength()));
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "boot: the picture pack could not be mapped: " + e);
        }
        if (p == null) {
            try (InputStream in = assets.open(BootPack.ASSET)) {
                p = BootPack.parse(ByteBuffer.wrap(Io.readAll(in)));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                Log.i(TAG, "boot: the picture pack could not be read: " + e);
            }
        }
        if (p == null) {
            Log.i(TAG, "boot: no usable picture pack, the ring is drawn alone");
            packFailed = true;
            return;
        }
        scratch = new byte[p.longestFrame()];
        pack = p;
        Log.i(TAG, "boot: picture pack of " + p.frames() + " frames, " + p.parts() + " parts, " + p.side() + " px");
        postInvalidateOnAnimation();
    }

    private void decode(int frame) {
        BootPack p = pack;
        Slot slot;
        Bitmap reuse;
        synchronized (lock) {
            removePending(frame);
            if (finished || p == null || frame < wantLow || frame > wantHigh || frame >= p.frames()) {
                return;
            }
            for (Slot s : slots) {
                if (s != null && s.ready && s.frame == frame) {
                    return;
                }
            }
            slot = pickSlot(SystemClock.elapsedRealtime());
            if (slot == null) {
                return;
            }
            slot.decoding = true;
            slot.ready = false;
            slot.frame = -1;
            reuse = slot.bitmap;
        }
        Bitmap out = null;
        try {
            int n = p.readFrame(frame, scratch);
            options.inMutable = true;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            options.inBitmap = reuse;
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
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.i(TAG, "boot: frame " + frame + " could not be decoded: " + e);
        }
        synchronized (lock) {
            slot.decoding = false;
            if (out != null) {
                out.setHasAlpha(false);
                if (reuse != null && out != reuse) {
                    reuse.recycle();
                }
                slot.bitmap = out;
                slot.frame = frame;
                slot.ready = true;
                slot.drawnAt = 0;
                fails = 0;
            } else {
                fails++;
            }
        }
        if (starved) {
            postInvalidateOnAnimation();
        }
    }

    /** Under lock: a slot to write into, or null when every one is in use. */
    private Slot pickSlot(long now) {
        Slot best = null;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == null) {
                slots[i] = new Slot();
                return slots[i];
            }
        }
        for (Slot s : slots) {
            if (s.decoding) {
                continue;
            }
            if (s.frame < 0) {
                return s;
            }
            boolean inUse = (s.frame >= wantLow && s.frame <= wantHigh) || s.frame == keepFrame
                    || now - s.drawnAt < RECENT_MS;
            if (!inUse && (best == null || s.drawnAt < best.drawnAt)) {
                best = s;
            }
        }
        return best;
    }

    private void removePending(int frame) {
        for (int i = 0; i < pendingCount; i++) {
            if (pending[i] == frame) {
                pending[i] = pending[--pendingCount];
                return;
            }
        }
    }

    private void recycleAll() {
        synchronized (lock) {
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
    }

    /** Whether the scene could not be made, so the ring is drawn alone (for the log and the tests of the screen). */
    boolean sceneMissing() {
        return packFailed || fails >= MAX_FAILS;
    }
}
