package com.asoft.ios;

/**
 * The "what's new" screen's sizes and timing as pure functions (WhatsNewLayoutTest): how large the picture is on a screen of
 * a given height, which page a moment belongs to, and how far each page's entrance is.
 */
final class WhatsNewLayout {
    private WhatsNewLayout() {}

    /** How long a page stays before the next comes on its own; the last one stays. */
    static final long PAGE_MS = 3200;
    /** A page's entrance. */
    static final long IN_MS = 520;

    /**
     * The picture's box height, dp, on a screen @screenHeightDp tall: about two fifths of it, within 150 and 320, so that a
     * 640 dp screen keeps room for the heading, two lines of text and the button.
     */
    static int artDp(int screenHeightDp) {
        return Math.max(150, Math.min(320, Math.round(screenHeightDp * 0.40f)));
    }

    /** The page showing @elapsedMs after the first appeared, of @pages, when nobody taps. */
    static int pageAt(long elapsedMs, int pages) {
        if (pages <= 1 || elapsedMs <= 0) {
            return 0;
        }
        return (int) Math.min(pages - 1, elapsedMs / PAGE_MS);
    }

    /** How full the segment of page @index is, 0..1, with @page showing for @inPageMs; the last page's is full at once. */
    static float segment(int index, int page, long inPageMs, int pages) {
        if (index < page || index == page && page == pages - 1) {
            return 1f;
        }
        if (index > page) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, inPageMs / (float) PAGE_MS));
    }

    /** The entrance of the @k-th of a page's parts (each starts @staggerMs after the one before), eased out, 0..1. */
    static float enter(long inPageMs, int k, long staggerMs) {
        float t = (inPageMs - k * staggerMs) / (float) IN_MS;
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
