package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import java.io.File;

/**
 * The first-run screen's gate: when the app opens on it instead of the home screen, and how its Set up button starts a
 * system. The screen itself is OnboardingActivity, the checks are OnboardingProbe and the answer is OnboardingPick.
 * <p>
 * It shows on a phone where it was never finished (the "done" key of the "onboarding" preferences: the screen marks it
 * when the user leaves it, by Set up or by skipping) and where none of our systems is there: iOS 27 (its files,
 * {@link PhoneSetupHosted#installed}, whether or not the panel is shown in this build, and
 * the rooted mode runs the same set, so it is counted by it too). A setup that is running counts as "something is
 * there" (SetupService.busy), and so does a phone that is not ARM (HostArch: the home screen's dialog says so).
 * <p>
 * Debug builds can force it, to test the screen on a phone that already has systems (adb: run-as PACKAGE touch
 * files/onboarding-force, then open the app; rm it to go back). The file overrides "installed" and "done" only: a
 * running setup and a non-ARM phone still keep it away.
 */
final class Onboarding {
    private Onboarding() {}

    private static final String PREFS = "onboarding", DONE = "done", FORCE_FILE = "onboarding-force";

    /** Pure part of {@link #shouldShow}. @force: the debug file is there in a debuggable build. */
    static boolean wanted(boolean done, boolean anyInstalled, boolean setupBusy, boolean notArm, boolean force) {
        if (setupBusy || notArm) {
            return false;
        }
        return force || !done && !anyInstalled;
    }

    static boolean shouldShow(Context c) {
        boolean debug = (c.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        boolean force = debug && new File(c.getFilesDir(), FORCE_FILE).exists();
        boolean done = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DONE, false);
        return wanted(done, anyInstalled(c), SetupService.busy(), HostArch.notArm(android.os.Build.SUPPORTED_ABIS), force);
    }

    /** A system is there: iOS 27, by its files alone. */
    static boolean anyInstalled(Context c) {
        return PhoneSetupHosted.installed(c);
    }

    /** The first-run screen was left once on this phone. */
    static boolean finished(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DONE, false);
    }

    /** The first-run screen is over: it does not open again on its own. */
    static void markDone(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(DONE, true).apply();
    }

    /** The system of an answer row's guest key (OnboardingPick.SYSTEMS), null for a key that is none. */
    static HostedSystem systemOf(String guest) {
        if (TestedPhones.IOS27.equals(guest)) {
            return HostedSystem.IOS27;
        } else if (OnboardingPick.MACOS.equals(guest)) {
            return HostedSystem.MACOS;
        } else if (TestedPhones.IOS16.equals(guest)) {
            return HostedSystem.IOS16;
        } else if (TestedPhones.WATCH.equals(guest)) {
            return HostedSystem.WATCHOS;
        } else if (OnboardingPick.DUO.equals(guest)) {
            return HostedSystem.DUO;
        } else if (OnboardingPick.IOS7.equals(guest)) {
            return HostedSystem.IOS7;
        } else if (OnboardingPick.VISION.equals(guest)) {
            return HostedSystem.VISIONOS;
        }
        return null;
    }

    /**
     * What the home screen's Set up does for @guest (an OnboardingPick.SYSTEMS key): the setup page opens at that system's section
     * (SetupActivity.openAt). Nothing else starts here: the page has its own checks, questions and Start button.
     */
    static void startSetup(Activity a, String guest) {
        HostedSystem s = systemOf(guest);
        if (s != null) {
            a.startActivity(SetupActivity.openAt(a, s));
        }
    }

    /**
     * The system's animation scale (0 = animations off). ValueAnimator.getDurationScale came with Android 13; before it
     * the scale is 1 here (the animators themselves still follow the system's setting).
     */
    static float animationScale() {
        return android.os.Build.VERSION.SDK_INT >= 33 ? android.animation.ValueAnimator.getDurationScale() : 1f;
    }
}
