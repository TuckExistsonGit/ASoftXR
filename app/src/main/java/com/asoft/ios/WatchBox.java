package com.asoft.ios;

/**
 * The geometry of the drawn watch around the hosted watch's picture (HostedWatchCase), as plain numbers so a test can check it:
 * where the case and the screen sit in a view, and what a touch outside the screen is (the crown, the side button, nothing).
 * The screen keeps the guest frame's shape (352 x 430), so the picture's touch mapping is the same as without the case.
 */
final class WatchBox {
    /** The case, the screen in it, the crown and the side button, all in the view's pixels. */
    static final class Layout {
        float caseL, caseT, caseR, caseB;
        float screenL, screenT, screenR, screenB;
        float crownCy, sideCy;
    }

    private WatchBox() {
    }

    /**
     * The layout in a @w x @h view for a guest frame of @frameW x @frameH (the watch's own 352 x 430 when none is known). @crownRoom
     * is kept free on the right for the crown and the side button, @left on the left, @bezel is the case around the screen and @band
     * the room above and below for the strap. The case is as wide as the room allows, less when the height does not allow it. Never
     * a negative size, however small the view.
     */
    static Layout of(float w, float h, int frameW, int frameH, float crownRoom, float left, float bezel, float band) {
        float aw = frameW > 0 ? frameW : HostedDisplay.WATCH_FRAME_W, ah = frameH > 0 ? frameH : HostedDisplay.WATCH_FRAME_H;
        float safeW = Math.max(1f, w), safeH = Math.max(1f, h);
        float caseW = Math.max(2f * bezel + 1f, safeW - left - crownRoom);
        float screenW = Math.max(1f, caseW - 2f * bezel);
        float screenH = Math.max(1f, screenW * ah / aw);
        float caseH = screenH + 2f * bezel;
        float maxCaseH = Math.max(2f * bezel + 1f, safeH - 2f * band);
        if (caseH > maxCaseH) {
            caseH = maxCaseH;
            screenH = Math.max(1f, caseH - 2f * bezel);
            screenW = Math.max(1f, screenH * aw / ah);
            caseW = screenW + 2f * bezel;
        }
        Layout l = new Layout();
        l.caseL = left + (safeW - left - crownRoom - caseW) / 2;
        l.caseT = (safeH - caseH) / 2;
        l.caseR = l.caseL + caseW;
        l.caseB = l.caseT + caseH;
        l.screenL = l.caseL + bezel;
        l.screenT = l.caseT + bezel;
        l.screenR = l.screenL + screenW;
        l.screenB = l.screenT + screenH;
        l.crownCy = l.caseT + caseH * 0.34f;
        l.sideCy = l.caseT + caseH * 0.60f;
        return l;
    }

    /**
     * The room kept free on the left: the side bar's width (@barW, 0 when there is none) and a small @margin, never less than @min.
     * The case is scaled to the room right of the bar, so the bar never covers it.
     */
    static float leftRoom(float barW, float margin, float min) {
        return Math.max(min, Math.max(0f, barW) + margin);
    }

    /** The small window shows the picture alone: the screen is the whole view. */
    static Layout plain(float w, float h) {
        Layout l = new Layout();
        l.caseL = l.screenL = 0;
        l.caseT = l.screenT = 0;
        l.caseR = l.screenR = Math.max(1f, w);
        l.caseB = l.screenB = Math.max(1f, h);
        l.crownCy = l.sideCy = -1;
        return l;
    }

    static final int NONE = 0, CROWN = 1, SIDE = 2;

    /**
     * What a touch at (@x, @y) outside the screen lands on: the side button when it is on the button's strip (the strip's length
     * and a margin), the crown when within @crownReach of the crown's middle, in the column right of the case's right edge less
     * @column. The same rules as the watch the QEMU-era app drew.
     */
    static int target(Layout l, float x, float y, float column, float sideHalf, float crownReach) {
        if (l.crownCy < 0 || x < l.caseR - column) {
            return NONE;
        }
        if (Math.abs(y - l.sideCy) < sideHalf) {
            return SIDE;
        }
        return Math.abs(y - l.crownCy) < crownReach ? CROWN : NONE;
    }
}
