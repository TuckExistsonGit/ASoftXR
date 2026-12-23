package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The versions of the device on the stage, at its right edge: plain numbers above each other, the one shown larger and white. A
 * tap goes straight to a version; a swipe up or down on the device does the same. A finger that holds the numbers, or slides
 * along them, runs through the versions: the one beside it is shown at once, and its number steps out from under the finger. A
 * running one has the strip's green dot.
 */
final class VersionRail extends LinearLayout {
    interface Pick {
        void picked(int rank);

        /** The finger slides over the numbers and is beside @rank now. */
        void over(int rank);

        /** The finger that slid over the numbers is gone; the last one it was beside stays. */
        void left();
    }

    /** One number, with the dot before it when its system runs. */
    private static final class Cell extends TextView {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean on;

        Cell(Context c) {
            super(c);
            p.setColor(Ui.ROBOT);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            if (on) {
                float w = getPaint().measureText(getText().toString()), d = Ui.dp(getContext(), 1);
                c.drawCircle(getWidth() - getPaddingRight() - w - 8 * d, getHeight() / 2f, 3 * d, p);
            }
        }
    }

    /** How long a finger rests on the numbers before they follow it, without having moved. */
    private static final long HOLD_MS = 180;

    private Pick pick;
    private final int slop;
    private float downX, downY, y;
    private boolean sliding, over;
    private int shown = -1;
    private final Runnable hold = this::slide;

    VersionRail(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    boolean sliding() {
        return sliding;
    }

    /** The number beside the height @y (px) in a rail of @n numbers, each @cell px high; beyond an end it is the end's. */
    static int rankAt(float y, float cell, int n) {
        return Math.max(0, Math.min(n - 1, (int) Math.floor(y / Math.max(1f, cell))));
    }

    private int rankAt(float y) {
        return rankAt(y, getHeight() / (float) Math.max(1, getChildCount()), getChildCount());
    }

    private void slide() {
        if (sliding) {
            return;
        }
        sliding = true;
        getParent().requestDisallowInterceptTouchEvent(true);     // neither the stage's swipe nor the page's scroll takes it now
        follow();
    }

    private void follow() {
        int k = rankAt(y);
        if (over && k == shown) {
            return;
        }
        over = true;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        if (pick != null) {
            pick.over(k);
        }
        select(k);
    }

    private void end() {
        removeCallbacks(hold);
        if (sliding) {
            sliding = false;
            over = false;
            select(shown);
            if (pick != null) {
                pick.left();
            }
        }
    }

    /** The numbers' own clicks stay for TalkBack; a finger is followed here. */
    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        y = ev.getY();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX();
                downY = y;
                postDelayed(hold, HOLD_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (sliding) {
                    follow();
                } else if (Math.abs(y - downY) > slop && Math.abs(y - downY) >= Math.abs(ev.getX() - downX)) {
                    removeCallbacks(hold);
                    slide();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (!sliding && getChildCount() > 0) {
                    removeCallbacks(hold);
                    getChildAt(rankAt(y)).performClick();
                    return true;
                }
                end();
                return true;
            case MotionEvent.ACTION_CANCEL:
                end();
                return true;
            default:
                return true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(hold);
        sliding = false;
        over = false;
        super.onDetachedFromWindow();
    }

    void setPick(Pick p) {
        pick = p;
    }

    void build(List<String> versions) {
        removeAllViews();
        for (int i = 0; i < versions.size(); i++) {
            final int rank = i;
            Cell t = new Cell(getContext());
            t.setText(versions.get(i));
            t.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            t.setSingleLine(true);
            t.setPadding(Ui.dp(getContext(), 20), 0, Ui.dp(getContext(), 20), 0);
            t.setOnClickListener((View v) -> {
                if (pick != null) {
                    pick.picked(rank);
                }
            });
            addView(t, new LayoutParams(Ui.dp(getContext(), 72), Ui.dp(getContext(), 44)));
        }
    }

    void select(int rank) {
        shown = rank;
        for (int i = 0; i < getChildCount(); i++) {
            TextView t = (TextView) getChildAt(i);
            boolean sel = i == rank;
            t.setSelected(sel);
            t.setTextColor(sel ? Ui.TEXT : Ui.DIM);
            t.setTextSize(sel ? 20 : 15);
            t.setTypeface(sel ? Ui.SEMI : android.graphics.Typeface.DEFAULT);
            // under a sliding finger the number stands beside it, larger, so it can be read
            boolean out = sel && sliding;
            t.animate().translationX(out ? -Ui.dp(getContext(), 44) : 0).scaleX(out ? 1.7f : 1f).scaleY(out ? 1.7f : 1f)
                    .setDuration(120).start();
        }
    }

    void say(int rank, String description, boolean on) {
        Cell t = (Cell) getChildAt(rank);
        if (t != null) {
            t.setContentDescription(description);
            if (t.on != on) {
                t.on = on;
                t.invalidate();
            }
        }
    }
}
