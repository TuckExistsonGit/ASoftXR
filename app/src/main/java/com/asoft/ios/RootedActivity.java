package com.asoft.ios;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.SeekBar;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The rooted mode: iOS 27 or macOS (EXTRA_SYSTEM) on this phone's own kernel (OneiOS's xnuhost), reached from its entry on home. One page at
 * a time, in the home screen's look: the warnings first (nothing has touched root yet), then the root grant (the
 * one moment the root manager asks), then what the root script says is on the phone and a Start that asks once
 * more, and, once a session has ended, how it ended and its logs. Phones the mode is not offered on get one page that says so.
 */
public class RootedActivity extends Activity {
    /** The device drawing's colours on home and here: iOS 27's own. */
    static final int[] TINT = {0xffff9a5c, 0xffe84a8a, 0xff7a4ad8};

    /** Set by HostedPanel's "With root": run a fresh check and, when the state page offers Start, ask it once. */
    static final String EXTRA_START = "com.asoft.ios.extra.ROOTED_START";
    /** The system this screen checks, sets up and starts (HostedSystem.id; none: iOS 27). The macOS panel sets it. */
    static final String EXTRA_SYSTEM = "com.asoft.ios.extra.ROOTED_SYSTEM";
    /**
     * Debug builds only, from adb (the activity is exported there): open "Request a port for this phone" on a phone that has
     * a port, so that the request can be tried on it. A release build ignores it.
     */
    static final String EXTRA_PORT_REQUEST = "com.asoft.ios.extra.PORT_REQUEST_TRY";

    private LinearLayout box;
    private RootedPrefs prefs;
    /** From EXTRA_SYSTEM: whose set the checks list and the start takes (R-14.13). */
    private HostedSystem sys = HostedSystem.IOS27;
    /** From EXTRA_START; survives the warnings page and a turn of the screen, cleared when the one fresh check has been answered. */
    private boolean startWanted;
    /** The fresh check for startWanted is posted or running. */
    private boolean startChecking;
    /** The fresh check (or the Set up a start runs first) was seen running: the IDLE before that is the state from earlier. */
    private boolean startSawChecking;
    /** A start asked for here already ran Set up once by itself (an update left the stage behind); never twice. */
    private boolean startSetUpDone;
    private int versionCode;
    private boolean warningsAgain;
    private String shownKey = "";
    private ProgressBar bar;
    private TextView barText;
    private final RootedJob.Listener listener = this::render;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        DevNight.apply(this);
        prefs = new RootedPrefs(this);
        HostedSystem asked = HostedSystem.of(getIntent().getStringExtra(EXTRA_SYSTEM));
        sys = asked == null ? HostedSystem.IOS27 : asked;
        if (saved == null) {
            startWanted = getIntent().getBooleanExtra(EXTRA_START, false);
        } else {
            startWanted = saved.getBoolean(EXTRA_START, false);
        }
        try {
            versionCode = (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            versionCode = 1;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFitsSystemWindows(true);
        scroll.setVerticalScrollBarEnabled(false);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 32));
        scroll.addView(box);
        setContentView(scroll);
        if (saved == null && getIntent().getBooleanExtra(EXTRA_PORT_REQUEST, false)
                && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            scroll.post(() -> PortRequestFlow.forNewPort(this));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean(EXTRA_START, startWanted);
    }

    @Override
    protected void onResume() {
        super.onResume();
        RootedJob.listen(listener);
        render(RootedJob.state());
        RootedJob.State s = RootedJob.state();
        // root was allowed here before: its manager remembers, so what is staged is read without a page of asking
        if (RootedDevice.fits(RootedDevice.here()) && RootedDevice.whyHeld(RootedDevice.here()) == null
                && prefs.warningsRead() >= versionCode && prefs.grantedBefore()
                && s.status == null && !s.busy() && s.message == null) {
            RootedJob.check(this, sys);
        }
    }

    @Override
    protected void onPause() {
        RootedJob.unlisten(listener);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (RootedJob.state().openLog != null) {
            RootedJob.closeLog();
            return;
        }
        super.onBackPressed();
    }

    // -- the pieces

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private TextView text(String s, float sp, int color) {
        return Ui.text(this, box, s, sp, color);
    }

    private LinearLayout group(int topDp) {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff19191c, 0xff111113});
        d.setCornerRadius(dp(22));
        d.setStroke(Math.max(1, dp(0.75f)), Ui.LINE);
        g.setBackground(d);
        g.setClipToOutline(true);
        box.addView(g, Ui.top(dp(topDp)));
        return g;
    }

    /** A row of a group: @title, with @sub under it when there is one, and @value on the right; @click makes it a button. */
    private void row(LinearLayout g, String title, String sub, String value, View.OnClickListener click) {
        if (g.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(Ui.LINE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.75f)));
            lp.leftMargin = dp(18);
            g.addView(line, lp);
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), dp(13), dp(16), dp(13));
        r.setMinimumHeight(dp(52));
        if (click != null) {
            android.util.TypedValue tv = new android.util.TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            r.setBackgroundResource(tv.resourceId);
            r.setOnClickListener(click);
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView t = Ui.text(this, col, title, 15.5f, Ui.TEXT);
        if (!sub.isEmpty()) {
            TextView s = Ui.text(this, col, sub, 13, Ui.DIM);
            s.setLineSpacing(dp(1.5f), 1f);
            s.setPadding(0, dp(3), 0, 0);
        }
        if (!value.isEmpty()) {
            TextView v = Ui.text(this, r, value, 14.5f, Ui.DIM);
            v.setGravity(Gravity.END);
            v.setMaxWidth(dp(190));
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
            vlp.leftMargin = dp(12);
            v.setLayoutParams(vlp);
        }
        if (click != null) {
            TextView chev = Ui.text(this, r, "›", 19, Ui.FAINT);
            chev.setPadding(dp(8), 0, 0, dp(2));
        }
        g.addView(r);
        t.setTypeface(Ui.MEDIUM);
    }

    private TextView banner(int bg, int color, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14);
        t.setTextColor(color);
        t.setLineSpacing(dp(1.5f), 1f);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackground(Ui.round(this, bg, 18));
        box.addView(t, Ui.top(dp(14)));
        return t;
    }

    private TextView note(String s, int color) {
        TextView t = text(s, 13.5f, color);
        t.setLineSpacing(dp(1.5f), 1f);
        t.setPadding(dp(4), dp(12), dp(4), 0);
        return t;
    }

    private void header() {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.link(this, "‹ Home", Ui.LINK, v -> finish()));
        if (RootedRemove.menuEntry(prefs.grantedBefore(), prefs.lastStartAt(), prefs.stageKnown())) {
            // the corner menu, as the cards' on home: the rooted copy can be removed once root was allowed (the app cannot see
            // the stage without asking root)
            top.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
            TextView more = new TextView(this);
            more.setText("⋯");
            more.setTextSize(22);
            more.setTextColor(Ui.DIM);
            more.setGravity(Gravity.CENTER);
            more.setContentDescription("More");
            more.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff), null, Ui.round(this, Color.WHITE, 20)));
            more.setOnClickListener(v -> {
                PopupMenu m = new PopupMenu(this, more, Gravity.END);
                m.getMenu().add(0, 2, 1, RootedRemove.MENU_ITEM);
                m.setOnMenuItemClickListener(i -> {
                    askRemove();
                    return true;
                });
                m.show();
            });
            top.addView(more, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        box.addView(top, new LinearLayout.LayoutParams(-1, -2));
        TextView t = text(sys.name, 25, Ui.TEXT);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setLetterSpacing(-0.01f);
        t.setPadding(dp(4), dp(6), 0, 0);
        TextView sub = text("Rooted mode, experimental: " + sys.name + " runs on this phone's own kernel, not in an emulator.", 13.5f, Ui.DIM);
        sub.setPadding(dp(4), dp(4), dp(4), 0);
        sub.setLineSpacing(dp(1.5f), 1f);
    }

    /** "Remove the rooted copy?": root is asked only when the user confirms, and the job runs off the UI thread. */
    private void askRemove() {
        if (RootedJob.state().busy()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(RootedRemove.TITLE)
                .setMessage(RootedRemove.text(HostedMacPanel.onPhone(this)))
                .setPositiveButton(RootedRemove.YES, (d, w) -> RootedJob.removeStage(this))
                .setNegativeButton(RootedRemove.KEEP, null)
                .show();
    }

    private void actions(View... views) {
        LinearLayout a = new LinearLayout(this);
        a.setOrientation(LinearLayout.HORIZONTAL);
        a.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : views) {
            a.addView(v, new LinearLayout.LayoutParams(-2, -2));
        }
        box.addView(a, Ui.top(dp(18)));
    }

    // -- the pages

    private void render(RootedJob.State s) {
        String key = pageKey(s);
        if (key.equals(shownKey)) {
            progress(s);
            startStep(s);
            return;
        }
        shownKey = key;
        bar = null;
        barText = null;
        box.removeAllViews();
        header();
        String unsupported = RootedDevice.whyNot(RootedDevice.here(), sys);
        PortFlags flags = RootedDevice.flagsHere();
        if (unsupported != null) {
            unsupportedPage(unsupported);
        } else if (flags.blocked()) {
            heldPage(flags);
        } else if (s.openLog != null) {
            logPage(s);
        } else if (warningsAgain || prefs.warningsRead() < versionCode) {
            warningsPage();
        } else if (s.status == null) {
            rootPage(s);
        } else {
            statePage(s);
        }
        progress(s);
        startStep(s);
    }

    /**
     * The start the user asked for on home (startWanted): once the state page can show (warnings read, nothing busy), one
     * fresh check (a status cached from earlier in the run may be old); when it has answered, the same Start question the
     * button asks, if the page offers that button. When only Set up is missing (after an update of the app), Set up runs
     * once by itself and the question follows it. Otherwise the page stays and says what is missing.
     */
    private void startStep(RootedJob.State s) {
        if (!startWanted || RootedDevice.whyNot(RootedDevice.here(), sys) != null || RootedDevice.whyHeld(RootedDevice.here()) != null
                || s.openLog != null || warningsAgain
                || prefs.warningsRead() < versionCode) {
            return;
        }
        if (!startChecking) {
            if (s.busy()) {
                return;
            }
            startChecking = true;
            // not from inside the drawing code: the job's own update comes back through the listener
            box.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                RootedJob.State now = RootedJob.state();
                if (now.busy()) {
                    // a check already running (onResume's own) is as fresh as one started now; anything else: try again at its end
                    startChecking = now.phase == RootedJob.Phase.CHECKING;
                    return;
                }
                RootedJob.check(this, sys);
            });
            return;
        }
        if (s.phase == RootedJob.Phase.CHECKING || s.phase == RootedJob.Phase.SETTING_UP) {
            startSawChecking = true;
            return;
        }
        if (!startSawChecking || s.busy()) {
            return;
        }
        startChecking = false;
        startSawChecking = false;
        final RootedStatus st = s.status;
        final RootedCheck ck = s.check;
        if (s.failed || st == null || ck == null) {
            startWanted = false;
            return;
        }
        if (!st.sessionOpen && (ck.ready() || !ck.preflightAsked && ck.mayStart() && ck.setUp())) {
            startWanted = false;
            box.post(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    askStart();
                }
            });
            return;
        }
        // An update of the app leaves the stage behind (this build's scripts, the apk's new path, the runtime it carries):
        // Set up first, as the page's button would, once; its preflight answers, and then the same question is asked.
        if (!startSetUpDone && !st.sessionOpen && !ck.setUp() && ck.mayStart()) {
            startSetUpDone = true;
            startChecking = true;
            box.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (RootedJob.state().busy()) {
                    startChecking = false;
                    startWanted = false;
                    return;
                }
                RootedJob.setUp(this, sys);
            });
            return;
        }
        startWanted = false;
    }

    /** What decides the page; the byte counts do not (they only move the bar). */
    private String pageKey(RootedJob.State s) {
        return s.phase + "|" + (s.status != null ? System.identityHashCode(s.status) : 0) + "|"
                + (s.grant != null ? s.grant.answer.name() : "-") + "|" + s.message + "|" + s.failed + "|" + s.openLog + "|"
                + (s.logs == null ? -1 : System.identityHashCode(s.logs)) + "|" + warningsAgain + "|" + prefs.warningsRead()
                + "|" + (s.openLines == null ? -1 : s.openLines.size());
    }

    private void progress(RootedJob.State s) {
        if (bar != null && s.total > 0) {
            bar.setMax(1000);
            bar.setProgress((int) (s.done * 1000 / s.total));
            barText.setText(bytes(s.done) + " of " + bytes(s.total));
        }
    }

    private void busyLine(RootedJob.State s) {
        TextView t = text(s.message == null ? "Working…" : s.message, 14.5f, Ui.TEXT);
        t.setPadding(dp(4), dp(18), dp(4), 0);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.LINK));
        bar.setIndeterminate(s.total <= 0);
        box.addView(bar, Ui.top(dp(10)));
        barText = text("", 12.5f, Ui.FAINT);
        barText.setPadding(dp(4), dp(6), 0, 0);
    }

    private void unsupportedPage(String why) {
        banner(0xff1b1b1f, Ui.TEXT, "Not supported on this phone yet.");
        note(why, Ui.DIM);
        note("The rooted mode needs the runtime's profile of the phone: the clocks, the panel, the touch and the heat limits are "
                + "different on every model. Nothing was changed on this phone.", Ui.DIM);
        actions(Ui.capsule(this, StartChoice.REQUEST_PORT, false, v -> PortRequestFlow.forNewPort(this)));
    }

    /** A port its maintainer marked as needing an update: the reason, and the request for the update; nothing starts. */
    private void heldPage(PortFlags flags) {
        banner(0xff241b0b, Ui.ORANGE, StartChoice.BLOCKED_TITLE + ".");
        note(StartChoice.blockedText(flags), Ui.DIM);
        actions(Ui.capsule(this, StartChoice.REQUEST_UPDATE, false, v -> PortRequestFlow.forUpdate(this, flags.port, flags.needsUpdate)));
    }

    /** What the warnings page says, in @s's words ("iOS" or "macOS" where the guest is meant). */
    static String[][] warnings(HostedSystem s) {
        String g = s.shortName;
        return new String[][] {
            {"Experimental", "So far only a Galaxy S25 Ultra has run it. It can crash, freeze, or end in a restart of the phone."},
            {"Needs root", "Root is asked for when you continue, never before. Your root manager shows its own question."},
            {"Android stops while " + g + " runs", "No calls, SMS, alarms or notifications from Android, emergency calls included. "
                    + "Android's apps are closed without saving."},
            {"The way back", "Press both volume keys together for 3 seconds. It works whatever " + g + " does. "
                    + "If Android cannot be brought back in place, the phone restarts."},
            {"A minute or more before " + g, "From the switch until " + g + " draws its first picture the display shows ASoftware's boot "
                    + "screen and how far the boot has got (it is dark if that cannot be drawn). Longer the first time: " + g
                    + " makes its data then."},
            {"Heat", "The phone gets hot and slows itself down while " + g + " runs" + (s.ios27() ? ", and iOS may show its own cool-down screen. " : ". ")
                    + "The start is refused on a battery under 30% off the charger, or a warm one."},
            {"One phone", "Tested on the Galaxy S25 Ultra only. The Galaxy S24 Ultra has a profile in the runtime that nobody has run here."},
        };
    }

    private void warningsPage() {
        banner(0xff241b0b, Ui.ORANGE, "Read this first. " + sys.name + " here is not an app of Android's: it takes the phone over.");
        LinearLayout g = group(14);
        for (String[] w : warnings(sys)) {
            row(g, w[0], w[1], "", null);
        }
        TextView go = Ui.capsule(this, "I understand, continue", false, v -> {
            prefs.setWarningsRead(versionCode);
            warningsAgain = false;
            shownKey = "";
            render(RootedJob.state());
            RootedJob.State s = RootedJob.state();
            if (prefs.grantedBefore() && s.status == null && !s.busy()) {
                RootedJob.check(this, sys);
            }
        });
        actions(go, Ui.link(this, "Not now", Ui.DIM, v -> finish()));
    }

    private void rootPage(RootedJob.State s) {
        TextView t = text("Root access", 20, Ui.TEXT);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(4), dp(22), 0, 0);
        note("Your root manager asks now, once. The app runs one command as root (the id of the user) to see that it is allowed; "
                + "after that it only runs its own script, pinned by its SHA-256, kept in /data/adb/asoft-ios.", Ui.DIM);
        if (s.busy()) {
            busyLine(s);
            return;
        }
        if (s.message != null) {
            note(s.message, s.failed ? Ui.RED : Ui.DIM);
        }
        actions(Ui.capsule(this, s.failed ? "Ask again" : "Allow root", false, v -> RootedJob.grant(this)),
                Ui.link(this, "Read the warnings again", Ui.LINK, v -> {
                    warningsAgain = true;
                    render(RootedJob.state());
                }));
    }

    private void statePage(RootedJob.State s) {
        final RootedStatus st = s.status;
        final RootedCheck ck = s.check;
        final boolean ready = ck.ready();
        // the device and the state, as the home screen draws them
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(18), dp(18), dp(12), dp(18));
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff19191c, 0xff111113});
        d.setCornerRadius(dp(26));
        d.setStroke(Math.max(1, dp(0.75f)), Ui.LINE);
        hero.setBackground(d);
        // the system's own device: iOS 27's phone, macOS's notebook (as on its home card)
        DeviceView dev = sys.ios27() ? new DeviceView(this, DeviceView.ISLAND, TINT) : new DeviceView(this, DeviceView.MAC, HostedMacPanel.TINT);
        dev.show(null, ck.image != null, st.sessionOpen);
        hero.addView(dev, sys.ios27() ? new LinearLayout.LayoutParams(dp(80), dp(164)) : new LinearLayout.LayoutParams(dp(96), dp(80)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.leftMargin = dp(18);
        hero.addView(col, clp);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        Ui.dot(this, dot, st.sessionOpen ? Ui.ORANGE : ready ? Ui.GREEN : Ui.FAINT);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(8);
        line.addView(dot, dlp);
        Ui.text(this, line, st.sessionOpen ? "A session is open" : ready ? "Ready to start" : "Not ready", 17, Ui.TEXT)
                .setTypeface(Ui.MEDIUM);
        col.addView(line);
        TextView why = Ui.text(this, col, st.sessionOpen ? sys.name + " runs now, or a session did not return. Press both volume keys together "
                + "for 3 seconds, or go back from here."
                : ready ? "The image set and the runtime are in place, and the preflight passed."
                : (ck.notReady() == null ? "Not set up." : ck.notReady()), 13, Ui.DIM);
        why.setLineSpacing(dp(1.5f), 1f);
        why.setPadding(0, dp(8), dp(8), 0);
        box.addView(hero, Ui.top(dp(16)));

        if (s.busy()) {
            busyLine(s);
        } else {
            if (s.message != null) {
                TextView m = note(s.message, s.failed ? Ui.RED : Ui.DIM);
                m.setPadding(dp(4), dp(12), dp(4), 0);
            }
            View primary = null;
            if (st.sessionOpen) {
                primary = Ui.capsule(this, "Back to Android", false, v -> askBack());
            } else if (ready || !ck.preflightAsked && ck.mayStart() && ck.setUp()) {
                primary = Ui.capsule(this, "Start " + sys.name, false, v -> askStart());
            } else if (!ck.setUp()) {
                primary = Ui.capsule(this, "Set up", false, v -> RootedJob.setUp(this, sys));
            }
            if (primary != null) {
                actions(primary, Ui.link(this, "Check again", Ui.LINK, v -> RootedJob.check(this, sys)));
            } else {
                actions(Ui.capsule(this, "Check again", true, v -> RootedJob.check(this, sys)));
            }
        }

        startSettings(st.sessionOpen);

        TextView h = text("On this phone", 13, Ui.DIM);
        h.setTypeface(Ui.MEDIUM);
        h.setPadding(dp(18), dp(26), dp(18), dp(10));
        LinearLayout g = group(0);
        RootedDevice.Phone ph = RootedDevice.here();
        row(g, "Phone", "", ph.model + " (" + ph.soc + ")", null);
        row(g, "Root", "", "Allowed", null);
        PortFlags portFlags = RootedDevice.flagsHere();
        if (portFlags != null) {
            row(g, "Port", StartChoice.portNote(portFlags), portFlags.port.name + ", " + portFlags.port.tier, null);
        }
        row(g, sys.name + " image set", ck.image == null ? "The image set is the one the " + sys.name + " panel's setup made. "
                + "Not ready: run that setup first." : "", ck.image == null ? "Not ready"
                : sys.name.replaceAll(" .*", "") + " " + ck.image.version + " (" + ck.image.build + ")" + (ck.image.bytes > 0 ? ", " + bytes(ck.image.bytes) : ""), null);
        row(g, "Runtime (xnuhost)", ck.runtime == null
                ? "The runtime comes with this app; root copies it when setting up." : "",
                ck.runtime == null ? "Not copied yet" : ck.runtime.version, null);
        row(g, "Session", "", st.sessionOpen ? "Open" + (st.sessionState == null ? "" : " (" + st.sessionState + ")") : "None", null);

        if (RootedDev.on(this)) {
            devTools(st);
        }

        lastSession(s, st);

        TextView again = Ui.link(this, "Read the warnings again", Ui.LINK, v -> {
            warningsAgain = true;
            render(RootedJob.state());
        });
        box.addView(again, Ui.top(dp(20)));
    }

    /**
     * What the next start takes (RootedPrefs, sent to root as the start's word, RootedLauncher.screen): the render size,
     * the frame rate, the frame counter and the mobile network. A tap flips one; not while a session is open.
     */
    private void startSettings(boolean sessionOpen) {
        TextView h = text("When " + sys.name + " starts", 13, Ui.DIM);
        h.setTypeface(Ui.MEDIUM);
        h.setPadding(dp(18), dp(26), dp(18), dp(10));
        LinearLayout g = group(0);
        final String os = sys.shortName;
        final boolean fast = prefs.fast(sys);
        final boolean hz60 = prefs.hz60(sys);
        final boolean fps = prefs.fps(sys);
        final boolean cell = prefs.cell(sys);
        row(g, "Screen", "2x draws " + os + " at two thirds of the width and of the height (@2x instead of @3x) and enlarges it to "
                + "the panel: about half of the GPU's work for a frame, and a cooler phone. Full draws every pixel.",
                fast ? "2x (faster)" : "Full", sessionOpen ? null : v -> flip(() -> prefs.setFast(sys, !fast)));
        row(g, "Frame rate", "60 Hz tells " + os + " that the panel runs at 60 Hz, so it draws at most 60 frames a second: less heat "
                + "and battery than the panel's own rate (120 Hz on the phones with a port).",
                hz60 ? "60 Hz" : "The panel's", sessionOpen ? null : v -> flip(() -> prefs.setHz60(sys, !hz60)));
        row(g, "Frame counter", "Counts the frames " + os + " shows: a line a second in the engine's log of the session (under Most "
                + "recent session), with the slowest frame's time.", fps ? "On" : "Off",
                sessionOpen ? null : v -> flip(() -> prefs.setFps(sys, !fps)));
        row(g, "Mobile network", "On gives " + os + " the phone's modem and SIM while it runs: the signal, and what this phone's "
                + "port carries of calls, SMS and mobile data. Off: " + os + " has no mobile network (Wi-Fi is not affected).",
                cell ? "On" : "Off", sessionOpen ? null : v -> flip(() -> prefs.setCell(sys, !cell)));
        if (sys == HostedSystem.MACOS) {
            macInputRows(g, sessionOpen);
        }
        TextView n = text(sessionOpen ? "Used from the next start on: " + sys.name + " runs now." : "Used from the next start on.", 12.5f,
                Ui.FAINT);
        n.setPadding(dp(18), dp(8), dp(18), 0);
    }

    /**
     * macOS's rows of the same group, in the order of the screen's use: the keyboard on the screen and its look, then the trackpad and
     * its pointer speed.
     */
    private void macInputRows(LinearLayout g, boolean sessionOpen) {
        final boolean pad = prefs.macTrackpad();
        final boolean keys = prefs.macKeyboard();
        row(g, "Keyboard on the screen", "A round button at the right edge of macOS's screen opens a Mac keyboard with Command, "
                + "Option, Control and the arrows. Off: no button and no keyboard.", keys ? "On" : "Off",
                sessionOpen ? null : v -> flip(() -> prefs.setMacKeyboard(!keys)));
        if (keys) {
            lookRow(g, sessionOpen);
        }
        row(g, "Trackpad", "On, the screen is a trackpad: one finger moves the pointer, a tap clicks, two fingers tap for a "
                + "right click and slide to scroll, and a tap followed by a touch that stays drags. Off, you touch what you "
                + "want to click." + (keys ? " The keyboard's trackpad key switches between the two while macOS runs." : ""),
                pad ? "On" : "Off", sessionOpen ? null : v -> flip(() -> prefs.setMacTrackpad(!pad)));
        if (pad || keys) {
            speedRow(g, sessionOpen);
        }
    }

    /** The keyboard's look: its name on the right, and under the title the three looks drawn small; a tap on one chooses it. */
    private void lookRow(LinearLayout g, boolean sessionOpen) {
        final char look = prefs.macKeyboardLook();
        row(g, "Keyboard look", "", MacKeyboardLook.name(look), null);
        LinearLayout r = (LinearLayout) g.getChildAt(g.getChildCount() - 1);
        LinearLayout col = (LinearLayout) r.getChildAt(0);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        final char[] looks = {MacKeyboardLook.SILVER, MacKeyboardLook.BLACK, MacKeyboardLook.GLASS};
        for (int i = 0; i < looks.length; i++) {
            final char l = looks[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            MacKeyboardPreview pic = new MacKeyboardPreview(this, l);
            pic.choose(l == look);
            item.addView(pic, new LinearLayout.LayoutParams(-1, dp(64)));
            TextView name = Ui.text(this, item, MacKeyboardLook.name(l), 12.5f, l == look ? Ui.TEXT : Ui.DIM);
            name.setPadding(0, dp(6), 0, 0);
            item.setContentDescription(MacKeyboardLook.name(l) + " keyboard" + (l == look ? ", chosen" : ""));
            if (!sessionOpen) {
                item.setOnClickListener(v -> flip(() -> prefs.setMacKeyboardLook(l)));
            } else {
                item.setAlpha(0.6f);
            }
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
            ilp.leftMargin = i == 0 ? 0 : dp(10);
            strip.addView(item, ilp);
        }
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(10);
        col.addView(strip, slp);
    }

    /** A row with a slider under its title: the trackpad's pointer speed, kept as the finger moves it. */
    private void speedRow(LinearLayout g, boolean sessionOpen) {
        row(g, "Pointer speed", prefs.macKeyboard() ? "For the trackpad. The keyboard's speed key changes it while macOS runs, "
                + "until the next start." : "For the trackpad.", "", null);
        LinearLayout r = (LinearLayout) g.getChildAt(g.getChildCount() - 1);
        LinearLayout col = (LinearLayout) r.getChildAt(0);
        final TextView value = Ui.text(this, r, prefs.macSpeed() + "%", 14.5f, Ui.DIM);
        value.setGravity(Gravity.END);
        value.setMinWidth(dp(44));
        SeekBar bar = new SeekBar(this);
        bar.setMax((RootedPrefs.MAC_SPEED_MAX - RootedPrefs.MAC_SPEED_MIN) / RootedPrefs.MAC_SPEED_STEP);
        bar.setProgress((prefs.macSpeed() - RootedPrefs.MAC_SPEED_MIN) / RootedPrefs.MAC_SPEED_STEP);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.LINK));
        bar.setThumbTintList(ColorStateList.valueOf(Ui.LINK));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.FAINT));
        bar.setEnabled(!sessionOpen);
        bar.setContentDescription("Trackpad pointer speed");
        bar.setPadding(dp(8), dp(12), dp(8), dp(6));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (fromUser) {
                    prefs.setMacSpeed(RootedPrefs.MAC_SPEED_MIN + progress * RootedPrefs.MAC_SPEED_STEP);
                    value.setText(prefs.macSpeed() + "%");
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        col.addView(bar, new LinearLayout.LayoutParams(-1, -2));
    }

    private void flip(Runnable change) {
        change.run();
        shownKey = "";
        render(RootedJob.state());
    }

    /** Development builds only: the tools of RootedDev and this build's own preflight. None of them starts a session. */
    private void devTools(RootedStatus st) {
        TextView h = text("For development", 13, Ui.DIM);
        h.setTypeface(Ui.MEDIUM);
        h.setPadding(dp(18), dp(26), dp(18), dp(10));
        LinearLayout g = group(0);
        row(g, "Preflight with this build's scripts", "Copies the scripts this app carries into the app's own stage over the "
                + "ones there, and asks the preflight. Nothing is stopped or started.", "Run", st.sessionOpen ? null : v -> askSetUp());
        row(g, "Boot screen by itself", "Shows the boot screen over Android for " + RootedDev.BOOT_SECONDS
                + " seconds, walking through its lines, then removes it. No session is started.", "Show",
                st.sessionOpen ? null : v -> askBootScreen());
    }

    /** How the last session ended and its logs: the second half of the page, once there has been one. */
    private void lastSession(RootedJob.State s, RootedStatus st) {
        // the page says how the session that was started ended: no notice is owed for it any more
        RootedPrefs kept = new RootedPrefs(this);
        // the system that session was (kept with the record of the start): its name in the words below
        final HostedSystem ran = kept.lastSessionSystem();
        if (kept.sessionPending() && st.answered && !st.sessionOpen && st.lastReturn != null && st.lastReturnAt >= kept.sessionAt()) {
            RootedReturnNote.said(this);
        }
        if (st.lastReturn == null && (s.logs == null || s.logs.isEmpty())) {
            return;
        }
        TextView h = text("Most recent session", 13, Ui.DIM);
        h.setTypeface(Ui.MEDIUM);
        h.setPadding(dp(18), dp(26), dp(18), dp(10));
        LinearLayout g = group(0);
        if (st.lastReturn != null) {
            row(g, RootedLogs.returnLine(st.lastReturn),
                    st.lastReturn.equals("failsafe") && st.lastReturnDetail != null ? st.lastReturnDetail : "",
                    st.lastReturnAt > 0 ? when(st.lastReturnAt) : "", null);
            // why it came back and whether the guest had started, in the words of the system that session was (return.cause is that session's; a session that is open has none)
            if (st.lastCause != null && !st.sessionOpen) {
                row(g, RootedReturn.why(st.lastCause, ran), RootedReturn.booted(st.lastCause, ran), "", null);
            }
        }
        String ending = "";
        if (s.logs != null) {
            for (RootedLogs.Log e : s.logs) {
                if (e.id.equals("session") || ending.isEmpty() && e.id.startsWith("xnuhost-")) {
                    ending = RootedLogs.howEnded(e.lastLines, ran);
                    if (e.id.equals("session")) {
                        break;
                    }
                }
            }
        }
        if (!ending.isEmpty()) {
            row(g, ending, "", "", null);
        }
        if (s.logs != null) {
            for (final RootedLogs.Log e : s.logs) {
                row(g, e.heading(ran), "", bytes(e.length) + (e.changedSec > 0 ? "  ·  " + when(e.changedSec) : ""),
                        v -> RootedJob.openLog(this, e.id));
            }
        } else {
            row(g, "Session logs", "", "Read", v -> RootedJob.readLogs(this));
        }
    }

    private void logPage(RootedJob.State s) {
        TextView t = text(RootedLogs.heading(s.openLog, prefs.lastSessionSystem()), 20, Ui.TEXT);
        t.setTypeface(Ui.MEDIUM);
        t.setPadding(dp(4), dp(20), 0, 0);
        final List<String> lines = s.openLines == null ? new ArrayList<String>() : s.openLines;
        final String all = String.join("\n", lines);
        LinearLayout a = new LinearLayout(this);
        a.setOrientation(LinearLayout.HORIZONTAL);
        a.setPadding(-dp(14), dp(8), 0, dp(4));
        a.addView(Ui.link(this, "Share as a file", Ui.LINK, v -> CrashReport.shareFile(this, RootedLogs.heading(s.openLog, prefs.lastSessionSystem()), all)));
        a.addView(Ui.link(this, "Close", Ui.LINK, v -> RootedJob.closeLog()));
        box.addView(a);
        if (s.busy()) {
            busyLine(s);
            return;
        }
        TextView body = text(all.isEmpty() ? "(empty)" : all, 11, 0xffcfcfcf);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setPadding(dp(12), dp(10), dp(12), dp(10));
        body.setBackground(Ui.round(this, 0xff111113, 12));
        body.setLayoutParams(Ui.top(dp(8)));
    }

    // -- what asks first


    private void askSetUp() {
        new AlertDialog.Builder(this)
                .setTitle("Put this build's scripts in the stage?")
                .setMessage("The stage " + RootedLauncher.STAGE + " is created when it does not exist. Where the session scripts or the "
                        + "path to the boot screen differ from the ones this app carries, they are overwritten. Root also copies the "
                        + "runtime this app carries into the stage and lists the " + sys.name + " image set (a few minutes). The image set and "
                        + "the Data store stay where the app keeps them.\n\n"
                        + "Then the preflight runs: it only reads. Android keeps running.")
                .setPositiveButton("Set up and check", (d, w) -> RootedJob.setUp(this, sys))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void askBootScreen() {
        new AlertDialog.Builder(this)
                .setTitle("Show the boot screen?")
                .setMessage("It covers the display for " + RootedDev.BOOT_SECONDS + " seconds and goes by itself. Nothing of Android "
                        + "is stopped.")
                .setPositiveButton("Show", (d, w) -> RootedJob.bootScreenAlone(this, RootedDev.BOOT_SECONDS))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void askStart() {
        String busy = RootedBusy.now(this);
        if (busy != null) {
            new AlertDialog.Builder(this)
                    .setTitle("Not now")
                    .setMessage(busy)
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        // a start that would erase the store is asked first (HostedStoreSeed); the start asks the same rule again. Another
        // system's store: the start's own rule (RootedJob.startIos) refuses one that would be erased
        if (sys.ios27()) {
            HostedSeedAsk.before(this, this::askStartNow);
        } else {
            askStartNow();
        }
    }

    private void askStartNow() {
        PortFlags flags = RootedDevice.flagsHere();
        String portNote = flags == null ? "" : StartChoice.portNote(flags);
        AlertDialog.Builder start = new AlertDialog.Builder(this)
                .setTitle("Start " + sys.name + "?")
                .setMessage("Android's framework stops now. Calls, SMS, alarms and notifications stop with it, emergency calls "
                        + "included, and Android's apps close without saving.\n\n"
                        + "The display shows the boot screen for a minute or more (dark if it cannot be drawn). The way back: press "
                        + "both volume keys together for 3 seconds; if Android cannot be brought back in place, the phone restarts.\n\n"
                        + "Experimental. The phone gets hot. Tested on the Galaxy S25 Ultra only."
                        + (portNote.isEmpty() ? "" : "\n\n" + portNote))
                .setNegativeButton("Cancel", null);
        if (flags != null && flags.warns()) {
            start.setNeutralButton(StartChoice.REQUEST_UPDATE,
                    (d, w) -> PortRequestFlow.forUpdate(this, flags.port, StartChoice.warnText(flags)));
        }
        if (RootedDev.on(this)) {
            // a first switch test: unchecked every time, so that it never sticks to a later start
            final CheckBox back = new CheckBox(this);
            back.setText("Return on its own " + RootedDev.RETURN_FIRST + " s after the start unless " + sys.name + " is up (first switch test)");
            back.setTextColor(Ui.TEXT);
            LinearLayout pad = new LinearLayout(this);
            pad.setPadding(dp(20), dp(6), dp(20), 0);
            pad.addView(back);
            start.setView(pad);
            start.setPositiveButton("Start " + sys.name,
                    (d, w) -> RootedJob.startIos(this, sys, versionCode, back.isChecked() ? RootedDev.RETURN_FIRST : 0));
        } else {
            start.setPositiveButton("Start " + sys.name, (d, w) -> RootedJob.startIos(this, sys, versionCode, 0));
        }
        start.show();
    }

    private void askBack() {
        new AlertDialog.Builder(this)
                .setTitle("Go back to Android?")
                .setMessage("The session script is asked to bring Android back now. Where Android cannot come back in place, the phone restarts instead.")
                .setPositiveButton("Go back", (d, w) -> RootedJob.back(this))
                .setNegativeButton("Cancel", null)
                .show();
    }

    // -- words

    private static String bytes(long b) {
        if (b < 1024) {
            return b + " B";
        }
        double v = b / 1024.0;
        String[] u = {"KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1000 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(Locale.ROOT, v >= 100 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    private static String when(long epochSec) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(epochSec * 1000));
    }
}
