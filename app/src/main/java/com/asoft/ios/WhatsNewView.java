package com.asoft.ios;

import android.content.Context;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * The "what's new" screen for someone who had an older version: the tree they know from the boot screen, with iOS 27's apple,
 * outgrows its jar, and the new systems' apples come out and redden. Next opens them one after another, each into its device;
 * a tap on an apple goes straight to it. The last page is about this phone (what stays, what the update left to do). Nothing
 * goes on by itself but the tree. With the system's animations off it stands grown from the start.
 */
final class WhatsNewView extends OrchardScreen {
    interface Host {
        /** Skip, Done or Back: the screen is over. */
        void leave();

        /** "Set up iPhone Duo": the screen is over and the setup opens there. */
        void duo();
    }

    /** The jar is seen as it was this long before the tree outgrows it. */
    private static final long BEFORE_MS = 1100;

    private final Host host;
    private final List<WhatsNewText.Page> pages;
    private final List<WhatsNewText.Note> notes;
    private final Runnable outgrow = () -> stage.grow(OrchardPlay.GROWN);
    private final boolean duo;
    private int page;

    WhatsNewView(Context c, Host host, WhatsNewText.Facts facts, int startPage, boolean stillForced) {
        super(c, stillForced);
        this.host = host;
        this.pages = WhatsNewText.pages(facts, Brand.NAME);
        this.duo = facts.duo;
        this.notes = WhatsNewText.notes(facts);
        setContentDescription(WhatsNewText.TITLE);
        skip.setText(WhatsNewText.SKIP);
        // iOS 27's apple was there before; the others are what is new
        stage.ripen(0, -1);
        for (int i = 1; i < OrchardStage.SYSTEMS.length; i++) {
            stage.bears(i, pageOf(i) >= 0);
            stage.describe(i, OrchardStage.SYSTEMS[i].name + ", new");
            stage.ripen(i, 700 + i * 260);
        }
        int first = Math.max(0, Math.min(pages.size() - 1, startPage));
        stage.stand(first > 0 || still ? OrchardPlay.GROWN : OrchardPlay.JAR);
        show(first);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postDelayed(outgrow, still ? 0 : BEFORE_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(outgrow);
        super.onDetachedFromWindow();
    }

    /** The page about apple @i, -1 for none. */
    private int pageOf(int i) {
        for (int k = 0; k < pages.size(); k++) {
            if (pages.get(k).art.apple == i) {
                return k;
            }
        }
        return -1;
    }

    private void show(int to) {
        page = to;
        WhatsNewText.Page p = pages.get(to);
        boolean last = to == pages.size() - 1;
        List<WhatsNewText.Note> rows = last ? notes : p.art == WhatsNewText.Page.Art.EXPERIMENTS ? WhatsNewText.experiments(duo) : null;
        roomForWords(rows != null ? WhatsNewLayout.lastPageRoom(rows.size()) : 1f);
        stage.open(p.art.apple);
        boolean folds = p.art == WhatsNewText.Page.Art.DUO;
        showDuo(folds);
        if (folds) {
            say(WhatsNewText.EXPERIMENT, p.heading);
        } else {
            say(p.heading);
        }
        if (!p.line.isEmpty()) {
            sentence(p.line, 10);
        }
        if (rows != null) {
            for (int i = 0; i < rows.size(); i++) {
                part(note(getContext(), rows.get(i)), i == 0 ? 8 : 0);
            }
        }
        buttons(last ? WhatsNewText.DONE : WhatsNewText.NEXT, folds ? WhatsNewText.DUO_GET : "", folds);
        skip.setVisibility(last ? INVISIBLE : VISIBLE);
    }

    /** Back: from an opened apple to the page before; false on the first page. */
    boolean back() {
        if (page == 0) {
            return false;
        }
        show(page - 1);
        return true;
    }

    @Override
    void press() {
        if (page >= pages.size() - 1) {
            host.leave();
        } else {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            // a quick Next does not wait for the tree
            outgrow.run();
            show(page + 1);
        }
    }

    @Override
    void foot() {
        host.duo();
    }

    @Override
    void skip() {
        host.leave();
    }

    @Override
    public void grown() {}

    @Override
    public void elsewhere() {}

    @Override
    public void apple(int i) {
        int to = pageOf(i);
        if (to >= 0) {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            show(to);
        }
    }

    /** One line about this phone: the system's small device (the strip's), then the sentence. No frame. */
    private LinearLayout note(Context c, WhatsNewText.Note n) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(7), 0, dp(7));
        if (n.device != null) {
            MiniDevice m = new MiniDevice(c, n.device);
            m.setLook(n.old ? 0.6f : 1f, true);
            int[] sz = MiniDevice.sizeDp(n.device);
            FrameLayout slot = new FrameLayout(c);
            slot.addView(m, new FrameLayout.LayoutParams(dp(sz[0]), dp(sz[1]), Gravity.CENTER));
            row.addView(slot, new LinearLayout.LayoutParams(dp(46), dp(48)));
        }
        TextView t = text(n.line, 15, n.device == null ? Ui.DIM : Ui.TEXT);
        t.setLineSpacing(0, 1.16f);
        if (n.device == null) {
            t.setGravity(Gravity.CENTER_HORIZONTAL);
        } else {
            t.setPadding(dp(14), 0, 0, 0);
        }
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }
}
