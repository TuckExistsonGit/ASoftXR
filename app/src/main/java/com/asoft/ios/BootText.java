package com.asoft.ios;

/**
 * The words of the rootless boot screen (iOS 27 behind the app's own screen): the one place of the system's title, so
 * a rename is made once. The rooted mode's screen has its own, in {@link RootedBootFrame}.
 */
final class BootText {
    private BootText() {}

    /** The system's name as the screens and the toasts say it. */
    static final String TITLE = "iOS 27";

    /**
     * The line under the title for a boot stage (0 to {@link RootedBootStage#TOP}). Stage 0 is the start itself: here
     * Android's framework is not stopped (that is the rooted mode's first step), so it says that iOS starts. On a
     * first start the guest makes its data (stage 5), and keeps its words.
     */
    static String caption(int stage) {
        return stage <= 0 ? "Starting " + TITLE : RootedBootStage.caption(stage);
    }
}
