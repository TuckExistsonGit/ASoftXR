package com.asoft.ios;

import android.content.Context;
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
 * The shape the first run and the what's new screen share: the tree ({@link OrchardStage}) over the whole upper part, and under
 * it a heading, a sentence or a few rows, one button and one quiet line. The tree is one picture that goes on from step to
 * step; only the words change, coming in one after another. The words' box keeps its height, so nothing jumps; words that
 * do not fit it (a large font) scroll in it.
 */
abstract class OrchardScreen extends FrameLayout implements OrchardStage.Host {
    /** The words' height, dp, before the font's scale; at most this share of the screen. */
    private static final int WORDS_DP = 168;
    private static final float WORDS_SHARE = 0.42f;

    final boolean still;
    final OrchardStage stage;
    final TextView skip, button, foot;
    private final FrameLayout picture;
    /** The Duo in the tree's place, for a phone that folds ({@link #showDuo}); made when it is wanted. */
    private DuoHello duo;
    private float room = 1f;
    private final LinearLayout words;
    private final ScrollView scroll;
    private final List<View> parts = new ArrayList<>();
    private final Runnable tick = this::frame;
    private long wordsAt;

    OrchardScreen(Context c, boolean stillForced) {
        super(c);
        still = stillForced || OrchardStage.animationsOff(c);
        setBackgroundColor(Ui.BG);
        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        addView(column, new FrameLayout.LayoutParams(-1, -1));

        stage = new OrchardStage(c, this, still);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, 0, 1f);
        tl.topMargin = dp(20);
        picture = new FrameLayout(c);
        picture.setClipChildren(false);
        picture.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        column.addView(picture, tl);

        scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(26), 0, dp(26), 0);
        scroll.addView(words, new FrameLayout.LayoutParams(-1, -2));
        column.addView(scroll, new LinearLayout.LayoutParams(-1, wordsHeight(1f)));

        button = Ui.primaryButton(c, "", v -> press());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.gravity = Gravity.CENTER_HORIZONTAL;
        bl.topMargin = dp(10);
        column.addView(button, bl);

        foot = Ui.quietLink(c, "", v -> foot());
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, -2);
        fl.gravity = Gravity.CENTER_HORIZONTAL;
        fl.topMargin = dp(2);
        fl.bottomMargin = dp(8);
        column.addView(foot, fl);

        skip = Ui.quietLink(c, "", v -> skip());
        FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        kl.topMargin = dp(8);
        kl.rightMargin = dp(14);
        addView(skip, kl);
    }

    /** The one button. */
    abstract void press();

    /** The quiet line under it, where it acts. */
    abstract void foot();

    abstract void skip();

    /** The phone was shaken: the same as the button, where the button shakes the tree. */
    @Override
    public void shaken() {}

    final int dp(float v) {
        return Ui.dp(getContext(), v);
    }

    /** The words' box: @more times its usual height (the last page of what's new has a list). */
    private int wordsHeight(float more) {
        android.content.res.Configuration k = getContext().getResources().getConfiguration();
        float want = WORDS_DP * more * Math.max(1f, Math.min(1.6f, k.fontScale));
        return dp(Math.min(want, k.screenHeightDp * WORDS_SHARE * Math.min(more, 1.2f)));
    }

    /** The Duo that bends with the phone instead of the tree, or the tree again. */
    final void showDuo(boolean on) {
        if (on && duo == null) {
            duo = new DuoHello(getContext(), still);
            picture.addView(duo, new FrameLayout.LayoutParams(-1, -1));
        }
        if (duo != null) {
            duo.setVisibility(on ? VISIBLE : GONE);
        }
        stage.setVisibility(on ? INVISIBLE : VISIBLE);
    }

    /** A phone that folds changes its screen under this page. */
    @Override
    protected void onConfigurationChanged(android.content.res.Configuration now) {
        super.onConfigurationChanged(now);
        roomForWords(room);
    }

    final void roomForWords(float more) {
        room = more;
        int h = wordsHeight(more);
        if (scroll.getLayoutParams().height != h) {
            scroll.getLayoutParams().height = h;
            scroll.requestLayout();
        }
    }

    // ---- words ---------------------------------------------------------------------------------------------------

    /** Starts a new step's words with @heading. */
    final void say(String heading) {
        words.removeAllViews();
        parts.clear();
        scroll.scrollTo(0, 0);
        TextView h = text(heading, 25, Ui.TEXT);
        h.setTypeface(Ui.SEMI);
        h.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        h.setLetterSpacing(-0.02f);
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            h.setAccessibilityHeading(true);
        }
        part(h, 4);
        wordsAt = SystemClock.uptimeMillis();
        frame();
        postOnAnimation(tick);
    }

    /** A new step whose heading has a word over it, such as "Experiment". */
    final void say(String over, String heading) {
        say(heading);
        TextView t = text(over, 14, Ui.ORANGE);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        words.addView(t, 0, new LinearLayout.LayoutParams(-1, -2));
        parts.add(0, t);
        frame();
    }

    final void sentence(String s, int topDp) {
        TextView t = text(s, 15.5f, Ui.DIM);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setLineSpacing(0, 1.16f);
        part(t, topDp);
    }

    /** Adds @v as the step's next part: the parts come in one after another. */
    final void part(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        words.addView(v, lp);
        parts.add(v);
        v.setAlpha(still ? 1f : 0f);
    }

    /** Adds @v under the parts without an entrance of its own. */
    final void addRow(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        words.addView(v, lp);
    }

    final TextView text(String s, float sp, int color) {
        TextView t = new TextView(getContext());
        // a system's name is not broken from its number
        t.setText(s.replace("iOS ", "iOS\u00a0"));
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    /** The button's word ("" for none; its room stays) and the quiet line's; @acts false: the line is only words. */
    final void buttons(String main, String line, boolean acts) {
        button.setText(main);
        button.setVisibility(main.isEmpty() ? INVISIBLE : VISIBLE);
        foot.setText(line);
        foot.setVisibility(line.isEmpty() ? INVISIBLE : VISIBLE);
        foot.setTextColor(acts ? Ui.DIM : Ui.FAINT);
        foot.setClickable(acts);
        foot.setFocusable(acts);
    }

    private void frame() {
        removeCallbacks(tick);
        long in = still ? Long.MAX_VALUE / 4 : SystemClock.uptimeMillis() - wordsAt;
        for (int i = 0; i < parts.size(); i++) {
            float e = WhatsNewLayout.enter(in, i, 90);
            parts.get(i).setAlpha(e);
            parts.get(i).setTranslationY((1f - e) * dp(12));
        }
        if (!still && in < WhatsNewLayout.IN_MS + 90L * parts.size()) {
            postOnAnimation(tick);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        wordsAt = SystemClock.uptimeMillis();
        frame();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }
}
