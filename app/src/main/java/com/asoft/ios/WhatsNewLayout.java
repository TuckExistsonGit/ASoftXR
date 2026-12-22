package com.asoft.ios;

/** The first run's and the "what's new" screen's timing and room as pure functions (WhatsNewLayoutTest). */
final class WhatsNewLayout {
    private WhatsNewLayout() {}

    /** The entrance of a step's words. */
    static final long IN_MS = 520;

    /** How much more room than usual the last page's @notes lines get: the tree gives way to a long list, never to less than half the screen. */
    static float lastPageRoom(int notes) {
        return Math.max(1f, Math.min(1.9f, 0.55f + 0.45f * notes));
    }

    /** The entrance of the @k-th of a step's parts (each starts @staggerMs after the one before), eased out, 0..1. */
    static float enter(long inMs, int k, long staggerMs) {
        float t = (inMs - k * staggerMs) / (float) IN_MS;
        if (t <= 0f) {
            return 0f;
        }
        if (t >= 1f) {
            return 1f;
        }
        float u = 1f - t;
        return 1f - u * u * u;
    }
}
