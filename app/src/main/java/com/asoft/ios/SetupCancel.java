package com.asoft.ios;

/**
 * Which setup a Cancel is for (SetupCancelTest). The service's state says which target ran last, and a fresh process
 * (Android killed the app while a setup was stopped) says "hosted27" whatever ran before: a Cancel of a stopped run, with no
 * worker in the service, therefore names its target (SetupService.cancel(c, target)), so that it deletes that setup's work
 * and not another's.
 */
final class SetupCancel {
    /** iOS 27's setup for the mode without root (SetupService.HOSTED27; the same word). */
    static final String HOSTED27 = "hosted27";
    /** macOS's setup (SetupService.HOSTEDMAC; the same word). */
    static final String HOSTEDMAC = "hostedmac";

    private SetupCancel() {
    }

    /** The target a Cancel is for: the one it names, else the one the service ran last (@last, State.target). */
    static String target(String named, String last) {
        return named != null ? named : last;
    }

    /**
     * Which setup a notification's Cancel asks about: the target the notification was made for (@extra), when it is one of
     * the two, else the one the service runs (@last, State.target). An unknown extra never reaches a Cancel, only a question.
     */
    static String askTarget(String extra, String last) {
        return HOSTED27.equals(extra) || HOSTEDMAC.equals(extra) || SetupService.hostedTarget(extra) != null ? extra : last;
    }
}