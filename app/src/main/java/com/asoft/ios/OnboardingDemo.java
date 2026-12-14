package com.asoft.ios;

import android.os.Handler;
import android.os.Looper;

import java.util.Arrays;

/**
 * A scripted check for looking at the first-run screen without the real checks: debug builds only (the activity takes
 * {@code adb shell am start -n com.asoft.ios/.OnboardingActivity --es demo strong|weak}). The times are made to show
 * what the real check does: one row slow enough for its ring part to creep, a caution in orange, a quick result.
 */
final class OnboardingDemo {
    private OnboardingDemo() {}

    /** Plays the script into {@code to} on the main thread; the returned Runnable stops it. */
    static Runnable play(boolean strong, OnboardingProbe.Listener to) {
        Handler h = new Handler(Looper.getMainLooper());
        String[] value;
        int[] state;
        long[] begin, end;
        if (strong) {
            value = new String[] {"SM8750", "12 GB", "fits this phone", "iOS 27 is on the list"};
            state = new int[] {OnboardingProbe.OK, OnboardingProbe.OK, OnboardingProbe.OK, OnboardingProbe.OK};
            begin = new long[] {300, 1100, 1900, 3000};
            end = new long[] {900, 1700, 2900, 3600};
        } else {
            value = new String[] {"UMS9230E", "4 GB", "needs an Adreno GPU", "no report for this chip yet"};
            state = new int[] {OnboardingProbe.OK, OnboardingProbe.CAUTION, OnboardingProbe.CAUTION, OnboardingProbe.NEUTRAL};
            begin = new long[] {300, 1100, 1900, 3000};
            end = new long[] {900, 1700, 2900, 3600};
        }        for (int i = 0; i < OnboardingProbe.ROWS; i++) {
            int row = i;
            h.postDelayed(() -> to.row(row, OnboardingProbe.label(row), "checking", OnboardingProbe.CHECKING), begin[i]);
            h.postDelayed(() -> to.row(row, OnboardingProbe.label(row), value[row], state[row]), end[i]);
        }
        h.postDelayed(() -> to.done(pick(strong)), end[OnboardingProbe.ROWS - 1] + 100);
        return () -> h.removeCallbacksAndMessages(null);
    }

    private static OnboardingPick.Pick pick(boolean strong) {
        OnboardingPick.Pick p = new OnboardingPick.Pick();
        if (strong) {
            p.guest = "ios27";
            p.device = DeviceView.ISLAND;
            p.title = "iOS 27 fits this phone";
            p.line = "Not emulated: it runs on the phone's own chip.";
            p.caution = "";
            p.systems.add(new OnboardingPick.Row("iOS 27", true, "yes", "Not emulated: it runs on the phone's own chip.", "ios27"));
            p.button = "Set up iOS 27";
            p.quiet = false;
        } else {
            p.guest = "";
            p.device = DeviceView.ISLAND;
            p.title = "iOS 27 does not fit this phone";
            p.others.addAll(Arrays.asList("iOS 27: needs an Adreno GPU."));
            p.systems.add(new OnboardingPick.Row("iOS 27", false, "needs an Adreno GPU", "iOS 27: needs an Adreno GPU.", ""));
        }
        return p;
    }
}