package com.asoft.ios;

import android.content.DialogInterface;
import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The home screen (DESIGN.md, home B): a top bar (the small logo, the name, the overflow "\u22ef" with the app's own entries), the
 * stage with the front systems (iOS 27, and macOS while Brand.MACOS_ON_HOME is on) drawn as devices with their real last screen,
 * under it their names as tabs, one state line, one primary button and one link (SystemPage). What the old cards held beyond
 * that is in each system's Details sheet. At the bottom a quiet "More systems" row (iOS 26, iOS 16, watchOS) opens a page of
 * the same kind for each; the engine test and the app's few settings are in the overflow.
 */
public class MainActivity extends Activity {
    /** The crash notification's extra (CrashReport): the record's id, whose report this screen opens. */
    static final String EXTRA_CRASH = "crash";

    private static final int BG = Color.BLACK, LINE = 0xff26262a, TEXT = 0xfff5f5f7, DIM = 0xff8e8e93, FAINT = 0xff636366,
            LINK = 0xff6cb2ff, RED = 0xffff5a50, GREEN = 0xff32d74b, ORANGE = 0xffff9f0a;

    /**
     * One system's page state (iOS 26, iOS 16, watchOS): what refresh26 / refresh16 / refreshWatch work out with the logic the cards
     * always had, kept as the page reads it (HomeSystem): a kind and one line, the button's old word, the device's picture,
     * and the old card's extra lines (the way back, the crash, the .ipa apps) that now sit in the Details sheet.
     */
    private final class Panel implements HomeSystem {
        final int os;
        final int[] tint;
        SystemLine.Kind kind = SystemLine.Kind.CHECKING;
        /** The page's one line after its first word, the button's old word ("Start", "Open", "Show", "Set up"), the old paragraph. */
        String lineText = "", primaryLabel = "Start", detailText = "";
        /** A run of this system is up and Turn off may be shown; its files are on the phone; its device is drawn whole. */
        boolean turnOff, there, present;
        /** On the More systems row: watchOS only while its files are there or its setup runs. */
        boolean visible = true;
        /** The picture on the device, and the file's time it was read at. */
        Bitmap shot;
        long shotTime;
        /** The way back after a Turn off, "Report this crash" while the system's last end was its own, the apps added by .ipa (iOS 26). */
        Guest.Snap back;
        CrashReport.Record crash;
        String apps = "";
        Runnable listener;

        Panel(int os, int[] tint) {
            this.os = os;
            this.tint = tint;
        }

        @Override
        public String name() {
            return systemName(os);
        }

        @Override
        public Device device() {
            return os == Guest.WATCH ? Device.WATCH : os == Guest.IOS16 ? Device.IPHONE_HOME : Device.IPHONE;
        }

        @Override
        public int[] tint() {
            return tint;
        }

        @Override
        public Bitmap thumbnail() {
            return shot;
        }

        @Override
        public boolean present() {
            return present;
        }

        @Override
        public SystemLine line() {
            return SystemLine.of(kind, name(), lineText, primaryLabel, kind == SystemLine.Kind.RUNNING ? RunStats.ageMs() : 0, hasDetails(), turnOff);
        }

        @Override
        public void onButton() {
            primaryAction(os);
        }

        @Override
        public void onLink(SystemLine.Link link) {
            if (link == SystemLine.Link.TURN_OFF) {
                askTurnOff();
            } else if (link == SystemLine.Link.WHAT_HAPPENED) {
                if (crash != null) {
                    CrashReport.show(MainActivity.this, crash);
                } else {
                    SystemPage.showDetails(MainActivity.this, this);
                }
            }
        }

        @Override
        public boolean hasDetails() {
            return there || !detailText.isEmpty();
        }

        @Override
        public String detailText() {
            return detailText + (apps.isEmpty() ? "" : (detailText.isEmpty() ? "" : "\n") + "Added from .ipa files: " + apps);
        }

        @Override
        public void setListener(Runnable l) {
            listener = l;
        }

        /** What the page shows: the state's kind, its one line, the button's old word, whether Turn off may show. */
        void put(SystemLine.Kind k, String text, String primary, boolean turnOffOk) {
            kind = k;
            lineText = text == null ? "" : text;
            primaryLabel = primary;
            turnOff = turnOffOk;
            changed();
        }

        /** The device's picture and whether it is drawn whole. */
        void show(Bitmap picture, boolean whole) {
            shot = picture;
            present = whole;
            changed();
        }

        /** Tells the page and the More systems row that the state moved (from any thread). */
        void changed() {
            Runnable l = listener;
            if (l != null) {
                runOnUiThread(l);
            }
            runOnUiThread(MainActivity.this::updateMore);
        }

        /** The old card's menu and extra lines, as the Details sheet's rows; the same handlers. */
        @Override
        public List<Row> detailRows() {
            List<Row> rows = new ArrayList<>();
            if (!there) {
                return rows;
            }
            boolean up = Guest.running() && Guest.os(MainActivity.this) == os;
            // the crash of its own while it stands (the old "Report this crash" line), else the newest record (the menu's entry)
            CrashReport.Record rec = crash != null ? crash : CrashReport.latestFor(MainActivity.this, os);
            if (rec != null) {
                rows.add(Row.of(crash != null ? "Report this crash" : "Report the last crash…", "", () -> CrashReport.show(MainActivity.this, rec)));
            }
            if (back != null) {
                final Guest.Snap snap = back;
                rows.add(Row.of("Go back to the save of " + nice(snap.date), "", () -> goBack(os, snap)));
            }
            if (!up) {
                rows.add(Row.of("Boot, not from the save", "", () -> bootCold(os)));
            }
            if (os == Guest.IOS26) {
                rows.add(Row.of("Screen", Guest.scale26(MainActivity.this) == 2 ? "2x (faster)" : "3x (sharp)", MainActivity.this::chooseScale26));
            }
            rows.add(Row.of("Memory", Guest.ramMiB(MainActivity.this, os) / 1024 + " GB", () -> chooseRam(os)));
            rows.add(Row.of("Saves…", "", () -> openSaves(os)));
            if (hasSmallWindow()) {
                rows.add(Row.of(SmallWindow.menuItem(Guest.smallWindow(MainActivity.this, os)), "", () -> toggleSmallWindow(os)));
            }
            if (os == Guest.IOS26) {
                rows.add(Row.of("Install an .ipa…", "", MainActivity.this::installIpa));
            }
            // the works report: whenever a good run of this app version is kept (the old menu's rule), or its offer stands (the quiet line's)
            if (WorksOffer.menuEntry(WorksReport.run(MainActivity.this, WorksReport.guestKey(os)), WorksReport.version(MainActivity.this))
                    || WorksReport.offered(os)) {
                rows.add(Row.of(WorksOffer.MENU_ITEM, "", () -> WorksReport.show(MainActivity.this, os, MainActivity.this::showWorks)));
            }
            rows.add(Row.danger(os == Guest.WATCH ? "Erase the watch…" : "Erase the iPhone…", () -> askErase(os)));
            rows.add(Row.danger("Remove from this phone…", () -> askRemove(os)));
            return rows;
        }
    }

    private LinearLayout box, home, systemView, moreItems;
    private FrameLayout root;
    private SystemPage homePage, sysPage;
    private HostedPanel hosted;
    private MacHomeSystem mac;
    /** watchOS 27 and iOS 16 on the hosted engine: a page each once their folder is on the phone (HostedGuestPanel.shown), in place of the QEMU page of the same name. */
    private HostedGuestPanel hostedWatch, hosted16;
    private final Panel p26 = new Panel(Guest.IOS26, new int[] {0xff5a9bff, 0xff4a5df0, 0xff5b36cf}),
            p16 = new Panel(Guest.IOS16, new int[] {0xff5ad1c8, 0xff2f8fe0, 0xff3a56c9}), pWatch = new Panel(Guest.WATCH, null);
    private RecordNotice recordNotice;
    private TextView footer, engineLog;
    private LinearLayout advanced;
    /** The home's one quiet line (QuietLine) and what it chooses from: the update, a record the user has not seen, the CPU's state. */
    private TextView quiet;
    private UpdateCheck.Notice updateNotice;
    private CrashReport.Record unseenRecord;
    private String powerText;
    private List<QuietLine.Item> quietItems = new ArrayList<>();
    /** The names of the systems the home page and the More systems row show now: they are rebuilt only when these change. */
    private String frontKey = "", moreKey = "";
    /** A system's own page is open (Back returns to the home page). */
    private HomeSystem openPage;
    /**
     * The clock check again every 10 s while this screen shows: at onResume the phone has just
     * lifted its CPU cap for the app's launch (A71: 2.21 GHz then, 1.56 a few seconds later).
     */
    private final Runnable powerRecheck = new Runnable() {
        @Override
        public void run() {
            showPowerWarning();
            quiet.postDelayed(this, 10_000);
        }
    };
    /** Power saving switched while this screen shows: the warning follows it. */
    private final android.content.BroadcastReceiver powerChanged = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, Intent i) {
            showPowerWarning();
        }
    };
    private final Runnable engineRefresh = new Runnable() {
        @Override
        public void run() {
            File f = new File(getExternalFilesDir(null), EngineService.LOG);
            try {
                if (f.exists() && engineLog.getVisibility() == View.VISIBLE && advanced.getVisibility() == View.VISIBLE) {
                    String[] lines = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n");
                    int from = Math.max(0, lines.length - 30);
                    String text = String.join("\n", java.util.Arrays.copyOfRange(lines, from, lines.length));
                    // only a change draws again: setText every second re-laid the page out and pulled the scroll
                    // position (and the selection) back to the log while it was being read
                    if (!text.equals(engineLog.getText().toString())) {
                        engineLog.setText(text);
                    }
                }
            } catch (IOException e) {
                if (!e.toString().equals(engineLog.getText().toString())) {
                    engineLog.setText(e.toString());
                }
            }
            engineLog.postDelayed(this, 1000);
        }
    };
    /**
     * While this screen shows: the panels follow what runs (a start, a turn off, a setup), and the settings rows
     * the pairing (WadbPairService). Only a change draws the panels again: their saves come from qemu-img.
     */
    private String shown = "";
    private final Runnable follow = new Runnable() {
        @Override
        public void run() {
            // (a crash record comes a moment after QEMU's end, from its own thread: its notice counts as a change)
            String now = Guest.running() + " " + Guest.state + " " + Guest.os(MainActivity.this) + " " + Guest.saving() + " "
                    + SetupService.busy() + " " + SetupService.state.step + SetupService.state.pct + SetupService.state.paused + " "
                    + Guest.startError + " " + CrashReport.pendingKey(MainActivity.this) + " " + HostedService.state();
            if (!now.equals(shown)) {
                shown = now;
                refresh();
            } else {
                // (the minutes of a run move without a change of state: the pages read them again)
                updateFront();
                if (openPage != null) {
                    sysPage.refresh();
                }
            }
            footer.postDelayed(this, 1500);
        }
    };

    // -- the pieces the screen is built from

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** The surface of a panel or a group: a little lighter at its top, a hairline around it. */
    private GradientDrawable surface(float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff19191c, 0xff111113});
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1, dp(0.75f)), LINE);
        return g;
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView text(LinearLayout to, String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        to.addView(t);
        return t;
    }

    private static LinearLayout.LayoutParams top(LinearLayout.LayoutParams lp, int px) {
        lp.topMargin = px;
        return lp;
    }

    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    /** A panel's one main action: a light capsule, or (@outline) only its edge, for what is not there yet. */
    private TextView capsule(String s, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setTypeface(MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(38));
        t.setMinWidth(dp(92));
        t.setPadding(dp(20), dp(8), dp(20), dp(8));
        t.setOnClickListener(l);
        return t;
    }

    private void fill(TextView capsule, boolean outline) {
        GradientDrawable g = round(outline ? Color.TRANSPARENT : TEXT, 19);
        if (outline) {
            g.setStroke(dp(1.2f), 0xff6e6e73);
        }
        capsule.setTextColor(outline ? TEXT : 0xff0b0b0d);
        capsule.setBackground(new RippleDrawable(ColorStateList.valueOf(outline ? 0x30ffffff : 0x30000000), g, round(Color.WHITE, 19)));
    }

    private TextView link(String s, int color, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(14.5f);
        t.setTextColor(color);
        t.setPadding(dp(14), dp(9), dp(8), dp(9));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28ffffff), null, round(Color.WHITE, 14)));
        t.setOnClickListener(l);
        return t;
    }

    private TextView banner(int bg, int color) {
        TextView t = new TextView(this);
        t.setTextSize(14);
        t.setTextColor(color);
        t.setLineSpacing(dp(1.5f), 1f);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackground(round(bg, 18));
        return t;
    }

    /** The stage's height range (SystemPage gives it the page's free height inside it): a device 300-340 dp tall when there is room. */
    private static final int MIN_STAGE_DP = 220, MAX_STAGE_DP = 340;

    /** The top bar: @left (a back word, or the small logo and the name), and at the right the overflow "⋯" when @menu. */
    private LinearLayout topBar(boolean backBar, String title) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(10), dp(8), dp(4));
        if (backBar) {
            TextView back = text(bar, getString(R.string.common_home_back), 17, TEXT);
            back.setTypeface(Ui.SEMI);
            back.setMinHeight(dp(44));
            back.setGravity(Gravity.CENTER_VERTICAL);
            back.setPadding(0, 0, dp(16), 0);
            back.setOnClickListener(v -> showHome());
        } else {
            bar.addView(Ui.logo(this, 30));
            TextView name = text(bar, title, 17, TEXT);
            name.setTypeface(Ui.SEMI);
            name.setPadding(dp(10), 0, 0, 0);
        }
        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        if (!backBar) {
            TextView more = new TextView(this);
            more.setText("⋯");       // the overflow: the app's own entries
            more.setTextSize(24);
            more.setTextColor(DIM);
            more.setGravity(Gravity.CENTER);
            more.setContentDescription(getString(R.string.home_menu_desc));
            more.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff), null, round(Color.WHITE, 22)));
            more.setOnClickListener(v -> openMenu());
            bar.addView(more, new LinearLayout.LayoutParams(dp(44), dp(44)));
        }
        return bar;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        DevNight.apply(this);
        if (HostArch.notArm(android.os.Build.SUPPORTED_ABIS)) {
            notArmDialog();
        }
        // edge to edge: the status and navigation bars' insets pad the whole page, so nothing sits under them
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            v.setPadding(0, ins.getSystemWindowInsetTop(), 0, ins.getSystemWindowInsetBottom());
            return ins;
        });
        setContentView(root);
        if (Onboarding.shouldShow(this)) {
            startActivity(new Intent(this, OnboardingActivity.class));
        }

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.addView(topBar(false, Brand.NAME));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(8));
        scroll.addView(box, new FrameLayout.LayoutParams(-1, -2));
        home.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        // a setup that failed or the app's own end the user has not seen yet (RecordNotice) shows in the quiet line below
        recordNotice = new RecordNotice(this, null, r -> {
            unseenRecord = r;
            refreshQuiet();
        });

        // iOS 27 (the hosted mode, in a build that carries its engine) is the front system: it runs on the phone's own chip
        if (HostedDevice.panelShown(this)) {
            hosted = new HostedPanel(this);
            mac = new MacHomeSystem(this);
        }
        if (HostedDevice.carried(this)) {
            hostedWatch = new HostedGuestPanel(this, HostedSystem.WATCHOS);
            hosted16 = new HostedGuestPanel(this, HostedSystem.IOS16);
        }
        homePage = new SystemPage(this, MIN_STAGE_DP, MAX_STAGE_DP);
        box.addView(homePage, new LinearLayout.LayoutParams(-1, 0, 1f));

        // the app's own quiet line, kept attached (the follow loop runs on it); it is read in the menu
        footer = text(box, "", 12.5f, FAINT);
        footer.setVisibility(View.GONE);

        // More systems: the quiet row at the bottom
        LinearLayout more = new LinearLayout(this);
        more.setOrientation(LinearLayout.VERTICAL);
        more.setPadding(dp(20), dp(12), dp(12), dp(10));
        quiet = new TextView(this);
        quiet.setTextSize(12.5f);
        quiet.setTextColor(DIM);
        quiet.setGravity(Gravity.CENTER);
        quiet.setPadding(dp(24), dp(10), dp(24), dp(10));
        quiet.setLineSpacing(dp(1.5f), 1f);
        quiet.setVisibility(View.GONE);
        quiet.setOnClickListener(v -> quietTapped());
        home.addView(quiet, new LinearLayout.LayoutParams(-1, -2));
        View hair = new View(this);
        hair.setBackgroundColor(LINE);
        home.addView(hair, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.75f))));
        more.addView(Ui.sectionLabel(this, "More systems"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        moreItems = new LinearLayout(this);
        moreItems.setOrientation(LinearLayout.HORIZONTAL);
        moreItems.setGravity(Gravity.CENTER_VERTICAL);
        hs.addView(moreItems);
        more.addView(hs, top(new LinearLayout.LayoutParams(-1, -2), dp(4)));
        home.addView(more, new LinearLayout.LayoutParams(-1, -2));

        // a system's own page: the same stage with one device
        systemView = new LinearLayout(this);
        systemView.setOrientation(LinearLayout.VERTICAL);
        systemView.addView(topBar(true, ""));
        ScrollView sscroll = new ScrollView(this);
        sscroll.setVerticalScrollBarEnabled(false);
        sscroll.setFillViewport(true);
        LinearLayout sbox = new LinearLayout(this);
        sbox.setOrientation(LinearLayout.VERTICAL);
        sbox.setPadding(0, dp(4), 0, dp(8));
        sysPage = new SystemPage(this, MIN_STAGE_DP, MAX_STAGE_DP);
        sbox.addView(sysPage, new LinearLayout.LayoutParams(-1, 0, 1f));
        sscroll.addView(sbox, new FrameLayout.LayoutParams(-1, -2));
        systemView.addView(sscroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        systemView.setVisibility(View.GONE);
        root.addView(systemView, new FrameLayout.LayoutParams(-1, -1));

        buildEngineTest();
        updateFront();
        updateMore();
        root.requestApplyInsets();

        if (saved == null) {
            showCrashOf(getIntent());
        }
    }

    /** The engine test's explanation, button and log preview (opened from the menu); the log follows the test while it is on screen. */
    private void buildEngineTest() {
        advanced = new LinearLayout(this);
        advanced.setOrientation(LinearLayout.VERTICAL);
        advanced.setPadding(0, dp(8), 0, dp(8));
        text(advanced, "Runs iOS-style code on this phone's CPU the way iOS 16 does here, and reports its speed: "
                + "useful when trying another phone. Its log opens with a tap; there it can be copied and shared.",
                13, DIM).setPadding(0, 0, 0, dp(12));
        TextView run = capsule("Run the engine test", v -> {
            EngineService.start(this, 2, 2, 120);
            engineLog.setVisibility(View.VISIBLE);
        });
        fill(run, true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        advanced.addView(run, rlp);
        engineLog = text(advanced, "", 11, 0xffcfcfcf);
        engineLog.setTypeface(Typeface.MONOSPACE);
        // the preview is not the place to select from: it is rewritten as the test writes, which cleared a
        // selection after a second. A tap opens the same log in Logs, where it can be copied and shared.
        engineLog.setTextIsSelectable(false);
        engineLog.setOnClickListener(v -> startActivity(new Intent(this, LogsActivity.class)
                .putExtra(LogsActivity.EXTRA_ITEM, LogsActivity.RUN + "engine")));
        engineLog.setPadding(dp(12), dp(10), dp(12), dp(10));
        engineLog.setBackground(round(0xff111113, 12));
        engineLog.setLayoutParams(top(new LinearLayout.LayoutParams(-1, -2), dp(12)));
        engineLog.setVisibility(new File(getExternalFilesDir(null), EngineService.LOG).exists() ? View.VISIBLE : View.GONE);
        engineLog.post(engineRefresh);
    }

    /** The overflow "⋯": the app's own entries (today's settings rows, Logs, Credits, Set up a system, the engine test), same handlers. */
    private void openMenu() {
        boolean can = MemoryCleaner.supported(this);
        String on = getString(R.string.settings_toggle_on), off = getString(R.string.settings_toggle_off);
        Sheet s = Sheet.with(this).title(getString(R.string.settings_title)).text(footer.getText().toString());
        // what the quiet line did not have room for (an update, a stopped run, the CPU's state) is here, most important first
        for (int i = 1; i < quietItems.size(); i++) {
            final QuietLine.Item it = quietItems.get(i);
            String shown = it.text.contains(". Tap") ? it.text.substring(0, it.text.indexOf(". Tap")) : it.text;
            s.row(shown, "", () -> {
                if ("update".equals(it.key)) {
                    showUpdateSheet();
                } else {
                    doQuiet(it.key);
                }
            }, it.color);
        }
        if (updateNotice != null && !quietItems.isEmpty() && "update".equals(quietItems.get(0).key)) {
            s.row("About the update", "", this::showUpdateSheet);
        }
        if (unseenRecord != null) {
            s.row("Mark the notices as seen", "", () -> {
                CrashReport.seenAll(this);
                recordNotice.look();
            });
        }
        s.row(getString(R.string.settings_free_memory_title), can ? MemoryCleaner.enabled(this) ? on : off
                : getString(R.string.settings_free_memory_pair_first), this::toggleFreeRam);
        s.row(getString(R.string.settings_keep_screen_title), SetupService.keepScreen(this) ? on : off, this::toggleSetupScreen);
        // (HoldRule.SWITCH_LABEL is a shared label, not this screen's: it stays as it is)
        s.row(HoldRule.SWITCH_LABEL, SetupService.heatWait(this) ? on : off, this::toggleHeatWait);
        if (WirelessAdb.supported()) {
            String pairing = WadbPairService.state;
            s.row(getString(R.string.settings_wadb_title), pairing != null ? getString(R.string.settings_wadb_pairing)
                    : !WirelessAdb.paired(this) ? getString(R.string.settings_wadb_not_paired)
                    : WirelessAdb.refused(this) ? getString(R.string.settings_wadb_pair_again) : WirelessAdb.connected() ? getString(R.string.settings_wadb_connected)
                    : WirelessAdb.switchedOn(this) == 0 ? getString(R.string.settings_wadb_paired_off) : getString(R.string.settings_wadb_paired),
                    this::wirelessDebugging);
        }
        // (a system's own settings, its small window among them, are in its Details; the setup's are here)
        if (hasSmallWindow()) {
            // (SmallWindow.label is shared with each system's own panel: it stays as it is)
            s.row(getString(R.string.settings_setup_window_title), SmallWindow.label(SetupService.smallWindow(this)), this::toggleSetupWindow);
        }
        s.row(getString(R.string.settings_updates_title), UpdateCheck.enabled(this) ? "On" : "Off", () -> {
            UpdateCheck.setEnabled(this, !UpdateCheck.enabled(this));
            showUpdate();
            UpdateCheck.check(this, this::showUpdate);
        });
        s.row(getString(R.string.settings_setup_system_title), "", () -> startActivity(new Intent(this, SetupActivity.class)));
        int records = CrashReport.files(this).size();
        s.row(getString(R.string.settings_logs_title), records == 0 ? ""
                : getResources().getQuantityString(R.plurals.settings_logs_records, records, records),
                () -> startActivity(new Intent(this, LogsActivity.class)));
        s.row(getString(R.string.settings_credits_title), "", () -> startActivity(new Intent(this, CreditsActivity.class)));
        s.row(getString(R.string.settings_engine_test_title), "", () -> Sheet.with(this).title(getString(R.string.settings_engine_test_title))
                .view(advanced).show());
        s.show();
    }

    // -- the pages: the home page's front systems, the More systems row, a system's own page

    /** iOS 27 (else iOS 26) first; macOS beside it while the build shows it (Brand.MACOS_ON_HOME). */
    private List<HomeSystem> frontSystems() {
        List<HomeSystem> l = new ArrayList<>();
        l.add(hosted != null ? hosted : p26);
        if (Brand.MACOS_ON_HOME && mac != null && mac.shown()) {
            l.add(mac);
        }
        return l;
    }

    /** Every system a page of its own is for, in order: those not in front go on the More systems row. */
    private List<HomeSystem> moreSystems() {
        List<HomeSystem> l = new ArrayList<>();
        HomeSystem front = frontSystems().get(0);
        if (p26.visible && front != p26) {
            l.add(p26);
        }
        // iOS 16 and watchOS: the hosted system once its folder is on the phone, else the QEMU one (while it is visible)
        HomeSystem sixteen = hosted16 != null && HostedGuestPanel.shown(this, HostedSystem.IOS16) ? hosted16 : p16.visible ? p16 : null;
        HomeSystem watch = hostedWatch != null && HostedGuestPanel.shown(this, HostedSystem.WATCHOS) ? hostedWatch : pWatch.visible ? pWatch : null;
        if (sixteen != null) {
            l.add(sixteen);
        }
        if (watch != null) {
            l.add(watch);
        }
        return l;
    }

    private static boolean up(HomeSystem s) {
        SystemLine.Kind k = s.line().kind;
        return k == SystemLine.Kind.RUNNING || k == SystemLine.Kind.STARTING;
    }

    private void updateFront() {
        List<HomeSystem> front = frontSystems();
        StringBuilder k = new StringBuilder();
        for (HomeSystem s : front) {
            k.append(s.name()).append('|');
        }
        if (!k.toString().equals(frontKey)) {
            frontKey = k.toString();
            homePage.setSystems(front, null);
        } else {
            homePage.refresh();
        }
    }

    /** The More systems row: a tiny device and the name of each, a dot while it runs. */
    private void updateMore() {
        if (moreItems == null) {
            return;
        }
        List<HomeSystem> list = moreSystems();
        StringBuilder k = new StringBuilder();
        for (HomeSystem c : list) {
            k.append(c.name()).append(c instanceof HostedGuestPanel ? "h" : "").append(up(c) ? "+" : "-").append('|');
        }
        if (k.toString().equals(moreKey)) {
            return;
        }
        moreKey = k.toString();
        moreItems.removeAllViews();
        for (HomeSystem c : list) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(dp(44));
            item.setPadding(0, dp(4), dp(22), dp(4));
            item.setContentDescription(c.name());
            int[] sz = MiniDevice.sizeDp(c.device());
            MiniDevice icon = new MiniDevice(this, c.device());
            icon.setOn(up(c));
            item.addView(icon, new LinearLayout.LayoutParams(dp(sz[0]), dp(sz[1])));
            TextView t = text(item, c.name(), 13, DIM);
            t.setPadding(dp(8), 0, 0, 0);
            item.setOnClickListener(v -> openSystem(c));
            moreItems.addView(item);
        }
    }

    /** A system's own page: the home's stage with this one device, the same line, button, link and Details. */
    private void openSystem(HomeSystem c) {
        openPage = c;
        List<HomeSystem> one = new ArrayList<>();
        one.add(c);
        sysPage.setSystems(one, null);
        home.setVisibility(View.GONE);
        systemView.setVisibility(View.VISIBLE);
    }

    private void showHome() {
        openPage = null;
        systemView.setVisibility(View.GONE);
        home.setVisibility(View.VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (openPage != null) {
            showHome();
            return;
        }
        super.onBackPressed();
    }

    /** Opened again from the crash notification (CLEAR_TOP | SINGLE_TOP): its report. */
    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        showCrashOf(i);
    }

    /** The report of the crash notification @i came from (its record, else the newest). */
    private void showCrashOf(Intent i) {
        if (i == null || !i.hasExtra(EXTRA_CRASH)) {
            return;
        }
        String id = i.getStringExtra(EXTRA_CRASH);
        i.removeExtra(EXTRA_CRASH);
        CrashReport.show(this, CrashReport.byId(this, id));
    }

    @Override
    protected void onResume() {
        super.onResume();
        android.content.IntentFilter f = new android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(powerChanged, f, RECEIVER_NOT_EXPORTED);   // a system broadcast still comes
        } else {
            registerReceiver(powerChanged, f);
        }
        shown = "";
        follow.run();
        showUpdate();
        UpdateCheck.check(this, this::showUpdate);
        quiet.postDelayed(powerRecheck, 3_000);
        if (hosted != null) {
            hosted.resume();
            mac.resume();
        }
        if (hostedWatch != null) {
            hostedWatch.resume();
            hosted16.resume();
        }
    }

    @Override
    protected void onPause() {
        unregisterReceiver(powerChanged);
        if (hosted != null) {
            hosted.pause();
            mac.pause();
        }
        if (hostedWatch != null) {
            hostedWatch.pause();
            hosted16.pause();
        }
        quiet.removeCallbacks(powerRecheck);
        footer.removeCallbacks(follow);
        super.onPause();
    }

    /** Opens the release page: what the update line's tap, and its sheet's "Get it", do. */
    private void getUpdate() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(UpdateCheck.RELEASE_PAGE)));
        } catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, UpdateCheck.RELEASE_PAGE, Toast.LENGTH_LONG).show();
        }
    }

    /** The update's sheet (from the overflow): its note, "Get it", and "Dismiss" (what the old banner's two links did). */
    private void showUpdateSheet() {
        UpdateCheck.Notice n = updateNotice;
        if (n == null) {
            return;
        }
        Sheet.with(this).title(n.tag + " is out").text("This is " + UpdateCheck.version(this) + ".").text(n.text == null ? "" : n.text)
                .button("Get it", false, this::getUpdate)
                .link("Dismiss this update", () -> {
                    UpdateCheck.dismiss(this, n.tag);
                    showUpdate();
                })
                .link("Not now", null).show();
    }

    private void showUpdate() {
        showWorks();        // the update check's thread may just have fetched the list of tested phones
        updateNotice = UpdateCheck.toShow(this);
        refreshQuiet();
    }

    private void showPowerWarning() {
        String cap = PowerCheck.capped();
        powerText = PowerCheck.saverOn(this) ? "Slower \u00b7 power saving is on" + (cap != null ? " (CPU at " + cap + ")" : "") + ". Tap for the setting."
                : cap != null ? "Slower \u00b7 the CPU is held at " + cap + " right now (heat, or a battery or performance setting). Tap for the battery settings."
                : null;
        refreshQuiet();
    }

    /** Works out what wants a word (QuietLine), shows the first as the one line, and keeps the rest for the overflow. */
    private void refreshQuiet() {
        if (quiet == null) {
            return;
        }
        List<QuietLine.Item> items = new ArrayList<>();
        UpdateCheck.Notice n = updateNotice;
        if (n != null) {
            items.add(new QuietLine.Item(QuietLine.updateRank(n.level), "update", "Update \u00b7 " + n.tag + " is out. Tap to get it.",
                    n.level == UpdateCheck.CRITICAL ? RED : n.level == UpdateCheck.IMPORTANT ? ORANGE : Ui.LINK));
        }
        if (unseenRecord != null) {
            items.add(new QuietLine.Item(QuietLine.RANK_RECORD, "record", unseenRecord.summary(), RED));
        }
        if (powerText != null) {
            items.add(new QuietLine.Item(PowerCheck.saverOn(this) ? QuietLine.RANK_POWER : QuietLine.RANK_CPU, "power", powerText, ORANGE));
        }
        quietItems = QuietLine.order(items);
        if (quietItems.isEmpty()) {
            quiet.setVisibility(View.GONE);
            return;
        }
        QuietLine.Item first = quietItems.get(0);
        android.text.SpannableString s = new android.text.SpannableString(first.text);
        s.setSpan(new android.text.style.ForegroundColorSpan(first.color), 0, Math.min(first.text.length(), QuietLine.firstWordEnd(first.text)),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        quiet.setText(s);
        quiet.setMaxLines(3);
        quiet.setEllipsize(android.text.TextUtils.TruncateAt.END);
        quiet.setVisibility(View.VISIBLE);
    }

    /** What a tap on the quiet line does: what its box did (the update's "Get it", the record's log, the power setting). */
    private void quietTapped() {
        if (!quietItems.isEmpty()) {
            doQuiet(quietItems.get(0).key);
        }
    }

    private void doQuiet(String key) {
        if ("update".equals(key)) {
            getUpdate();
        } else if ("record".equals(key) && unseenRecord != null) {
            startActivity(new Intent(this, LogsActivity.class).putExtra(LogsActivity.EXTRA_ITEM, LogsActivity.RECORD + unseenRecord.id));
        } else if ("power".equals(key)) {
            PowerCheck.openSettings(this);
        }
    }

    /**
     * Runs @go, first asking when power saving is on and iOS is not running yet (a boot or a
     * load then takes several times longer).
     */
    private void whenPowerOk(int os, Runnable start) {
        // (asked once per install, before a start only: not while iOS runs; "Yes" opens the system's dialog and
        // the user taps Start again, since the screen opened next would cover it)
        // (and, when little memory is free, whether to start at all: Android closes the app for low memory, K5)
        Runnable go = Guest.running() ? start : () -> LowMemory.askBeforeStart(this, Guest.osName(os),
                LowMemory.guestNeedBytes(os, Guest.ramMiB(this, os)),
                () -> Battery.askOnce(this, "iOS keeps running while you use other apps", false, start));
        if (Guest.running() || !PowerCheck.saverOn(this)) {
            go.run();
            return;
        }
        String cap = PowerCheck.capped();
        new Ask(this)
                .setTitle("Power saving is on")
                .setMessage("It slows the CPU" + (cap != null ? " (now " + cap + ")" : "") + ", and iOS runs on "
                        + "the CPU: a boot can take several times longer and apps open slowly. Turn power saving "
                        + "off while you use iOS.")
                .setPositiveButton("Open the setting", (d, w) -> PowerCheck.openSettings(this))
                .setNeutralButton("Start anyway", (d, w) -> go.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    // -- a panel's button and its "more" corner

    private static String systemName(int os) {
        return os == Guest.WATCH ? "watchOS" : os == Guest.IOS26 ? "iOS 26" : "iOS 16";
    }

    /** An Android emulator on a PC: the engine is arm64 only (HostArch). */
    private void notArmDialog() {
        new Ask(this).setTitle("Not an ARM phone").setMessage(HostArch.MESSAGE)
                .setPositiveButton("OK", null).show();
    }

    private boolean installed(int os) {
        return os == Guest.WATCH ? WatchProfile.available(this) : os == Guest.IOS26 ? Guest.available26(this) : Guest.available(this);
    }

    private void primaryAction(int os) {
        if (HostArch.notArm(android.os.Build.SUPPORTED_ABIS)) {
            notArmDialog();
            return;
        }
        if (os == Guest.IOS16 && (!Guest.available(this) || SetupState.settingUp(this, Guest.IOS16))) {
            startActivity(new Intent(this, SetupActivity.class));
        } else if (os != Guest.IOS16 && !installed(os)) {
            startActivity(new Intent(this, SetupActivity.class).putExtra(SetupActivity.EXTRA_IOS26, true));  // Setup26Screen
        } else if (installed(os)) {
            open(os);
        }
    }

    // -- Saves... (the card menu): a system's saves, with Rename and Delete

    /** Why the saves of @os cannot be listed or deleted now (qemu-img needs the disk free), or null. */
    private String savesBusy(int os) {
        if (Guest.running() && Guest.os(this) == os) {
            return "Close " + (os == Guest.WATCH ? "watchOS" : "iOS") + " first (side bar > Saves > Save and close).";
        }
        if (Ipa26.busy()) {
            return "An .ipa is being installed: wait until it is done.";
        }
        if (SetupService.busy()) {
            return "A setup is running: wait until it is done.";
        }
        return null;
    }

    /** The list comes from qemu-img: read off the UI thread, then shown. */
    private void openSaves(int os) {
        String busy = savesBusy(os);
        if (busy != null) {
            Toast.makeText(this, busy, Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            java.util.List<Guest.Snap> list = Guest.snapshots(this, os);
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) {
                    showSaves(os, list);
                }
            });
        }, "saves-list").start();
    }

    private void showSaves(int os, java.util.List<Guest.Snap> list) {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        android.widget.TextView info = new android.widget.TextView(this);
        info.setText(list.isEmpty() ? "No saves yet." : "Tap a save to rename or delete it.");
        info.setPadding(0, 0, 0, Ui.dp(this, 8));
        box.addView(info);
        Ask.Shown[] dialog = new Ask.Shown[1];
        for (Guest.Snap snap : list) {
            android.widget.Button row = new android.widget.Button(this);
            row.setAllCaps(false);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setText(Guest.displayName(this, os, snap) + "\n" + snap.date + " · " + snap.size);
            row.setOnClickListener(v -> {
                dialog[0].dismiss();
                saveActions(os, snap);
            });
            box.addView(row);
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(box);
        Ask b = new Ask(this)
                .setTitle(systemName(os) + " saves")
                .setView(scroll)
                .setPositiveButton("Close", null);
        if (!list.isEmpty()) {
            b.setNeutralButton("Delete all saves", (d, w) -> askDeleteAllSaves(os, list.size()));
        }
        dialog[0] = b.show();
    }

    /** One save: Rename (a display name only: the save keeps its own name in the disk) and Delete. */
    private void saveActions(int os, Guest.Snap snap) {
        Ask b = new Ask(this)
                .setTitle(Guest.displayName(this, os, snap))
                .setMessage(snap.date + " · " + snap.size)
                .setNeutralButton("Delete", (d, w) -> askDeleteSave(os, snap))
                .setNegativeButton("Back", (d, w) -> openSaves(os));
        if (SaveNames.renamable(snap.tag)) {
            b.setPositiveButton("Rename", (d, w) -> askRenameSave(os, snap));
        }
        b.show();
    }

    private void askRenameSave(int os, Guest.Snap snap) {
        android.widget.EditText name = new android.widget.EditText(this);
        name.setSingleLine(true);
        name.setText(Guest.displayName(this, os, snap));
        name.setSelection(name.getText().length());
        name.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(SaveNames.MAX)});
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), 0);
        box.addView(name);
        new Ask(this)
                .setTitle("Rename the save")
                .setMessage("Only the name shown in the app changes. Empty gives the save its own name back.")
                .setView(box)
                .setPositiveButton("Rename", (d, w) -> {
                    Guest.setSaveName(this, os, snap.tag, name.getText().toString());
                    openSaves(os);
                })
                .setNegativeButton("Cancel", (d, w) -> openSaves(os))
                .show();
    }

    private void askDeleteSave(int os, Guest.Snap snap) {
        new Ask(this)
                .setTitle("Delete the save \"" + Guest.displayName(this, os, snap) + "\"?")
                .setMessage("It cannot be brought back. The installed system and its own data stay.")
                .setPositiveButton("Delete", (d, w) -> deleteSaves(os, snap.tag))
                .setNegativeButton("Cancel", (d, w) -> openSaves(os))
                .show();
    }

    private void askDeleteAllSaves(int os, int count) {
        new Ask(this)
                .setTitle("Delete all saves of " + systemName(os) + "?")
                .setMessage((count == 1 ? "The one save goes" : "All " + count + " saves go") + ", the last close among them: the next start boots "
                        + (os == Guest.WATCH ? "the watch" : "iOS") + " instead of loading one. It cannot be brought back. "
                        + "The installed system and its own data stay.")
                .setPositiveButton("Delete all", (d, w) -> deleteSaves(os, null))
                .setNegativeButton("Cancel", (d, w) -> openSaves(os))
                .show();
    }

    /** Deletes the save @tag, or every save of @os when @tag is null: qemu-img, off the UI thread; then the list again. */
    private void deleteSaves(int os, String tag) {
        String busy = savesBusy(os);
        if (busy != null) {
            Toast.makeText(this, busy, Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            String why = tag == null ? Guest.deleteAllSaves(this, os) : Guest.deleteSave(this, os, tag);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                Toast.makeText(this, why == null ? "Deleted" : "Not deleted: " + why, Toast.LENGTH_LONG).show();
                openSaves(os);
            });
        }, "saves-delete").start();
    }

    private void bootCold(int os) {
        if (Ipa26.busy()) {
            Toast.makeText(this, "An .ipa is being installed: wait until it is done.", Toast.LENGTH_LONG).show();
            return;
        }
        if (Guest.running() && Guest.os(this) != os) {
            open(os);       // says to close the other one first
            return;
        }
        whenPowerOk(os, () -> {
            if (!Guest.running()) {
                Guest.select(this, os);
                GuestService.startCold(this);
            }
            startActivity(new Intent(this, ScreenActivity.class));
        });
    }

    private void askErase(int os) {
        boolean watch = os == Guest.WATCH;
        String what = watch ? "watchOS's watch" : os == Guest.IOS26 ? "iOS 26's iPhone" : "iOS 16's iPhone";
        new Ask(this)
                .setTitle("Erase " + what + "?")
                .setMessage(watch ? "The watch's settings, faces and saves go; it starts as it came. watchOS itself stays."
                        : "Its settings, installed apps and saves go; iOS starts as new. " + systemName(os) + " itself stays.")
                .setPositiveButton("Erase", (d, w) -> {
                    if (Guest.running()) {
                        Toast.makeText(this, "Close " + Guest.osName(Guest.os(this)) + " first (side bar > Saves > Save and close)",
                                Toast.LENGTH_LONG).show();
                    } else {
                        Guest.select(this, os);
                        Guest.erase(this, os);
                        shown = "";
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** "12.3 GB", "450 MB": what a removal gives back. */
    private static String size(long bytes) {
        return bytes >= 1e9 ? String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1e9)
                : String.format(java.util.Locale.ROOT, "%.0f MB", Math.max(1, bytes / 1e6));
    }

    /**
     * Remove from this phone: unlike Erase, @os itself goes, with everything of it (Installer.removal), and its space
     * comes back. The size is measured first (a walk of its files, off the UI thread), then asked.
     */
    private void askRemove(int os) {
        String busy = Installer.cannotRemove(this);
        if (busy != null) {
            Toast.makeText(this, busy, Toast.LENGTH_LONG).show();
            return;
        }
        String name = systemName(os);
        new Thread(() -> {
            Installer.Removal r = Installer.removal(this, os);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                String what = os == Guest.WATCH ? "watchOS itself goes from this phone, with the watch's settings, faces and saves"
                        : name + " itself goes from this phone, with its settings, installed apps and saves";
                new Ask(this)
                        .setTitle("Remove " + name + " from this phone?")
                        .setMessage(what + (r.shared ? ", and the files it shared with " + (os == Guest.WATCH ? "iOS 26" : "watchOS")
                                + ", which nothing else uses now" : "") + ". That frees about " + size(r.bytes) + ".\n\n"
                                + "To have it again, Set up downloads it from Apple again" + (os == Guest.IOS16 ? " (or your PC sends it)." : "."))
                        .setPositiveButton("Remove", (d, w) -> removeNow(os))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }, "remove-size").start();
    }

    private void removeNow(int os) {
        String busy = Installer.cannotRemove(this);
        if (busy != null) {
            Toast.makeText(this, busy, Toast.LENGTH_LONG).show();
            return;
        }
        String name = systemName(os);
        // in front until the files are gone: nothing starts on them meanwhile
        Ask.Shown wait = new Ask(this).setMessage("Removing " + name + "…").setCancelable(false).show();
        new Thread(() -> {
            String said;
            boolean done = false;
            try {
                said = name + " is removed: " + size(Installer.remove(this, os)) + " free again";
                done = true;
            } catch (IOException e) {
                said = e.getMessage();
            }
            String text = said;
            boolean removed = done;
            runOnUiThread(() -> {
                if (isDestroyed()) {
                    return;
                }
                wait.dismiss();
                Toast.makeText(this, text, Toast.LENGTH_LONG).show();
                shown = "";
                refresh();
            });
        }, "remove").start();
    }

    // -- an .ipa into iOS 26 (Ipa26), from its device

    private static final int PICK_IPA = 2;

    /**
     * "Install an .ipa…": says why not when iOS runs or iOS 26 is not ready (Ipa26.refusal), else offers the .ipa files
     * waiting in the import folder (adb push) and a picker.
     */
    private void installIpa() {
        String why = Ipa26.refusal(this);
        if (why != null) {
            new Ask(this).setTitle("Install an .ipa").setMessage(why).setPositiveButton("OK", null).show();
            return;
        }
        File[] waiting = Ipa26.waiting(this);
        if (waiting.length == 0) {
            pickIpa();
            return;
        }
        String[] names = new String[waiting.length + 1];
        for (int i = 0; i < waiting.length; i++) {
            names[i] = String.format(java.util.Locale.ROOT, "%s (%.0f MB)", waiting[i].getName(), waiting[i].length() / 1e6);
        }
        names[waiting.length] = "Choose a file\u2026";
        new Ask(this)
                .setTitle("Install an .ipa")
                .setItems(names, (d, i) -> {
                    if (i == waiting.length) {
                        pickIpa();
                        return;
                    }
                    try {
                        askIpa(new FileInputStream(waiting[i]), waiting[i].length(), waiting[i].getName(), waiting[i]);
                    } catch (IOException e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void pickIpa() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_IPA);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK_IPA || res != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri u = data.getData();
        long size = -1;
        String name = "the .ipa";
        try (Cursor c = getContentResolver().query(u, new String[] {OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                if (!c.isNull(0)) {
                    size = c.getLong(0);
                }
                if (!c.isNull(1)) {
                    name = c.getString(1);
                }
            }
        }
        try {
            askIpa(getContentResolver().openInputStream(u), size, name, null);
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, String.valueOf(e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    /** Refuses in plain words, else asks once what an .ipa install does, then installs in the background. */
    private void askIpa(InputStream in, long total, String name, File done) {
        String why = Ipa26.refusal(this);
        if (why != null) {
            closeQuietly(in);
            new Ask(this).setTitle("Install an .ipa").setMessage(why).setPositiveButton("OK", null).show();
            return;
        }
        new Ask(this)
                .setTitle("Install " + name + "?")
                .setMessage("The app goes onto iOS 26's disk while iOS is off, so iOS 26 boots at the next start: the first time takes "
                        + "about 7 minutes to the lock screen. Your newest save stays as a way back, but going back to it removes "
                        + "the app again.\n\nApps made for developers work; apps from the App Store only if they are decrypted.")
                .setPositiveButton("Install", (d, w) -> runIpa(in, total, name, done))
                .setNegativeButton("Cancel", (d, w) -> closeQuietly(in))
                .show();
    }

    private static void closeQuietly(InputStream in) {
        try {
            in.close();
        } catch (IOException ignored) {
            // nothing read
        }
    }

    /** The install, in front of a progress box that nothing else can be done behind; its result replaces the box. */
    private void runIpa(InputStream in, long total, String name, File done) {
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(8), dp(24), dp(4));
        TextView what = text(body, "Starting\u2026 keep this screen open.", 15, TEXT);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        body.addView(bar, top(new LinearLayout.LayoutParams(-1, dp(24)), dp(12)));
        Ask.Shown box = new Ask(this).setTitle("Installing " + name).setView(body).setCancelable(false).show();
        AppExit.begin(this, AppExit.IMPORT, "an .ipa install into iOS 26 was running");
        new Thread(() -> {
            String result;
            boolean ok = false;
            try (InputStream s = in) {
                Ipa26.Result r = Ipa26.install(this, new java.io.BufferedInputStream(s, 1 << 20), total, name, (said, pct) -> runOnUiThread(() -> {
                    bar.setIndeterminate(pct < 0);
                    if (pct >= 0) {
                        bar.setProgress(pct * 10);
                    }
                    what.setText(said + "\u2026");
                }), () -> false);
                if (done != null) {
                    done.delete();
                }
                result = Ipa26.summary(r);
                ok = true;
            } catch (IOException | RuntimeException e) {
                result = "Not installed: " + e.getMessage();
                AppLog.note(this, "ipa install stopped: " + e);
            } finally {
                AppExit.end(this, AppExit.IMPORT);
            }
            String text = result;
            boolean good = ok;
            runOnUiThread(() -> {
                getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (isDestroyed()) {
                    return;
                }
                box.dismiss();
                shown = "";
                refresh();
                new Ask(this).setTitle(good ? "Installed" : "Not installed").setMessage(text)
                        .setPositiveButton("OK", null).show();
            });
        }, "ipa-install").start();
    }

    private void askTurnOff() {
        if (Guest.setupOwns()) {
            Toast.makeText(this, SetupOwner.BUSY, Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            // the quick save's time for the text (from QEMU: off the UI thread)
            Guest.Snap quick = Guest.newestQuick(Guest.snapshots(this));
            runOnUiThread(() -> {
                if (isFinishing() || !Guest.running()) {
                    return;
                }
                int os = Guest.os(this);
                new Ask(this)
                        .setTitle("Turn off " + (os == Guest.WATCH ? "watchOS" : "iOS") + "?")
                        .setMessage(ScreenActivity.turnOffText(os, quick))
                        .setPositiveButton("Turn off", (d, w) -> {
                            if (Guest.running() && !Guest.setupOwns()) {
                                GuestService.powerOff(this);
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }, "turn-off-ask").start();
    }

    /** "today 23:00", "yesterday 23:00" or "9 Nov, 23:00" of a save's "2026-11-09 23:00:51". */
    static String nice(String date) {
        try {
            java.time.LocalDateTime t = java.time.LocalDateTime.parse(date.substring(0, 16).replace(' ', 'T'));
            java.time.LocalDate today = java.time.LocalDate.now();
            String time = String.format(java.util.Locale.ROOT, "%02d:%02d", t.getHour(), t.getMinute());
            if (t.toLocalDate().equals(today)) {
                return "today " + time;
            }
            if (t.toLocalDate().equals(today.minusDays(1))) {
                return "yesterday " + time;
            }
            return t.getDayOfMonth() + " " + t.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) + ", " + time;
        } catch (RuntimeException e) {
            return date.length() >= 16 ? date.substring(5, 16) : date;
        }
    }

    /** The detail's first line for a system whose last end was its own: "Crashed at 23:10: <short cause>". */
    private static String crashLine(CrashReport.Record r) {
        if (r == null) {
            return "";
        }
        String when = nice(r.time);
        when = when.startsWith("today ") ? "at " + when.substring(6) : when;
        return (r.crash ? "Crashed " : "Stopped by itself ") + when + ": " + CrashText.shortCause(r.cause) + "\n";
    }

    /** The way back after a Turn off: the quick save it kept loads, into the running @os or as its start. */
    private void goBack(int os, Guest.Snap snap) {
        if (snap == null) {
            return;
        }
        if (Guest.running() && Guest.os(this) != os) {
            open(os);       // says to close the other one first
            return;
        }
        new Ask(this)
                .setTitle("Go back to the save of " + ScreenActivity.when(snap) + "?")
                .setMessage(ScreenActivity.goBackText(this, os, snap))
                .setPositiveButton("Go back", (d, w) -> whenPowerOk(os, () -> {
                    Guest.select(this, os);
                    Guest.goBack(this, os, snap.tag);
                    if (Guest.running()) {
                        GuestService.load(this, snap.tag);
                    }
                    startActivity(new Intent(this, ScreenActivity.class));
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Opens iOS @os: its screen starts it (quick boot when it was saved). One QEMU at a time. */
    private void open(int os) {
        if (Ipa26.busy()) {
            Toast.makeText(this, "An .ipa is being installed: wait until it is done.", Toast.LENGTH_LONG).show();
            return;
        }
        if (Guest.running() && Guest.os(this) != os) {
            String other = Guest.osName(Guest.os(this));
            new Ask(this)
                    .setTitle(other + " is running")
                    .setMessage("One at a time: close " + other + " first (side bar > Saves > Save and close, or Turn off).")
                    .setPositiveButton("Open " + other, (d, w) -> startActivity(new Intent(this, ScreenActivity.class)))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        whenPowerOk(os, () -> {
            Guest.select(this, os);
            startActivity(new Intent(this, ScreenActivity.class));
        });
    }

    /**
     * iOS 26's screen, 3x or 2x (Guest.scale26). 2x: the same layout with 2.25 times fewer pixels, so
     * this phone's CPU, which draws much of iOS, is done sooner after a boot. Each scale is its own
     * iPhone (Guest.diskName), so switching loses nothing.
     */
    private void chooseScale26() {
        if (Guest.running() && Guest.os(this) == Guest.IOS26) {
            Toast.makeText(this, "Close iOS 26 first (side bar > Saves > Save and close)", Toast.LENGTH_SHORT).show();
            return;
        }
        int now = Guest.scale26(this);
        int other = now == 2 ? 3 : 2;
        new Ask(this)
                .setTitle("iOS 26's screen")
                .setMessage("Now " + (now == 2 ? "2x (faster)" : "3x (sharp, as on an iPhone)") + ".\n\n"
                        + "2x draws 2.25 times fewer pixels: after a boot the home screen and apps come up "
                        + "sooner on this phone; text is a little softer. Its first boot takes longer while "
                        + "iOS makes its caches for 2x.\n\n"
                        + "Each setting is its own iPhone, with its own settings, apps and saves; switching "
                        + "back finds the other one as you left it.")
                .setPositiveButton(other == 2 ? "Use 2x" : "Use 3x", (d, w) -> {
                    Guest.setScale26(this, other);
                    shown = "";
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * The guest's RAM (Guest.ramMiB): less leaves Android more, so it closes iOS less often on a phone with
     * less RAM; more keeps more apps alive inside iOS. A save loads with the size it was made with, so a new
     * size takes effect at the next full start.
     */
    private void chooseRam(int os) {
        int[] ch = Guest.ramChoices(os);
        int now = Guest.ramMiB(this, os), def = Guest.ramDefault(this, os);
        String[] names = new String[ch.length];
        int pick = 0;
        for (int i = 0; i < ch.length; i++) {
            names[i] = ch[i] / 1024 + " GB" + (ch[i] == def ? " (default for this phone)"
                    : (os == Guest.IOS16 ? ch[i] > def : ch[i] > Guest.RAM_TIGHT) ? " (Android may close iOS)" : "");
            if (ch[i] == now) {
                pick = i;
            }
        }
        int[] chosen = {pick};
        new Ask(this)
                // (a message would hide the list: the explanation is in the title and the toast)
                .setTitle(String.format(java.util.Locale.ROOT, "%s's memory (this phone: %.1f GB; less leaves Android more)",
                        systemName(os), GpuCheck.ram(this) / 1e9))
                .setSingleChoiceItems(names, pick, (d, w) -> chosen[0] = w)
                .setPositiveButton("Use", (d, w) -> {
                    Runnable use = () -> {
                        Guest.setRamMiB(this, os, ch[chosen[0]]);
                        shown = "";
                        refresh();
                        if (ch[chosen[0]] != now) {
                            noteRamChange(os);
                        }
                    };
                    if (ch[chosen[0]] > Guest.RAM_TIGHT && ch[chosen[0]] != now) {
                        warnTightRam(ch[chosen[0]], use);
                    } else {
                        use.run();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** The guest's RAM is only part of what it costs: QEMU and the GPU's memory come on top. */
    private void warnTightRam(int mib, Runnable use) {
        new Ask(this)
                .setTitle("Use " + mib / 1024 + " GB?")
                .setMessage(String.format(java.util.Locale.ROOT, "This phone has %.1f GB, and iOS needs more than the %d GB you give it, "
                        + "for its graphics and the emulator itself. That leaves Android very little: it may close iOS while it runs, "
                        + "and whatever was not saved is lost. If that happens, go back to a smaller size.",
                        GpuCheck.ram(this) / 1e9, mib / 1024))
                .setPositiveButton("Use " + mib / 1024 + " GB", (d, w) -> use.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * After the memory of @os changed: it applies from the next start, a boot; a quick save made with the other
     * size stays as a way back (Guest.otherHardware), nothing is deleted. The snapshot list comes from qemu-img or
     * QEMU: off the UI thread.
     */
    private void noteRamChange(int os) {
        new Thread(() -> {
            boolean up = Guest.running() && Guest.os(this) == os;
            Guest.Snap quick = up || Guest.userDisk(this, os).exists() ? Guest.newestQuick(Guest.snapshots(this, os)) : null;
            String name = systemName(os);
            boolean other = quick != null && Guest.otherHardware(this, os, quick.tag);
            String text = quick != null && !other && !up
                    ? "Your save of " + ScreenActivity.when(quick) + " has this size: the next start goes on from it ("
                    + Guest.hardware(this, os, quick.tag) + "). Boots use the new size."
                    : "This applies from the next start, a boot" + (up ? " (after this run's Save and close or Turn off)" : "")
                    + "." + (other ? " Your save of " + ScreenActivity.when(quick) + " stays as a way back; it opens with "
                    + Guest.hardware(this, os, quick.tag) + "." : "");
            runOnUiThread(() -> {
                if (!isFinishing()) {
                    new Ask(this)
                            .setTitle(name + "'s memory: " + Guest.ramMiB(this, os) / 1024 + " GB")
                            .setMessage(text)
                            .setPositiveButton("OK", null)
                            .show();
                }
            });
        }, "ram-change-note").start();
    }

    // -- the pages' states

    /** The device's picture: what its screen last showed, read again when the file changed. Not on the UI thread. */
    private Bitmap shot(Panel c) {
        File f = Guest.thumbFile(this, c.os);
        long t = f.lastModified();
        if (t == 0) {
            c.shotTime = 0;
            return null;
        }
        if (t != c.shotTime || c.shot == null) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) {
                c.shot = b;
                c.shotTime = t;
            }
        }
        return c.shot;
    }

    private static Guest.Snap quickOf(List<Guest.Snap> list) {
        Guest.Snap quick = null;
        for (Guest.Snap s : list) {
            if (Guest.isQuick(s.tag)) {
                quick = s;
            }
        }
        return quick;
    }

    private String error(int os, boolean up) {
        String err = Guest.startError;
        return !up && err != null && Guest.selected(this) == os ? "Did not start: " + err + "\n" : "";
    }

    /** The first line of @s ("" for null): the page's one line has room for no more. */
    private static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        int nl = s.indexOf('\n');
        return (nl < 0 ? s : s.substring(0, nl)).trim();
    }

    /** @os is on its way up: the step before its QEMU runs (Guest.prepare), or QEMU loads its save. */
    private boolean starting(int os) {
        return "preparing".equals(Guest.state) && Guest.selected(this) == os
                || Guest.running() && Guest.os(this) == os && "resuming".equals(Guest.state);
    }

    private boolean turningOff(int os) {
        return Guest.turningOff() && Guest.os(this) == os;
    }

    /**
     * The state of a system whose files are there, worked out off the UI thread: the kind and the page's line. A run is up, or on
     * its way (@starting); else an end of its own (@crash: "Stopped."), else a start that did not run, else ready with @ready,
     * the line that says what the next start does.
     */
    private Object[] guestState(int os, boolean up, boolean starting, CrashReport.Record crash, String ready) {
        if (turningOff(os)) {
            return new Object[] {SystemLine.Kind.STOPPING, ""};
        }
        if (up) {
            return new Object[] {starting ? SystemLine.Kind.STARTING : SystemLine.Kind.RUNNING, ""};
        }
        if (crash != null) {
            return new Object[] {SystemLine.Kind.STOPPED, CrashText.shortCause(crash.cause)};
        }
        String err = Guest.startError;
        if (err != null && Guest.selected(this) == os) {
            return new Object[] {SystemLine.Kind.FAILED, firstLine(err)};
        }
        return new Object[] {SystemLine.Kind.READY, ready};
    }

    /** iOS 26's page: shown without its files too (its button leads to Set up, which installs it from Apple). */
    private void refresh26() {
        Panel c = p26;
        boolean debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String missing = Guest.missing26(this);
        boolean up = Guest.running() && Guest.os(this) == Guest.IOS26;
        c.there = missing == null;
        if (missing != null) {
            boolean busy = SetupService.busy() && SetupState.settingUp(this, Guest.IOS26);
            c.detailText = busy ? SetupService.state.text : "Downloads about 10 GB from Apple and builds it on this phone."
                    + (debug ? " (No " + new File(Guest.dir26(this), missing).getName() + ".)" : "");
            c.apps = "";
            c.back = null;
            c.crash = null;
            c.show(null, false);
            c.put(busy ? SystemLine.Kind.SETTING_UP : SystemLine.Kind.NOT_THERE, busy ? settingUp(Guest.IOS26) : "from Apple · about 10 GB",
                    busy ? "Show" : "Set up", false);
            return;
        }
        if ("preparing".equals(Guest.state) && Guest.selected(this) == Guest.IOS26) {
            String what = Guest.preparing;
            c.detailText = what == null ? "" : what;
            c.apps = "";
            c.back = null;
            c.crash = null;
            c.put(SystemLine.Kind.STARTING, what == null ? "" : what, "Open", false);
            return;
        }
        boolean starting = starting(Guest.IOS26);
        c.put(starting ? SystemLine.Kind.STARTING : up ? SystemLine.Kind.RUNNING : SystemLine.Kind.READY, c.lineText, up ? "Open" : "Start",
                up && !Guest.setupOwns());
        new Thread(() -> {
            List<Guest.Snap> list = up || Guest.userDisk(this, Guest.IOS26).exists()
                    ? Guest.snapshots(this, Guest.IOS26) : java.util.Collections.emptyList();
            Guest.Snap quick = quickOf(list);
            Guest.Snap back = !up && Guest.isWayBack(this, Guest.IOS26, quick) ? quick : null;
            String info, ready;
            if (up) {
                info = "";
                ready = "";
            } else if (back != null) {
                info = (Guest.otherHardware(this, Guest.IOS26, back.tag) ? "Boots with " + Guest.ramMiB(this, Guest.IOS26) / 1024
                        + " GB next time" : "Boots next time") + ": about 3 min, then slow for about 15 min while iOS finishes starting.";
                ready = "turned off · boots next time, about 3 min";
            } else if (quick != null) {
                // the last close, or an automatic save (AutoSave: settled after a boot, or before a crash)
                info = "Continues from " + nice(quick.date) + ".";
                ready = "continues from " + nice(quick.date);
            } else {
                // measured 2026-11-05 (APK-PLAN §6.20): every vCPU busy for ~13 min after a boot, idle after ~15
                info = "Starts with a boot: about 3 min, then slow for about 15 min while iOS finishes starting.";
                ready = "starts with a boot, about 3 min";
            }
            CrashReport.Record crash = up ? null : CrashReport.pendingFor(this, Guest.IOS26);
            String text = (crashLine(crash) + error(Guest.IOS26, up) + info).trim();
            Bitmap shot = shot(c);
            String apps = Ipa26.apps(this);
            Object[] st = guestState(Guest.IOS26, up, starting, crash, ready);
            runOnUiThread(() -> {
                c.apps = apps;
                c.detailText = text;
                c.back = back;
                c.crash = crash;
                c.show(shot, true);
                c.put((SystemLine.Kind) st[0], (String) st[1], up ? "Open" : "Start", up && !Guest.setupOwns());
            });
        }, "home-refresh26").start();
    }

    /** watchOS's page: only when its files are on the phone (WatchProfile.dir), in every build. */
    private void refreshWatch() {
        Panel c = pWatch;
        boolean have = WatchProfile.available(this);
        boolean busy = !have && SetupService.busy() && SetupState.settingUp(this, Guest.WATCH);
        c.there = have;
        boolean was = c.visible;
        c.visible = have || busy;
        if (was != c.visible) {
            updateMore();
        }
        if (!have) {
            c.crash = null;
            c.back = null;
            if (busy) {
                // being set up (from iOS 26's Set up): the device shows it, as iOS 26's and iOS 16's do
                c.detailText = SetupService.state.text;
                c.show(null, false);
                c.put(SystemLine.Kind.SETTING_UP, settingUp(Guest.WATCH), "Show", false);
            }
            return;
        }
        boolean up = Guest.running() && Guest.os(this) == Guest.WATCH;
        boolean starting = starting(Guest.WATCH);
        c.put(starting ? SystemLine.Kind.STARTING : up ? SystemLine.Kind.RUNNING : SystemLine.Kind.READY, c.lineText, up ? "Open" : "Start",
                up && !Guest.setupOwns());
        new Thread(() -> {
            List<Guest.Snap> list = up || Guest.userDisk(this, Guest.WATCH).exists()
                    ? Guest.snapshots(this, Guest.WATCH) : java.util.Collections.emptyList();
            Guest.Snap quick = quickOf(list);
            Guest.Snap back = !up && Guest.isWayBack(this, Guest.WATCH, quick) ? quick : null;
            String info, ready;
            if (up) {
                info = "";
                ready = "";
            } else if (back != null) {
                info = (Guest.otherHardware(this, Guest.WATCH, back.tag) ? "Boots with " + Guest.ramMiB(this, Guest.WATCH) / 1024
                        + " GB next time" : "Boots next time") + ": 5 to 7 min to the watch face.";
                ready = "turned off · boots next time, 5 to 7 min";
            } else if (quick != null) {
                info = "Continues from " + nice(quick.date) + ".";
                ready = "continues from " + nice(quick.date);
            } else {
                // measured 2026-11-07 (WATCHOS.md §2k): the face 5-7 minutes after a boot on our phone
                info = "Starts with a boot: 5 to 7 min to the watch face.";
                ready = "starts with a boot, 5 to 7 min";
            }
            CrashReport.Record crash = up ? null : CrashReport.pendingFor(this, Guest.WATCH);
            String text = (crashLine(crash) + error(Guest.WATCH, up) + info).trim();
            Bitmap shot = shot(c);
            Object[] st = guestState(Guest.WATCH, up, starting, crash, ready);
            runOnUiThread(() -> {
                c.detailText = text;
                c.back = back;
                c.crash = crash;
                c.show(shot, true);
                c.put((SystemLine.Kind) st[0], (String) st[1], up ? "Open" : "Start", up && !Guest.setupOwns());
            });
        }, "home-refresh-watch").start();
    }

    /** "Setting up: step 3 of 12, 42%" for @os's running setup (SetupState). */
    private String settingUp(int os) {
        SetupService.State st = SetupService.state;
        return SetupState.line(false, true, st.paused, SetupState.running(this, os), "", "");
    }

    private void refresh16() {
        Panel c = p16;
        boolean up = Guest.running() && Guest.os(this) == Guest.IOS16;
        c.there = Guest.available(this);
        // the setup from Apple runs (its last step starts iOS once, in the background): the page follows it
        if (SetupService.busy() && SetupState.settingUp(this, Guest.IOS16)) {
            c.detailText = SetupService.state.text;
            c.back = null;
            c.crash = null;
            c.show(null, false);
            c.put(SystemLine.Kind.SETTING_UP, settingUp(Guest.IOS16), "Show", false);
            return;
        }
        if (!c.there) {
            c.detailText = "Installs from Apple's servers on this phone (about 1.5 hours), or comes from your PC.";
            c.back = null;
            c.crash = null;
            c.show(null, false);
            c.put(SystemLine.Kind.NOT_THERE, "from Apple · about 1.5 hours", "Set up", false);
            return;
        }
        boolean starting = starting(Guest.IOS16);
        c.put(starting ? SystemLine.Kind.STARTING : up ? SystemLine.Kind.RUNNING : SystemLine.Kind.READY, c.lineText, up ? "Open" : "Start",
                up && !Guest.setupOwns());
        new Thread(() -> {
            List<Guest.Snap> list = up || Guest.userDisk(this, Guest.IOS16).exists()
                    ? Guest.snapshots(this, Guest.IOS16) : java.util.Collections.emptyList();
            Guest.Snap quick = quickOf(list);
            Guest.Snap back = !up && Guest.isWayBack(this, Guest.IOS16, quick) ? quick : null;
            String info, ready;
            if (up) {
                info = "";
                ready = "";
            } else if (back != null) {
                info = Guest.otherHardware(this, Guest.IOS16, back.tag)
                        ? "Boots with " + Guest.ramMiB(this, Guest.IOS16) / 1024 + " GB next time: 2 to 4 min."
                        : "Boots next time: 2 to 4 min.";
                ready = "turned off · boots next time, 2 to 4 min";
            } else if (quick != null) {
                info = "Continues from " + nice(quick.date) + ".";
                ready = "continues from " + nice(quick.date);
            } else {
                info = "Starts with a boot: 2 to 4 min.";
                ready = "starts with a boot, 2 to 4 min";
            }
            int named = list.size() - (quick != null ? 1 : 0);
            if (!up && named > 0) {
                info += " " + named + " named save" + (named == 1 ? "" : "s") + ".";
            }
            if (!Guest.nativeMissing().isEmpty()) {
                info += " This phone's CPU runs iOS in emulation only, much slower (it lacks ARMv8.2's " + Guest.nativeMissing() + ").";
            }
            CrashReport.Record crash = up ? null : CrashReport.pendingFor(this, Guest.IOS16);
            String text = (crashLine(crash) + error(Guest.IOS16, up) + info).trim();
            Bitmap shot = shot(c);
            Object[] st = guestState(Guest.IOS16, up, starting, crash, ready);
            runOnUiThread(() -> {
                c.detailText = text;
                c.back = back;
                c.crash = crash;
                c.show(shot, true);
                c.put((SystemLine.Kind) st[0], (String) st[1], up ? "Open" : "Start", up && !Guest.setupOwns());
            });
        }, "home-refresh").start();
    }

    // -- the app's settings (the menu reads their values when it opens; their handlers below call this to stay in step)

    private void showSettings() {
        // nothing is kept on screen: openMenu builds its rows from the current values
    }

    private void toggleFreeRam() {
        if (!MemoryCleaner.supported(this)) {
            wirelessDebugging();    // Android 14 and later: only through a pairing
            return;
        }
        if (MemoryCleaner.enabled(this)) {
            MemoryCleaner.setEnabled(this, false);
            showSettings();
            return;
        }
        new Ask(this)
                .setTitle(getString(R.string.settings_free_memory_confirm_title))
                .setMessage(getString(R.string.settings_free_memory_confirm_message))
                .setPositiveButton(getString(R.string.common_turn_on), (d, w) -> {
                    MemoryCleaner.setEnabled(this, true);
                    showSettings();
                })
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show();
    }

    /**
     * The setup's screen wake lock: the display stays on while a setup runs, even with another screen showing,
     * so Android does not move the app to its slow cores when the screen sleeps. Default on; off here.
     */
    /** The phone has picture-in-picture (a low-memory phone may not): the small window's settings are shown only then. */
    private boolean hasSmallWindow() {
        return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    /** The small window of @os's screen (SmallWindow, Guest.smallWindow): on or off; the open screen reads it at once. */
    private void toggleSmallWindow(int os) {
        boolean on = Guest.smallWindow(this, os);
        String name = Guest.osName(os);
        new Ask(this)
                .setTitle(name + " in a small window: " + SmallWindow.label(on))
                .setMessage(SmallWindow.explain(name))
                .setPositiveButton(on ? "Turn off" : "Turn on", (d, w) -> Guest.setSmallWindow(this, os, !on))
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** The setup page's small window (SmallWindow, SetupService.smallWindow): on or off. */
    private void toggleSetupWindow() {
        boolean on = SetupService.smallWindow(this);
        new Ask(this)
                .setTitle(getString(R.string.settings_setup_window_confirm_title, SmallWindow.label(on)))
                .setMessage(SmallWindow.setupExplain())
                .setPositiveButton(getString(on ? R.string.common_turn_off : R.string.common_turn_on), (d, w) -> {
                    SetupService.setSmallWindow(this, !on);
                    showSettings();
                })
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show();
    }

    /**
     * The setups' wait for heat (HoldRule, SetupService.heatWait): a setup pauses while Android says "severe" or
     * worse. Default on; off here, after a dialog that says what it costs, for a phone that reports severe while
     * it is barely warm: then no heat pauses a setup. A running setup follows the change at its next look.
     */
    private void toggleHeatWait() {
        if (!SetupService.heatWait(this)) {
            SetupService.setHeatWait(this, true);
            showSettings();
            return;
        }
        new Ask(this)
                .setTitle(getString(R.string.settings_heat_wait_confirm_title))
                .setMessage(getString(R.string.settings_heat_wait_confirm_message))
                .setPositiveButton(getString(R.string.common_turn_off), (d, w) -> {
                    SetupService.setHeatWait(this, false);
                    showSettings();
                })
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show();
    }

    private void toggleSetupScreen() {
        if (SetupService.keepScreen(this)) {
            SetupService.setKeepScreen(this, false);
            showSettings();
            return;
        }
        new Ask(this)
                .setTitle(getString(R.string.settings_keep_screen_confirm_title))
                .setMessage(getString(R.string.settings_keep_screen_confirm_message))
                .setPositiveButton(getString(R.string.common_turn_on), (d, w) -> {
                    SetupService.setKeepScreen(this, true);
                    showSettings();
                })
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show();
    }

    /**
     * The pairing with this phone's Wireless debugging (WirelessAdb): what it is for and how it goes, or, once
     * paired, how it stands, a test and the way out.
     */
    private void wirelessDebugging() {
        if (!WirelessAdb.supported()) {
            return;
        }
        if (WadbPairService.running()) {
            new Ask(this)
                    .setTitle(getString(R.string.settings_wadb_pairing_title))
                    .setMessage(WadbPairService.state)
                    .setPositiveButton(getString(R.string.settings_wadb_open_developer_options_button), (d, w) -> openDeveloperOptions())
                    .setNeutralButton(getString(R.string.settings_wadb_type_code_button), (d, w) -> typePairingCode())
                    .setNegativeButton(getString(R.string.common_close), null)
                    .show();
            return;
        }
        if (WirelessAdb.paired(this) && !WirelessAdb.refused(this)) {
            new Ask(this)
                    .setTitle(getString(R.string.settings_wadb_title))
                    .setMessage(getString(R.string.settings_wadb_status_message, WirelessAdb.status(this)))
                    .setPositiveButton(getString(R.string.settings_wadb_test_button), (d, w) -> testWirelessAdb())
                    .setNeutralButton(getString(R.string.settings_wadb_unpair_button), (d, w) -> new Thread(() -> {
                        // closing the adb connection writes to its TLS socket: never on the main thread (A#110,
                        // NetworkOnMainThreadException from AdbConnection.close)
                        WirelessAdb.unpair(this);
                        runOnUiThread(() -> {
                            if (isFinishing()) {
                                return;
                            }
                            showSettings();
                            Toast.makeText(this, getString(R.string.settings_wadb_unpaired_toast), Toast.LENGTH_LONG).show();
                        });
                    }, "wadb-unpair").start())
                    .setNegativeButton(getString(R.string.common_close), null)
                    .show();
            return;
        }
        new Ask(this)
                .setTitle(getString(R.string.settings_wadb_pair_title))
                .setMessage(getString(R.string.settings_wadb_pair_message))
                .setPositiveButton(getString(R.string.settings_wadb_pair_button), (d, w) -> startPairing())
                .setNegativeButton(getString(R.string.common_cancel), null)
                .show();
    }

    /**
     * "Type the code here" while a pairing runs: the six digits of Settings' pairing dialog (and its port, when the
     * service has not found it) typed in the app, for phones whose notification has no reply field and for split screen.
     * The service pairs with them as it does for the notification's reply; its port and its search stay as they are.
     */
    private void typePairingCode() {
        if (!WadbPairService.running()) {
            Toast.makeText(this, getString(R.string.settings_wadb_not_running_toast), Toast.LENGTH_LONG).show();
            return;
        }
        boolean askPort = !WadbPairService.portFound;
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);
        android.widget.EditText code = new android.widget.EditText(this);
        code.setHint(getString(R.string.settings_wadb_code_hint));
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(12)});
        box.addView(code);
        android.widget.EditText port = new android.widget.EditText(this);
        port.setHint(getString(R.string.settings_wadb_port_hint));
        port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        port.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(6)});
        if (askPort) {
            box.addView(port);
        }
        Ask.Shown dlg = new Ask(this)
                .setTitle(getString(R.string.settings_wadb_code_title))
                .setMessage(getString(askPort ? R.string.settings_wadb_code_port_message : R.string.settings_wadb_code_message))
                .setView(box)
                .setPositiveButton(getString(R.string.settings_wadb_pair_button), null)
                .setNegativeButton(getString(R.string.common_cancel), null)
                .create();
        dlg.show();
        // (the dialog stays open on a wrong entry, so that it can be corrected)
        dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            PairingInput in = PairingInput.parse(code.getText().toString(), askPort ? port.getText().toString() : "", askPort);
            if (!in.ok()) {
                (in.portError ? port : code).setError(in.error);
                return;
            }
            if (!WadbPairService.running()) {
                dlg.dismiss();
                return;
            }
            WadbPairService.type(this, in.code, in.port);
            dlg.dismiss();
            Toast.makeText(this, getString(R.string.settings_wadb_pairing), Toast.LENGTH_SHORT).show();
        });
    }

    private void startPairing() {
        // the code goes into a notification: Android 13 and later ask the user for those first
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 7);
            return;
        }
        WadbPairService.start(this);
        showSettings();
        openDeveloperOptions();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 7) {
            return;
        }
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startPairing();
        } else {
            Toast.makeText(this, getString(R.string.settings_wadb_notifications_toast),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void openDeveloperOptions() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (RuntimeException e) {
            Toast.makeText(this, getString(R.string.settings_wadb_developer_options_toast), Toast.LENGTH_LONG).show();
        }
    }

    /** One "am kill-all" through the pairing, with the memory before and after. */
    private void testWirelessAdb() {
        Toast.makeText(this, getString(R.string.settings_wadb_testing_toast), Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            android.app.ActivityManager am = getSystemService(android.app.ActivityManager.class);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long before = mi.availMem >> 20;
            String said;
            try {
                WirelessAdb.shell(this, "am kill-all", 30_000);
                Thread.sleep(1500);
                am.getMemoryInfo(mi);
                said = getString(R.string.settings_wadb_test_ok_message, before, (mi.availMem >> 20));
            } catch (IOException e) {
                said = getString(R.string.settings_wadb_test_failed_message,
                        WirelessAdb.lastError != null ? WirelessAdb.lastError : e.getMessage());
            } catch (InterruptedException e) {
                return;
            }
            AppLog.note(this, "wireless adb test: " + said);
            String text = said;
            runOnUiThread(() -> {
                showSettings();
                if (!isFinishing()) {
                    new Ask(this).setTitle(getString(R.string.settings_wadb_title)).setMessage(text)
                            .setPositiveButton(getString(R.string.common_ok), null).show();
                }
            });
        }, "wadb-test").start();
    }

    /** The works report's offer: worked out off the UI thread, then each page is told (its Details has the entry while it stands). */
    private void showWorks() {
        WorksReport.refresh(this, () -> {
            for (Panel c : new Panel[] {p26, pWatch, p16}) {
                c.changed();
            }
            homePage.refresh();
        });
    }

    /** What each system is doing, and the saves (those come from qemu-img or QEMU: off the UI thread). */
    private void refresh() {
        refresh26();
        refreshWatch();
        refresh16();
        showWorks();
        showPowerWarning();
        footer.setText(String.format(java.util.Locale.ROOT, "%s %s  ·  %.1f GB free on this phone", Brand.NAME,
                UpdateCheck.version(this), getFilesDir().getUsableSpace() / 1e9));
        updateFront();
        updateMore();
    }
}
