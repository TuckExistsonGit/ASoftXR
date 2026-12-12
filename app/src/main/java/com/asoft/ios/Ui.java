package com.asoft.ios;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The home screen's look for the setup page: its colours, type sizes and its two kinds of action (the light capsule and
 * the plain coloured text), so both read as one app. MainActivity keeps its own copies of the same values.
 */
final class Ui {
    private Ui() {}

    static final int BG = Color.BLACK, LINE = 0xff26262a, TEXT = 0xfff5f5f7, DIM = 0xff8e8e93, FAINT = 0xff636366,
            LINK = 0xff6cb2ff, RED = 0xffff5a50, GREEN = 0xff32d74b, ORANGE = 0xffff9f0a;
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    /** The rebrand's own colours (DESIGN.md): the robot's green for "Ready", the ring's gradient for a selected tab, the sheet's ground. */
    static final int ROBOT = 0xff3ddc84, RING_A = 0xff7c7bff, RING_B = 0xff35c2ff, SHEET = 0xff141416;
    /** Semi-bold, as the design's headlines and buttons (weight 600-650 where the font has it). */
    static final Typeface SEMI = Build.VERSION.SDK_INT >= 28 ? Typeface.create(Typeface.DEFAULT, 600, false) : MEDIUM;

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static TextView text(Context c, LinearLayout to, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        to.addView(t);
        return t;
    }

    static LinearLayout.LayoutParams top(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px;
        return lp;
    }

    /** The main action of a section: a light capsule, or (@outline) only its edge for the quieter one. */
    static TextView capsule(Context c, String s, boolean outline, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(15);
        t.setTypeface(MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 38));
        t.setMinWidth(dp(c, 92));
        t.setPadding(dp(c, 20), dp(c, 8), dp(c, 20), dp(c, 8));
        t.setOnClickListener(l);
        GradientDrawable g = round(c, outline ? Color.TRANSPARENT : TEXT, 19);
        if (outline) {
            g.setStroke(dp(c, 1.2f), 0xff6e6e73);
        }
        t.setTextColor(outline ? TEXT : 0xff0b0b0d);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(outline ? 0x30ffffff : 0x30000000), g, round(c, Color.WHITE, 19)));
        return t;
    }

    /** Plain coloured text that acts. */
    static TextView link(Context c, String s, int color, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(14.5f);
        t.setTextColor(color);
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 8), dp(c, 9));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28ffffff), null, round(c, Color.WHITE, 14)));
        t.setOnClickListener(l);
        return t;
    }

    /** A hairline across a column. */
    static void line(Context c, LinearLayout to, int topDp, int bottomDp) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 0.75f)));
        lp.topMargin = dp(c, topDp);
        lp.bottomMargin = dp(c, bottomDp);
        to.addView(v, lp);
    }

    /** The status dot of a state line: grey off, amber at work, green there. */
    static void dot(Context c, View dot, int color) {
        dot.setBackground(round(c, color, 4));
    }

    // -- the rebrand's small kit (DESIGN.md "Look"): one primary capsule, quiet links, a state line, a section label, hairline rows

    /** The one primary button of a page: a white capsule, black text, 44 dp high. @on false draws it faint and inert. */
    static TextView primaryButton(Context c, String s, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setTextSize(15);
        t.setTypeface(SEMI);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setMinWidth(dp(c, 176));
        t.setPadding(dp(c, 26), dp(c, 6), dp(c, 26), dp(c, 6));
        t.setSingleLine(false);
        t.setText(s);
        t.setOnClickListener(l);
        primaryStyle(c, t, true, false);
        return t;
    }

    /** (Re)draws a primary button: @on a white capsule, else a faint one that takes no tap; @danger the red capsule a question uses. */
    static void primaryStyle(Context c, TextView t, boolean on, boolean danger) {
        int fill = danger ? 0xffff453a : TEXT;
        t.setTextColor(danger ? Color.WHITE : 0xff0b0b0d);
        GradientDrawable g = round(c, on ? fill : 0x24ffffff, 22);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30000000), g, round(c, Color.WHITE, 22)));
        if (!on) {
            t.setTextColor(FAINT);
        }
        t.setEnabled(on);
        t.setClickable(on);
    }

    /** A quiet text link: grey, centred, no frame. A tap target of 40 dp or more, whatever the text size. */
    static TextView quietLink(Context c, String s, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(DIM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 40));
        t.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28ffffff), null, round(c, Color.WHITE, 14)));
        t.setOnClickListener(l);
        return t;
    }

    /** The state line: one grey sentence whose first word may be green (Ready, Running) or red (Stopped.). */
    static TextView stateLine(Context c) {
        TextView t = new TextView(c);
        t.setTextSize(15);
        t.setTextColor(DIM);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(dp(c, 1.5f), 1f);
        return t;
    }

    /** Sets a state line: @word in @wordColor (0: the line's own grey), then @rest. */
    static void setStateLine(TextView t, String word, int wordColor, String rest) {
        String w = word == null ? "" : word, r = rest == null ? "" : rest;
        SpannableStringBuilder b = new SpannableStringBuilder(w).append(r);
        if (wordColor != 0 && !w.isEmpty()) {
            b.setSpan(new ForegroundColorSpan(wordColor), 0, w.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        t.setText(b);
    }

    /** A section label such as MORE SYSTEMS: small, faint, upper case, spaced. */
    static TextView sectionLabel(Context c, String s) {
        TextView t = new TextView(c);
        t.setText(s.toUpperCase(java.util.Locale.ROOT));
        t.setTextSize(11);
        t.setTextColor(FAINT);
        t.setLetterSpacing(0.08f);
        return t;
    }

    /**
     * A hairline list row: its label at the left, its value (grey) at the right, an optional chevron, a line under it.
     * Wraps instead of clipping at a large font scale. @l null: not tappable (a plain fact).
     */
    static LinearLayout listRow(Context c, String label, String value, boolean chevron, int labelColor, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(c, 50));
        r.setPadding(0, dp(c, 10), 0, dp(c, 10));
        TextView name = new TextView(c);
        name.setText(label);
        name.setTextSize(16);
        name.setTextColor(labelColor);
        r.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(c);
            v.setText(value);
            v.setTextSize(14.5f);
            v.setTextColor(DIM);
            v.setGravity(Gravity.END);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
            vlp.leftMargin = dp(c, 12);
            vlp.weight = 0.0f;
            r.addView(v, vlp);
            v.setMaxWidth(dp(c, 170));
        }
        if (chevron) {
            TextView ch = new TextView(c);
            ch.setText("\u203a");
            ch.setTextSize(19);
            ch.setTextColor(FAINT);
            ch.setPadding(dp(c, 10), 0, 0, dp(c, 2));
            r.addView(ch);
        }
        if (l != null) {
            TypedValue tv = new TypedValue();
            c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            r.setBackgroundResource(tv.resourceId);
            r.setOnClickListener(l);
        }
        return r;
    }

    /**
     * The launcher's robot as the small logo of a top bar, @heightDp tall. The launcher foreground keeps a wide safe-zone margin
     * (the robot fills about 55% of its height), so the picture is cropped to the robot's own box.
     */
    static View logo(Context c, int heightDp) {
        return new Logo(c, heightDp);
    }

    /** The robot's box inside the launcher foreground, as fractions of it (measured on the 432 px picture: 82,104 to 350,341). */
    static final float LOGO_L = 82f / 432, LOGO_T = 104f / 432, LOGO_R = 350f / 432, LOGO_B = 341f / 432;

    private static final class Logo extends View {
        private final android.graphics.drawable.Drawable d;
        private final int h;

        Logo(Context c, int heightDp) {
            super(c);
            d = c.getResources().getDrawable(R.drawable.ic_launcher_foreground, c.getTheme());
            h = dp(c, heightDp);
        }

        @Override
        protected void onMeasure(int w, int hh) {
            setMeasuredDimension(Math.round(h * (LOGO_R - LOGO_L) / (LOGO_B - LOGO_T)), h);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            // the whole picture is scaled so the robot's box fills this view; the margin falls outside it
            float full = getHeight() / (LOGO_B - LOGO_T);
            d.setBounds(Math.round(-LOGO_L * full), Math.round(-LOGO_T * full), Math.round((1 - LOGO_L) * full), Math.round((1 - LOGO_T) * full));
            d.draw(c);
        }
    }
}
