package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The first-run screen (DESIGN.md "First run"), in the shape of the "what's new" screen: a line per page across the top
 * (StorySegments), Skip at the top right, one button at the bottom, and on each page a picture, a heading and a sentence that
 * come in one after another. Hello: the robot waves (HelloRobot), the short sentence and its second line; it gives way to the
 * next page by itself, as a "what's new" page does. Systems: the four devices on their line (StoryArt.family) and "Check this
 * phone". Check: the ring (OnboardingRing, one part per row) with the rows of the phone check as their results come in; the
 * page's line at the top fills with them. Answer: "This phone can run", a row per system (iOS 27, macOS, iOS 16, watchOS, iOS 7: yes,
 * or no with a reason in a few words; a tap opens the longer reason), under a yes its size, time and note and its own
 * "Get ...", and "Done" ("Close" where nothing runs). The checks, the pick and what the buttons do are the activity's.
 * With the system's animations off nothing moves and nothing goes on by itself.
 */
final class OnboardingView extends FrameLayout {
    /** What the screen asks of its activity. */
    interface Host {
        /** "Check this phone" was tapped: start the check. */
        void check();

        /** "Skip". */
        void skip();

        /** "Done" or "Close" of the answer. */
        void main(OnboardingPick.Pick pick);

        /** A "Get ..." of the answer: ends the screen as seen and opens the setup at @guest (an OnboardingPick.SYSTEMS key). */
        void get(String guest);

        /** "Tell us about this phone": the existing port request. */
        void tellUs();
    }

    static final String SYSTEMS_HEADING = "Which of them fit this phone?";
    static final String SYSTEMS_LINE = "A short check tells. About a minute, and nothing is downloaded yet.";
    static final String CHECK_BUTTON = "Check this phone", NEXT = "Next", DONE = "Done", CLOSE = "Close", SKIP = "Skip";

    private static final int HELLO = 0, SYSTEMS = 1, CHECK = 2, ANSWER = 3, PAGES = 4;

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final boolean still;
    private final StorySegments segments;
    private final ScrollView scroll;
    private final LinearLayout column;
    private final TextView skip, button;
    private final List<View> parts = new ArrayList<>();
    private final View[] rowBox = new View[OnboardingProbe.ROWS];
    private final TextView[] rowValue = new TextView[OnboardingProbe.ROWS];
    private final boolean[] rowShown = new boolean[OnboardingProbe.ROWS], rowDone = new boolean[OnboardingProbe.ROWS];
    private OnboardingRing ring;
    private View rule;

    private int page = -1;
    private long pageAt;
    private boolean touched;
    private OnboardingPick.Pick answered;

    OnboardingView(Context c, Host host) {
        super(c);
        this.host = host;
        this.still = HelloRobot.animationsOff(c);
        setBackgroundColor(Ui.BG);

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(26), dp(52), dp(26), dp(84));
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        segments = new StorySegments(c);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, dp(14), Gravity.TOP);
        sl.leftMargin = sl.rightMargin = dp(26);
        sl.topMargin = dp(8);
        addView(segments, sl);

        skip = Ui.quietLink(c, SKIP, v -> host.skip());
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        kl.topMargin = dp(18);
        kl.rightMargin = dp(14);
        addView(skip, kl);

        button = Ui.primaryButton(c, NEXT, v -> press());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bl.bottomMargin = dp(22);
        addView(button, bl);

        show(HELLO);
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

    /** Adds @v to the page as its next part (they come in one after another). */
    private void part(View v, int w, int h, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = dp(topDp);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(v, lp);
        parts.add(v);
    }

    private TextView heading(String s, int topDp) {
        TextView h = label(s, 25, Ui.TEXT);
        h.setTypeface(Ui.SEMI);
        h.setLetterSpacing(-0.02f);
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        part(h, -1, -2, topDp);
        return h;
    }

    private void sentence(String s) {
        TextView t = label(s, 15.5f, Ui.DIM);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setLineSpacing(0, 1.16f);
        // room for three lines whatever the sentence, so the heading is at the same height on the first two pages
        t.setMinLines(3);
        part(t, -1, -2, 10);
    }

    // ---- pages ---------------------------------------------------------------------------------------------------

    /** The bottom button: on from the first page, the check from the second, the end from the answer. */
    private void press() {
        if (page == HELLO) {
            show(SYSTEMS);
        } else if (page == SYSTEMS) {
            show(CHECK);
            host.check();
            if (answered != null) {
                done(answered);
            }
        } else if (page == ANSWER && answered != null) {
            host.main(answered);
        }
    }

    private void show(int to) {
        page = to;
        pageAt = SystemClock.uptimeMillis();
        column.removeAllViews();
        parts.clear();
        rule = null;
        ring = null;
        scroll.scrollTo(0, 0);
        Context c = getContext();
        int screenH = c.getResources().getConfiguration().screenHeightDp, screenW = c.getResources().getConfiguration().screenWidthDp;
        int art = WhatsNewLayout.artDp(screenH), wide = Math.min(screenW - 52, 420);
        if (to == HELLO || to == SYSTEMS) {
            // the picture's slot is the same height on both pages, so the heading does not jump
            FrameLayout slot = new FrameLayout(c);
            column.addView(slot, new LinearLayout.LayoutParams(-1, dp(art)));
            if (to == HELLO) {
                View r = new HelloRobot(c, art);
                slot.addView(r, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
                parts.add(r);
                heading(Brand.tagline() + ".", 14);
                sentence(Brand.SECOND_LINE + ".");
            } else {
                rule = StoryArt.family(c, wide, art, slot, parts);
                heading(SYSTEMS_HEADING, 14);
                sentence(SYSTEMS_LINE);
            }
        } else if (to == CHECK) {
            buildCheck(c);
        } else {
            buildAnswer(c, answered);
        }
        button.setText(to == HELLO ? NEXT : to == SYSTEMS ? CHECK_BUTTON : answered != null && !answered.any() ? CLOSE : DONE);
        button.setVisibility(to == CHECK ? INVISIBLE : VISIBLE);
        skip.setVisibility(to == ANSWER ? INVISIBLE : VISIBLE);
        frame();
    }

    private void buildCheck(Context c) {
        ring = new OnboardingRing(c, OnboardingProbe.ROWS);
        part(ring, dp(112), dp(112), 0);
        heading("Looking at this phone", 22);
        for (int i = 0; i < OnboardingProbe.ROWS; i++) {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            Ui.line(c, box, 0, 0);
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(11), 0, dp(11));
            Ui.text(c, row, OnboardingProbe.label(i), 15, Ui.TEXT);
            TextView value = new TextView(c);
            value.setTextSize(15);
            value.setGravity(Gravity.END);
            value.setPadding(dp(14), 0, 0, 0);
            value.setTextColor(Ui.FAINT);
            row.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
            box.setAlpha(0f);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
            bl.topMargin = i == 0 ? dp(18) : 0;
            // a row is no part of the page's entrance: it comes in when its check starts
            column.addView(box, bl);
            rowBox[i] = box;
            rowValue[i] = value;
            rowShown[i] = rowDone[i] = false;
        }
    }

    // ---- time ----------------------------------------------------------------------------------------------------

    private final Runnable tick = this::frame;

    /** How full the showing page's line at the top is: the first page's by its time, the check's by its rows. */
    private float pagePart(long in) {
        if (page == HELLO) {
            return still || touched ? 1f : Math.min(1f, in / (float) WhatsNewLayout.PAGE_MS);
        }
        if (page == CHECK) {
            int n = 0;
            for (boolean b : rowDone) {
                n += b ? 1 : 0;
            }
            return n / (float) OnboardingProbe.ROWS;
        }
        return 1f;
    }

    /** Places every part for this moment, and goes on from the first page when its time is over. */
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
        segments.set(page, pagePart(in), PAGES);
        if (still || !isAttachedToWindow()) {
            return;
        }
        if (page == HELLO && !touched && in >= WhatsNewLayout.PAGE_MS) {
            show(SYSTEMS);
            return;
        }
        if (in < WhatsNewLayout.PAGE_MS + 200) {
            postOnAnimation(tick);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pageAt = SystemClock.uptimeMillis();
        frame();
    }

    /** A finger on the first page keeps it: it then goes on by its button only. */
    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (page == HELLO && e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
            touched = true;
        }
        return super.dispatchTouchEvent(e);
    }

    // ---- the check ----------------------------------------------------------------------------------------------

    /** One row of the check; called on the main thread by the probe. */
    void row(int index, String label, String value, int state) {
        if (index < 0 || index >= OnboardingProbe.ROWS || page != CHECK || ring == null) {
            return;
        }
        if (!rowShown[index]) {
            rowShown[index] = true;
            rowBox[index].animate().alpha(1f).setDuration(200).start();
        }
        TextView v = rowValue[index];
        if (state == OnboardingProbe.CHECKING) {
            v.setText(value == null || value.isEmpty() ? "checking" : value);
            v.setTextColor(Ui.FAINT);
            ring.creep(index);
            return;
        }
        v.setText(value);
        boolean caution = state == OnboardingProbe.CAUTION;
        if (caution) {
            v.setTextColor(Ui.ORANGE);
        } else if (state == OnboardingProbe.NEUTRAL) {
            v.setTextColor(Ui.DIM);
        } else {
            v.setTextColor(value != null && value.toLowerCase().contains("passed") ? Ui.GREEN : Ui.TEXT);
        }
        ring.fill(index, caution);
        rowDone[index] = true;
        frame();
        lastResultMs = SystemClock.uptimeMillis();
    }

    private long lastResultMs;

    // ---- the answer ---------------------------------------------------------------------------------------------

    /** The check is over; called on the main thread by the probe. The last ring part is let close before the answer comes. */
    void done(OnboardingPick.Pick pick) {
        if (page == ANSWER) {
            return;
        }
        answered = pick;
        if (page != CHECK) {
            // the answer came before the check page was up (the demo): press() brings it back
            return;
        }
        long wait = lastResultMs + Math.round(900 * (HelloRobot.animationsOff(getContext()) ? 0 : 1)) - SystemClock.uptimeMillis();
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> show(ANSWER), Math.max(0, wait));
    }

    private void buildAnswer(Context c, OnboardingPick.Pick pick) {
        boolean none = !pick.any();
        heading(none ? pick.title.isEmpty() ? "This phone can't run it" : pick.title : "This phone can run", 6);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        for (OnboardingPick.Row r : pick.systems) {
            final OnboardingPick.Row row = r;
            boolean start = r.yes && !r.guest.isEmpty();
            // a tap on a row: the longer words, and for a yes the way to get it
            LinearLayout rr = Ui.listRow(c, r.name, r.value, true, Ui.TEXT, v -> {
                Sheet sh = Sheet.with((Activity) getContext()).title(row.name + (row.yes ? ": yes" : ": not on this phone")).text(row.detail);
                if (start) {
                    sh.button("Get " + row.name, false, () -> host.get(row.guest));
                }
                sh.link("Close", null).show();
            });
            // a no is grey, a yes green
            TextView val = (TextView) rr.getChildAt(1);
            val.setTextColor(r.yes ? Ui.ROBOT : Ui.DIM);
            val.setMaxWidth(dp(190));
            list.addView(rr, new LinearLayout.LayoutParams(-1, -2));
            if (!r.info.isEmpty()) {
                TextView info = Ui.text(c, list, r.info, 13, Ui.FAINT);
                info.setLineSpacing(0, 1.1f);
                ((LinearLayout.LayoutParams) info.getLayoutParams()).bottomMargin = dp(start ? 0 : 10);
            }
            if (start) {
                // a button by its look (an edge, the app's quieter capsule): as plain text it read as a caption of the row
                TextView get = Ui.capsule(c, "Get " + r.name, true, v -> host.get(row.guest));
                LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-2, -2);
                gl.topMargin = dp(r.info.isEmpty() ? 2 : 10);
                gl.bottomMargin = dp(14);
                list.addView(get, gl);
            }
            Ui.line(c, list, 0, 0);
        }
        part(list, -1, -2, 22);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }
}
