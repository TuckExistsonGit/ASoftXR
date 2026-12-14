package com.asoft.ios;

import android.content.Context;

/**
 * Whether anything of this app is running that the switch would end: it stops Android's framework, and every process of
 * the app with it, so the rootless iOS 27 or macOS or a setup would be lost without a clean shutdown.
 * [reason] is pure (RootedBusyTest); [now] asks the app.
 */
final class RootedBusy {
    private RootedBusy() {}

    /**
     * One sentence for the screen about the first thing that runs (hosted, setup); null when nothing does.
     * @hostedName is what runs in the app without root ("iOS 27" or "macOS"; used when @hosted).
     */
    static String reason(boolean setup, boolean hosted, String hostedName) {
        if (hosted) {
            return hostedName + " is running in the app: turn it off first. "
                    + "The switch stops Android, and it would end without a clean shutdown.";
        }
        if (setup) {
            return "A setup is running: let it finish, or pause it, before the switch.";
        }
        return null;
    }

    /** [reason] for what the app is doing now; null when nothing is in the switch's way. */
    static String now(Context c) {
        return reason(SetupService.busy(), HostedService.running(), HostedService.system().name);
    }
}