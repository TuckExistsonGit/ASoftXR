package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The versions of the device on the stage, at its right edge: plain numbers above each other, the one shown larger and white. A
 * tap goes straight to a version; a swipe up or down does the same. A running one has the strip's green dot.
 */
final class VersionRail extends LinearLayout {
    interface Pick {
        void picked(int rank);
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

    private Pick pick;

    VersionRail(Context c) {
        super(c);
        setOrientation(VERTICAL);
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
            t.setOnClickListener(v -> {
                if (pick != null) {
                    pick.picked(rank);
                }
            });
            addView(t, new LayoutParams(Ui.dp(getContext(), 72), Ui.dp(getContext(), 44)));
        }
    }

    void select(int rank) {
        for (int i = 0; i < getChildCount(); i++) {
            TextView t = (TextView) getChildAt(i);
            boolean sel = i == rank;
            t.setSelected(sel);
            t.setTextColor(sel ? Ui.TEXT : Ui.DIM);
            t.setTextSize(sel ? 20 : 15);
            t.setTypeface(sel ? Ui.SEMI : android.graphics.Typeface.DEFAULT);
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
