package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The "what's new" screen for someone who had an older version: the robot says hello, then a few pages, each one picture and
 * one sentence, and a last page about this phone (what stays, what the update left to do). The pictures are the home screen's
 * own devices (MacView, DeviceView, MiniDevice), so the screen already looks like the place it leads to. A page gives way to
 * the next after WhatsNewLayout.PAGE_MS; a tap goes on at once, a tap at the left edge goes back, Skip and Done leave. With
 * the system's animations off nothing moves and nothing goes on by itself: Next does.
 */
final class WhatsNewView extends FrameLayout {
    interface Host {
        /** Skip, Done or Back: the screen is over. */
        void leave();
    }

    private final Host host;
    private final List<WhatsNewText.Page> pages;
    private final List<WhatsNewText.Note> notes;
    private final boolean still;
    private final Segments segments;
    private final LinearLayout column;
    private final TextView skip, button;
    private final List<View> parts = new ArrayList<>();
    private View rule;
    private FrameLayout slot;

    private int page = -1;
    private long pageAt;
    private boolean held;

    WhatsNewView(Context c, Host host, WhatsNewText.Facts facts, int startPage, boolean stillForced) {
        super(c);
        this.host = host;
        this.pages = WhatsNewText.pages(facts, Brand.NAME);
        this.notes = WhatsNewText.notes(facts);
        this.still = stillForced || HelloRobot.animationsOff(c);
        setBackgroundColor(Ui.BG);
        setContentDescription(WhatsNewText.TITLE);

        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(26), dp(52), dp(26), dp(84));
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        segments = new Segments(c);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, dp(14), Gravity.TOP);
        sl.leftMargin = sl.rightMargin = dp(26);
        sl.topMargin = dp(8);
        addView(segments, sl);

        skip = Ui.quietLink(c, WhatsNewText.SKIP, v -> host.leave());
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        kl.topMargin = dp(18);
        kl.rightMargin = dp(14);
        addView(skip, kl);

        button = Ui.primaryButton(c, WhatsNewText.NEXT, v -> next());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = dp(22);
        addView(button, bl);

        show(Math.max(0, Math.min(pages.size() - 1, startPage)));
    }

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    private TextView label(String s, float sp, int color) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    // ---- pages ---------------------------------------------------------------------------------------------------

    private void next() {
        if (page >= pages.size() - 1) {
            host.leave();
        } else {
            show(page + 1);
        }
    }

    private void show(int to) {
        page = to;
        pageAt = SystemClock.uptimeMillis();
        boolean last = to == pages.size() - 1;
        column.removeAllViews();
        parts.clear();
        rule = null;
        WhatsNewText.Page p = pages.get(to);
        Context c = getContext();
        int screenH = c.getResources().getConfiguration().screenHeightDp, screenW = c.getResources().getConfiguration().screenWidthDp;
        int art = WhatsNewLayout.artDp(screenH), wide = Math.min(screenW - 52, 420);
        // the picture's slot is the same height on every page but the last, so the heading does not jump from page to page
        slot = null;
        if (p.art != WhatsNewText.Page.Art.PHONE) {
            slot = new FrameLayout(c);
            column.addView(slot, new LinearLayout.LayoutParams(-1, dp(art)));
        }
        switch (p.art) {
            case HELLO: {
                View r = new HelloRobot(c, art);
                slot.addView(r, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
                parts.add(r);
                break;
            }
            case MAC:
                mac(c, wide, art);
                break;
            case FAMILY:
                family(c, wide, art);
                break;
            default:
                // the same robot, small, still waving, looking at its apple and blinking while the lines are read (the first
                // screen's frames: nothing new is carried for it)
                part(new HelloRobot(c, Math.max(96, Math.min(132, art / 2))), -2, -2, 0);
                break;
        }
        TextView h = label(p.heading, 25, Ui.TEXT);
        h.setTypeface(Ui.SEMI);
        h.setLetterSpacing(-0.02f);
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        part(h, -1, -2, p.art == WhatsNewText.Page.Art.PHONE ? 6 : 14);
        if (p.art == WhatsNewText.Page.Art.PHONE) {
            for (int i = 0; i < notes.size(); i++) {
                part(note(c, notes.get(i)), -1, -2, i == 0 ? 22 : 4);
            }
        } else {
            TextView t = label(p.line, 15.5f, Ui.DIM);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setLineSpacing(0, 1.16f);
            // room for three lines whatever the sentence, so the heading is at the same height on every page
            t.setMinLines(3);
            part(t, -1, -2, 10);
        }
        button.setText(last ? WhatsNewText.DONE : WhatsNewText.NEXT);
        skip.setVisibility(last ? INVISIBLE : VISIBLE);
        frame();
    }

    /** Adds @v to the page as its next part (they come in one after another). */
    private void part(View v, int w, int h, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = dp(topDp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(v, lp);
        parts.add(v);
    }

    /**
     * The Mac with iOS 27's iPhone standing in front of its right corner ("beside iOS 27"): the home screen's two front systems,
     * drawn by the home screen's own views. The Mac comes in first, the phone after it.
     */
    private void mac(Context c, int wideDp, int artDp) {
        float macW = Math.min(wideDp * 0.90f, artDp * MacView.ASPECT), macH = macW / MacView.ASPECT;
        float phoneH = macH * 0.74f, phoneW = phoneH * 0.488f + 4;
        FrameLayout box = new FrameLayout(c);
        MacView m = new MacView(c);
        m.setTint(MacHomeSystem.TINT);
        m.show(null, true, false);
        box.addView(m, new FrameLayout.LayoutParams(dp(macW), dp(macH), Gravity.TOP | Gravity.START));
        DeviceView phone = new DeviceView(c, DeviceView.ISLAND, HostedPanel.TINT);
        phone.show(null, true, false);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(dp(phoneW), dp(phoneH), Gravity.BOTTOM | Gravity.END);
        box.addView(phone, pl);
        // the phone stands a little lower and further right than the Mac, so the two do not share an edge
        slot.addView(box, new FrameLayout.LayoutParams(dp(macW + phoneW * 0.34f), dp(macH + phoneH * 0.10f), Gravity.CENTER));
        parts.add(m);
        parts.add(phone);
    }

    /**
     * The four systems side by side, standing on one line in the ring's colours: iOS 27, macOS, watchOS, iOS 16, each the home
     * screen's own drawing in its own colours. Widths are shares of @wideDp; every device keeps its shape.
     */
    private void family(Context c, int wideDp, int artDp) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        float gap = wideDp * 0.035f, unit = (wideDp - 3 * gap) / (0.21f + 0.42f + 0.16f + 0.21f);
        float phoneW = unit * 0.21f, phoneH = phoneW / 0.488f;
        // a short screen: everything shrinks together so the phone fits the picture's height
        float k = Math.min(1f, (artDp - 14) / phoneH);
        phoneW *= k;
        phoneH *= k;
        float macW = unit * 0.42f * k, macH = macW / MacView.ASPECT, watchW = unit * 0.16f * k, watchH = watchW * 1.62f;
        DeviceView ios27 = new DeviceView(c, DeviceView.ISLAND, HostedPanel.TINT);
        MacView mac = new MacView(c);
        mac.setTint(MacHomeSystem.TINT);
        DeviceView watch = new DeviceView(c, DeviceView.WATCH, HostedGuestPanel.TINT_WATCH);
        DeviceView ios16 = new DeviceView(c, DeviceView.NOTCH, HostedGuestPanel.TINT_16);
        View[] all = {ios27, mac, watch, ios16};
        float[] ws = {phoneW, macW, watchW, phoneW * 0.94f}, hs = {phoneH, macH, watchH, phoneH * 0.94f};
        for (int i = 0; i < all.length; i++) {
            ((ShotDevice) all[i]).show(null, true, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ws[i]), dp(hs[i]));
            lp.leftMargin = i == 0 ? 0 : dp(gap * k);
            row.addView(all[i], lp);
            parts.add(all[i]);
        }
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        rule = new View(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {Ui.RING_A, Ui.RING_B});
        g.setCornerRadius(dp(1));
        rule.setBackground(g);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp((phoneW + macW + watchW + phoneW * 0.94f) + 3 * gap * k + 16), Math.max(2, dp(2)));
        rl.topMargin = dp(9);
        rl.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(rule, rl);
        slot.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    }

    /** One line about this phone: the system's small device (the strip's), then the sentence. No frame. */
    private View note(Context c, WhatsNewText.Note n) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));
        if (n.device != null) {
            MiniDevice m = new MiniDevice(c, n.device);
            m.setLook(n.old ? 0.6f : 1f, true);
            int[] sz = MiniDevice.sizeDp(n.device);
            FrameLayout slot = new FrameLayout(c);
            slot.addView(m, new FrameLayout.LayoutParams(dp(sz[0]), dp(sz[1]), Gravity.CENTER));
            row.addView(slot, new LinearLayout.LayoutParams(dp(46), dp(48)));
        }
        TextView t = label(n.line, 15, n.device == null ? Ui.DIM : Ui.TEXT);
        t.setLineSpacing(0, 1.16f);
        if (n.device == null) {
            t.setGravity(Gravity.CENTER_HORIZONTAL);
        } else {
            t.setPadding(dp(14), 0, 0, 0);
        }
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    // ---- time ----------------------------------------------------------------------------------------------------

    private final Runnable tick = this::frame;

    /** Places every part for this moment, and goes on to the next page when this one's time is over. */
    private void frame() {
        removeCallbacks(tick);
        long in = still ? Long.MAX_VALUE / 4 : SystemClock.uptimeMillis() - pageAt;
        float rise = dp(14);
        for (int i = 0; i < parts.size(); i++) {
            float e = WhatsNewLayout.enter(in, i, 90);
            View v = parts.get(i);
            v.setAlpha(e);
            v.setTranslationY((1f - e) * rise);
        }
        if (rule != null) {
            // the line is drawn from the left once the devices stand
            float e = WhatsNewLayout.enter(in, parts.size() - 2, 90);
            rule.setPivotX(0);
            rule.setScaleX(e);
            rule.setAlpha(e);
        }
        segments.set(page, still ? WhatsNewLayout.PAGE_MS : in, pages.size());
        if (still || !isAttachedToWindow()) {
            return;
        }
        if (!held && in >= WhatsNewLayout.PAGE_MS && page < pages.size() - 1) {
            show(page + 1);
            return;
        }
        if (in < WhatsNewLayout.PAGE_MS + 200 || held) {
            postOnAnimation(tick);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pageAt = SystemClock.uptimeMillis();
        frame();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private float downX, downY;
    private boolean onControl;
    private final android.graphics.Rect hit = new android.graphics.Rect();

    private boolean inside(View v, float x, float y) {
        v.getHitRect(hit);
        return v.getVisibility() == VISIBLE && hit.contains((int) x, (int) y);
    }

    /**
     * A tap anywhere but a button: on to the next page, or back at the left edge. A finger held down keeps the page. The touches
     * are watched on their way to the children (the page scrolls on a very small screen), not taken from them.
     */
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        boolean taken = super.dispatchTouchEvent(e);
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            downX = e.getX();
            downY = e.getY();
            onControl = inside(button, downX, downY) || inside(skip, downX, downY);
            held = !onControl;
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            boolean was = held;
            held = false;
            if (was && !still) {
                float slop = dp(12);
                boolean tap = a == MotionEvent.ACTION_UP && Math.abs(e.getX() - downX) < slop && Math.abs(e.getY() - downY) < slop;
                if (tap && e.getEventTime() - e.getDownTime() < 350) {
                    if (downX < getWidth() * 0.25f && page > 0) {
                        show(page - 1);
                    } else if (page < pages.size() - 1) {
                        show(page + 1);
                    }
                } else {
                    // the page was held to read, or scrolled: its time starts over, so it does not jump away under the finger
                    pageAt = android.os.SystemClock.uptimeMillis() - 2 * WhatsNewLayout.IN_MS;
                    frame();
                }
            }
        }
        return taken || !onControl;
    }

    /** One short line per page across the top, in the ring's colours: full for the pages behind, filling for this one. */
    private static final class Segments extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int page, pages = 1;
        private long in;

        Segments(Context c) {
            super(c);
        }

        void set(int page, long in, int pages) {
            this.page = page;
            this.in = in;
            this.pages = pages;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = Ui.dp(getContext(), 1), gap = 5 * d, h = Math.max(2, 2 * d), y = (getHeight() - h) / 2f;
            float w = (getWidth() - gap * (pages - 1)) / pages;
            for (int i = 0; i < pages; i++) {
                float x = i * (w + gap);
                p.setShader(null);
                p.setColor(Ui.LINE);
                c.drawRoundRect(x, y, x + w, y + h, h / 2, h / 2, p);
                float f = WhatsNewLayout.segment(i, page, in, pages);
                if (f > 0f) {
                    p.setShader(new LinearGradient(0, 0, getWidth(), 0, Ui.RING_A, Ui.RING_B, Shader.TileMode.CLAMP));
                    c.drawRoundRect(x, y, x + w * f, y + h, h / 2, h / 2, p);
                }
            }
        }
    }
}
