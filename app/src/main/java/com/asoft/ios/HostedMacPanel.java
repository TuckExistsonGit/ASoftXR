package com.asoft.ios;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The home screen's panel for macOS (HostedSystem.MACOS), the hosted XNU mode's second system: a macOS 27 image set made on a PC
 * and copied into files/hostedmac/image, run by the same engine as iOS 27 (its set carries its own kernel collection, device tree
 * and xnuhost.conf). Shown in a build that carries the engine once that folder is there. Start asks with root or without each
 * time: without root it runs in the app (HostedService, the screen HostedScreenActivity); with root it opens the rooted screen for
 * macOS (RootedActivity with EXTRA_SYSTEM), which sets the stage's guest.set and takes the phone over for the session. The
 * panel's "Log" shows what xnuhost writes as it boots, before the desktop is drawn.
 */
final class HostedMacPanel extends LinearLayout {
    private static final long POLL_MS = 1500;
    private static final HostedSystem SYS = HostedSystem.MACOS;
    /** The notebook's tint: a desktop from sky blue to violet. */
    static final int[] TINT = {0xff64d2ff, 0xff3f7bf0, 0xff8a4bd8};

    private final Activity activity;
    private final DeviceView device;
    private final View dot;
    private final TextView status, detail, primary, stop, log, menu, details;
    private String full = "";
    private boolean checking, polling, ready, erasing, removingAll;
    private HostedImage.Check image;
    private HostedGate.Verdict verdict;
    private long dataBytes = -1, freeBytes = -1;
    private boolean dataThere;
    /** What the last check found for the setup line (HostedSetupHome), and what the service says now is read in apply. */
    private boolean noPlan, setupStarted;
    private PhoneSetupHosted.UpdateState update;
    /** The setup line the panel shows now, or null when its own states do (the set is whole or something else is in the folder). */
    private HostedSetupHome.Line setupLine;
    private static final HostedData.Sizer SIZER = PhoneSetup::allocated;
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!polling) {
                return;
            }
            check();
            postDelayed(this, POLL_MS);
        }
    };

    /**
     * The panel is on home: an engine is in this build, and macOS's folder is on the phone (a set copied in, or a setup begun) or this
     * build carries macOS's setup (assets/setup/hostedmac.json: the card's "Set up" is the way in).
     */
    static boolean shown(Activity a) {
        return onPhone(a);
    }

    /** macOS is on this phone: an engine is in this build, and its folder is there or this build carries its setup. */
    static boolean onPhone(Context c) {
        return HostedDevice.carried(c) && (HostedRun.root(c, SYS).isDirectory() || PhoneSetupHosted.hasPlan(c, SYS));
    }

    HostedMacPanel(Activity a) {
        super(a);
        activity = a;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(18), dp(18), dp(12), dp(18));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff19191c, 0xff111113});
        g.setCornerRadius(dp(26));
        g.setStroke(Math.max(1, dp(0.75f)), 0x663f7bf0);
        setBackground(g);

        device = new DeviceView(a, DeviceView.MAC, TINT);
        device.setOnClickListener(v -> primaryAction());
        addView(device, new LayoutParams(dp(96), dp(80)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(VERTICAL);
        LayoutParams clp = new LayoutParams(0, -2, 1f);
        clp.leftMargin = dp(16);
        addView(col, clp);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(head);
        TextView title = Ui.text(a, head, SYS.name, 21, Ui.TEXT);
        title.setTypeface(Ui.MEDIUM);
        TextView tag = Ui.text(a, head, HostedCard.LABEL, 11f, TINT[1]);
        tag.setTypeface(Ui.MEDIUM);
        tag.setLetterSpacing(0.16f);
        tag.getPaint().setShader(new LinearGradient(0, 0, Math.max(1f, tag.getPaint().measureText(HostedCard.LABEL)), 0, TINT, null,
                Shader.TileMode.CLAMP));
        ((LayoutParams) tag.getLayoutParams()).leftMargin = dp(10);
        head.addView(new View(a), new LayoutParams(0, 1, 1f));
        menu = new TextView(a);
        menu.setText("⋯");
        menu.setTextSize(22);
        menu.setTextColor(Ui.DIM);
        menu.setGravity(Gravity.CENTER);
        menu.setContentDescription("More for macOS");
        menu.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff), null, Ui.round(a, Color.WHITE, 20)));
        menu.setOnClickListener(v -> showMenu());
        head.addView(menu, new LayoutParams(dp(40), dp(40)));
        TextView sub = Ui.text(a, col, HostedCard.promise(Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : null), 13f, Ui.DIM);
        sub.setLineSpacing(dp(1.5f), 1f);

        LinearLayout st = new LinearLayout(a);
        st.setOrientation(HORIZONTAL);
        st.setGravity(Gravity.CENTER_VERTICAL);
        dot = new View(a);
        LayoutParams dlp = new LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(8);
        st.addView(dot, dlp);
        status = Ui.text(a, st, "", 14.5f, Ui.DIM);
        LayoutParams stlp = Ui.top(dp(8));
        stlp.rightMargin = dp(8);
        col.addView(st, stlp);

        detail = Ui.text(a, col, "", 12.5f, Ui.DIM);
        detail.setLineSpacing(dp(1.5f), 1f);
        detail.setMaxLines(2);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams dtl = Ui.top(dp(8));
        dtl.rightMargin = dp(8);
        detail.setLayoutParams(dtl);

        LinearLayout actions = new LinearLayout(a);
        actions.setOrientation(HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        primary = Ui.capsule(a, "Start", true, v -> primaryAction());
        actions.addView(primary, new LayoutParams(-2, -2));
        log = Ui.link(a, "Log", Ui.LINK, v -> showLog());
        log.setVisibility(GONE);
        actions.addView(log, new LayoutParams(-2, -2));
        stop = Ui.link(a, "Stop", Ui.RED, v -> HostedService.stop(a));
        stop.setVisibility(GONE);
        actions.addView(stop, new LayoutParams(-2, -2));
        details = Ui.link(a, HostedCard.DETAILS, Ui.DIM, v -> showDetails());
        details.setVisibility(GONE);
        actions.addView(details, new LayoutParams(-2, -2));
        col.addView(actions, Ui.top(dp(14)));
        apply(HostedService.state(SYS));
    }

    private int dp(float v) {
        return Ui.dp(activity, v);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            if (!polling) {
                polling = true;
                post(poll);
            }
        } else {
            polling = false;
            removeCallbacks(poll);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        polling = false;
        removeCallbacks(poll);
        super.onDetachedFromWindow();
    }

    /** The set's check reads its manifest and the sizes of its files: off the UI thread, as the iOS 27 panel's. */
    private void check() {
        if (checking) {
            return;
        }
        checking = true;
        final File root = HostedRun.root(activity, SYS);
        new Thread(() -> {
            HostedImage.Check img = HostedImage.check(HostedRun.image(root));
            HostedGate.Verdict gate = HostedDevice.check(activity, SYS);
            File dataDir = HostedRun.data(root);
            long data = HostedData.bytes(dataDir, SIZER);
            boolean there = HostedData.exists(dataDir);
            long free = activity.getFilesDir().getUsableSpace();
            String state = HostedService.state(SYS);
            boolean noPlanNow = !PhoneSetupHosted.hasPlan(activity, SYS), startedNow = PhoneSetupHosted.started(activity, SYS);
            PhoneSetupHosted.UpdateState us = noPlanNow ? null : PhoneSetupHosted.updateState(activity, SYS);
            post(() -> {
                checking = false;
                noPlan = noPlanNow;
                setupStarted = startedNow;
                update = us;
                image = img;
                verdict = gate;
                dataBytes = data;
                dataThere = there;
                freeBytes = free;
                apply(state);
            });
        }, "mac-panel").start();
    }

    private void apply(String state) {
        boolean up = !HostedService.IDLE.equals(state);
        boolean starting = HostedService.STARTING.equals(state), stopping = HostedService.STOPPING.equals(state);
        String err = HostedService.startError(SYS);
        String ended = HostedService.lastEnd(activity, SYS);
        String last = err != null ? "Did not run: " + firstLines(err, 2) : ended.isEmpty() ? ""
                : HostedData.lastRunLine(ended, HostedService.lastEndAt(activity, SYS), System.currentTimeMillis(), java.time.ZoneId.systemDefault());
        boolean logThere = new File(HostedRun.out(HostedRun.root(activity, SYS)), HostedRun.LOG).isFile();
        log.setVisibility(up || logThere ? VISIBLE : GONE);
        if (up) {
            ready = true;
            setStatus(stopping || starting ? Ui.ORANGE : Ui.GREEN, stopping ? "Stopping…" : starting ? "Starting…" : "Running");
            String data = dataBytes > 0 ? HostedData.size(dataBytes) + " of data" : "";
            say(stopping ? "Saving macOS's data." : starting ? "Booting: Log shows how far." : data,
                    stopping ? "xnuhost ends its tasks and syncs the Data store."
                            : starting ? "macOS is booting; its first picture comes when the desktop is up. Log shows how far the boot has got."
                            + (data.isEmpty() ? "" : "\n" + data) : data);
            primary.setText("Open");
            primary.setVisibility(VISIBLE);
            setupLine = null;
            fillPrimary(false);
            stop.setVisibility(stopping ? GONE : VISIBLE);
            device.show(null, true, !starting && !stopping);
            return;
        }
        stop.setVisibility(GONE);
        HostedSetupHome.Facts f = new HostedSetupHome.Facts();
        f.system = SYS;
        f.checking = image == null;
        f.gate = verdict == null ? null : verdict.problem();
        f.noPlan = noPlan;
        f.setWhole = image != null && image.ok;
        f.imageProblem = image == null || image.ok ? "" : image.problem;
        f.started = setupStarted;
        SetupService.State ss = SetupService.state;
        boolean mine = SYS.id.equals(ss.target);
        f.running = ss.running && mine;
        f.paused = ss.paused;
        f.updating = SetupService.hostedUpdate();
        f.progress = f.running ? SetupState.runningHosted(activity, SYS) : null;
        f.error = !ss.running && mine ? ss.error : null;
        setupLine = HostedSetupHome.line(f);
        if (setupLine != null) {
            // the system has no set (or its setup runs or stopped): the setup's one line and one button; the gate's own words under Details
            ready = false;
            boolean gateLine = setupLine.action == HostedSetupHome.Action.CHECK;
            setStatus(setupLine.tone == HostedSetupHome.Tone.WORKING ? Ui.ORANGE : setupLine.tone == HostedSetupHome.Tone.BAD ? Ui.RED : 0xff48484a,
                    setupLine.status);
            say(setupLine.detail, gateLine && f.gate != null ? f.gate : setupLine.detail);
            primary.setText(setupLine.button);
            primary.setVisibility(setupLine.hasButton() ? VISIBLE : GONE);
            fillPrimary(setupLine.action != HostedSetupHome.Action.OPEN_SETUP || setupLine.tone != HostedSetupHome.Tone.WORKING);
            device.show(null, false, false);
            return;
        }
        primary.setVisibility(VISIBLE);
        if (image == null) {
            ready = false;
            setStatus(0xff48484a, "Checking…");
            say("", "");
            primary.setText("Start");
            fillPrimary(true);
            device.show(null, true, false);
            return;
        }
        String why = verdict == null ? null : verdict.problem();
        if (why == null && !image.ok) {
            why = "The macOS image set is not whole: " + image.problem + ". It goes in " + HostedRun.image(HostedRun.root(activity, SYS)).getPath()
                    + " (made on a PC from the macOS restore image).";
        } else if (why == null && !HostedRun.engineFile(activity).isFile()) {
            why = "The engine (" + HostedRun.ENGINE + ") is not in this build.";
        }
        ready = why == null;
        setStatus(0xff48484a, ready ? "Ready" : "Not ready");
        String what = image.ok ? image.name + " · " + HostedImage.gb(image.bytes) + "\n"
                + (dataBytes >= 0 ? HostedData.panelLine(dataBytes, freeBytes) + "\n" : "") : "";
        String all = (why != null ? why : what + "Log shows how far a start has got. RAM "
                + SYS.ramMiB / 1024 + " GB. Start asks: with root (macOS takes the phone over: Android stops while it runs and comes "
                + "back after it) or without (it runs in the app, next to Android).") + (last.isEmpty() ? "" : "\n" + last);
        say(why != null ? HostedCard.first(why) : err != null ? "The last start did not run. Details says why."
                : last.isEmpty() ? (dataBytes >= 0 ? HostedData.panelLine(dataBytes, freeBytes) : "") : last, all);
        if (ready && update != null && update.needed() && !update.waived) {
            // a set this phone made whose kernel or seed is not this build's: said under the state, the menu has the update
            say(HostedCard.first(HostedUpdate.cardLine(update.action, update.plan)), all + "\n" + HostedUpdate.panelText(update.action, update.plan,
                    update.unfinished == null ? null : firstLines(update.unfinished, 2)));
        }
        primary.setText(ready ? "Start" : "Check again");
        fillPrimary(!ready);
        device.show(null, image.ok, false);
    }

    private void say(String line, String all) {
        detail.setText(line);
        detail.setVisibility(line.isEmpty() ? GONE : VISIBLE);
        full = all == null ? "" : all;
        details.setVisibility(HostedCard.more(full, line) ? VISIBLE : GONE);
    }

    private void showDetails() {
        if (!full.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle(SYS.name).setMessage(full).setPositiveButton("OK", null).show();
        }
    }

    private void setStatus(int color, String text) {
        status.setText(text);
        status.setTextColor(color == 0xff48484a ? Ui.DIM : color);
        Ui.dot(activity, dot, color);
    }

    private void fillPrimary(boolean outline) {
        GradientDrawable g = Ui.round(activity, outline ? Color.TRANSPARENT : Ui.TEXT, 19);
        if (outline) {
            g.setStroke(dp(1.2f), 0xff6e6e73);
        }
        primary.setTextColor(outline ? Ui.TEXT : 0xff0b0b0d);
        primary.setBackground(new RippleDrawable(ColorStateList.valueOf(outline ? 0x30ffffff : 0x30000000), g,
                Ui.round(activity, Color.WHITE, 19)));
    }

    private static String firstLines(String s, int n) {
        String[] l = s.split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.length && i < n; i++) {
            b.append(i > 0 ? "\n" : "").append(l[i]);
        }
        return b.toString();
    }

    // -- the button

    private void primaryAction() {
        if (erasing || removingAll) {
            return;
        }
        if (HostedService.running(SYS)) {
            activity.startActivity(new Intent(activity, HostedScreenActivity.class));
            return;
        }
        if (setupLine != null && setupLine.action == HostedSetupHome.Action.OPEN_SETUP) {
            activity.startActivity(SetupActivity.openAt(activity, SYS));
            return;
        }
        if (setupLine != null && setupLine.action == HostedSetupHome.Action.NONE) {
            return;
        }
        if (!ready) {
            Toast.makeText(activity, "Checking this phone again…", Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                HostedDevice.recheck(activity, SYS);
                post(this::check);
            }, "mac-recheck").start();
            return;
        }
        if (busy()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Start macOS")
                .setMessage("With root, macOS takes the phone over: Android stops while it runs and comes back after it (press both "
                        + "volume keys for 3 seconds to go back; if macOS has drawn nothing within ten minutes, Android comes back by "
                        + "itself). Without root it runs in this app, next to Android.")
                .setPositiveButton("With root", (d, w) -> startWithRoot())
                .setNegativeButton("Without root", (d, w) -> startWithoutRoot())
                .setNeutralButton("Cancel", null)
                .show();
    }

    /** One system at a time: another guest, a setup, or a hosted run (iOS 27's, say) says no. */
    private boolean busy() {
        if (HostedService.running() || Guest.running() || Guest.setupOwns() || SetupService.busy()) {
            Toast.makeText(activity, "Only one system at a time: turn the other off first", Toast.LENGTH_LONG).show();
            return true;
        }
        return false;
    }

    /** Without root: the store's owner, Android's child process limit, the memory sheet, then the service and the screen. */
    private void startWithoutRoot() {
        if (busy()) {
            return;
        }
        if (RootedStore.foreign(HostedRun.data(HostedRun.root(activity, SYS)))) {
            new AlertDialog.Builder(activity).setTitle(RootedStore.title(SYS))
                    .setMessage("Some of macOS's data still belongs to root after a rooted session. The rooted screen gives it back.")
                    .setPositiveButton(RootedStore.OPEN, (d, w) -> openRooted(false))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        setStatus(Ui.ORANGE, "Checking…");
        say("Checking Android's limit on child processes…", "");
        new Thread(() -> {
            HostedPhantom.State ls = HostedPhantomAccess.state(activity, true);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing()) {
                    return;
                }
                if (HostedPhantom.opensLimitScreen(ls)) {
                    // the steps to lift it: the same limit cuts macOS's processes as iOS 27's
                    activity.startActivity(new Intent(activity, HostedLimitActivity.class).putExtra(HostedService.EXTRA_SYSTEM, SYS.id));
                    check();
                    return;
                }
                LowMemory.askBeforeStart(activity, SYS.name, HostedPrefs.needBytes(SYS.ramMiB), () -> {
                    try {
                        HostedService.start(activity, SYS, false);
                        activity.startActivity(new Intent(activity, HostedScreenActivity.class));
                    } catch (RuntimeException e) {
                        Toast.makeText(activity, "macOS could not be started: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    check();
                });
            });
        }, "mac-limit").start();
    }

    /**
     * With root: on a phone the rooted mode has a port for, su is asked once (when it was not allowed before), then the rooted
     * screen for macOS opens and starts it after its own check (Set up first when the stage's guest.set or lists are another set's).
     */
    private void startWithRoot() {
        String noPort = RootedDevice.whyNot(RootedDevice.here(), SYS);
        if (noPort != null) {
            new AlertDialog.Builder(activity).setTitle("No root mode here").setMessage(noPort).setPositiveButton("OK", null).show();
            return;
        }
        String held = RootedDevice.whyHeld(RootedDevice.here());
        if (held != null) {
            new AlertDialog.Builder(activity).setTitle("Not now").setMessage(held).setPositiveButton("OK", null).show();
            return;
        }
        String busy = RootedBusy.now(activity);
        if (busy != null) {
            new AlertDialog.Builder(activity).setTitle("Not now").setMessage(busy).setPositiveButton("OK", null).show();
            return;
        }
        if (RootedJob.state().busy()) {
            openRooted(false);
            return;
        }
        if (new RootedPrefs(activity).grantedBefore()) {
            openRooted(true);
            return;
        }
        final AlertDialog asking = new AlertDialog.Builder(activity).setTitle(StartChoice.ASKING_TITLE).setMessage(StartChoice.ASKING_TEXT)
                .setCancelable(false).setNegativeButton(StartChoice.CANCEL, null).create();
        final RootedJob.Listener[] me = new RootedJob.Listener[1];
        final boolean[] sawGranting = {false};
        me[0] = s -> {
            if (s.phase == RootedJob.Phase.GRANTING) {
                sawGranting[0] = true;
                return;
            }
            if (!sawGranting[0]) {
                return;
            }
            RootedJob.unlisten(me[0]);
            if (asking.isShowing()) {
                asking.dismiss();
            }
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            if (s.grant != null && s.grant.isRoot()) {
                openRooted(true);
            } else {
                new AlertDialog.Builder(activity).setTitle(StartChoice.noRootTitle(s.grant))
                        .setMessage(StartChoice.noRootText(s.grant, StartChoice.Origin.QUESTION, SYS)).setPositiveButton("OK", null).show();
            }
        };
        asking.setOnShowListener(d -> asking.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            RootedJob.unlisten(me[0]);
            asking.dismiss();
        }));
        asking.show();
        RootedJob.listen(me[0]);
        RootedJob.grant(activity);
    }

    private void openRooted(boolean start) {
        activity.startActivity(new Intent(activity, RootedActivity.class).putExtra(RootedActivity.EXTRA_SYSTEM, SYS.id)
                .putExtra(RootedActivity.EXTRA_START, start));
    }

    // -- the log of the boot

    /** The end of xnuhost's log (out/xnuhost.log), refreshed every two seconds while the dialog is open. */
    private void showLog() {
        final File f = new File(HostedRun.out(HostedRun.root(activity, SYS)), HostedRun.LOG);
        final TextView t = new TextView(activity);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.TEXT);
        t.setTextIsSelectable(true);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        final ScrollView sv = new ScrollView(activity);
        sv.addView(t);
        final AlertDialog d = new AlertDialog.Builder(activity).setTitle("macOS: xnuhost's log").setView(sv)
                .setPositiveButton("Close", null).create();
        final Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (!d.isShowing()) {
                return;
            }
            new Thread(() -> {
                String text = RunLogs.tail(f, 24_000, StandardCharsets.UTF_8);
                post(() -> {
                    boolean atEnd = sv.getChildAt(0).getBottom() - (sv.getHeight() + sv.getScrollY()) < dp(40);
                    t.setText(text.isEmpty() ? "(no log yet)" : text);
                    if (atEnd) {
                        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
                    }
                });
            }, "mac-log").start();
            postDelayed(tick[0], 2000);
        };
        d.setOnShowListener(x -> post(tick[0]));
        d.setOnDismissListener(x -> removeCallbacks(tick[0]));
        d.show();
    }

    // -- the corner menu

    private void showMenu() {
        PopupMenu m = new PopupMenu(activity, menu, Gravity.END);
        m.getMenu().add(0, 1, 0, "Show the log");
        m.getMenu().add(0, 2, 1, "Rooted mode for macOS");
        if (dataThere && !removingAll) {
            m.getMenu().add(0, 3, 2, "Erase the Mac…");
        }
        if (update != null && update.needed() && !HostedService.running(SYS) && !SetupService.state.running) {
            m.getMenu().add(0, 4, 3, HostedUpdate.menuUpdate(SYS));
        }
        if (HostedRun.root(activity, SYS).isDirectory() && !removingAll) {
            m.getMenu().add(0, 5, 4, HostedMacRemove.MENU_ITEM);
        }
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    showLog();
                    return true;
                case 2:
                    openRooted(false);
                    return true;
                case 3:
                    askErase();
                    return true;
                case 4:
                    startUpdate();
                    return true;
                case 5:
                    askRemoveAll();
                    return true;
                default:
                    return false;
            }
        });
        m.show();
    }

    /** The set's update (PhoneSetupHosted.update in the setup's service): the kernel or the seed of a set this phone made, made again. */
    private void startUpdate() {
        if (busy()) {
            return;
        }
        try {
            SetupService.startHostedUpdate(activity, SYS);
            activity.startActivity(SetupActivity.openAt(activity, SYS));
        } catch (RuntimeException e) {
            Toast.makeText(activity, "The update could not be started: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** Deletes macOS's Data store (HostedData.erase): it starts as new from its seed; the image set stays. Not while it runs. */
    private void askErase() {
        if (removingAll) {
            return;
        }
        if (erasing || HostedService.running(SYS) || HostedService.guestAlive(activity, SYS)) {
            Toast.makeText(activity, "Turn macOS off first (Stop)", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Erase the Mac?")
                .setMessage("macOS's Data store goes (" + (dataBytes > 0 ? HostedData.size(dataBytes) : "its files")
                        + "): the next start makes it again from the set's seed. The image set stays. This cannot be undone.")
                .setPositiveButton("Erase", (d, w) -> {
                    erasing = true;
                    final File dataDir = HostedRun.data(HostedRun.root(activity, SYS));
                    new Thread(() -> {
                        String said;
                        try {
                            said = "Erased: " + HostedData.size(HostedData.erase(dataDir, SIZER)) + " back";
                            // the account the set was made with stays while the set is there, else it goes (nothing asks for it again)
                            HostedMacAccount.erase(HostedRun.root(activity, SYS));
                        } catch (IOException e) {
                            said = "Not erased: " + e.getMessage();
                        }
                        final String text = said;
                        post(() -> {
                            erasing = false;
                            Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
                            check();
                        });
                    }, "mac-erase").start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** What deleting macOS's folder and its work folder gives back (HostedMacRemove words it). */
    private static long freedNow(Context c) {
        return Installer.freedBytes(Arrays.asList(HostedRun.root(c, SYS), PhoneSetupHosted.work(c, SYS)));
    }

    /** "Remove macOS from this phone?": the image set and the Mac's data together; not while macOS runs or another install does. */
    private void askRemoveAll() {
        if (removingAll) {
            return;
        }
        String no = SetupHostedScreen.removeRefusal(SYS);
        if (no == null && HostedService.guestAlive(activity, SYS)) {
            no = "Turn macOS off first (Stop)";
        }
        if (no != null) {
            Toast.makeText(activity, no, Toast.LENGTH_LONG).show();
            return;
        }
        final File root = HostedRun.root(activity, SYS);
        new Thread(() -> {
            long bytes = freedNow(activity);
            long data = HostedData.bytes(HostedRun.data(root), SIZER);
            String extra = RootedRemove.panelExtra(new RootedPrefs(activity).stageKnown());
            post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                new AlertDialog.Builder(activity).setTitle(HostedMacRemove.TITLE)
                        .setMessage(HostedMacRemove.text(bytes > 0 ? HostedData.size(bytes) : null, data, extra))
                        .setPositiveButton(HostedMacRemove.YES, (d, w) -> removeAll())
                        .setNegativeButton(HostedMacRemove.KEEP, null)
                        .show();
            });
        }, "mac-remove-ask").start();
    }

    /** Deletes macOS's image set, work folder and Data store, off the UI thread (the same as Remove, then what is left of the folder). */
    private void removeAll() {
        if (removingAll) {
            return;
        }
        removingAll = true;
        final File root = HostedRun.root(activity, SYS);
        new Thread(() -> {
            long freed = -1;
            int left = 0;
            String error = null;
            try {
                freed = freedNow(activity);
                // the folders first, with no link followed; then Remove's own bookkeeping (the unfinished setup, the account),
                // whose deletes find nothing left
                left = HostedMacRemove.deleteAll(root) + HostedMacRemove.deleteAll(PhoneSetupHosted.work(activity, SYS));
                PhoneSetupHosted.remove(activity, SYS);
                SetupService.forget(activity, SYS.id);
                AppLog.note(activity, "mac-panel: macOS removed from this phone, " + left + " entries left");
            } catch (RuntimeException e) {
                AppLog.note(activity, "mac-panel: removing macOS from this phone failed: " + e.getMessage());
                error = "Not removed: " + e.getMessage();
            }
            final String text = error != null ? error : HostedMacRemove.done(freed, left);
            post(() -> {
                removingAll = false;
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
                check();
            });
        }, "mac-remove").start();
    }
}
