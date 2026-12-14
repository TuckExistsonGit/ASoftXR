package com.asoft.ios;

/**
 * The first screen's waving robot as numbers: where a looping animation of {@code durationMs} stands after {@code elapsedMs}.
 * The pack boot-hello.pack is one part of 180 frames over 6000 ms with a last frame equal to the first, so a loop that
 * reaches the end shows the start again without a jump. No Android classes: a JVM test covers it.
 */
final class HelloLoop {
    private HelloLoop() {}

    /** The asset: same format as the boot screens' packs (BootPack). */
    static final String ASSET = "boot/boot-hello.pack";

    /** The part's length the pack is made with; a pack of another shape is not played (a still picture instead). */
    static final int FRAMES = 180, MS = 6000;

    /** Position in the loop, 0 (inclusive) to 1 (exclusive). Negative time counts as the start. */
    static double position(long elapsedMs, long durationMs) {
        if (durationMs < 1 || elapsedMs <= 0) {
            return 0.0;
        }
        return (elapsedMs % durationMs) / (double) durationMs;
    }

    /** True when @pack is the hello pack's shape: one part of {@link #FRAMES} frames and a last frame. */
    static boolean fits(BootPack pack) {
        return pack != null && pack.parts() == 1 && pack.frameCount(0) == FRAMES && pack.frames() == FRAMES + 1;
    }
}
