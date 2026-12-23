package com.asoft.ios;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * The side bar's buttons (HostedBar), one under the other. Where the screen has no room for all of them they stand in two columns
 * (or more), all of them seen and none smaller: read from left to right, then down, and a last one alone stands in the middle. As
 * a row (the Duo held upright) the same with rows for columns.
 */
final class BarButtons extends ViewGroup {
    private int lines = 1;
    private boolean row;

    BarButtons(Context c) {
        super(c);
    }

    /** How many columns @n buttons need so that they fit into @room px, each @cell px high; at least one, at most one a button. */
    static int lines(int n, int room, int cell) {
        int one = Math.max(1, room / Math.max(1, cell));
        return Math.max(1, Math.min(Math.max(1, n), (n + one - 1) / one));
    }

    /** Where button @i of @n stands along the short side, in half cells, with @lines columns: the last ones alone are in the middle. */
    static int halfCells(int i, int n, int lines) {
        int in = Math.min(lines, n - i / lines * lines);
        return 2 * (i % lines) + (lines - in);
    }

    void setLines(int n) {
        if (n != lines) {
            lines = n;
            requestLayout();
        }
    }

    void setRow(boolean on) {
        if (on != row) {
            row = on;
            requestLayout();
        }
    }

    /** The buttons that are there now (one can be away: visionOS's sensitivity without a controller). */
    int shown() {
        int n = 0;
        for (int i = 0; i < getChildCount(); i++) {
            n += getChildAt(i).getVisibility() == GONE ? 0 : 1;
        }
        return n;
    }

    private int cell() {
        return getChildCount() == 0 ? 0 : getChildAt(0).getLayoutParams().height;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int c = cell(), n = shown(), exact = MeasureSpec.makeMeasureSpec(c, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(exact, exact);
        }
        int across = n == 0 ? 0 : Math.min(lines, n) * c, along = (n + lines - 1) / lines * c;
        setMeasuredDimension(row ? along : across, row ? across : along);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int c = cell(), n = shown(), k = 0, wide = Math.min(lines, Math.max(1, n));
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) {
                continue;
            }
            int across = halfCells(k, n, wide) * c / 2, along = k / wide * c;
            int x = row ? along : across, y = row ? across : along;
            v.layout(x, y, x + c, y + c);
            k++;
        }
    }
}
