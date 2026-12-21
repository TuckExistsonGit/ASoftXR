package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * visionOS's Digital Crown on the landscape screen: the watch's crown drawn alone (HostedWatchCase.drawCrown), a knurled bar at the
 * right edge in the middle of the picture. visionOS uses the crown for Home (a press), for "Adjust Immersion" (a turn) and for
 * recentring. The touches are the watch's (HostedWatchCase): a tap is the crown's press (the home key), a hold holds the home key
 * down, a vertical drag turns it by notches (HostedCrown: 18 dp of travel is a notch of 30 wheel units, the finger moving up is a
 * positive turn), which needs the pointer device (xnuhost's mouse=1) and does nothing without it.
 */
final class HostedVisionCrown extends View {
    /** What the crown does (the activity knows the guest): the watch's three crown actions. */
    interface Actions {
        void crownTap();

        void crownHold(boolean down);

        /** False when the guest has no pointer device: nothing was sent. */
        boolean crownTurn(int units);
    }

    private static final int HOLD_MS = 550;
    /** The bar's size in dp. */
    static final int WIDTH_DP = 30, HEIGHT_DP = 96;

    private final Actions actions;
    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rc = new RectF();
    private final HostedCrown crown = new HostedCrown();
    private boolean holding, moved;
    private float downY, lastY;
    /** The ridges' turn (px), so that the crown shows the finger. */
    private float phase;
    private final Runnable hold = () -> {
        if (!moved) {
            holding = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            HostedVisionCrown.this.actions.crownHold(true);
        }
    };

    HostedVisionCrown(Context c, Actions actions) {
        super(c);
        this.actions = actions;
        density = c.getResources().getDisplayMetrics().density;
        setContentDescription("Digital Crown: tap for Home, hold to hold it, drag up or down to turn (Adjust Immersion)");
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onDraw(Canvas cv) {
        rc.set(0, 0, getWidth() + dp(8), getHeight());
        fill.setShader(new LinearGradient(0, rc.top, 0, rc.bottom, new int[] {0xff303036, 0xff7c7c84, 0xff9a9aa2, 0xff6c6c74, 0xff2a2a30}, null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(rc, dp(7), dp(7), fill);
        fill.setShader(null);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(dp(1.6f));
        float gap = dp(4.6f), start = rc.top + ((phase % gap) + gap) % gap;
        cv.save();
        cv.clipRect(0, rc.top, getWidth(), rc.bottom);
        for (float y = start; y < rc.bottom; y += gap) {
            float edge = Math.min(y - rc.top, rc.bottom - y) / (rc.height() / 2);
            line.setColor(android.graphics.Color.argb((int) (40 + 150 * Math.min(1, edge * 1.4f)), 0, 0, 0));
            cv.drawLine(0, y, getWidth(), y, line);
        }
        cv.restore();
        line.setColor(0x88c8c8d0);
        line.setStrokeWidth(dp(2));
        cv.drawLine(dp(2), rc.top + dp(6), dp(2), rc.bottom - dp(6), line);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                holding = false;
                moved = false;
                downY = lastY = e.getY();
                crown.reset();
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                postDelayed(hold, HOLD_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!holding) {
                    float y = e.getY();
                    if (!moved && HostedCrown.moved(y - downY, ViewConfiguration.get(getContext()).getScaledTouchSlop())) {
                        moved = true;
                        removeCallbacks(hold);
                    }
                    if (moved) {
                        float dy = y - lastY;
                        phase += dy;
                        int notches = crown.drag(dy, dp(HostedCrown.NOTCH_DP));
                        for (int n = Math.abs(notches); n > 0; n--) {
                            turn(notches > 0 ? HostedCrown.PER_NOTCH : -HostedCrown.PER_NOTCH);
                        }
                        invalidate();
                    }
                    lastY = y;
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                if (holding) {
                    actions.crownHold(false);
                } else if (e.getActionMasked() == MotionEvent.ACTION_UP && !moved) {
                    actions.crownTap();
                }
                holding = false;
                moved = false;
                return true;
            default:
                return true;
        }
    }

    /** One notch (@units of the wheel, signed), from the finger or the phone's volume keys. False when the guest takes none. */
    boolean turn(int units) {
        if (!actions.crownTurn(units)) {
            return false;
        }
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        phase -= Math.signum(units) * dp(HostedCrown.NOTCH_DP) / 2;
        invalidate();
        return true;
    }
}
