package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The first-run screen (DESIGN.md "First run"): one picture from start to end. A seed waits in the open robot; the button (or a
 * tap on the picture) plants it and starts the phone check. The tree grows with the check, a part per row, as the rows'
 * results come in; when the check is over it outgrows the jar and bears four apples, one per system: red where this phone can
 * run it, green where not. Shaken (the phone, or the button), the red ones fall and the green ones hold on;
 * shaken again, the golden ones hidden in the leaves do: the experiments that run here. An apple opens: the
 * system's device, its size, time and note and its own "Get ...", or the reason why not. The checks, the pick and what the
 * buttons do are the activity's. With the system's animations off nothing moves: the tree stands where the check has got to.
 */
final class OnboardingView extends OrchardScreen {
    /** What the screen asks of its activity. */
    interface Host {
        /** The seed was planted: start the check. */
        void check();

        /** "Skip". */
        void skip();

        /** "Done" or "Close" of the answer. */
        void main(OnboardingPick.Pick pick);

        /** A "Get ..." of the answer: ends the screen as seen and opens the setup at @guest (an OnboardingPick.SYSTEMS key). */
        void get(String guest);
    }

    static final String PLANT = "Plant the seed", PLANT_LINE = "This checks the phone. Nothing is downloaded yet.",
            CHECKING = "Looking at this phone", SHAKE_LINE = "Shake the phone: what runs here falls.", SHAKE = "Shake the tree",
            TAP = "Tap an apple to open it.", TAP_GREEN = "Tap an apple to open it. Green ones do not run here.", LATER = "Not now",
            TAP_WHY = "Tap an apple to see why.",
            DONE = "Done", CLOSE = "Close", SKIP = "Skip", BACK = "Back to the tree", ALL = "See the other systems";

    private static final int HELLO = 0, CHECK = 1, ANSWER = 2, DUO = 3;
    /** The apples redden this long after the tree stands, each a little after the one before. */
    private static final long RIPE_AFTER_MS = 1100, RIPE_NEXT_MS = 260;

    private final Host host;
    private final LinearLayout[] rowBox = new LinearLayout[OnboardingProbe.ROWS];
    private final TextView[] rowValue = new TextView[OnboardingProbe.ROWS];
    private final OnboardingPick.Row[] system = new OnboardingPick.Row[OrchardStage.SYSTEMS.length];
    private int page = HELLO;
    private OnboardingPick.Pick answered;
    /** Shaken once: the red ones are down; and shaken out: the golden ones too. */
    private boolean shook, shookOut;

    OnboardingView(Context c, Host host) {
        super(c, false);
        this.host = host;
        skip.setText(SKIP);
        say(Brand.tagline() + ".");
        sentence(Brand.SECOND_LINE + ".", 10);
        buttons(PLANT, PLANT_LINE, false);
    }

    @Override
    void press() {
        if (page == HELLO) {
            plant();
        } else if (page == DUO) {
            host.get(answered.duo.guest);
        } else if (page == ANSWER) {
            OnboardingPick.Row r = stage.opened() < 0 ? null : system[stage.opened()];
            if (r == null && shakes()) {
                shakeIt();
            } else if (r == null && shook && answered.first() != null) {
                host.get(answered.first().guest);
            } else if (r == null) {
                host.main(answered);
            } else if (r.yes && !r.guest.isEmpty()) {
                host.get(r.guest);
            } else {
                back();
            }
        }
    }

    @Override
    void foot() {
        if (page == DUO) {
            tree();
            return;
        }
        if (!back()) {
            host.main(answered);
        }
    }

    /** The answer waits for the tree to be shaken: something that runs here still hangs, and there is a picture. */
    private boolean shakes() {
        return page == ANSWER && !answered.systems.isEmpty() && !stage.missing() && (!shook && runs(true) || !shookOut && runs(false));
    }

    /** One of the apples in sight (@hanging), or of the golden ones in the leaves, runs here. */
    private boolean runs(boolean hanging) {
        for (int i = 0; i < system.length; i++) {
            if (i < OrchardStage.HANGING == hanging && system[i] != null && system[i].yes) {
                return true;
            }
        }
        return false;
    }

    private void shakeIt() {
        // where none of the four runs, the golden ones come at once
        boolean golden = shook || !runs(true);
        shook = true;
        shookOut = golden;
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        int[] all = new int[OrchardStage.HANGING];
        for (int i = 0; i < OrchardStage.HANGING; i++) {
            all[i] = i;
        }
        stage.shake(all);
        if (golden) {
            stage.shake(golden());
        }
        answer();
    }

    /** The places of the golden ones that run here: the others stay hidden, and the words say why. */
    private int[] golden() {
        int n = 0;
        int[] k = new int[system.length];
        for (int i = OrchardStage.HANGING; i < system.length; i++) {
            if (system[i] != null && system[i].yes) {
                k[n++] = i;
            }
        }
        return java.util.Arrays.copyOf(k, n);
    }

    @Override
    public void shaken() {
        if (shakes()) {
            shakeIt();
        }
    }

    @Override
    void skip() {
        host.skip();
    }

    @Override
    public void elsewhere() {
        if (page == HELLO) {
            plant();
        } else if (page == CHECK && answered != null) {
            // the check is over: a tap does not wait for the tree
            stage.stand(OrchardPlay.GROWN);
        } else {
            back();
        }
    }

    /** Back from an opened apple to the tree; false when none is open. */
    boolean back() {
        if (page != ANSWER || stage.opened() < 0) {
            return false;
        }
        stage.open(-1);
        answer();
        return true;
    }

    // ---- the check ----------------------------------------------------------------------------------------------

    private void plant() {
        page = CHECK;
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        stage.grow(OrchardPlay.PLANTED);
        say(CHECKING);
        for (int i = 0; i < OnboardingProbe.ROWS; i++) {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text(OnboardingProbe.label(i), 15, Ui.DIM), value = text("", 15, Ui.FAINT);
            row.addView(name);
            value.setGravity(Gravity.END);
            value.setPadding(dp(14), 0, 0, 0);
            row.addView(value, new LinearLayout.LayoutParams(0, -2, 1f));
            // a row is no part of the entrance: it comes in when its check starts
            row.setAlpha(0f);
            rowBox[i] = row;
            rowValue[i] = value;
            addRow(row, i == 0 ? 14 : 7);
        }
        buttons("", "", false);
        host.check();
    }

    /** One row of the check; called on the main thread by the probe. */
    void row(int index, String label, String value, int state) {
        if (index < 0 || index >= OnboardingProbe.ROWS || page != CHECK) {
            return;
        }
        rowBox[index].animate().alpha(1f).setDuration(still ? 0 : 200).start();
        TextView v = rowValue[index];
        if (state == OnboardingProbe.CHECKING) {
            v.setText(value == null || value.isEmpty() ? "checking" : value);
            v.setTextColor(Ui.FAINT);
            // the part of this check begins to grow; its end waits for the result
            stage.grow(OrchardPlay.PLANTED + index + 0.6);
            return;
        }
        v.setText(value);
        v.setTextColor(state == OnboardingProbe.CAUTION ? Ui.ORANGE : state == OnboardingProbe.NEUTRAL ? Ui.DIM : Ui.TEXT);
        stage.grow(OrchardPlay.PLANTED + index + 1);
    }

    /** The check is over; called on the main thread by the probe. The tree grows to its end before the answer comes. */
    void done(OnboardingPick.Pick pick) {
        if (answered != null) {
            return;
        }
        answered = pick;
        for (int i = 0; i < system.length; i++) {
            for (OnboardingPick.Row r : pick.systems) {
                if (r.name.equals(OrchardStage.SYSTEMS[i].name)) {
                    system[i] = r;
                }
            }
            if (i >= OrchardStage.HANGING) {
                for (OnboardingPick.Row r : pick.golden) {
                    if (r.name.equals(OrchardStage.SYSTEMS[i].name)) {
                        system[i] = r;
                    }
                }
                if (system[i] != null && system[i].yes) {
                    stage.describe(i, system[i].name + ", an experiment");
                    stage.ripen(i, -1);
                }
                continue;
            }
            stage.bears(i, system[i] != null);
            if (system[i] != null) {
                stage.describe(i, system[i].name + ", " + (system[i].yes ? "runs on this phone" : system[i].value));
                if (system[i].yes) {
                    stage.ripen(i, RIPE_AFTER_MS + i * RIPE_NEXT_MS);
                }
            }
        }
        stage.grow(OrchardPlay.GROWN);
    }

    // ---- the answer ---------------------------------------------------------------------------------------------

    @Override
    public void grown() {
        skip.setVisibility(INVISIBLE);
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (answered.duo != null) {
            duo();
        } else {
            page = ANSWER;
            answer();
        }
    }

    /** A phone that folds sees the Duo fold with it first; iOS 27 is named as the one for speed. */
    private void duo() {
        page = DUO;
        showDuo(true);
        boolean ios27 = false;
        for (OnboardingPick.Row r : answered.systems) {
            ios27 |= r.yes && TestedPhones.IOS27.equals(r.guest);
        }
        say(WhatsNewText.EXPERIMENT, WhatsNewText.DUO_HEADING);
        sentence(WhatsNewText.duoLine(ios27), 10);
        if (!answered.duoDownload.isEmpty()) {
            sentence(answered.duoDownload, 6);
        }
        buttons(WhatsNewText.DUO_GET, ALL, true);
    }

    private void tree() {
        page = ANSWER;
        showDuo(false);
        answer();
    }

    private void answer() {
        boolean any = answered.any();
        say(OnboardingPick.heading(answered));
        if (stage.missing()) {
            // no picture on this phone: the systems as plain rows
            for (int i = 0; i < system.length; i++) {
                final int k = i;
                if (system[i] != null) {
                    part(Ui.listRow(getContext(), system[i].name, system[i].value, true, Ui.TEXT, v -> apple(k)), 0);
                }
            }
        } else {
            boolean green = false;
            for (int i = 0; i < OrchardStage.HANGING; i++) {
                green |= system[i] != null && !system[i].yes;
            }
            sentence(answered.systems.isEmpty() ? "" : !any ? TAP_WHY : shakes() ? shook ? WhatsNewText.MORE_LINE : SHAKE_LINE
                    : green ? TAP_GREEN : TAP, 10);
            String no = OnboardingPick.missing(answered);
            if (!shakes() && !no.isEmpty()) {
                sentence(no, 6);
            }
        }
        if (shakes()) {
            buttons(shook ? WhatsNewText.SHAKE_AGAIN : SHAKE, shook ? LATER : "", shook);
        } else if (any && shook && answered.first() != null) {
            // the one to begin with; the others have theirs under their apples
            buttons("Get " + answered.first().name, LATER, true);
        } else {
            buttons(any ? DONE : CLOSE, "", false);
        }
    }

    @Override
    public void apple(int i) {
        OnboardingPick.Row r = system[i];
        if (r == null || page != ANSWER) {
            return;
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        stage.open(i);
        boolean get = r.yes && !r.guest.isEmpty();
        if (i >= OrchardStage.HANGING) {
            say(WhatsNewText.EXPERIMENT, r.name);
        } else {
            say(r.name);
        }
        sentence(OnboardingPick.opened(r), 10);
        buttons(get ? "Get " + r.name : BACK, get ? BACK : "", get);
        if (!get && getContext() instanceof Activity) {
            announceForAccessibility(r.detail);
        }
    }
}
