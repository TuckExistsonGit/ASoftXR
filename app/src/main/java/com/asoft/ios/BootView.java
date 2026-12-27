package com.asoft.ios;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Canvas;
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
 * guest until its first frame, then a round opening grows from the ring's middle and shows iOS, and the view is gone
 * (iOS 7: the picture's robot slides a line aside and the whole screen slides out, as to unlock).
 * On a first start it stays over Apple's logo until iOS has made its app database (BootFirstRun); a tap opens it at once.
 * The mode's other cover (iOS's display is off) is not this: it stays a text.
 *
 * <p>What it shows is {@link BootPainter}'s picture, as on the rooted mode's screen: the ten-part ring, a title, one
 * line for the stage, the seconds. Each hosted system has its own story in the ring's middle (BootSet): iOS 27's, and the box
 * stories of macOS, watchOS and iOS 16. In the ring's middle a frame sequence (BootPack) plays by the clock
 * ({@link BootStory}: the stages do not move it). The stage is read from the engine's log by {@link BootStageTail} on a thread of this view's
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
final class BootView extends View {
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

    private final BootSet set;
    private final BootStageTail tail;
    /** macOS whose set turns its picture a quarter (rotate= 90 or 270): the guest is shown landscape. */
    private final boolean landscapeGuest;
    private final Gone gone;
    private final BootPainter painter = new BootPainter();
    private final BootPainter.Motion motionNow = new BootPainter.Motion();
    private final RootedBootMotion motion = new RootedBootMotion();
    private final BootScene scene = new BootScene();
    private final Runnable redraw = this::invalidate;
    private final Runnable finishNow = this::finish;

    private HandlerThread thread;
    private Handler bg;
    private volatile boolean finished;
    private volatile BootPack pack;
    private volatile boolean packFailed;
    private volatile boolean tailRead;
    private volatile BootFrames frames;

    // UI thread only from here
    private BootStory story;
    private boolean snapped, snapPlay, reopened, storyRefused;
    private long firstDrawAt, openedAt;
    /** When iOS drew its first frame; the opening begins then, or later on a first start. */
    private long frameAt;
    private String pictureLine;
    /** The run whose boot screen left the window before it opened (its age's zero, HostedService.runBeganAt); 0 for none. */
    private static long leftRun;
    /** This long after the first frame without a look at the log, and the screen opens. */
    private static final long UNREAD_MS = 3000;
    /** When the log last showed lsd at work, and the count it was seen by (the tail's thread writes). */
    private volatile long busyAt;
    private int busyReports;
    private boolean small;
    private float cornerRadius = -1f;
    private int cornerSide;
    private RootedBootFrame.Picture picture;
    private int pictureStage = -1;
    private long pictureSeconds = -1;

    BootView(Context context, File engineLog, HostedSystem system, Gone gone) {
        super(context);
        this.set = BootSet.of(system);
        this.tail = new BootStageTail(engineLog, set.mac, system.watch());
        this.landscapeGuest = set.mac && guestLandscape(context, system);
        this.gone = gone;
        setWillNotDraw(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        motionNow.holeByClip = true;
        motionNow.black = 1f;
    }

    /** Whether the set turns the guest's picture by a quarter turn, as the rooted screen reads it (RootedBootFrame.setTurn). */
    private static boolean guestLandscape(Context context, HostedSystem system) {
        File image = new File(context.getFilesDir(), system.id + "/image");
        int turn = RootedBootFrame.setTurn(null, RootedBootFrame.head(new File(image, "overlay/userland/xnuhost.conf")),
                RootedBootFrame.head(new File(image, "xnuhost.conf")));
        return turn % 2 == 1;
    }

    // ---- what the screen asks ------------------------------------------------------------------------------------

    /** iOS drew its first frame: the opening begins (after its short delay) and the view is gone when it is done. */
    void open() {
        if (openedAt != 0 || frameAt != 0 || finished) {
            return;
        }
        frameAt = SystemClock.elapsedRealtime();
        boolean holds = !tailRead || tail.firstRun.holds(0);
        Log.i(TAG, "boot: iOS drew its first frame " + (HostedService.runAgeMs() / 1000) + " s after the start"
                + (holds ? "; held while iOS makes its app database (a first start)" : ""));
        if (!holds) {
            reveal("the first frame");
        }
        invalidate();
    }

    /** Whether the first frame is there and the screen is kept over it (a first start). */
    private boolean held() {
        return frameAt != 0 && openedAt == 0;
    }

    /** Whether this run's boot screen went with its window before it opened: a screen opened again looks whether it is still needed. */
    static boolean leftUnopened() {
        return leftRun != 0 && leftRun == HostedService.runBeganAt();
    }

    private void reveal(String why) {
        if (openedAt != 0 || finished) {
            return;
        }
        openedAt = SystemClock.elapsedRealtime();
        leftRun = 0;
        if (bg != null) {
            bg.removeMessages(MSG_TAIL);
        }
        Log.i(TAG, "boot: opening " + (HostedService.runAgeMs() / 1000) + " s after the start: " + why);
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
        if (openedAt == 0) {
            leftRun = HostedService.runBeganAt();
        }
        removeCallbacks(redraw);
        removeCallbacks(finishNow);
        stopFrames();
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
            tailRead = tail.finished();      // what was read before the view was hidden is old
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

    private void stopFrames() {
        BootFrames f = frames;
        if (f != null) {
            f.stop();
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
        stopFrames();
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
        if (held() && e.getActionMasked() == MotionEvent.ACTION_UP) {
            reveal("a tap");
            return true;
        }
        // Taken while the screen is up; from the moment the round opening shows, iOS gets them
        return openedAt == 0 || SystemClock.elapsedRealtime() - openedAt < (set.slides ? RootedBootMotion.SLIDE_AT_MS
                : RootedBootMotion.REVEAL_DELAY_MS);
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
        if (held() && (tailRead ? !tail.firstRun.holds(now - Math.max(frameAt, busyAt)) : now - frameAt > UNREAD_MS)) {
            reveal(tail.firstRun.building() ? "the log is silent" : "no app database is being made");
        }
        if (reopened && !snapped && tailRead) {
            // opened again mid-boot: the ring and the picture stand where the boot is, no replay from zero
            motion.jumpTo(now, stage);
            snapped = true;
            snapPlay = true;
        }
        float ring = motion.ring(now, stage);
        long shownMs = now - firstDrawAt;
        long drawsForMs = openedAt == 0 ? -1 : now - openedAt;
        float opening = set.slides ? RootedBootMotion.slide(drawsForMs) : RootedBootMotion.reveal(drawsForMs);

        BootPack loaded = pack;
        if (loaded != null && story == null && !storyRefused) {
            try {
                // iOS 27's "after" ends as it began, so it can play again; a box story's pack brings a part 10 for the wait
                story = new BootStory(loaded, BootStory.ROOTLESS_HOLD_MS, false, !set.box);
            } catch (IllegalArgumentException e) {
                storyRefused = true;
                Log.i(TAG, "boot: the picture pack is not the story's: " + e.getMessage());
            }
            snapPlay = snapPlay || snapped;
        }
        boolean fast = false;
        scene.set(null, null, 0f);
        BootFrames fr = frames;
        if (story != null && fr != null && !fr.broken()) {
            if (snapPlay) {
                story.snapToAge(HostedService.runAgeMs());
                snapPlay = false;
            }
            if (drawsForMs >= 0 && story.hasOpening()) {
                story.open(drawsForMs);
            } else {
                story.tick(now, ring, false);
            }
            fast = story.moving();
            fr.choose(story.frameA(), story.frameB(), story.frameAhead(), now, scene, story.fraction());
        }

        BootPainter.Motion m = motionNow;
        m.ring = ring;
        m.logoScale = 1f;
        m.logoAlpha = RootedBootMotion.popAlpha(shownMs - RootedBootMotion.ARRIVE_MS);
        m.opening = opening;
        float edge = RootedBootMotion.edge(shownMs, drawsForMs);
        // the light along the edges belongs to the dark ground: on iOS 7's light sky it goes
        m.edge = edge * (1f - opening) * (set.slides ? 1f - scene.param() : 1f);
        m.arrive = RootedBootMotion.arrive(shownMs);
        m.turn = (now % 9000) * 360f / 9000f;
        int side = Math.min(width, height);
        m.corner = RootedBootMotion.corner(side, (int) cornerRadius, cornerSide > 0 ? cornerSide : side);
        m.small = small;
        m.layout = set.layout(width, height, small, scene.param(), loaded, landscapeGuest);
        painter.paint(canvas, width, height, null, scene, pictureFor(stage, now), m);

        if (opening >= 1f) {
            // the layout is not changed from inside a draw
            post(finishNow);
            return;
        }
        fast = fast || motion.moving() || edge > 0f || RootedBootMotion.revealing(drawsForMs) || set.slides && drawsForMs >= 0
                || shownMs < RootedBootMotion.ARRIVE_MS + RootedBootMotion.POP_FADE_MS + FAST_MS
                || shownMs < RootedBootMotion.FADE_IN_MS + FAST_MS;
        long delay = fast ? FAST_MS : story != null && story.creeping() ? CREEP_MS : STILL_MS;
        removeCallbacks(redraw);
        postOnAnimationDelayed(redraw, delay);
    }

    private RootedBootFrame.Picture pictureFor(int stage, long now) {
        long seconds = HostedService.runAgeMs() / 1000;
        String line = tail.firstRun.caption(stage, set.caption(stage), held());
        if (picture == null || stage != pictureStage || seconds != pictureSeconds || !line.equals(pictureLine)) {
            picture = RootedBootFrame.picture(set.title, line, stage, seconds);
            pictureLine = line;
            pictureStage = stage;
            pictureSeconds = seconds;
        }
        return picture;
    }

    // ---- the thread ----------------------------------------------------------------------------------------------

    private boolean handle(Message msg) {
        switch (msg.what) {
            case MSG_LOAD:
                loadPack();
                return true;
            case MSG_TAIL:
                readTail();
                return true;
            case MSG_DECODE:
                if (frames != null) {
                    frames.decode(msg.arg1);
                }
                return true;
            case MSG_RECYCLE:
                if (frames != null) {
                    frames.release();
                }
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
        if (tail.firstRun.reports() != busyReports) {
            busyReports = tail.firstRun.reports();
            busyAt = SystemClock.elapsedRealtime();
        }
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
        try (AssetFileDescriptor fd = assets.openFd(set.pack); FileInputStream in = fd.createInputStream()) {
            FileChannel channel = in.getChannel();
            p = BootPack.parse(channel.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getLength()));
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "boot: the picture pack could not be mapped: " + e);
        }
        if (p == null) {
            try (InputStream in = assets.open(set.pack)) {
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
        BootFrames made = new BootFrames(new BootPack[] {p}, id -> {
            Handler h = bg;
            if (h != null) {
                h.sendMessage(Message.obtain(h, MSG_DECODE, id, 0));
            }
        }, RECENT_MS, 8);
        made.onLate(this::postInvalidateOnAnimation);
        frames = made;
        pack = p;
        Log.i(TAG, "boot: picture pack of " + p.frames() + " frames, " + p.parts() + " parts, " + p.side() + " px");
        postInvalidateOnAnimation();
    }

    /** Whether the scene could not be made, so the ring is drawn alone (for the log and the tests of the screen). */
    boolean sceneMissing() {
        return packFailed || (frames != null && frames.broken());
    }
}
