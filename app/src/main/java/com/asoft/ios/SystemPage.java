package com.asoft.ios;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The design's one pattern for a page of systems (DESIGN.md "One pattern for every screen"): the stage with its devices, under
 * it the systems' names as tabs (the selected one white with the ring's gradient under it), ONE state line, ONE primary button,
 * and at most one text link. The home is this with iOS 27 (and macOS); a system's own page (iOS 26, iOS 16, watchOS) is this
 * with one. It only draws what each HomeSystem says (SystemLine) and passes taps back; "Details" opens the bottom sheet.
 */
final class SystemPage extends LinearLayout {
    private final Activity a;
    private final StageView stage;
    private final LinearLayout tabs;
    private final TextView line, button, link, details, dot;
    private final LinearLayout linkRow;
    private final List<HomeSystem> systems = new ArrayList<>();
    private final List<TextView> tabViews = new ArrayList<>();
    private final List<View> tabBars = new ArrayList<>();
    private int selected;
    private boolean refreshQueued;

    SystemPage(Activity a, int stageHeightDp) {
        super(a);
        this.a = a;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        stage = new StageView(a);
        stage.setTap(this::tapped);
        addView(stage, new LayoutParams(-1, Ui.dp(a, stageHeightDp)));
        tabs = new LinearLayout(a);
        tabs.setOrientation(HORIZONTAL);
        tabs.setGravity(Gravity.CENTER);
        LayoutParams tlp = new LayoutParams(-2, -2);
        tlp.topMargin = Ui.dp(a, 14);
        addView(tabs, tlp);
        line = Ui.stateLine(a);
        LayoutParams llp = new LayoutParams(-1, -2);
        llp.topMargin = Ui.dp(a, 8);
        llp.leftMargin = llp.rightMargin = Ui.dp(a, 24);
        addView(line, llp);
        button = Ui.primaryButton(a, "", v -> {
            HomeSystem s = current();
            if (s != null) {
                s.onButton();
            }
        });
        LayoutParams blp = new LayoutParams(-2, -2);
        blp.topMargin = Ui.dp(a, 16);
        addView(button, blp);
        linkRow = new LinearLayout(a);
        linkRow.setOrientation(HORIZONTAL);
        linkRow.setGravity(Gravity.CENTER);
        link = Ui.quietLink(a, "", v -> linkTapped());
        details = Ui.quietLink(a, "Details", v -> showDetails());
        details.setTextColor(Ui.FAINT);
        dot = Ui.quietLink(a, "·", null);
        dot.setClickable(false);
        dot.setBackground(null);
        dot.setPadding(0, 0, 0, 0);
        linkRow.addView(link);
        linkRow.addView(dot);
        linkRow.addView(details);
        LayoutParams rlp = new LayoutParams(-2, -2);
        rlp.topMargin = Ui.dp(a, 4);
        addView(linkRow, rlp);
    }

    /** Shows @list (one or two systems); @keep the name that stays selected if it is still there. */
    void setSystems(List<HomeSystem> list, String keep) {
        for (HomeSystem s : systems) {
            s.setListener(null);
        }
        boolean same = systems.size() == list.size();
        for (int i = 0; same && i < list.size(); i++) {
            same = systems.get(i).name().equals(list.get(i).name());
        }
        String was = keep != null ? keep : selected < systems.size() ? systems.get(selected).name() : null;
        systems.clear();
        systems.addAll(list);
        selected = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).name().equals(was)) {
                selected = i;
            }
        }
        for (HomeSystem s : systems) {
            s.setListener(this::queueRefresh);
        }
        if (!stage.builtFor(list)) {
            stage.build(list, selected);
        } else if (stage.selected() != selected) {
            stage.select(selected, false);
        }
        buildTabs();
        refresh();
    }

    String selectedName() {
        HomeSystem s = current();
        return s == null ? null : s.name();
    }

    private HomeSystem current() {
        return selected >= 0 && selected < systems.size() ? systems.get(selected) : null;
    }

    private void buildTabs() {
        tabs.removeAllViews();
        tabViews.clear();
        tabBars.clear();
        for (int i = 0; i < systems.size(); i++) {
            final int idx = i;
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(Ui.dp(a, 13), Ui.dp(a, 4), Ui.dp(a, 13), Ui.dp(a, 4));
            col.setOnClickListener(v -> select(idx));
            TextView t = new TextView(a);
            t.setText(systems.get(i).name());
            t.setTextSize(17);
            t.setTypeface(Ui.SEMI);
            col.addView(t);
            // the ring's gradient under the selected tab
            View bar = new View(a);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {Ui.RING_A, Ui.RING_B});
            g.setCornerRadius(Ui.dp(a, 1));
            bar.setBackground(g);
            LayoutParams blp = new LayoutParams(-1, Math.max(2, Ui.dp(a, 2)));
            blp.topMargin = Ui.dp(a, 5);
            col.addView(bar, blp);
            tabs.addView(col);
            tabViews.add(t);
            tabBars.add(bar);
        }
    }

    private void tapped(int idx) {
        if (idx == selected) {
            HomeSystem s = current();
            if (s != null) {
                s.onButton();
            }
        } else {
            select(idx);
        }
    }

    private void select(int idx) {
        if (idx == selected || idx < 0 || idx >= systems.size()) {
            return;
        }
        selected = idx;
        stage.select(idx, true);
        refresh();
    }

    private void queueRefresh() {
        if (refreshQueued) {
            return;
        }
        refreshQueued = true;
        post(() -> {
            refreshQueued = false;
            refresh();
        });
    }

    /** Draws every system's device, and the selected system's line, button and link. */
    void refresh() {
        for (int i = 0; i < systems.size(); i++) {
            HomeSystem s = systems.get(i);
            boolean there = s.present();
            stage.setShot(i, s.thumbnail(), there, there);
            stage.setDescription(i, s.name() + ". " + s.line().text());
            boolean on = i == selected;
            tabViews.get(i).setTextColor(on ? Ui.TEXT : Ui.FAINT);
            tabBars.get(i).setVisibility(on && systems.size() > 0 ? VISIBLE : INVISIBLE);
        }
        HomeSystem s = current();
        if (s == null) {
            return;
        }
        SystemLine l = s.line();
        Ui.setStateLine(line, l.word, l.tone == SystemLine.Tone.GOOD ? Ui.ROBOT : l.tone == SystemLine.Tone.BAD ? Ui.RED : 0, l.rest);
        button.setVisibility(l.hasButton ? VISIBLE : GONE);
        button.setText(l.button);
        Ui.primaryStyle(a, button, l.buttonOn, false);
        boolean hasDetails = s.hasDetails();
        boolean linkOn = l.link != SystemLine.Link.NONE && !(l.link == SystemLine.Link.DETAILS && !hasDetails);
        link.setVisibility(linkOn ? VISIBLE : GONE);
        link.setText(l.linkText);
        link.setTextColor(l.link == SystemLine.Link.TURN_OFF || l.link == SystemLine.Link.STOP ? Ui.RED : Ui.DIM);
        boolean extra = l.alsoDetails && hasDetails;
        details.setVisibility(extra ? VISIBLE : GONE);
        dot.setVisibility(extra && linkOn ? VISIBLE : GONE);
        linkRow.setVisibility(linkOn || extra ? VISIBLE : GONE);
    }

    private void linkTapped() {
        HomeSystem s = current();
        if (s == null) {
            return;
        }
        SystemLine l = s.line();
        if (l.link == SystemLine.Link.DETAILS) {
            showDetails();
        } else {
            s.onLink(l.link);
        }
    }

    /** The Details sheet of the selected system: its sentence, and its rows (today's menu, calling the same handlers). */
    void showDetails() {
        HomeSystem s = current();
        if (s != null) {
            showDetails(a, s);
        }
    }

    static void showDetails(Activity a, HomeSystem s) {
        Sheet sh = Sheet.with(a).title(s.name() + " · Details").text(s.detailText());
        for (HomeSystem.Row r : s.detailRows()) {
            if (r.danger) {
                sh.row(r.label, r.value, r.action, Ui.RED);
            } else {
                sh.row(r.label, r.value, r.action);
            }
        }
        sh.show();
    }
}
