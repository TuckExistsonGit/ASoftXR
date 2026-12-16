package com.asoft.ios;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

/**
 * The "what's new" screen's gate: a person who had an older version and opens this one sees, once, what changed
 * (WhatsNewActivity); a fresh install sees the first-run screen instead and never this one. It also stays reachable from the
 * home's menu.
 * <p>
 * What is recorded: the "seen" key of the "whatsnew" preferences holds the number of the last release whose screen was seen
 * ({@link #RELEASE}, 20 for 0.2.0), or that a fresh install started on. Versions before 0.2.0 wrote nothing, so a phone without
 * the key is told apart by what the system knows: the package was updated in place (its first install is older than its last
 * update), or the first-run screen was finished before, or a system is on the phone. A phone with none of those is a fresh
 * install: the number is written at once, without a screen.
 * <p>
 * It waits (shows at a later start) while the first-run screen is due, a setup runs or a system is up, so it never comes
 * between the user and something that is going on.
 */
final class WhatsNew {
    private WhatsNew() {}

    /** The release this build's screen is about: major * 100 + minor * 10 + patch of the version it was written for (0.2.0). */
    static final int RELEASE = 20;

    private static final String PREFS = "whatsnew", SEEN = "seen";

    /** What the first screen of a start does about it. */
    enum Step {
        /** Open the screen. */
        SHOW,
        /** A fresh install: write the release's number, show nothing. */
        MARK,
        /** Seen already, or not now. */
        NOTHING
    }

    /**
     * The pure rule. @seen the recorded number (0: none); @hadOlder the phone had a version before this one (see the class
     * comment); @onboarding the first-run screen is due; @busy a setup runs; @running a system is up or on its way.
     */
    static Step step(int seen, boolean hadOlder, boolean onboarding, boolean busy, boolean running) {
        if (seen >= RELEASE) {
            return Step.NOTHING;
        }
        if (seen == 0 && !hadOlder) {
            return Step.MARK;
        }
        return onboarding || busy || running ? Step.NOTHING : Step.SHOW;
    }

    /** The package was installed over an older one: the system's two times differ. */
    static boolean updatedInPlace(long firstInstall, long lastUpdate) {
        return firstInstall > 0 && lastUpdate > firstInstall;
    }

    private static boolean hadOlder(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            if (updatedInPlace(p.firstInstallTime, p.lastUpdateTime)) {
                return true;
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            // the other two signs decide
        }
        return Onboarding.finished(c) || Onboarding.anyInstalled(c);
    }

    static int seen(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(SEEN, 0);
    }

    /** The screen was left (or a fresh install started): it does not open on its own again for this release. */
    static void markSeen(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(SEEN, RELEASE).apply();
    }

    /** What the home screen does at its start; MARK is done here. */
    static boolean shouldShow(Context c) {
        int seen = seen(c);
        if (seen >= RELEASE) {
            return false;
        }
        Step s = step(seen, hadOlder(c), Onboarding.shouldShow(c), SetupService.busy(), HostedService.running());
        if (s == Step.MARK) {
            markSeen(c);
        }
        return s == Step.SHOW;
    }
}
