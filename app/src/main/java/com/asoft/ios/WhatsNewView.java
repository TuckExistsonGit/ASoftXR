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
 * outgrows its jar and bears more. Shaken (the phone, or the button) it drops the new systems; shaken again, the golden ones
 * nobody saw in the leaves, the experiments. A tap opens an apple into its device, which stays on the ground where it lay.
 * iOS 27's stays on its bough: it was there before. The last step is about this phone (what stays, what the update left to do).
 * With the system's animations off the tree stands grown from the start and the apples lie in a row.
 */
final class WhatsNewView extends OrchardScreen {
    interface Host {
        /** Skip, Done or Back: the screen is over. */
        void leave();

        /** "Set up ...": the screen is over and the setup opens at @s. */
        void setUp(HostedSystem s);
    }

    /** The jar is seen as it was this long before the tree outgrows it. */
    private static final long BEFORE_MS = 1100;

    private final Host host;
    private final List<WhatsNewText.Page> pages;
    private final List<WhatsNewText.Note> notes;
    private final Runnable outgrow = () -> stage.grow(OrchardPlay.GROWN);
    private final WhatsNewText.Facts facts;
    private int page;

    WhatsNewView(Context c, Host host, WhatsNewText.Facts facts, int startPage, boolean stillForced) {
        super(c, stillForced);
        this.host = host;
        this.pages = WhatsNewText.pages(facts, Brand.NAME);
        this.facts = facts;
        this.notes = WhatsNewText.notes(facts);
        setContentDescription(WhatsNewText.TITLE);
        skip.setText(WhatsNewText.SKIP);
        // iOS 27's apple was there before; the others are what is new
        stage.ripen(0, -1);
        for (int i = 1; i < OrchardStage.SYSTEMS.length; i++) {
            boolean hangs = i < OrchardStage.HANGING;
            stage.bears(i, false);
            stage.describe(i, OrchardStage.SYSTEMS[i].name + (hangs ? ", new" : ", an experiment"));
            stage.ripen(i, hangs ? 500 + i * 200 : -1);
        }
        for (int i : WhatsNewText.fruit(facts)) {
            stage.bears(i, true);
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

    private boolean at(int k, WhatsNewText.Page.Art art) {
        return k >= 0 && k < pages.size() && pages.get(k).art == art;
    }

    /** The step after this one begins with the tree being shaken. */
    private boolean shakeNext() {
        return at(page + 1, WhatsNewText.Page.Art.FRUIT) || at(page + 1, WhatsNewText.Page.Art.EXPERIMENTS);
    }

    private void show(int to) {
        page = to;
        WhatsNewText.Page p = pages.get(to);
        boolean last = to == pages.size() - 1, folds = p.art == WhatsNewText.Page.Art.DUO;
        roomForWords(last ? WhatsNewLayout.lastPageRoom(notes.size()) : 1f);
        stage.open(-1);
        showDuo(folds);
        // a step that was jumped to has its apples on the ground too
        for (int k = 0; k <= to; k++) {
            if (at(k, WhatsNewText.Page.Art.FRUIT)) {
                stage.shake(WhatsNewText.fruit(facts));
            } else if (at(k, WhatsNewText.Page.Art.EXPERIMENTS)) {
                stage.shake(WhatsNewText.golden(facts.duo));
            }
        }
        if (folds) {
            say(WhatsNewText.EXPERIMENT, p.heading);
        } else {
            say(p.heading);
        }
        if (!p.line.isEmpty()) {
            sentence(p.line, 10);
        }
        if (shakeNext() && p.art == WhatsNewText.Page.Art.HELLO) {
            sentence(WhatsNewText.SHAKE_LINE, 6);
        }
        if (last) {
            for (int i = 0; i < notes.size(); i++) {
                part(note(getContext(), notes.get(i)), i == 0 ? 8 : 0);
            }
        }
        buttons(last ? WhatsNewText.DONE : !shakeNext() ? WhatsNewText.NEXT
                : at(to, WhatsNewText.Page.Art.FRUIT) ? WhatsNewText.SHAKE_AGAIN : WhatsNewText.SHAKE, folds ? WhatsNewText.DUO_GET : "", folds);
        skip.setVisibility(last ? INVISIBLE : VISIBLE);
    }

    /** Back: from an opened apple to the tree, else to the step before; false on the first one. */
    boolean back() {
        if (stage.opened() < 0 && page == 0) {
            return false;
        }
        show(stage.opened() >= 0 ? page : page - 1);
        return true;
    }

    @Override
    void press() {
        if (stage.opened() >= 0) {
            show(page);
        } else if (page >= pages.size() - 1) {
            host.leave();
        } else {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            // a quick tap does not wait for the tree
            outgrow.run();
            show(page + 1);
        }
    }

    @Override
    public void shaken() {
        if (shakeNext()) {
            press();
        }
    }

    @Override
    void foot() {
        host.setUp(stage.opened() >= 0 ? OrchardStage.SYSTEMS[stage.opened()] : HostedSystem.DUO);
    }

    @Override
    void skip() {
        host.leave();
    }

    @Override
    public void grown() {}

    @Override
    public void elsewhere() {
        if (stage.opened() >= 0) {
            show(page);
        }
    }

    @Override
    public void apple(int i) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        HostedSystem s = OrchardStage.SYSTEMS[i];
        roomForWords(1f);
        stage.open(i);
        if (i >= OrchardStage.HANGING) {
            say(WhatsNewText.EXPERIMENT, s.name);
        } else {
            say(s.name);
        }
        sentence(WhatsNewText.about(s), 10);
        boolean offer = facts.offer.contains(s);
        buttons(WhatsNewText.BACK, offer ? WhatsNewText.setUp(s) : "", offer);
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
