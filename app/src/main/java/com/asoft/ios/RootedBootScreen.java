package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.content.res.Resources;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Process;
import android.os.SystemClock;
import android.view.Surface;
import android.view.SurfaceControl;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The boot screen of the rooted mode: a process of its own that fills the gap between "Android's windows are gone" and
 * "iOS draws", and (started by the return with the word {@code back}) the gap between "the way back began" and "the
 * return restarts the display". It needs only the display compositor, not Android's framework. It is optional:
 * whatever fails here ends this process and nothing else. All decisions live in {@link RootedBootFrame}; this class
 * only talks to the platform.
 *
 * <p>macOS (the stage's {@code bin/guest.set} is {@code hostedmac}) gets a picture of its own: the home card's notebook
 * whose black screen shows the boot ring and the logo, the texts beside it (or under it in portrait), and the
 * notebook's screen grows into the whole panel when macOS draws. It is drawn upright for the
 * way the set turns the guest's picture ({@code rotate=} in its xnuhost.conf): before the display helper turns the
 * display's projection the picture is turned inside the buffer, after the turn it is drawn as it is.
 */
public final class RootedBootScreen {
    private static final String TAG = "rooted-bootscreen: ";
    private static final String LAYER_NAME = "ASoftware iOS boot screen";
    private static final String QUEUE_NAME = "ASoftware iOS boot screen buffers";
    // The display helper that shows iOS sits at MAX_VALUE - 1; this layer is over it and over Android. So iOS's
    // console frame (black) stays hidden until iOS's compositor draws, and on the way back the panel shows this
    // screen until the return restarts the display.
    private static final int LAYER_Z = Integer.MAX_VALUE;
    private static final long ROUND_MS = 250;
    /** The time between two pictures while something moves fast (a part of the ring, the logo, the opening). */
    private static final long FRAME_MS = 33;
    private static final int MAX_SIZE_LINES = 10;
    private static final int MAX_FAILED_DRAWS = 20;
    /** How long after the panel's own projection the display helper's turn is looked for every frame. */
    private static final long TURN_WAIT_MS = 5000;

    /** Messages already logged, so a failure that repeats every round is written once. */
    private static final Set<String> LOGGED = new HashSet<>();

    private RootedBootScreen() {}

    public static void main(String[] args) {
        try {
            show(args);
        } catch (Throwable t) {
            try {
                log("ended: " + describe(t));
                t.printStackTrace();
            } catch (Throwable loggingFailed) {
                // Nothing more can be said; the exit below still happens.
            }
        } finally {
            // The Android runtime's own threads would keep the process alive, and its exit code must never look like
            // a failure of the session. Nothing above may skip this, not even a failure while logging.
            try {
                System.err.flush();
            } catch (Throwable flushFailed) {
                // Ignored for the same reason.
            }
            System.exit(0);
        }
    }

    private static void log(String text) {
        System.err.println(TAG + text);
    }

    private static void logOnce(String text) {
        if (LOGGED.add(text)) {
            log(text);
        }
    }

    /** The throwable as a log text; a failure that reflection wrapped is named by its cause. */
    private static String describe(Throwable t) {
        Throwable cause = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
        return cause.toString();
    }

    /** The two things the buffers consist of; they are freed at the end whatever state they reached. */
    private static final class Buffers {
        Object queue;
        Surface surface;
    }

    // ------------------------------------------------------------------ the run

    private static void show(String[] words) throws Exception {
        long startMs = SystemClock.elapsedRealtime();
        RootedBootFrame.Order order = RootedBootFrame.order(words);
        if (order == null || Process.myUid() != 0) {
            log("needs root, the apk and the stage folder");
            return;
        }
        if (order.alone) {
            log("alone: the stages by the clock for " + order.boundSeconds + " s");
        }
        if (order.back) {
            log("back: the return's screen, following return.log");
        }
        RootedBootFrame.Guest guest = RootedBootFrame.guest(RootedBootFrame.word(new File(order.stage, "bin/guest.set")));
        int setTurn = guest.mac ? RootedBootFrame.setTurn(new File(order.stage), "") : 0;
        if (guest.mac) {
            log("macOS: its own picture, upright for a turn of " + setTurn * 90 + " degrees (the set's rotate=)");
        }
        Bitmap logo = loadLogo(order.apk);
        try {
            SurfaceControl layer = buildLayer();
            Buffers buffers = new Buffers();
            try {
                showLayer(layer);
                drawOnLayer(order, startMs, layer, logo, buffers, guest, setTurn);
            } finally {
                // The layer goes first, so the black picture leaves the panel even if freeing the buffers hangs.
                dropLayer(layer);
                releaseSurface(buffers.surface);
                destroyQueue(buffers.queue);
            }
        } finally {
            if (logo != null) {
                logo.recycle();
            }
        }
    }

    /** Size, buffers, fonts and the loop. What it makes is left in {@code buffers} for the caller to free. */
    private static void drawOnLayer(RootedBootFrame.Order order, long startMs, SurfaceControl layer, Bitmap logo,
            Buffers buffers, RootedBootFrame.Guest guest, int setTurn) throws Exception {
        int[] size = logicalSize();
        if (size == null) {
            size = physicalSize();
        }
        if (size == null) {
            log("no panel size is known, nothing can be drawn");
            return;
        }
        log("layer up, " + size[0] + "x" + size[1]);
        newQueue(buffers, layer, size[0], size[1]);
        buffers.surface = (Surface) invoke(buffers.queue, "createSurface", new Class<?>[0]);
        if (buffers.surface == null) {
            throw new IllegalStateException("the buffer queue gave no surface");
        }
        loadFonts();
        loop(order, startMs, layer, buffers, logo, size, guest, setTurn);
    }

    private static void loop(RootedBootFrame.Order order, long startMs, SurfaceControl layer, Buffers buffers,
            Bitmap logo, int[] first, RootedBootFrame.Guest guest, int setTurn) throws Exception {
        RootedBootFrame.Watch watch = order.alone
                ? new RootedBootFrame.Watch(startMs, order.boundSeconds * 1000, guest)
                : order.back ? RootedBootFrame.Watch.forReturn(startMs, guest) : new RootedBootFrame.Watch(startMs, guest);
        // The return's screen reads only what the return writes from now on; the boot screen the engine's whole log.
        File followedLog = order.back ? new File(order.stage, "return.log")
                : new File(order.stage, "session/xnuhost.log");
        File stateFile = new File(order.stage, "control/state");
        File displayLog = new File(order.stage, "control/display.log");
        File readyFile = new File(order.stage, "session/ready");
        File stopFile = new File(order.stage, order.back ? "control/backscreen.stop" : "control/bootscreen.stop");
        long deadline = startMs + order.boundSeconds * 1000;
        long position = order.back ? followedLog.length() : 0;
        int width = first[0];
        int height = first[1];
        String drawnKey = null;
        int drawnWidth = 0;
        int drawnHeight = 0;
        boolean posted = false;
        int sizeLines = 0;
        int failedDraws = 0;
        RootedBootMotion motion = new RootedBootMotion();
        int[] systemCorner = systemCorner(first);
        log("corner radius: " + systemCorner[0] + " px on a side of " + systemCorner[1]);
        long shownSinceMs = SystemClock.elapsedRealtime();
        long lastRoundMs = 0;
        boolean openingLogged = false;
        int drawnQuarters = 0;
        int turnLines = 0;
        // macOS with a turned set: from the panel's own projection on, the display helper turns it within a second
        // or so; until its line is read, the files are read every frame, so the picture turns with the panel.
        long nativeSinceMs = 0;
        boolean awaitingTurn = false;
        while (true) {
            long now = SystemClock.elapsedRealtime();
            if (now > deadline) {
                log("time bound reached");
                return;
            }
            // The files are read once a round; between two rounds only the picture moves.
            boolean round = lastRoundMs == 0 || now - lastRoundMs >= ROUND_MS || awaitingTurn;
            if (round) {
                lastRoundMs = now;
            }
            if (round && !order.alone) {
                if (stopFile.exists()) {
                    log("stop mark found");
                    return;
                }
                List<String> lines = new ArrayList<>();
                position = RootedBootFrame.take(followedLog, position, lines);
                watch.lines(lines);
                // The return's screen looks only for the display helper's turn, which is near the log's beginning
                // (the helper adds a line every 10 s for as long as the session ran).
                watch.look(now, RootedBootFrame.word(stateFile),
                        order.back ? RootedBootFrame.head(displayLog) : RootedBootFrame.end(displayLog),
                        readyFile.exists());
                String reason = watch.leave(now);
                if (reason != null) {
                    log("leaving: " + reason);
                    return;
                }
            }
            int[] size = null;
            if (round) {
                size = watch.panelIsNative() ? physicalSize() : null;
                if (size == null) {
                    size = logicalSize();
                }
                // The display helper turned the projection for xnuhost's rotate=: the layer space is the panel turned.
                if (watch.panelTurn() % 2 == 1) {
                    int[] panel = physicalSize();
                    if (panel != null) {
                        size = new int[] {panel[1], panel[0]};
                    }
                }
            }
            if (size != null && (size[0] != width || size[1] != height)) {
                try {
                    updateQueue(buffers.queue, layer, size[0], size[1]);
                    width = size[0];
                    height = size[1];
                    if (sizeLines < MAX_SIZE_LINES) {
                        sizeLines++;
                        log("panel size is now " + width + "x" + height);
                    }
                } catch (Exception e) {
                    // The old size stays in use, so picture and buffer agree; the next round tries again.
                    logOnce("buffer resize failed: " + describe(e));
                }
            }
            RootedBootFrame.Picture picture = watch.picture(now);
            float ring = motion.ring(now, picture.bar);
            long shownMs = now - shownSinceMs;
            long drawsForMs = watch.drawsForMs(now);
            float opening = RootedBootMotion.reveal(drawsForMs);
            // The return's screen first closes over what the panel shows; its logo arrives after that.
            long lead = order.back ? RootedBootMotion.CLOSE_MS : RootedBootMotion.ARRIVE_MS;
            float edge = order.back ? 0f : RootedBootMotion.edge(shownMs, drawsForMs);
            boolean fast = motion.moving() || shownMs < lead + RootedBootMotion.POP_MS + FRAME_MS
                    || shownMs < RootedBootMotion.FADE_IN_MS + FRAME_MS || edge > 0f
                    || RootedBootMotion.revealing(drawsForMs);
            if (watch.panelIsNative() && nativeSinceMs == 0) {
                nativeSinceMs = now;
            }
            awaitingTurn = guest.mac && setTurn != 0 && watch.panelTurn() == 0 && nativeSinceMs != 0
                    && now - nativeSinceMs < TURN_WAIT_MS;
            fast = fast || awaitingTurn;
            if (opening > 0f && !openingLogged) {
                openingLogged = true;
                log("opening onto " + guest.name + "'s picture");
            }
            // How the layer's space lies against the panel: the display helper's turn, the panel's own way once the
            // helper set the projection, else Android's rotation. iOS's picture is drawn in it as it is.
            int layerTurn = watch.panelTurn() > 0 ? watch.panelTurn() : watch.panelIsNative() ? 0 : logicalRotation;
            RootedBootFrame.Placement place = RootedBootFrame.place(width, height, guest.mac ? setTurn : layerTurn,
                    layerTurn);
            if (place.quarters != drawnQuarters && turnLines < MAX_SIZE_LINES) {
                turnLines++;
                log("the picture is turned by " + place.quarters * 90 + " degrees in a layer turned by "
                        + layerTurn * 90);
            }
            // The slow filling of a part moves a pixel in seconds: it is drawn in steps of 1/400 of a part.
            String key = picture.key() + "|" + Math.round(ring * 400f) + "|" + (opening >= 1f ? "open" : "")
                    + (fast ? "|moving" : "|still") + "|" + place.quarters;
            if (fast || !key.equals(drawnKey) || width != drawnWidth || height != drawnHeight) {
                try {
                    Motion m = new Motion();
                    m.ring = ring;
                    m.logoScale = RootedBootMotion.popScale(shownMs - lead);
                    m.logoAlpha = RootedBootMotion.popAlpha(shownMs - lead);
                    m.opening = opening;
                    m.black = order.back ? 1f : RootedBootMotion.fadeIn(shownMs);
                    m.closing = order.back ? RootedBootMotion.closing(shownMs) : 0f;
                    m.edge = edge * (1f - opening);
                    m.arrive = order.back ? 1f : RootedBootMotion.arrive(shownMs);
                    m.turn = (now % 9000) * 360f / 9000f;
                    m.corner = RootedBootMotion.corner(Math.min(width, height), systemCorner[0], systemCorner[1]);
                    draw(buffers.surface, place, guest, logo, picture, m);
                    failedDraws = 0;
                    drawnKey = key;
                    drawnWidth = width;
                    drawnHeight = height;
                    drawnQuarters = place.quarters;
                    if (!posted) {
                        posted = true;
                        log("first frame after " + (SystemClock.elapsedRealtime() - startMs) + " ms");
                    }
                } catch (Exception e) {
                    // One failed draw (for example while the panel changes mode) is not worth ending the screen.
                    logOnce("draw failed: " + describe(e));
                    failedDraws++;
                    if (failedDraws >= MAX_FAILED_DRAWS) {
                        log(MAX_FAILED_DRAWS + " draws failed in a row, ending");
                        return;
                    }
                }
            }
            Thread.sleep(fast ? FRAME_MS : ROUND_MS);
        }
    }

    // ---------------------------------------------------------------- the layer

    private static SurfaceControl buildLayer() throws Exception {
        SurfaceControl.Builder builder = new SurfaceControl.Builder();
        builder.setName(LAYER_NAME);
        // Without this the layer cannot take buffers from a buffer queue, so a failure here ends the run.
        invoke(builder, "setBLASTLayer", new Class<?>[0]);
        return builder.build();
    }

    private static void showLayer(SurfaceControl layer) throws Exception {
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        try {
            t.setLayer(layer, LAYER_Z);
            try {
                // A layer with no parent is only seen once it is put on a display; stack 0 is the built-in panel.
                invoke(t, "setLayerStack", new Class<?>[] {SurfaceControl.class, int.class}, layer, 0);
            } catch (Exception e) {
                log("the layer could not be put on the display: " + describe(e));
            }
            t.setVisibility(layer, true);
            t.apply();
        } finally {
            t.close();
        }
    }

    private static void dropLayer(SurfaceControl layer) {
        try {
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            try {
                t.reparent(layer, (SurfaceControl) null);
                t.apply();
            } finally {
                t.close();
            }
        } catch (Throwable t) {
            log("layer reparent failed: " + describe(t));
        }
        try {
            layer.release();
        } catch (Throwable t) {
            log("layer release failed: " + describe(t));
        }
        log("layer removed");
    }

    // ----------------------------------------------------------------- the queue

    /** Makes the queue and keeps it in {@code buffers} at once, so it is freed even if giving it its size fails. */
    private static void newQueue(Buffers buffers, SurfaceControl layer, int width, int height) throws Exception {
        Class<?> type = Class.forName("android.graphics.BLASTBufferQueue");
        try {
            buffers.queue = type.getConstructor(String.class, SurfaceControl.class, int.class, int.class, int.class)
                    .newInstance(QUEUE_NAME, layer, width, height, PixelFormat.RGBA_8888);
            return;
        } catch (NoSuchMethodException e) {
            log("buffer queue: the five-argument constructor is missing, using the short one");
        }
        buffers.queue = type.getConstructor(String.class, boolean.class).newInstance(QUEUE_NAME, false);
        updateQueue(buffers.queue, layer, width, height);
    }

    /** Gives the queue its layer and size; the same call carries a new size later. */
    private static void updateQueue(Object queue, SurfaceControl layer, int width, int height) throws Exception {
        invoke(queue, "update", new Class<?>[] {SurfaceControl.class, int.class, int.class, int.class}, layer, width,
                height, PixelFormat.RGBA_8888);
    }

    private static void releaseSurface(Surface surface) {
        if (surface == null) {
            return;
        }
        try {
            surface.release();
        } catch (Throwable t) {
            log("surface release failed: " + describe(t));
        }
    }

    private static void destroyQueue(Object queue) {
        if (queue == null) {
            return;
        }
        try {
            invoke(queue, "destroy", new Class<?>[0]);
        } catch (Throwable t) {
            log("queue destroy failed: " + describe(t));
        }
    }

    // ------------------------------------------------------------- the panel size

    /** A size with a side below 1 pixel is no answer (a display service that is not ready reports 0x0). */
    private static int[] usable(int width, int height) {
        return width < 1 || height < 1 ? null : new int[] {width, height};
    }

    /**
     * Android's display rotation (Surface.ROTATION_*) as last read with the logical size; it stays when Android's
     * display service is gone, and so does the projection Android left.
     */
    private static int logicalRotation;

    /** The size Android's windows use (follows rotation and resolution), or null. */
    private static int[] logicalSize() {
        try {
            Class<?> manager = Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object global = invokeStatic(manager, "getInstance", new Class<?>[0]);
            if (global == null) {
                return null;
            }
            Object info = invoke(global, "getDisplayInfo", new Class<?>[] {int.class}, 0);
            if (info == null) {
                return null;
            }
            int[] size = usable(intField(info, "logicalWidth"), intField(info, "logicalHeight"));
            if (size != null) {
                try {
                    logicalRotation = intField(info, "rotation") & 3;
                } catch (Exception e) {
                    logOnce("display rotation unavailable: " + describe(e));
                }
            }
            return size;
        } catch (Exception e) {
            logOnce("logical panel size unavailable: " + describe(e));
            return null;
        }
    }

    /** The active mode of the first physical display (the panel's own pixels), or null. */
    private static int[] physicalSize() {
        try {
            long[] ids = (long[]) invokeStatic(SurfaceControl.class, "getPhysicalDisplayIds", new Class<?>[0]);
            if (ids == null || ids.length == 0) {
                return null;
            }
            Object info = invokeStatic(SurfaceControl.class, "getDynamicDisplayInfo", new Class<?>[] {long.class},
                    ids[0]);
            if (info == null) {
                return null;
            }
            int active = intField(info, "activeDisplayModeId");
            Object modes = field(info, "supportedDisplayModes");
            int count = modes == null ? 0 : Array.getLength(modes);
            for (int i = 0; i < count; i++) {
                Object mode = Array.get(modes, i);
                if (intField(mode, "id") == active) {
                    return usable(intField(mode, "width"), intField(mode, "height"));
                }
            }
            return null;
        } catch (Exception e) {
            logOnce("physical panel size unavailable: " + describe(e));
            return null;
        }
    }

    // ------------------------------------------------------------- logo and fonts

    private static Bitmap loadLogo(String apk) {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry(RootedBootFrame.LOGO_ENTRY);
            if (entry == null) {
                log("no logo: " + RootedBootFrame.LOGO_ENTRY + " is not in the apk");
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                Bitmap bitmap = BitmapFactory.decodeStream(in);
                if (bitmap == null) {
                    log("no logo: the image could not be decoded");
                }
                return bitmap;
            }
        } catch (Exception e) {
            log("no logo: " + describe(e));
            return null;
        }
    }

    /** A process started by app_process has not loaded the system's fonts; without them the default face is used. */
    private static void loadFonts() {
        try {
            invokeStatic(Typeface.class, "loadPreinstalledSystemFontMap", new Class<?>[0]);
        } catch (Exception e) {
            log("system fonts not loaded, using the default typeface: " + describe(e));
        }
    }

    // ----------------------------------------------------------------- drawing

    /** What moves in one picture; see {@link RootedBootMotion}. */
    private static final class Motion {
        /** The ring's fill in parts. */
        float ring;
        /** The logo while it arrives. */
        float logoScale;
        float logoAlpha;
        /** 0 = this screen covers the panel, up to 1 = a round opening has grown over all of it. */
        float opening;
        /** How black the ground is (below 1 while the screen comes over what the panel shows). */
        float black;
        /** The return's screen: how much of the panel is still open (1 = all), shrinking to 0. */
        float closing;
        /** How bright the light along the panel's edges is. */
        float edge;
        /** How much of the ring and the texts shows while the screen comes up. */
        float arrive = 1f;
        /** That light's turn, in degrees. */
        float turn;
        /** The panel's corner radius in pixels. */
        float corner;
    }

    /**
     * The system's own corner radius and the shorter side of the panel it was measured on, {radius, side}; {-1, 0}
     * where the system names none.
     */
    private static int[] systemCorner(int[] size) {
        try {
            Resources system = Resources.getSystem();
            int id = system.getIdentifier("rounded_corner_radius", "dimen", "android");
            if (id == 0) {
                return new int[] {-1, 0};
            }
            int radius = system.getDimensionPixelSize(id);
            int side = Math.min(system.getDisplayMetrics().widthPixels, system.getDisplayMetrics().heightPixels);
            if (side <= 0) {
                side = Math.min(size[0], size[1]);
            }
            return new int[] {Math.max(0, radius), Math.max(0, side)};
        } catch (Throwable t) {
            logOnce("corner radius unavailable: " + describe(t));
            return new int[] {-1, 0};
        }
    }

    private static void draw(Surface surface, RootedBootFrame.Placement place, RootedBootFrame.Guest guest, Bitmap logo,
            RootedBootFrame.Picture picture, Motion m) {
        Canvas page = surface.lockCanvas(null);
        try {
            if (place.quarters != 0) {
                page.translate(place.dx, place.dy);
                page.rotate(place.degrees);
            }
            if (guest.mac) {
                paintMac(page, place.width, place.height, logo, picture, m);
            } else {
                paint(page, place.width, place.height, logo, picture, m);
            }
        } finally {
            surface.unlockCanvasAndPost(page);
        }
    }

    private static Paint text(int color, float size, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    /** The colour with its opacity scaled by {@code share} (0 to 1). */
    private static int faded(int color, float share) {
        int alpha = Math.round((color >>> 24) * Math.max(0f, Math.min(1f, share)));
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    // ASoftware's own colours, as on its site: violet-blue to blue to cyan.
    private static final int BRAND_A = 0xFF7A7CFF;
    private static final int BRAND_B = 0xFF4F9DFF;
    private static final int BRAND_C = 0xFF38C6F4;

    /** The brand's colours once round the point, starting at the top; {@code share} scales the opacity. */
    private static SweepGradient brandRound(float x, float y, float share) {
        SweepGradient g = new SweepGradient(x, y,
                new int[] {faded(BRAND_A, share), faded(BRAND_B, share), faded(BRAND_C, share), faded(BRAND_A, share)},
                new float[] {0f, 0.35f, 0.7f, 1f});
        Matrix top = new Matrix();
        top.setRotate(-90f, x, y);
        g.setLocalMatrix(top);
        return g;
    }

    /** One picture; what moves in it is in {@code m}. */
    private static void paint(Canvas canvas, int width, int height, Bitmap logo, RootedBootFrame.Picture picture,
            Motion m) {
        float u = RootedBootFrame.unit(width, height);
        float middle = width / 2f;
        float centreY = 0.36f * height;
        float opening = m.opening;
        // The whole layer is written, so nothing of the frame before is left where this one is clear. While the
        // screen comes up its ground is not yet black, and what the panel showed before is seen through it.
        canvas.drawColor(faded(Color.BLACK, m.black), PorterDuff.Mode.SRC);
        // While the opening grows, the ring and the texts go and the logo grows a little and goes too.
        float staying = (1f - Math.min(1f, opening * 2f)) * m.arrive;

        edgeLight(canvas, width, height, u, m);

        float radius = Math.min(0.4f * width, 112f * u);
        float stroke = Math.max(2f, 4f * u);
        if (staying > 0f) {
            drawRing(canvas, middle, centreY, radius, stroke,
                    picture.emptying ? RootedBootStage.TOP - m.ring : m.ring, staying);
        }

        float logoShare = m.logoAlpha * (1f - Math.min(1f, opening * 1.5f));
        if (logo != null && logoShare > 0f && m.logoScale > 0f) {
            float side = radius * 150f / 112f * m.logoScale * (1f + 0.3f * opening);
            RectF square = new RectF(middle - side / 2f, centreY - side / 2f, middle + side / 2f, centreY + side / 2f);
            Paint filtered = new Paint(Paint.FILTER_BITMAP_FLAG);
            filtered.setAlpha(Math.round(255f * Math.min(1f, logoShare)));
            canvas.drawBitmap(logo, null, square, filtered);
        }

        if (staying > 0f) {
            // The texts keep their places whether there is a logo or not.
            float titleBase = centreY + radius + 56f * u;
            canvas.drawText(picture.title, middle, titleBase, text(faded(0xFFFFFFFF, staying), 22f * u, true));

            float lineStart = titleBase + 34f * u;
            float lastBase = lineStart;
            if (!picture.line.isEmpty()) {
                final Paint p = text(faded(picture.warn ? 0xFFFFB454 : 0xFFB8BCC4, staying), 16.5f * u, false);
                List<String> lines = RootedBootFrame.fold(picture.line, width - 48f * u, 3, ruler(p));
                for (int i = 0; i < lines.size(); i++) {
                    lastBase = lineStart + 23f * u * i;
                    canvas.drawText(lines.get(i), middle, lastBase, p);
                }
            }

            if (picture.bar > 0 && picture.seconds > 0) {
                canvas.drawText(picture.seconds + " s", middle, lastBase + 22f * u,
                        text(faded(0xFF666B73, staying), 12f * u, false));
            }

            if (picture.hint) {
                Paint hint = text(faded(0xFF8A8F98, staying), 14f * u, false);
                List<String> hintLines = RootedBootFrame.fold(RootedBootFrame.HINT, width - 56f * u, 2, ruler(hint));
                for (int i = 0; i < hintLines.size(); i++) {
                    float base = height - 56f * u - 21f * u * (hintLines.size() - 1 - i);
                    canvas.drawText(hintLines.get(i), middle, base, hint);
                }
            }
        }

        // A round opening in this layer, from the ring's middle: it grows over the panel when iOS has drawn (what
        // is under this layer shows in it), and on the return's screen it shrinks from the whole panel to nothing.
        float far = (float) Math.hypot(Math.max(middle, width - middle), Math.max(centreY, height - centreY));
        float open = Math.max(opening, m.closing);
        if (open > 0f) {
            float hole = open * (far + stroke);
            Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawCircle(middle, centreY, hole, clear);
            float rimShare = m.closing > 0f ? 1f - m.closing : 1f - Math.min(1f, opening / 0.6f);
            if (rimShare > 0f) {
                Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
                rim.setStyle(Paint.Style.STROKE);
                rim.setStrokeWidth(Math.max(2f, 5f * u));
                rim.setColor(0xFFFFFFFF);
                rim.setShader(brandRound(middle, centreY, rimShare));
                canvas.drawCircle(middle, centreY, hole, rim);
            }
        }
    }

    /**
     * The ring: one part per stage round ({@code x}, {@code y}), each a track with the brand's colours over it as far as
     * {@code filled} (in parts) has come; {@code share} scales the opacity.
     */
    private static void drawRing(Canvas canvas, float x, float y, float radius, float stroke, float filled,
            float share) {
        RectF circle = new RectF(x - radius, y - radius, x + radius, y + radius);
        Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        track.setStrokeCap(Paint.Cap.ROUND);
        track.setColor(faded(0xFF2A2A2A, share));
        Paint lit = new Paint(track);
        lit.setColor(0xFFFFFFFF);
        lit.setShader(brandRound(x, y, share));
        int parts = RootedBootStage.TOP;
        float part = 360f / parts;
        float gap = 3f;
        for (int i = 0; i < parts; i++) {
            float from = -90f + i * part + gap;
            float sweep = part - 2f * gap;
            canvas.drawArc(circle, from, sweep, false, track);
            float done = Math.max(0f, Math.min(1f, filled - i));
            if (done > 0f) {
                canvas.drawArc(circle, from, sweep * done, false, lit);
            }
        }
    }

    /**
     * The light along the panel's edges: the brand's colours on two opposite sides, turning slowly, as a sharp line
     * with two wide faint ones under it. It follows the panel's own corner radius.
     */
    private static void edgeLight(Canvas canvas, int width, int height, float u, Motion m) {
        if (m.edge <= 0f) {
            return;
        }
        float inset = 2f * u;
        RectF frame = new RectF(inset, inset, width - inset, height - inset);
        float corner = Math.max(0f, m.corner - inset);
        SweepGradient light = new SweepGradient(width / 2f, height / 2f,
                new int[] {BRAND_A, 0x0038C6F4, BRAND_C, 0x007A7CFF, BRAND_A},
                new float[] {0f, 0.25f, 0.5f, 0.75f, 1f});
        Matrix turned = new Matrix();
        turned.setRotate(m.turn, width / 2f, height / 2f);
        light.setLocalMatrix(turned);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setStyle(Paint.Style.STROKE);
        line.setShader(light);
        float[][] layers = {{14f, 0.10f}, {8f, 0.18f}, {3f, 0.9f}};
        for (float[] layer : layers) {
            line.setStrokeWidth(layer[0] * u);
            line.setAlpha(Math.round(255f * Math.min(1f, m.edge * layer[1])));
            canvas.drawRoundRect(frame, corner, corner, line);
        }
    }

    // ------------------------------------------------------------ macOS's picture

    // The notebook as the home card draws it (DeviceView): a metal edge, a black front, the base a little wider.
    private static final int[] METAL = {0xFF8A909D, 0xFF3A3F4B, 0xFF2A2E38, 0xFF737986};
    private static final float[] METAL_AT = {0f, 0.12f, 0.88f, 1f};
    private static final int FRONT = 0xFF0A0C11;

    private static Paint metal(float from, float to, float share) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int[] colours = new int[METAL.length];
        for (int i = 0; i < METAL.length; i++) {
            colours[i] = faded(METAL[i], share);
        }
        p.setShader(new LinearGradient(from, 0f, to, 0f, colours, METAL_AT, Shader.TileMode.CLAMP));
        return p;
    }

    private static Paint flat(int colour, float share) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(faded(colour, share));
        return p;
    }

    /** A rectangle between {@code a} (at 0) and {@code b} (at 1). */
    private static RectF between(RectF a, RectF b, float t) {
        return new RectF(a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t, a.right + (b.right - a.right) * t,
                a.bottom + (b.bottom - a.bottom) * t);
    }

    /**
     * macOS's picture: the home card's notebook whose black screen shows the boot ring and the logo (the Mac shows this
     * boot screen), the title, the stage's line and the seconds beside it when the picture is wide and under it when it
     * is not, the way back at the bottom; places from {@link RootedBootFrame.MacPlace}. The ring, the logo's arrival,
     * the edge light and the colours are iOS's picture's. When macOS has drawn its first picture, the notebook's screen
     * grows into the whole panel and is clear, so macOS's own picture shows through it; the return's screen starts as
     * the whole panel open and closes into the notebook's screen, whose ring then empties.
     */
    private static void paintMac(Canvas canvas, int width, int height, Bitmap logo, RootedBootFrame.Picture picture,
            Motion m) {
        RootedBootFrame.MacPlace at = new RootedBootFrame.MacPlace(width, height);
        float u = at.u;
        float opening = m.opening;
        canvas.drawColor(faded(Color.BLACK, m.black), PorterDuff.Mode.SRC);
        float staying = (1f - Math.min(1f, opening * 2f)) * m.arrive;

        edgeLight(canvas, width, height, u, m);

        RectF screen = new RectF(at.screenLeft, at.screenTop, at.screenRight, at.screenBottom);
        if (staying > 0f) {
            notebook(canvas, at, screen, staying);
            drawRing(canvas, at.ringX, at.ringY, at.ringRadius, at.ringStroke,
                    picture.emptying ? RootedBootStage.TOP - m.ring : m.ring, staying);
        }

        // the logo in the ring, arriving as on iOS's picture
        float logoShare = m.logoAlpha * (1f - Math.min(1f, opening * 1.5f));
        if (logo != null && logoShare > 0f && m.logoScale > 0f) {
            float side = at.ringRadius * 150f / 112f * m.logoScale * (1f + 0.3f * opening);
            RectF square = new RectF(at.ringX - side / 2f, at.ringY - side / 2f, at.ringX + side / 2f,
                    at.ringY + side / 2f);
            Paint filtered = new Paint(Paint.FILTER_BITMAP_FLAG);
            filtered.setAlpha(Math.round(255f * Math.min(1f, logoShare)));
            canvas.drawBitmap(logo, null, square, filtered);
        }

        if (staying > 0f) {
            Paint.Align align = at.wide ? Paint.Align.LEFT : Paint.Align.CENTER;
            Paint title = text(faded(0xFFFFFFFF, staying), 22f * u, true);
            title.setTextAlign(align);
            canvas.drawText(picture.title, at.textX, at.titleBase, title);
            float lastBase = at.lineStart;
            if (!picture.line.isEmpty()) {
                Paint p = text(faded(picture.warn ? 0xFFFFB454 : 0xFFB8BCC4, staying), 16.5f * u, false);
                p.setTextAlign(align);
                List<String> lines = RootedBootFrame.fold(picture.line, at.foldWidth, 3, ruler(p));
                for (int i = 0; i < lines.size(); i++) {
                    lastBase = at.lineStart + 23f * u * i;
                    canvas.drawText(lines.get(i), at.textX, lastBase, p);
                }
            }
            if (picture.bar > 0 && picture.seconds > 0) {
                Paint seconds = text(faded(0xFF666B73, staying), 12f * u, false);
                seconds.setTextAlign(align);
                canvas.drawText(picture.seconds + " s", at.textX, lastBase + 22f * u, seconds);
            }
            if (picture.hint) {
                Paint hint = text(faded(0xFF8A8F98, staying), 14f * u, false);
                List<String> hintLines = RootedBootFrame.fold(RootedBootFrame.HINT, at.hintWidth, 2, ruler(hint));
                for (int i = 0; i < hintLines.size(); i++) {
                    float base = at.hintBase - 21f * u * (hintLines.size() - 1 - i);
                    canvas.drawText(hintLines.get(i), width / 2f, base, hint);
                }
            }
        }

        // The notebook's screen as an opening in this layer: it grows from the notebook into the whole panel when
        // macOS has drawn (macOS's picture is under this layer), and on the return's screen it closes from the whole
        // panel into the notebook.
        float open = Math.max(opening, m.closing);
        if (open > 0f) {
            RectF panel = new RectF(0f, 0f, width, height);
            RectF hole = between(screen, panel, open);
            float holeRadius = at.screenCorner + (m.corner - at.screenCorner) * open;
            Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
            clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawRoundRect(hole, holeRadius, holeRadius, clear);
            float rimShare = m.closing > 0f ? 1f - m.closing : 1f - Math.min(1f, opening / 0.6f);
            if (rimShare > 0f) {
                Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
                rim.setStyle(Paint.Style.STROKE);
                rim.setStrokeWidth(Math.max(2f, 5f * u));
                rim.setColor(0xFFFFFFFF);
                rim.setShader(brandRound(hole.centerX(), hole.centerY(), rimShare));
                canvas.drawRoundRect(hole, holeRadius, holeRadius, rim);
            }
        }
    }

    /** The notebook: the metal lid, its black front, the black screen, the camera's notch, the base with its lip. */
    private static void notebook(Canvas canvas, RootedBootFrame.MacPlace at, RectF screen, float share) {
        float x = at.lidLeft;
        float top = at.lidTop;
        float lw = at.lidWidth;
        float lh = at.lidHeight;
        float rad = at.corner;
        float f = at.edge;
        float middle = x + lw / 2f;
        canvas.drawRoundRect(new RectF(x, top, x + lw, top + lh + rad), rad, rad, metal(x, x + lw, share));
        canvas.drawRoundRect(new RectF(x + f, top + f, x + lw - f, top + lh), rad - f, rad - f, flat(FRONT, share));
        canvas.drawRoundRect(screen, at.screenCorner, at.screenCorner, flat(Color.BLACK, share));
        float nw = screen.width() * 0.13f;
        float nh = screen.height() * 0.045f;
        canvas.drawRoundRect(new RectF(middle - nw / 2f, screen.top - at.border, middle + nw / 2f, screen.top + nh),
                nh * 0.6f, nh * 0.6f, flat(FRONT, share));
        float over = lw * RootedBootFrame.MacPlace.BASE_OVER;
        float by = top + lh;
        float bh = at.baseHeight;
        canvas.drawRoundRect(new RectF(x - over, by, x + lw + over, by + bh), bh * 0.5f, bh * 0.5f,
                metal(x - over, x + lw + over, share));
        float lip = lw * 0.16f;
        canvas.drawRoundRect(new RectF(middle - lip / 2f, by, middle + lip / 2f, by + bh * 0.38f), bh * 0.3f, bh * 0.3f,
                flat(0xFF2A2E38, share));
    }

    /** The paint's own measure, at the size the paint draws with. */
    private static RootedBootFrame.Ruler ruler(final Paint paint) {
        return new RootedBootFrame.Ruler() {
            @Override
            public float width(String text) {
                return paint.measureText(text);
            }
        };
    }

    // -------------------------------------------------------------- reflection

    private static Method method(Class<?> type, String name, Class<?>[] types) throws NoSuchMethodException {
        try {
            return type.getMethod(name, types);
        } catch (NoSuchMethodException e) {
            Method m = type.getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m;
        }
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        return method(target.getClass(), name, types).invoke(target, args);
    }

    private static Object invokeStatic(Class<?> type, String name, Class<?>[] types, Object... args)
            throws Exception {
        return method(type, name, types).invoke(null, args);
    }

    private static Object field(Object target, String name) throws Exception {
        Field f;
        try {
            f = target.getClass().getField(name);
        } catch (NoSuchFieldException e) {
            f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
        }
        return f.get(target);
    }

    private static int intField(Object target, String name) throws Exception {
        return ((Number) field(target, name)).intValue();
    }
}
