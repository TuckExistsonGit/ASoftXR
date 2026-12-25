package com.asoft.ios;

import android.app.Activity;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/**
 * The "what's new" screen's page: it hosts {@link WhatsNewView}. It opens once on its own for someone who had an older
 * version ({@link WhatsNew}), and from the home's menu whenever asked. Skip, Done and Back end it; the first time, that
 * also records it as seen. What it says about this phone (iOS 27's set, an older version's systems) is read off the UI
 * thread first; the screen comes up when that is known, a moment after the black page.
 * <p>
 * A debuggable build also takes from adb: {@code --es demo full|plain|fold} (made-up facts: everything an update can leave,
 * nothing, or a phone that folds), {@code --ei page N} (start on that page) and {@code --ez still true} (as with the system's animations off), so
 * the look can be seen on any phone. A demo records nothing.
 */
public class WhatsNewActivity extends Activity implements WhatsNewView.Host {
    /** Opened from the menu: nothing is recorded. */
    static final String EXTRA_AGAIN = "again";
    static final String EXTRA_DEMO = "demo", EXTRA_PAGE = "page", EXTRA_STILL = "still";

    private WhatsNewView view;
    private boolean record, made;
    private boolean gone;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        DevNight.apply(this);
        boolean debug = HostedDevice.debuggable(this);
        String demo = debug ? getIntent().getStringExtra(EXTRA_DEMO) : null;
        int page = debug ? getIntent().getIntExtra(EXTRA_PAGE, 0) : 0;
        boolean still = debug && getIntent().getBooleanExtra(EXTRA_STILL, false);
        made = demo != null;
        record = demo == null && !getIntent().getBooleanExtra(EXTRA_AGAIN, false);
        getWindow().getDecorView().setBackgroundColor(Ui.BG);
        if (demo != null) {
            WhatsNewText.Facts f = demo(demo.equals("full"));
            f.duo = demo.equals("fold");
            for (HostedSystem s : HostedSystem.ALL) {
                f.offer.add(s);
            }
            open(f, page, still);
            return;
        }
        new Thread(() -> {
            WhatsNewText.Facts f = facts();
            runOnUiThread(() -> {
                if (!gone && !isFinishing()) {
                    open(f, page, still);
                }
            });
        }, "whats-new").start();
    }

    private void open(WhatsNewText.Facts f, int page, boolean still) {
        WhatsNewView v = new WhatsNewView(this, this, f, page, still);
        view = v;
        v.setFitsSystemWindows(true);
        setContentView(v);
    }

    /** What is true of this build and this phone. Reads files: not on the UI thread. */
    private WhatsNewText.Facts facts() {
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        f.mac = HostedDevice.panelShown(this) && Brand.MACOS_ON_HOME;
        f.family = HostedDevice.carried(this);
        try {
            f.duo = PhoneFold.book(this) && f.family && PhoneSetupHosted.hasPlan(this, HostedSystem.DUO)
                    && HostedDevice.check(this, HostedSystem.DUO).ok();
            f.ios27 = PhoneSetupHosted.installed(this);
            f.ios27Update = f.ios27 && PhoneSetupHosted.updateState(this).needed();
            f.old = OldQemuInstall.findAll(getFilesDir());
            for (HostedSystem s : HostedSystem.ALL) {
                if (PhoneSetupHosted.hasPlan(this, s) && !PhoneSetupHosted.installed(this, s) && HostedDevice.check(this, s).ok()) {
                    f.offer.add(s);
                }
            }
        } catch (RuntimeException e) {
            AppLog.note(this, "whats-new: this phone's state could not be read: " + e);
        }
        return f;
    }

    private static WhatsNewText.Facts demo(boolean full) {
        WhatsNewText.Facts f = new WhatsNewText.Facts();
        f.mac = f.family = true;
        if (full) {
            f.ios27 = f.ios27Update = true;
            List<OldQemuInstall.Found> old = new ArrayList<>();
            old.add(new OldQemuInstall.Found(OldQemuInstall.System.IOS26, new ArrayList<>(), 23_400_000_000L));
            old.add(new OldQemuInstall.Found(OldQemuInstall.System.IOS16, new ArrayList<>(), 9_100_000_000L));
            f.old = old;
        }
        return f;
    }

    @Override
    public void leave() {
        if (gone) {
            return;
        }
        gone = true;
        if (record) {
            WhatsNew.markSeen(this);
        }
        finish();
    }

    @Override
    public void setUp(HostedSystem s) {
        boolean first = !gone;
        leave();
        if (first && !made) {
            startActivity(SetupActivity.openAt(this, s));
        }
    }

    @Override
    public void onBackPressed() {
        if (view != null && view.back()) {
            return;
        }
        leave();
    }

    @Override
    protected void onDestroy() {
        // closed by the system before it was left: not marked, so the next start offers it again
        gone = true;
        super.onDestroy();
    }
}
