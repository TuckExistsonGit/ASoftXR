package com.asoft.ios;

import android.app.Activity;

/**
 * The one-time question before iOS 27 first starts in CPU drawing (HostedGate.Verdict.cpuDraw): the warning, and a button that
 * starts anyway. The yes is kept (HostedPrefs.cpuDrawConfirmed), so later starts go straight on. A phone that is not in CPU
 * drawing goes straight on at once. The same shape as the warned start of a phone whose child process limit cannot be lifted
 * (HostedLimitText.warning, startAnyway).
 */
final class HostedCpuDraw {
    private HostedCpuDraw() {}

    /** Asks if it must, then runs @go (on the UI thread); a "no" runs nothing. */
    static void askThen(Activity a, Runnable go) {
        if (!HostedDevice.cpuDraw() || HostedPrefs.cpuDrawConfirmed(a)) {
            go.run();
            return;
        }
        new Ask(a).setTitle(HostedGate.CPU_DRAW_TITLE)
                .setMessage(HostedDevice.note())
                .setPositiveButton(HostedGate.CPU_DRAW_YES, (d, w) -> {
                    HostedPrefs.setCpuDrawConfirmed(a);
                    go.run();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
