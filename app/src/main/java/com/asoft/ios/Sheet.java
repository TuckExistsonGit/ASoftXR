package com.asoft.ios;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The design's bottom sheet (DESIGN.md "Surfaces", "Questions"): #141416, 26 dp rounded top, a grabber, a title, one sentence,
 * then rows and buttons. It closes with Back, with a tap on the dim part above it, and by a drag down. It serves "Details" now
 * and every question later (title asks, one sentence says what follows, two choices, the irreversible one red).
 *
 * It is a dialog window whose root fills the screen, so the content can use the system bars' insets itself: the sheet's
 * bottom padding is the navigation bar, its content scrolls when a large font scale or a small phone does not leave room
 * (at most 88% of the screen's height), and nothing is clipped. Built with the fluent calls below, shown once.
 */
final class Sheet {
    private final Activity a;
    private final Dialog dialog;
    private final FrameLayout root;
    private final Panel panel;
    private final LinearLayout body;
    private final View scrim;
    private boolean closing, cancelable = true;
    private Runnable after;
    private final List<View> rows = new ArrayList<>();

    private Sheet(Activity a) {
        this.a = a;
        dialog = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar) {
            @Override
            public void onBackPressed() {
                if (cancelable) {
                    close();
                }
            }
        };
        root = new FrameLayout(a);
        scrim = new View(a);
        scrim.setBackgroundColor(0xb3000000);
        scrim.setAlpha(0f);
        scrim.setOnClickListener(v -> {
            if (cancelable) {
                close();
            }
        });
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        panel = new Panel(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.SHEET);
        float r = Ui.dp(a, 26);
        g.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(g);
        // the grabber: a drag handle, and the zone a finger can always drag from
        View grab = new View(a);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xff3a3a3f);
        gd.setCornerRadius(Ui.dp(a, 2));
        grab.setBackground(gd);
        FrameLayout gz = new FrameLayout(a);
        gz.addView(grab, new FrameLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4), Gravity.CENTER));
        panel.addView(gz, new LinearLayout.LayoutParams(-1, Ui.dp(a, 22)));
        ScrollView sv = new MaxScroll(a, (int) (a.getResources().getDisplayMetrics().heightPixels * 0.88f) - Ui.dp(a, 22));
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(a, 20), 0, Ui.dp(a, 20), 0);
        sv.addView(body, new FrameLayout.LayoutParams(-1, -2));
        panel.scroll = sv;
        panel.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        root.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        // the system bars: the panel's own bottom padding keeps its last row clear of the navigation bar
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            panel.setPadding(0, 0, 0, Math.max(ins.getSystemWindowInsetBottom(), Ui.dp(a, 12)));
            return ins;
        });
    }

    static Sheet with(Activity a) {
        return new Sheet(a);
    }

    /** @on false: Back, a tap outside and a drag do not close it (a wait, or a question that must be answered). Default true. */
    Sheet cancelable(boolean on) {
        cancelable = on;
        return this;
    }

    // -- content

    Sheet title(String s) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(19);
        t.setTypeface(Ui.SEMI);
        t.setTextColor(Ui.TEXT);
        t.setLetterSpacing(-0.01f);
        body.addView(t, Ui.top(Ui.dp(a, 4)));
        return this;
    }

    /** One sentence (or a short paragraph) in grey. */
    Sheet text(String s) {
        if (s == null || s.trim().isEmpty()) {
            return this;
        }
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(Ui.DIM);
        t.setLineSpacing(Ui.dp(a, 2), 1f);
        body.addView(t, Ui.top(Ui.dp(a, 6)));
        return this;
    }

    /** A hairline row; a tap closes the sheet and then runs @go (so a dialog it opens is not behind the sheet). */
    Sheet row(String label, String value, Runnable go) {
        return row(label, value, go, Ui.TEXT);
    }

    Sheet row(String label, String value, Runnable go, int labelColor) {
        LinearLayout r = Ui.listRow(a, label, value, go != null, labelColor, go == null ? null : v -> closeThen(go));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (!rows.isEmpty() || body.getChildCount() > 0) {
            // a hairline above every row but a sheet's first thing
            View line = new View(a);
            line.setBackgroundColor(Ui.LINE);
            body.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 0.75f))));
        }
        if (rows.isEmpty()) {
            lp.topMargin = Ui.dp(a, 10);
        }
        body.addView(r, lp);
        rows.add(r);
        return this;
    }

    /** A primary capsule (the irreversible one red: @danger); closes the sheet, then runs @go. */
    Sheet button(String label, boolean danger, Runnable go) {
        buttonView(label, danger, go);
        return this;
    }

    /** A plain text choice under the buttons ("Cancel"): closes the sheet; @go may be null. */
    Sheet link(String label, Runnable go) {
        linkView(label, Ui.TEXT, go);
        return this;
    }

    /** The same, with its own colour (red for a choice that takes something away); returns the view (a caller may take its tap over). */
    TextView linkView(String label, int color, Runnable go) {
        TextView l = Ui.quietLink(a, label, v -> {
            if (go == null) {
                close();
            } else {
                closeThen(go);
            }
        });
        l.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 4);
        body.addView(l, lp);
        return l;
    }

    /** A primary capsule as button(), returned so a caller may take its tap over (the sheet then stays until it closes it). */
    TextView buttonView(String label, boolean danger, Runnable go) {
        TextView b = Ui.primaryButton(a, label, v -> closeThen(go));
        Ui.primaryStyle(a, b, true, danger);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 18);
        body.addView(b, lp);
        return b;
    }

    /** Any view (an engine log, a field) as a part of the sheet's content. */
    Sheet view(View v) {
        if (v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
        body.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** Runs when the sheet is gone, however it went. */
    Sheet onClosed(Runnable r) {
        after = r;
        dialog.setOnDismissListener(d -> {
            if (after != null) {
                Runnable x = after;
                after = null;
                x.run();
            }
        });
        return this;
    }

    // -- showing and closing

    Sheet show() {
        if (a.isFinishing() || a.isDestroyed()) {
            return this;
        }
        dialog.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setLayout(-1, -1);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        // a field in the sheet: the keyboard's inset lifts the panel (below), and older systems resize the window
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        dialog.show();
        // in: the sheet rises with weight, the dim part fades
        panel.setVisibility(View.INVISIBLE);
        panel.post(() -> {
            panel.setTranslationY(panel.getHeight());
            panel.setVisibility(View.VISIBLE);
            panel.animate().translationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator(2f)).start();
            scrim.animate().alpha(1f).setDuration(220).start();
        });
        return this;
    }

    boolean isShowing() {
        return dialog.isShowing();
    }

    void close() {
        closeThen(null);
    }

    private void closeThen(Runnable go) {
        if (closing) {
            return;
        }
        closing = true;
        panel.animate().translationY(panel.getHeight()).setDuration(200).setInterpolator(new DecelerateInterpolator(1.5f))
                .withEndAction(() -> {
                    try {
                        dialog.dismiss();
                    } catch (RuntimeException ignored) {
                        // the window is already gone (the activity ended)
                    }
                    if (go != null && !a.isFinishing() && !a.isDestroyed()) {
                        go.run();
                    }
                }).start();
        scrim.animate().alpha(0f).setDuration(200).start();
    }

    /** A scroll view that is never taller than @max px: past it the content scrolls. */
    private static final class MaxScroll extends ScrollView {
        private final int max;

        MaxScroll(Context c, int max) {
            super(c);
            this.max = max;
        }

        @Override
        protected void onMeasure(int w, int h) {
            // never taller than the room left above the keyboard either
            int room = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? max : Math.min(max, MeasureSpec.getSize(h));
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST));
        }
    }

    /** The sheet itself: takes a drag down from its grabber, or from anywhere once its content is scrolled to the top. */
    private final class Panel extends LinearLayout {
        ScrollView scroll;
        private float downY, startTy;
        private boolean dragging;
        private VelocityTracker vt;
        private final int slop;

        Panel(Context c) {
            super(c);
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getRawY();
                    startTy = getTranslationY();
                    dragging = false;
                    track(e);
                    break;
                case MotionEvent.ACTION_MOVE:
                    track(e);
                    if (cancelable && !dragging && e.getRawY() - downY > slop && !scroll.canScrollVertically(-1)) {
                        dragging = true;
                        return true;
                    }
                    break;
                default:
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            // a touch on the grabber's zone (no child takes it) arrives here directly
            track(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY = e.getRawY();
                    startTy = getTranslationY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (cancelable && !dragging && Math.abs(e.getRawY() - downY) > slop) {
                        dragging = true;
                    }
                    if (dragging) {
                        setTranslationY(Math.max(0, startTy + e.getRawY() - downY));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (dragging) {
                        float vy = 0;
                        if (vt != null) {
                            vt.computeCurrentVelocity(1000);
                            vy = vt.getYVelocity();
                        }
                        if (e.getActionMasked() == MotionEvent.ACTION_UP && SheetDrag.closes(getTranslationY(), getHeight(), vy)) {
                            close();
                        } else {
                            animate().translationY(0).setDuration(200).setInterpolator(new DecelerateInterpolator(2f)).start();
                        }
                    }
                    dragging = false;
                    if (vt != null) {
                        vt.recycle();
                        vt = null;
                    }
                    return true;
                default:
                    return true;
            }
        }

        private void track(MotionEvent e) {
            if (vt == null) {
                vt = VelocityTracker.obtain();
            }
            vt.addMovement(e);
        }
    }
}
