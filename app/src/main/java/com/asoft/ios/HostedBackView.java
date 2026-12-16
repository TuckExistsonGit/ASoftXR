package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.os.SystemClock;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;

/**
 * The rootless mode's way back for macOS: when its run ends (Turn off, macOS's own Shut Down or Restart, an end of its own), the
 * hosted screen shows the rooted return's short clip over the guest's last picture instead of seconds of black. The screen first
 * closes over the picture (RootedBootMotion.closing: macOS's display shrinks back into the notebook of the pack), then
 * boot-mac-back.pack plays through RootedBootArt (the display turns into the robot's body again and it throws the tree out), with
 * the return's title, its line for the step and the ring emptying, as RootedBootScreen draws them. Its last picture stays until
 * done() lets the screen close (HostedScreenActivity), which turns the window back to portrait under it first.
 *
 * A clip that does not load (no pack in the build, a decode failure) leaves the ring and the texts, and the screen closes after
 * PLAIN_MS. The view takes every touch: the guest is going.
 */
final class HostedBackView extends View {
    /** The last picture rests this long after the clip's end before the screen closes. */
    static final long HOLD_MS = 350;
    /** Without a clip the screen closes this long after the view came up (the closing and a short rest). */
    static final long PLAIN_MS = RootedBootMotion.CLOSE_MS + 900;
    /** The screen closes this long after the view came up whatever the clip does. */
    static final long MAX_MS = 9000;
    private static final long FRAME_MS = 33;

    /** The systems with a way-back clip in the rootless mode: macOS (its screen is the one that turns). */
    static boolean wanted(HostedSystem s) {
        return s == HostedSystem.MACOS;
    }

    private final RootedBootArt art;
    private final RootedBootFrame.Guest guest;
    private final BootPainter painter = new BootPainter();
    private final RootedBootMotion motion = new RootedBootMotion();
    private final BootPainter.Motion m = new BootPainter.Motion();
    private final long shownAt = SystemClock.uptimeMillis();
    /** The return's step for its line: 1 while the system ends, 2 once it is gone. */
    private int step = 1;
    private float cornerRadius = -1f;
    private int cornerSide;
    private boolean released;

    HostedBackView(Context c, HostedSystem system) {
        super(c);
        guest = system.mac() ? RootedBootFrame.Guest.MAC : RootedBootFrame.Guest.IOS;
        art = RootedBootArt.start(c.getApplicationInfo().sourceDir, true, system.id, shownAt);
        m.black = 1f;
        m.arrive = 1f;
        // the part of the panel that is not closed yet shows the guest's last picture under this view
        m.holeByClip = true;
        setWillNotDraw(false);
        setClickable(true);
        setFocusable(false);
    }

    /** The guest is gone: the line says nothing of it is left. */
    void gone() {
        step = 2;
    }

    /** The screen may close: the clip has played and rested, or there is none and the plain time is up, or the longest wait is. */
    boolean done() {
        long shown = SystemClock.uptimeMillis() - shownAt;
        if (shown >= MAX_MS) {
            return true;
        }
        if (art == null || art.logoWanted()) {
            return shown >= PLAIN_MS;
        }
        return shown >= RootedBootMotion.CLOSE_MS + HOLD_MS && art.clipOver(shown - HOLD_MS);
    }

    /** Ends the clip's thread and frees its bitmaps; the view is not drawn again. Safe more than once. */
    void release() {
        if (released) {
            return;
        }
        released = true;
        if (art != null) {
            art.close();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        release();
        super.onDetachedFromWindow();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 31 && insets != null) {
            int most = 0;
            for (int p : new int[] {RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                    RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT}) {
                RoundedCorner rc = insets.getRoundedCorner(p);
                if (rc != null) {
                    most = Math.max(most, rc.getRadius());
                }
            }
            cornerRadius = most;
            cornerSide = Math.min(getWidth(), getHeight());
        }
        return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (released) {
            return;
        }
        long now = SystemClock.uptimeMillis(), shown = now - shownAt;
        int width = getWidth(), height = getHeight();
        RootedBootFrame.Picture picture = RootedBootFrame.backPicture(step, guest, shown / 1000);
        float ring = motion.ring(now, picture.bar);
        if (art != null) {
            art.step(now, ring, false, shown);
        }
        boolean clip = art != null && !art.logoWanted();
        m.ring = ring;
        m.logoScale = RootedBootMotion.popScale(shown - RootedBootMotion.CLOSE_MS);
        // the clip is there from the start: it is the clip that arrives, not a logo after the closing (as the rooted return)
        m.logoAlpha = RootedBootMotion.popAlpha(clip ? shown : shown - RootedBootMotion.CLOSE_MS);
        m.opening = 0f;
        m.closing = RootedBootMotion.closing(shown);
        m.edge = 0f;
        m.turn = (now % 9000) * 360f / 9000f;
        int side = Math.min(width, height);
        m.corner = RootedBootMotion.corner(side, (int) cornerRadius, cornerSide > 0 ? cornerSide : side);
        m.layout = clip ? art.layout(width, height) : null;
        painter.paint(canvas, width, height, null, art == null ? null : art.scene(), picture, m);
        postInvalidateDelayed(FRAME_MS);
    }
}
