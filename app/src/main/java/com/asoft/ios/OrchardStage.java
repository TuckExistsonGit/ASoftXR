package com.asoft.ios;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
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
 * own apples on them, one per system, named, red where the system can run here and green where not; three more, golden, hide in
 * the leaves (the experiments). Ripe ones come down when the tree is shaken ({@link #shake}): they fall, roll the way the phone
 * leans ({@link OrchardFall}) and can be picked up and thrown. A tap opens an apple: the tree steps back and the system's device
 * comes out of it ({@link #open}); a fallen one stays that device, small, where the apple lay. The frame loader is the boot
 * screens' (BootFrames); it draws and decodes only while the view is shown.
 */
final class OrchardStage extends FrameLayout {
    interface Host {
        /** The tree stands (once). */
        void grown();

        /** Apple @i was tapped. */
        void apple(int i);

        /** A tap on the waiting seed or beside the apples. */
        void elsewhere();

        /** The phone was shaken. */
        void shaken();
    }

    /** The apples' order on the tree, by the pack's hooks: the two low ones at the sides, then the two in the crown; after
     *  them the ones hidden in the leaves, seen only once they fall. */
    static final HostedSystem[] SYSTEMS = {HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16,
            HostedSystem.IOS7, HostedSystem.DUO, HostedSystem.VISIONOS};
    /** How many of them hang in sight. */
    static final int HANGING = OrchardTrack.HOOKS;
    private static final int COUNT = SYSTEMS.length;
    private static final int[][] TINTS = {HostedPanel.TINT, MacHomeSystem.TINT, HostedGuestPanel.TINT_WATCH, HostedGuestPanel.TINT_16,
            HostedGuestPanel.TINT_7, HostedGuestPanel.TINT_DUO, HostedGuestPanel.TINT_VISION};
    private static final int[] DEVICES = {DeviceView.ISLAND, DeviceView.MAC, DeviceView.WATCH, DeviceView.NOTCH, DeviceView.HOME,
            DeviceView.DUO, DeviceView.VISION};
    private static final HomeSystem.Device[] SMALL = {HomeSystem.Device.IPHONE, HomeSystem.Device.MAC, HomeSystem.Device.WATCH,
            HomeSystem.Device.IPHONE_NOTCH, HomeSystem.Device.IPHONE_HOME, HomeSystem.Device.DUO, HomeSystem.Device.VISION};
    /** Where the hidden ones sit in the leaves, as a hook is written. */
    private static final float[][] LEAVES = {{-430, -330, 8.4f}, {20, -560, 8.4f}, {450, -350, 8.4f}};

    private static final String TAG = "orchard", PACK = "boot/boot-orchard.pack", TRACK = "boot/boot-orchard.track";
    private static final int MSG_LOAD = 1, MSG_DECODE = 2, MSG_RECYCLE = 3;
    private static final long RECENT_MS = 80;
    /** The frame the pack was drawn in, in 1/1000 of the ring's radius: 1080 x 1440 px at a radius of 450. */
    private static final float WIDE = 2400f, TALL = 3200f;
    /** The apple's picture: its side in scene units, and how far down its stalk's top is. */
    private static final float APPLE_SIDE = 49.33f, STALK = 0.115f;
    /** An apple comes out in this time, each after the one before; it reddens after it. */
    private static final long POP_MS = 420, NEXT_MS = 170, REDDEN_MS = 700, OPEN_MS = 460;
    /** The tree trembles this long; the first apple falls a little after it begins, each next one a little later. */
    private static final long TREMBLE_MS = 1100, FALL_AFTER_MS = 180, FALL_NEXT_MS = 130;
    /** The apple in its picture: its radius and how far under the stalk's top its middle is, in shares of the picture's side. */
    private static final float ROUND = 0.47f, MIDDLE = 0.435f;
    private static final float RADIUS = 8.45f * APPLE_SIDE * ROUND;
    /** The ground is this far over the view's lower edge, so that the apples keep off the words. */
    private static final float GROUND = 80f;
    /** The green apple's picture as a golden one. */
    private static final float[] GOLD = {1.35f, 0.42f, 0, 0, 8, 0.12f, 0.86f, 0, 0, 0, 0.05f, 0.05f, 0.45f, 0, 0, 0, 0, 0, 1, 0};

    private final Host host;
    private final boolean still;
    private final BootScene scene = new BootScene();
    private final Paint apple = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), name = new Paint(Paint.ANTI_ALIAS_FLAG),
            glow = new Paint(Paint.ANTI_ALIAS_FLAG), gold = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final boolean[] there = {true, true, true, true, false, false, false}, ripe = new boolean[COUNT], seen = new boolean[COUNT];
    private final long[] ripeAt = new long[COUNT], touchedAt = new long[COUNT];
    /** When an apple is to fall (0: it is not, -1: as soon as the tree stands) and when it did. */
    private final long[] fallAt = new long[COUNT], fellAt = new long[COUNT];
    private final View[] hit = new View[COUNT], device = new View[COUNT];
    private final MiniDevice[] small = new MiniDevice[COUNT];
    private final float[] place = new float[3], spot = new float[2];
    private final OrchardFall fall = new OrchardFall(COUNT, RADIUS);
    private final OrchardShake shake = new OrchardShake();
    private final SensorEventListener motion = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            felt(e.values[0], e.values[1], e.values[2]);
        }

        @Override
        public void onAccuracyChanged(Sensor s, int accuracy) {}
    };
    private float pullX, pullY = 1f;
    private long steppedAt, trembleAt, knockedAt;
    private boolean listening;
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
        gold.setColorFilter(new ColorMatrixColorFilter(GOLD));
        setOnClickListener(v -> host.elsewhere());
        setSoundEffectsEnabled(false);
        for (int i = 0; i < COUNT; i++) {
            MiniDevice m = new MiniDevice(c, SMALL[i]);
            m.setVisibility(GONE);
            m.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int[] sz = MiniDevice.sizeDp(SMALL[i]);
            small[i] = m;
            addView(m, new LayoutParams(Ui.dp(c, sz[0]), Ui.dp(c, sz[1])));
        }
        for (int i = 0; i < hit.length; i++) {
            final int k = i;
            View h = new View(c);
            h.setContentDescription(SYSTEMS[i].name);
            h.setVisibility(GONE);
            h.setOnClickListener(v -> {
                touchedAt[k] = SystemClock.uptimeMillis();
                host.apple(k);
            });
            if (!still) {
                h.setOnTouchListener(new Hand(k));
            }
            hit[i] = h;
            addView(h, new LayoutParams(1, 1));
        }
    }

    /** A finger on apple @i: a tap opens it; a drag picks a ripe one, carries it and throws it. */
    private final class Hand implements OnTouchListener {
        private final int i, slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private float fromX, fromY;
        private boolean carries;

        Hand(int i) {
            this.i = i;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            // the place in the stage: the touched view moves with its apple
            float x = v.getX() + e.getX(), y = v.getY() + e.getY(), u = unit();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    fromX = x;
                    fromY = y;
                    carries = false;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!carries && Math.hypot(x - fromX, y - fromY) > slop) {
                        if (!ripe[i]) {
                            // a green one holds on
                            if (SystemClock.uptimeMillis() - touchedAt[i] > 700) {
                                touchedAt[i] = SystemClock.uptimeMillis();
                            }
                            return true;
                        }
                        carries = true;
                        if (!fall.fallen(i)) {
                            fallAt[i] = 0;
                            let(i, 0);
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                    }
                    if (carries) {
                        fall.hold(i, (x - getWidth() / 2f) / u, (y - getHeight() / 2f) / u);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (carries) {
                        fall.letGo();
                    } else if (Math.hypot(x - fromX, y - fromY) <= slop) {
                        v.performClick();
                    }
                    carries = false;
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (carries) {
                        fall.letGo();
                    }
                    carries = false;
                    return true;
                default:
                    return true;
            }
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

    /** The tree is shaken: it trembles, and the ripe apples among @which fall, once it stands. */
    void shake(int... which) {
        int k = 0;
        for (int i : which) {
            if (i >= HANGING) {
                there[i] = true;
            }
            if (!there[i] || !ripe[i] || fall.fallen(i)) {
                continue;
            }
            // it trembles only when something comes down
            trembleAt = SystemClock.uptimeMillis();
            if (still) {
                fall.drop(i, 0, 0, 0);
                lay();
            } else {
                fallAt[i] = -1 - k++;
            }
        }
        invalidate();
    }

    /** Apple @i has left the tree. */
    boolean fallen(int i) {
        return fall.fallen(i);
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
            if (SYSTEMS[i].duo()) {
                // it unfolds, and on a phone that folds it bends with it
                d = new DuoHello(getContext(), still);
            } else if (SYSTEMS[i].mac()) {
                MacView m = new MacView(getContext());
                m.setTint(TINTS[i]);
                d = m;
            } else {
                d = new DeviceView(getContext(), DEVICES[i], TINTS[i]);
            }
            if (d instanceof ShotDevice) {
                // as on the home screen: the system's own wash with its number
                ((ShotDevice) d).setLabel(ScreenLook.label(SYSTEMS[i].name));
                ((ShotDevice) d).show(null, true, ripe[i]);
            }
            // a device cannot be drawn before it has its size; onDraw shows it
            d.setVisibility(INVISIBLE);
            // drawn once into a picture of its own, which then grows and shrinks
            if (!SYSTEMS[i].duo()) {
                d.setLayerType(LAYER_TYPE_HARDWARE, null);
            }
            device[i] = d;
            addView(d, new LayoutParams(1, 1, android.view.Gravity.CENTER));
            sizeDevice(i, getWidth(), getHeight());
        }
        if (i >= 0 && fall.fallen(i)) {
            seen[i] = true;
        }
        targets();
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
        } else if (SYSTEMS[i].watch()) {
            dh = Math.min(h * 0.74f, w * 0.72f * 1.62f);
            dw = dh / 1.62f;
        } else if (SYSTEMS[i].duo()) {
            dw = Math.min(w * 0.94f, h * 0.8f * 1.36f);
            dh = dw / 1.36f;
        } else if (SYSTEMS[i].vision()) {
            dw = Math.min(w * 0.92f, h * 0.8f * DeviceView.VISION_ASPECT);
            dh = dw / DeviceView.VISION_ASPECT;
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

    /** The tree stands: the touch targets go over the apples. */
    private void hang() {
        if (track == null) {
            return;
        }
        hung = true;
        // at least a finger wide on a small screen
        int side = Math.max(Ui.dp(getContext(), 46), Math.round(RADIUS * 2.1f * unit()));
        for (View h : hit) {
            if (h.getLayoutParams().width != side) {
                h.setLayoutParams(new LayoutParams(side, side));
            }
        }
        targets();
    }

    private boolean touchable(int i) {
        return hung && opened < 0 && there[i] && (i < HANGING || fall.fallen(i));
    }

    /** The touch targets follow their apples. */
    private void targets() {
        float u = unit();
        for (int i = 0; i < COUNT; i++) {
            int v = touchable(i) ? VISIBLE : GONE;
            if (hit[i].getVisibility() != v) {
                hit[i].setVisibility(v);
            }
            if (v == VISIBLE) {
                float side = hit[i].getLayoutParams().width;
                middle(i);
                hit[i].setTranslationX(getWidth() / 2f + spot[0] * u - side / 2f);
                hit[i].setTranslationY(getHeight() / 2f + spot[1] * u - side / 2f);
            }
        }
    }

    /** Where apple @i hangs, as its hook {x, y, unit}; null before the track is there. */
    private float[] hook(int i) {
        return i >= HANGING ? LEAVES[i - HANGING] : track == null ? null : track.hook(i);
    }

    /** The middle of apple @i into {@link #spot}, on its bough or where it lies. */
    private void middle(int i) {
        if (fall.fallen(i)) {
            spot[0] = fall.x[i];
            spot[1] = fall.y[i];
            return;
        }
        float[] h = hook(i);
        spot[0] = h == null ? 0 : h[0];
        spot[1] = h == null ? 0 : h[1] + h[2] * APPLE_SIDE * MIDDLE;
    }

    // ---- the fall ------------------------------------------------------------------------------------------------

    /** With the animations off the fallen ones lie in a row. */
    private void lay() {
        int of = 0, k = 0;
        for (int i = 0; i < COUNT; i++) {
            of += fall.fallen(i) ? 1 : 0;
        }
        box();
        for (int i = 0; i < COUNT; i++) {
            if (fall.fallen(i)) {
                fall.lay(i, k++, of);
            }
        }
    }

    private void box() {
        float u = unit();
        if (u > 0) {
            fall.box(getWidth() / 2f / u, getHeight() / 2f / u - GROUND);
        }
    }

    /** Apple @i lets go of its bough with a push to the side. */
    private void let(int i, float push) {
        middle(i);
        box();
        fall.drop(i, spot[0], spot[1], push);
        fellAt[i] = SystemClock.uptimeMillis();
        hit[i].setContentDescription(SYSTEMS[i].name);
    }

    private void felt(float ax, float ay, float az) {
        // the sensor's axes are the phone's, the apples' the screen's
        int turned = getDisplay() == null ? 0 : getDisplay().getRotation();
        float x = turned == 1 ? -ay : turned == 2 ? -ax : turned == 3 ? ay : ax, y = turned == 1 ? ax : turned == 2 ? -ay : turned == 3 ? -ax : ay;
        boolean shaken = shake.feed(SystemClock.uptimeMillis(), x, y, az);
        pullX = shake.downX();
        pullY = shake.downY();
        if (shaken && opened < 0) {
            host.shaken();
        }
    }

    private void listen(boolean on) {
        on &= !still;
        if (on == listening) {
            return;
        }
        SensorManager m = getContext().getSystemService(SensorManager.class);
        Sensor s = m == null ? null : m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (s == null) {
            return;
        }
        listening = on;
        if (on) {
            m.registerListener(motion, s, SensorManager.SENSOR_DELAY_GAME);
        } else {
            m.unregisterListener(motion);
        }
    }

    /** The fall's next moment: who is due lets go, everyone on the ground goes on. */
    private void fall(long now, long grown) {
        boolean any = false;
        for (int i = 0; i < COUNT; i++) {
            if (fallAt[i] < 0 && grown >= HANGING * NEXT_MS + POP_MS) {
                fallAt[i] = now + FALL_AFTER_MS + (-1 - fallAt[i]) * FALL_NEXT_MS;
            }
            if (fallAt[i] > 0 && now >= fallAt[i]) {
                fallAt[i] = 0;
                let(i, (i % 2 == 0 ? 1 : -1) * (160 + 90 * i));
            }
            any |= fall.fallen(i);
        }
        float dt = steppedAt == 0 ? 0 : (now - steppedAt) / 1000f;
        steppedAt = now;
        if (!any) {
            return;
        }
        if (still) {
            lay();
            return;
        }
        box();
        fall.step(dt, pullX, pullY);
        float knock = fall.knock();
        // felt in the hand, the hard ones only and not as a buzz
        if (knock > 900 && now - knockedAt > 55) {
            knockedAt = now;
            performHapticFeedback(knock > 3200 ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.CLOCK_TICK);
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
        long grown = p.grownFor(clock);
        if (opened < 0 || still) {
            fall(now, grown);
        } else {
            steppedAt = 0;
        }
        int saved = canvas.save();
        if (back > 0f && t != null) {
            // the tree steps back and the opened apple comes to the middle
            middle(front);
            float ax = spot[0] * u, ay = spot[1] * u, z = 1f + 0.5f * back;
            canvas.translate(-ax * back * z * 0.8f, -ay * back * z * 0.8f);
            canvas.scale(z, z, cx, cy);
        }
        float share = 1f - back;
        int upright = canvas.save();
        float shook = (now - trembleAt) / 1000f;
        if (!still && trembleAt > 0 && now - trembleAt < TREMBLE_MS) {
            // it trembles about its foot
            canvas.rotate((float) (4.5 * Math.exp(-3.2 * shook) * Math.sin(shook * 34)), cx, cy + TALL * 0.44f * u);
        }
        if (share > 0f) {
            scene.draw(canvas, cx, cy, u * 1000f * BootPainter.SCENE_SIDE, share);
        }
        // no apple hangs in the air before the tree's first frame is there
        if (share > 0f && (scene.hasPicture() || f.broken()) && t != null && green != null && red != null) {
            for (int i = 0; i < HANGING; i++) {
                if (there[i] && !fall.fallen(i)) {
                    apple(canvas, i, p, t, grown, now, cx, cy, u, share);
                }
            }
        }
        canvas.restoreToCount(upright);
        if (share > 0f && green != null && red != null) {
            for (int i = 0; i < COUNT; i++) {
                if (fall.fallen(i) && !seen[i]) {
                    fallen(canvas, i, now, cx, cy, u, share);
                }
            }
        }
        canvas.restoreToCount(saved);
        lain(u, cx, cy, share);
        if (hung && opened < 0) {
            targets();
        }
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
            middle(i);
            device[i].setTranslationX(spot[0] * u * (1f - e));
            device[i].setTranslationY(spot[1] * u * (1f - e));
            device[i].setScaleX(0.1f + 0.9f * grow);
            device[i].setScaleY(0.1f + 0.9f * grow);
            int shown = e > 0.02f && device[i].getWidth() > 1 ? VISIBLE : INVISIBLE;
            if (device[i].getVisibility() != shown) {
                device[i].setVisibility(shown);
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

    /** An apple that left the tree, turned the way it rolled. */
    private void fallen(Canvas canvas, int i, long now, float cx, float cy, float u, float share) {
        float side = RADIUS / ROUND * u, x = cx + fall.x[i] * u, y = cy + fall.y[i] * u, since = still ? 1f : (now - fellAt[i]) / 1000f;
        // a hidden one comes out of the leaves
        side *= i < HANGING ? 1f : Math.min(1f, 0.35f + since * 3f);
        int s = canvas.save();
        canvas.rotate((float) Math.toDegrees(fall.turn[i]), x, y);
        box.set(x - side / 2f, y - side * (STALK + MIDDLE), x + side / 2f, y + side * (1f - STALK - MIDDLE));
        Paint p = i < HANGING ? apple : gold;
        p.setAlpha(Math.round(255 * share));
        canvas.drawBitmap(i < HANGING ? red : green, null, box, p);
        name.setTextSize(side * (SYSTEMS[i].name.length() > 8 ? 0.15f : 0.19f));
        name.setShadowLayer(side * 0.05f, 0, side * 0.01f, 0x99000000);
        name.setAlpha(Math.round(255 * share));
        canvas.drawText(SYSTEMS[i].name, x, y + side * (0.56f - MIDDLE), name);
        canvas.restoreToCount(s);
    }

    /** The apples that were opened: their devices stand where they lay. */
    private void lain(float u, float cx, float cy, float share) {
        for (int i = 0; i < COUNT; i++) {
            boolean on = seen[i] && share > 0.02f;
            if (on != (small[i].getVisibility() == VISIBLE)) {
                small[i].setVisibility(on ? VISIBLE : GONE);
            }
            if (!on) {
                continue;
            }
            float w = small[i].getLayoutParams().width, h = small[i].getLayoutParams().height, z = Math.min(1.9f * RADIUS * u / w, 1.9f * RADIUS * u / h);
            small[i].setScaleX(z);
            small[i].setScaleY(z);
            small[i].setTranslationX(cx + fall.x[i] * u - w / 2f);
            // it stands on the ground its apple rolled on
            small[i].setTranslationY(cy + (fall.y[i] + RADIUS * 0.88f) * u - h / 2f - h * z / 2f);
            small[i].setRotation((float) Math.toDegrees(Math.sin(fall.turn[i])) * 0.5f);
            small[i].setAlpha(share);
        }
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
        listen(running);
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        listen(false);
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
        listen(isVisible);
        steppedAt = 0;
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
