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
 * The first-run screen (DESIGN.md "First run"), in three pages on the app's black. Hello: the robot waves (HelloRobot), the short
 * sentence, its second line, "Check this phone". Check: the ten-part ring's kind (OnboardingRing, one part per row) with the rows
 * of the phone check as their results come in. Answer: "This phone can run", a row per system (yes, or no with a reason in a few
 * words; a tap opens the longer reason), one proposed "Get ..." button and "Choose another system"; where nothing but iOS 16 runs,
 * the honest page with "Tell us about this phone". The checks, the pick and what the buttons do are the activity's, as before.
 * Pages change by a short fade; with the system's animations off they change at once.
 */
final class OnboardingView extends FrameLayout {
    /** What the screen asks of its activity. */
    interface Host {
        /** "Check this phone" was tapped: start the check. */
        void check();

        /** "Skip, I'll pick myself". */
        void skip();

        /** The main button of the answer (or "Close" when {@code pick.guest} is empty). */
        void main(OnboardingPick.Pick pick);

        /** "Tell us about this phone": the existing port request. */
        void tellUs();
    }

    private static final int HELLO = 0, CHECK = 1, ANSWER = 2;
    private static final long FADE_MS = 250;

    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout hello, check, answer;
    private final View[] rowBox = new View[OnboardingProbe.ROWS];
    private final TextView[] rowValue = new TextView[OnboardingProbe.ROWS];
    private final boolean[] rowShown = new boolean[OnboardingProbe.ROWS];
    private final OnboardingRing ring;
    private final TextView skip;
    private final ScrollView scroll;
    private final LinearLayout column;

    private int page = HELLO;
    private OnboardingPick.Pick answered;

    OnboardingView(Context c, Host host) {
        super(c);
        this.host = host;
        setBackgroundColor(Ui.BG);

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(26), dp(16), dp(26), dp(16));
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        hello = group(c);
        check = group(c);
        answer = group(c);
        ring = new OnboardingRing(c, OnboardingProbe.ROWS);
        buildHello(c);
        buildCheck(c);
        check.setVisibility(GONE);
        answer.setVisibility(GONE);

        skip = Ui.quietLink(c, "Skip, I'll pick myself", v -> host.skip());
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        slp.bottomMargin = dp(8);
        addView(skip, slp);
    }

    private int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    private LinearLayout group(Context c) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setGravity(Gravity.CENTER_HORIZONTAL);
        // each page is centred in the screen's height, so a short one does not hug the top
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        column.addView(g, lp);
        return g;
    }

    private TextView centred(LinearLayout to, String s, float sp, int color, int topDp) {
        TextView t = Ui.text(getContext(), to, s, sp, color);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setLineSpacing(0, 1.12f);
        ((LinearLayout.LayoutParams) t.getLayoutParams()).topMargin = dp(topDp);
        return t;
    }

    /** The small top bar of the later pages: the logo and the name. */
    private void bar(LinearLayout to) {
        LinearLayout b = new LinearLayout(getContext());
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.addView(Ui.logo(getContext(), 30));
        TextView name = Ui.text(getContext(), b, Brand.NAME, 17, Ui.TEXT);
        name.setTypeface(Ui.SEMI);
        name.setPadding(dp(10), 0, 0, 0);
        to.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    private void buildHello(Context c) {
        // the robot takes the free height (a tall phone gets a large one), within 180 to 300 dp
        int h = c.getResources().getConfiguration().screenHeightDp;
        int size = Math.max(180, Math.min(300, Math.round(h * 0.36f)));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        hello.addView(new HelloRobot(c, size), rp);
        TextView title = centred(hello, Brand.tagline() + ".", 24, Ui.TEXT, 10);
        title.setTypeface(Ui.SEMI);
        title.setLetterSpacing(-0.02f);
        centred(hello, Brand.SECOND_LINE + ".", 15, Ui.DIM, 10);
        TextView go = Ui.primaryButton(c, "Check this phone", v -> startCheck());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(26);
        hello.addView(go, lp);
        centred(hello, "About a minute \u00b7 nothing is downloaded yet", 13, Ui.FAINT, 10);
    }

    private void buildCheck(Context c) {
        bar(check);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(112), dp(112));
        rl.topMargin = dp(36);
        rl.gravity = Gravity.CENTER_HORIZONTAL;
        check.addView(ring, rl);
        TextView heading = centred(check, "Looking at this phone", 22, Ui.TEXT, 22);
        heading.setTypeface(Ui.SEMI);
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
            check.addView(box, bl);
            rowBox[i] = box;
            rowValue[i] = value;
        }
    }

    // ---- timing -------------------------------------------------------------------------------------------------

    /** Shows @to and hides the others: a fade, or at once when the system's animations are off. */
    private void show(LinearLayout to) {
        boolean still = HelloRobot.animationsOff(getContext());
        for (LinearLayout g : new LinearLayout[] {hello, check, answer}) {
            if (g != to) {
                g.setVisibility(GONE);
            }
        }
        to.setVisibility(VISIBLE);
        scroll.scrollTo(0, 0);
        if (still) {
            to.setAlpha(1f);
        } else {
            to.setAlpha(0f);
            to.animate().alpha(1f).setDuration(FADE_MS).start();
        }
    }

    // ---- page 2 -------------------------------------------------------------------------------------------------

    private void startCheck() {
        if (page != HELLO) {
            return;
        }
        page = CHECK;
        host.check();
        show(check);
    }

    /** One row of the check; called on the main thread by the probe. */
    void row(int index, String label, String value, int state) {
        if (index < 0 || index >= OnboardingProbe.ROWS) {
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
        lastResultMs = SystemClock.uptimeMillis();
    }

    private long lastResultMs;

    // ---- page 3 -------------------------------------------------------------------------------------------------

    /** The check is over; called on the main thread by the probe. The last ring part is let close before the answer comes. */
    void done(OnboardingPick.Pick pick) {
        if (page == ANSWER || answered != null) {
            return;
        }
        if (page == HELLO) {
            // the answer came before the page left the first one (the demo): hold it until the check page is up
            answered = pick;
            return;
        }
        answered = pick;
        long wait = lastResultMs + Math.round(900 * (HelloRobot.animationsOff(getContext()) ? 0 : 1)) - SystemClock.uptimeMillis();
        handler.postDelayed(() -> showAnswer(pick), Math.max(0, wait));
    }

    private void showAnswer(OnboardingPick.Pick pick) {
        page = ANSWER;
        skip.setVisibility(GONE);
        buildAnswer(getContext(), pick);
        show(answer);
    }

    private void buildAnswer(Context c, OnboardingPick.Pick pick) {
        answer.removeAllViews();
        bar(answer);
        boolean none = pick.guest.isEmpty();
        TextView title = centred(answer, none ? pick.title.isEmpty() ? "This phone can't run it" : pick.title
                : pick.nothingNative ? "Only iOS 16 runs here" : "This phone can run", 24, Ui.TEXT, 36);
        title.setTypeface(Ui.SEMI);
        title.setLetterSpacing(-0.02f);
        if (!none && pick.nothingNative) {
            // why iOS 27 does not: the row's own words, in a sentence
            String why = "";
            for (OnboardingPick.Row r : pick.systems) {
                if ("iOS 27".equals(r.name) && !r.yes) {
                    why = r.detail;
                }
            }
            if (!why.isEmpty()) {
                centred(answer, why, 14, Ui.DIM, 10);
            }
        } else if (!none && !pick.caution.isEmpty()) {
            centred(answer, pick.caution, 13, Ui.ORANGE, 8);
        }
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        for (OnboardingPick.Row r : pick.systems) {
            final OnboardingPick.Row row = r;
            LinearLayout rr = Ui.listRow(c, r.name, r.value, true, Ui.TEXT, v -> Sheet.with((Activity) getContext())
                    .title(row.name + (row.yes ? ": yes" : ": not on this phone")).text(row.detail).button("Close", false, null).show());
            // a no is grey, a yes green
            TextView val = (TextView) rr.getChildAt(1);
            val.setTextColor(r.yes ? Ui.ROBOT : Ui.DIM);
            val.setMaxWidth(dp(190));
            list.addView(rr, new LinearLayout.LayoutParams(-1, -2));
            Ui.line(c, list, 0, 0);
        }
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.topMargin = dp(22);
        answer.addView(list, ll);
        if (none) {
            addButton(Ui.primaryButton(c, "Close", v -> host.main(pick)), 28);
            return;
        }
        if (pick.nothingNative) {
            addButton(Ui.primaryButton(c, "Tell us about this phone", v -> host.tellUs()), 30);
            centred(answer, "Needs root to read the phone \u00b7 nothing is sent by itself", 12.5f, Ui.FAINT, 4);
            TextView anyway = Ui.quietLink(c, OnboardingPick.getButton(pick.button).replace(" anyway", "") + " anyway", v -> host.main(pick));
            anyway.setTextColor(Ui.TEXT);
            addButton(anyway, 14);
            return;
        }
        TextView main = Ui.primaryButton(c, OnboardingPick.getButton(pick.button), v -> host.main(pick));
        addButton(main, 30);
        if (!pick.hint.isEmpty()) {
            centred(answer, pick.hint, 13, Ui.FAINT, 4);
        }
        List<OnboardingPick.Row> others = new ArrayList<>();
        for (OnboardingPick.Row r : pick.systems) {
            if (r.yes && !r.guest.isEmpty() && !r.guest.equals(pick.guest)) {
                others.add(r);
            }
        }
        if (!others.isEmpty()) {
            TextView other = Ui.quietLink(c, "Choose another system", v -> chooseOther(pick, others));
            other.setTextColor(Ui.TEXT);
            addButton(other, 14);
        }
    }

    private void addButton(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        answer.addView(v, lp);
    }

    /** The systems that run here other than the proposed one: a tap starts that one's setup, as the main button would. */
    private void chooseOther(OnboardingPick.Pick pick, List<OnboardingPick.Row> others) {
        Sheet s = Sheet.with((Activity) getContext()).title("Choose another system").text("Each one is downloaded from Apple on this phone.");
        for (OnboardingPick.Row r : others) {
            final OnboardingPick.Row row = r;
            s.row(r.name, r.value, () -> {
                OnboardingPick.Pick p = new OnboardingPick.Pick();
                p.guest = row.guest;
                p.title = pick.title;
                p.button = "Set up " + row.name;
                host.main(p);
            });
        }
        s.link("Skip, I'll pick on the home page", host::skip).show();
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }
}
