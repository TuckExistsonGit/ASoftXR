package com.asoft.ios;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.FrameLayout;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;

/**
 * The tree the first run plants and the what's new screen lets outgrow its jar: the frames of boot-orchard.pack with the app's
 * own four apples on them, one per system, named, red where the system can run here and green where not. A tap opens an apple:
 * the tree steps back and the system's device comes out of it ({@link #open}). The frame loader is the boot screens'
 * (BootFrames); it draws and decodes only while the view is shown.
 */
final class OrchardStage extends FrameLayout {
    interface Host {
        /** The tree stands (once). */
        void grown();

        /** Apple @i was tapped. */
        void apple(int i);

        /** A tap on the waiting seed or beside the apples. */
        void elsewhere();
    }

    /** The apples' order on the tree, by the pack's hooks: the two low ones at the sides, then the two in the crown. */
    static final HostedSystem[] SYSTEMS = {HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16};
    private static final int[][] TINTS = {HostedPanel.TINT, MacHomeSystem.TINT, HostedGuestPanel.TINT_WATCH, HostedGuestPanel.TINT_16};

    private static final String TAG = "orchard", PACK = "boot/boot-orchard.pack", TRACK = "boot/boot-orchard.track";
    private static final int MSG_LOAD = 1, MSG_DECODE = 2, MSG_RECYCLE = 3;
    private static final long RECENT_MS = 80;
    /** The frame the pack was drawn in, in 1/1000 of the ring's radius: 1080 x 1440 px at a radius of 450. */
    private static final float WIDE = 2400f, TALL = 3200f;
    /** The apple's picture: its side in scene units, and how far down its stalk's top is. */
    private static final float APPLE_SIDE = 49.33f, STALK = 0.115f;
    /** An apple comes out in this time, each after the one before; it reddens after it. */
    private static final long POP_MS = 420, NEXT_MS = 170, REDDEN_MS = 700, OPEN_MS = 460;

    private final Host host;
    private final boolean still;
    private final BootScene scene = new BootScene();
    private final Paint apple = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), name = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final boolean[] there = {true, true, true, true}, ripe = new boolean[4];
    private final long[] ripeAt = new long[4], touchedAt = new long[4];
    private final View[] hit = new View[4], device = new View[4];
    private final float[] place = new float[3];
    private HandlerThread thread;
    private Handler bg;
    private volatile BootFrames frames;
    private volatile OrchardPlay play;
    private volatile OrchardTrack track;
    private volatile Bitmap green, red;
    private double aim = 1, snapTo = -1;
    private boolean running, told, hung;
    private int opened = -1, leaving = -1, glowOf = -1;
    private float glowR;
    private long openedAt, clock, clockAt;

    OrchardStage(Context c, Host host, boolean still) {
        super(c);
        this.host = host;
        this.still = still;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        name.setTypeface(Ui.SEMI);
        name.setColor(0xffffffff);
        name.setTextAlign(Paint.Align.CENTER);
        setOnClickListener(v -> host.elsewhere());
        setSoundEffectsEnabled(false);
        for (int i = 0; i < hit.length; i++) {
            final int k = i;
            View h = new View(c);
            h.setContentDescription(SYSTEMS[i].name);
            h.setVisibility(GONE);
            h.setOnClickListener(v -> {
                touchedAt[k] = SystemClock.uptimeMillis();
                host.apple(k);
            });
            hit[i] = h;
            addView(h, new LayoutParams(1, 1));
        }
    }

    /** True when the system's animations are off (the developer option, or "remove animations"). */
    static boolean animationsOff(Context c) {
        try {
            return android.provider.Settings.Global.getFloat(c.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) <= 0f;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---- what the screens say ------------------------------------------------------------------------------------

    /** Lets the tree grow up to @parts (OrchardPlay). */
    void grow(double parts) {
        aim = Math.max(aim, parts);
        OrchardPlay p = play;
        if (p != null) {
            p.aim(aim);
        }
        if (missing && aim >= OrchardPlay.GROWN) {
            post(this::bare);
        }
        invalidate();
    }

    /** Puts the tree there at once. */
    void stand(double parts) {
        aim = snapTo = parts;
        OrchardPlay p = play;
        if (p != null) {
            p.snap(parts);
        }
        invalidate();
    }

    /** Which apples this tree bears at all (a build without a system has no apple for it). */
    void bears(int i, boolean yes) {
        there[i] = yes;
    }

    /** Apple @i is red (its system can run here), after @delayMs of being seen green; red from the start with a negative one. */
    void ripen(int i, long delayMs) {
        ripe[i] = true;
        ripeAt[i] = delayMs;
        invalidate();
    }

    /** What a screen reader says for apple @i. */
    void describe(int i, String words) {
        hit[i].setContentDescription(words);
    }

    int opened() {
        return opened;
    }

    /** The tree steps back and apple @i's device stands in front of it; -1: back to the tree. */
    void open(int i) {
        if (i == opened) {
            return;
        }
        leaving = opened;
        opened = i;
        openedAt = SystemClock.uptimeMillis();
        if (i >= 0 && device[i] == null) {
            View d;
            if (SYSTEMS[i].mac()) {
                MacView m = new MacView(getContext());
                m.setTint(TINTS[i]);
                d = m;
            } else {
                d = new DeviceView(getContext(), i == 2 ? DeviceView.WATCH : i == 3 ? DeviceView.NOTCH : DeviceView.ISLAND, TINTS[i]);
            }
            // as on the home screen: the system's own wash with its number
            ((ShotDevice) d).setLabel(ScreenLook.label(SYSTEMS[i].name));
            ((ShotDevice) d).show(null, true, ripe[i]);
            // a device cannot be drawn before it has its size; onDraw shows it
            d.setVisibility(INVISIBLE);
            // drawn once into a picture of its own, which then grows and shrinks
            d.setLayerType(LAYER_TYPE_HARDWARE, null);
            device[i] = d;
            addView(d, new LayoutParams(1, 1, android.view.Gravity.CENTER));
            sizeDevice(i, getWidth(), getHeight());
        }
        for (int k = 0; k < hit.length; k++) {
            hit[k].setVisibility(hung && there[k] && opened < 0 ? VISIBLE : GONE);
        }
        invalidate();
    }

    // ---- places --------------------------------------------------------------------------------------------------

    /** Pixels per 1/1000 of the ring's radius: the pack's whole frame fits the view. */
    private float unit() {
        return Math.min(getWidth() / WIDE, getHeight() / TALL);
    }

    private void sizeDevice(int i, int w, int h) {
        View d = device[i];
        if (d == null || w <= 0) {
            return;
        }
        float dh, dw;
        if (SYSTEMS[i].mac()) {
            dw = Math.min(w * 0.94f, h * 0.8f * MacView.ASPECT);
            dh = dw / MacView.ASPECT;
        } else if (i == 2) {
            dh = Math.min(h * 0.74f, w * 0.72f * 1.62f);
            dw = dh / 1.62f;
        } else {
            dh = Math.min(h * 0.9f, w * 0.7f / 0.488f);
            dw = dh * 0.488f + Ui.dp(getContext(), 4);
        }
        d.setLayoutParams(new LayoutParams(Math.round(dw), Math.round(dh), android.view.Gravity.CENTER));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        post(() -> {
            for (int i = 0; i < device.length; i++) {
                sizeDevice(i, getWidth(), getHeight());
            }
            if (hung) {
                hang();
            }
        });
    }

    /** Puts the four touch targets over the apples. */
    private void hang() {
        OrchardTrack t = track;
        if (t == null) {
            return;
        }
        hung = true;
        float u = unit();
        for (int i = 0; i < hit.length; i++) {
            float[] p = t.hook(i);
            float drawn = p[2] * u * APPLE_SIDE;
            // at least a finger wide on a small screen
            int side = Math.max(Ui.dp(getContext(), 46), Math.round(drawn));
            LayoutParams lp = new LayoutParams(side, side);
            lp.leftMargin = Math.round(getWidth() / 2f + p[0] * u - side / 2f);
            lp.topMargin = Math.round(getHeight() / 2f + p[1] * u + drawn * (0.5f - STALK) - side / 2f);
            hit[i].setLayoutParams(lp);
            hit[i].setVisibility(there[i] && opened < 0 ? VISIBLE : GONE);
        }
    }

    // ---- drawing -------------------------------------------------------------------------------------------------

    private static float ease(float t) {
        float x = 1f - Math.max(0f, Math.min(1f, t));
        return 1f - x * x * x;
    }

    /** Ends at 1 a little past it first, as a thing that springs out. */
    static float spring(float t) {
        if (t <= 0f) {
            return 0f;
        }
        if (t >= 1f) {
            return 1f;
        }
        float y = t - 1f;
        return 1f + 2.7f * y * y * y + 1.7f * y * y;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        OrchardPlay p = play;
        BootFrames f = frames;
        long now = SystemClock.uptimeMillis();
        if (p == null || f == null) {
            return;
        }
        // the picture's own clock: it waits for a frame that is late. By the wall's clock a slow phone would want the next frame
        // before the last one is decoded, for ever, and show none
        if (!f.starved() || f.broken()) {
            clock += clockAt == 0 ? 0 : Math.min(BootPlay.MAX_STEP_MS, now - clockAt);
            clockAt = now;
        }
        p.tick(clock);
        f.choose(p.frameA(), p.frameB(), p.frameAhead(), SystemClock.elapsedRealtime(), scene, p.fraction());
        float in = still ? 1f : ease((now - openedAt) / (float) OPEN_MS), back = opened >= 0 ? in : leaving >= 0 ? 1f - in : 0f;
        int front = opened >= 0 ? opened : leaving;
        float u = unit(), cx = getWidth() / 2f, cy = getHeight() / 2f;
        OrchardTrack t = track;
        int saved = canvas.save();
        if (back > 0f && t != null) {
            // the tree steps back and the opened apple comes to the middle
            float[] h = t.hook(front);
            float ax = h[0] * u, ay = (h[1] + h[2] * APPLE_SIDE * 0.5f) * u, z = 1f + 0.5f * back;
            canvas.translate(-ax * back * z * 0.8f, -ay * back * z * 0.8f);
            canvas.scale(z, z, cx, cy);
        }
        float share = 1f - back;
        if (share > 0f) {
            scene.draw(canvas, cx, cy, u * 1000f * BootPainter.SCENE_SIDE, share);
        }
        long grown = p.grownFor(clock);
        // no apple hangs in the air before the tree's first frame is there
        if (share > 0f && (scene.hasPicture() || f.broken()) && t != null && green != null && red != null) {
            for (int i = 0; i < SYSTEMS.length; i++) {
                if (there[i]) {
                    apple(canvas, i, p, t, grown, now, cx, cy, u, share);
                }
            }
        }
        canvas.restoreToCount(saved);
        if (back > 0f) {
            // the system's own light behind its device, gone before the view's edge
            float r = Math.min(cx, cy);
            if (glowOf != front || glowR != r) {
                glowOf = front;
                glowR = r;
                glow.setShader(new RadialGradient(cx, cy, r, new int[] {(TINTS[front][1] & 0xffffff) | 0x70000000, (TINTS[front][2] & 0xffffff) | 0x38000000,
                        TINTS[front][2] & 0xffffff}, new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            }
            glow.setAlpha(Math.round(255 * back));
            canvas.drawCircle(cx, cy, r, glow);
        }
        for (int i = 0; i < device.length; i++) {
            if (device[i] == null) {
                continue;
            }
            // it grows out of its apple and goes back into it, whole all the way (no fading: that would need a layer of its own)
            float e = i == opened ? in : i == leaving ? 1f - in : 0f;
            float grow = i == opened && !still ? spring((now - openedAt) / (float) OPEN_MS) : e;
            float[] h = t == null ? null : t.hook(i);
            device[i].setTranslationX(h == null ? 0f : h[0] * u * (1f - e));
            device[i].setTranslationY(h == null ? 0f : (h[1] + h[2] * APPLE_SIDE * 0.5f) * u * (1f - e));
            device[i].setScaleX(0.1f + 0.9f * grow);
            device[i].setScaleY(0.1f + 0.9f * grow);
            int seen = e > 0.02f && device[i].getWidth() > 1 ? VISIBLE : INVISIBLE;
            if (device[i].getVisibility() != seen) {
                device[i].setVisibility(seen);
            }
        }
        if (grown >= 0 && !told && getWidth() > 0) {
            told = true;
            post(() -> {
                hang();
                host.grown();
            });
        }
        // an opened device stands still: nothing is drawn again until it closes (its last frame is the one with the spring at its end)
        boolean settled = opened >= 0 && now - openedAt > OPEN_MS && device[opened] != null && device[opened].getVisibility() == VISIBLE;
        if (running && !still && !settled) {
            postInvalidateOnAnimation();
        }
    }

    private void apple(Canvas canvas, int i, OrchardPlay p, OrchardTrack t, long grown, long now, float cx, float cy, float u, float share) {
        float size, words;
        if (grown >= 0) {
            float[] h = t.hook(i);
            System.arraycopy(h, 0, place, 0, 3);
            size = i == 0 ? 1f : spring((grown - (i - 1) * NEXT_MS) / (float) POP_MS);
            words = Math.max(0f, Math.min(1f, (grown - i * NEXT_MS - 200) / 300f));
        } else if (i == 0 && !p.waiting() && t.first(p.frameA(), p.frameB(), p.fraction(), place)) {
            size = 1f;
            words = 0f;
        } else {
            return;
        }
        float side = place[2] * u * APPLE_SIDE * size;
        if (side < 1f) {
            return;
        }
        float redness = !ripe[i] ? 0f : ripeAt[i] < 0 ? 1f : grown < 0 ? 0f : Math.max(0f, Math.min(1f, (grown - ripeAt[i]) / (float) REDDEN_MS));
        if (still && ripe[i]) {
            redness = 1f;
        }
        // it plumps as it reddens, hangs in the air a little and swings when it is touched
        side *= 1f + 0.09f * (float) Math.sin(Math.PI * (ripeAt[i] < 0 ? 0f : redness));
        float since = (now - touchedAt[i]) / 1000f;
        float swing = still ? 0f : (float) (1.6 * Math.sin(now / 900.0 + i * 1.7) + (since < 2f ? 13 * Math.exp(-2.6 * since) * Math.sin(since * 11) : 0));
        float x = cx + place[0] * u, y = cy + place[1] * u;
        int s = canvas.save();
        canvas.rotate(swing, x, y);
        box.set(x - side / 2f, y - side * STALK, x + side / 2f, y + side * (1f - STALK));
        apple.setAlpha(Math.round(255 * share));
        canvas.drawBitmap(redness >= 1f ? red : green, null, box, apple);
        if (redness > 0f && redness < 1f) {
            apple.setAlpha(Math.round(255 * share * redness));
            canvas.drawBitmap(red, null, box, apple);
        }
        if (words > 0f) {
            name.setTextSize(side * 0.19f);
            name.setShadowLayer(side * 0.05f, 0, side * 0.01f, 0x99000000);
            // a green one's name is fainter: the colour alone does not say it
            name.setAlpha(Math.round(255 * share * words * (0.6f + 0.4f * redness)));
            canvas.drawText(SYSTEMS[i].name, x, y + side * 0.56f, name);
        }
        canvas.restoreToCount(s);
    }

    // ---- the frames' thread, as the boot screens' -------------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (thread == null) {
            thread = new HandlerThread("asoft-orchard", Process.THREAD_PRIORITY_DEFAULT);
            thread.start();
            bg = new Handler(thread.getLooper(), this::handle);
            bg.sendEmptyMessage(MSG_LOAD);
        }
        running = isShown();
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        Handler h = bg;
        HandlerThread t = thread;
        bg = null;
        thread = null;
        BootFrames f = frames;
        if (f != null) {
            f.stop();
        }
        if (h != null) {
            h.removeCallbacksAndMessages(null);
            // the bitmaps are freed by the thread that writes to them, as its last work
            h.sendEmptyMessage(MSG_RECYCLE);
        }
        if (t != null) {
            t.quitSafely();
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        running = isVisible;
        if (isVisible) {
            invalidate();
        }
    }

    private boolean handle(Message m) {
        BootFrames f = frames;
        if (m.what == MSG_LOAD) {
            load();
        } else if (m.what == MSG_DECODE && f != null) {
            f.decode(m.arg1);
        } else if (m.what == MSG_RECYCLE && f != null) {
            f.release();
        }
        return true;
    }

    private void load() {
        AssetManager assets = getContext().getAssets();
        BootPack p = null;
        try (AssetFileDescriptor fd = assets.openFd(PACK); FileInputStream in = fd.createInputStream()) {
            p = BootPack.parse(in.getChannel().map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getLength()));
        } catch (IOException | RuntimeException e) {
            Log.i(TAG, "the pack could not be mapped: " + e);
        }
        OrchardTrack t = null;
        Bitmap g = null, r = null;
        try {
            if (p == null) {
                try (InputStream in = assets.open(PACK)) {
                    p = BootPack.parse(ByteBuffer.wrap(Io.readAll(in)));
                }
            }
            if (OrchardPlay.fits(p)) {
                try (InputStream in = assets.open(TRACK)) {
                    t = OrchardTrack.parse(new String(Io.readAll(in), StandardCharsets.UTF_8), p.frames());
                }
            }
            try (InputStream in = assets.open("boot/orchard-apple-green.webp")) {
                g = BitmapFactory.decodeStream(in);
            }
            try (InputStream in = assets.open("boot/orchard-apple-red.webp")) {
                r = BitmapFactory.decodeStream(in);
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.i(TAG, "the tree could not be read: " + e);
        }
        if (!OrchardPlay.fits(p) || t == null || g == null || r == null) {
            // no picture: the screens still work by their words and buttons
            Log.i(TAG, "no usable tree, nothing is drawn");
            post(() -> {
                missing = true;
                if (aim >= OrchardPlay.GROWN) {
                    bare();
                }
            });
            return;
        }
        BootFrames made = new BootFrames(new BootPack[] {p}, id -> {
            Handler h = bg;
            if (h != null) {
                h.sendMessage(Message.obtain(h, MSG_DECODE, id, 0));
            }
        }, RECENT_MS, 8);
        made.onLate(this::postInvalidateOnAnimation);
        final BootPack pk = p;
        final OrchardTrack tr = t;
        final Bitmap gr = g, re = r;
        post(() -> {
            OrchardPlay made2 = new OrchardPlay(pk, still);
            if (snapTo > 0) {
                made2.snap(snapTo);
            }
            made2.aim(aim);
            green = gr;
            red = re;
            track = tr;
            frames = made;
            play = made2;
            invalidate();
        });
    }

    private boolean missing;

    /** The pictures could not be read: whoever waits for the tree goes on without it. */
    private void bare() {
        if (!told) {
            told = true;
            host.grown();
        }
    }

    /** True when the pictures could not be read, so that nobody waits for them. */
    boolean missing() {
        return missing;
    }
}
