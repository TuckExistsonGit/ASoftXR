package com.asoft.ios;

/**
 * The geometry of the drawn iPhone 5s around iOS 7's picture (HostedPhoneFrame), as plain numbers so a test can check it.
 *
 * <ul>
 * <li>BANDS, the usual phone (taller than 640 x 1136): the picture stays exactly where it is without a frame (HostedTouch.fit), as
 * wide as the view, and the frame fills the two black bands above and below it: the camera and the earpiece in the upper one, the
 * Home button in the lower one.</li>
 * <li>BODY, a wide view (a foldable's inner screen, a tablet, landscape): the whole phone, with the picture in its screen.</li>
 * <li>NONE: no room for either (16:9, the small window) or the frame is off: the picture has the whole view, as without a frame.</li>
 * </ul>
 */
final class PhoneBox {
    static final int NONE = 0, BANDS = 1, BODY = 2;

    /** The iPhone 5s's body, width over height (58.6 x 123.8 mm), and its screen's share of that width (49.9 mm). */
    static final float ASPECT = 0.4733f, SCREEN = 0.852f;
    /** A wide view has room for the whole phone when at least this share of the picture's width is free on each side of it. */
    private static final float SIDE_ROOM = 0.12f;

    static final class Layout {
        int mode;
        /** Where the guest's views go. */
        int screenL, screenT, screenR, screenB;
        /** The phone's body. */
        float bodyL, bodyT, bodyR, bodyB, corner;
        /** The camera's centre and radius, the earpiece's centre, width and height. */
        float camX, camY, camR, earX, earY, earW, earH;
        /** The Home button, and the half side of the square that takes its touches. */
        float homeX, homeY, homeR, hitHalf;

        /** Whether a touch at (@x, @y) is the Home button's: the square round it, never a pixel of the picture. */
        boolean home(float x, float y) {
            if (mode == NONE || Math.abs(x - homeX) > hitHalf || Math.abs(y - homeY) > hitHalf) {
                return false;
            }
            return x < screenL || x >= screenR || y < screenT || y >= screenB;
        }

        /**
         * Whether a touch at (@x, @y) began just off the picture, within @reach of it: the start of a swipe from the screen's edge
         * (iOS's Control Center, its notifications), which the picture takes at its edge as it does without a frame.
         */
        boolean edge(float x, float y, float reach) {
            if (mode == NONE || home(x, y)) {
                return false;
            }
            boolean on = x >= screenL && x < screenR && y >= screenT && y < screenB;
            return !on && x >= screenL - reach && x < screenR + reach && y >= screenT - reach && y < screenB + reach;
        }
    }

    private PhoneBox() {
    }

    /** The picture alone, over the whole view. */
    static Layout none(int w, int h) {
        Layout l = new Layout();
        l.mode = NONE;
        l.screenR = Math.max(1, w);
        l.screenB = Math.max(1, h);
        return l;
    }

    /**
     * The layout in a @w x @h view. @density is the screen's (pixels per dp); @cutout is the bottom of a camera cutout at the top of
     * the view (0: none), which the drawn earpiece keeps below.
     */
    static Layout of(int w, int h, float density, int cutout) {
        if (w <= 0 || h <= 0) {
            return none(w, h);
        }
        int[] at = HostedTouch.fit(HostedDisplay.IOS7_FRAME_W, HostedDisplay.IOS7_FRAME_H, w, h);
        int band = at[1];
        if (at[0] == 0 && band >= 32 * density) {
            return bands(w, h, density, cutout, at);
        }
        if (at[0] >= SIDE_ROOM * at[2]) {
            return body(w, h, density);
        }
        return none(w, h);
    }

    private static Layout bands(int w, int h, float density, int cutout, int[] at) {
        Layout l = new Layout();
        l.mode = BANDS;
        l.screenL = at[0];
        l.screenT = at[1];
        l.screenR = at[0] + at[2];
        l.screenB = at[1] + at[3];
        float band = at[1], edge = Math.max(1f, w * 0.004f);
        l.bodyL = edge;
        l.bodyT = edge;
        l.bodyR = w - edge;
        l.bodyB = h - edge;
        l.corner = Math.min(band * 0.56f, w * 0.13f);
        // the upper band under the phone's own cutout, when there is one and there is still room under it
        float top = cutout > 0 && band - cutout >= 20 * density ? cutout : edge, free = band - top;
        l.earW = Math.min(w * 0.19f, free * (top > edge ? 2.2f : 1.5f));
        l.earH = Math.min(l.earW * 0.16f, free * 0.17f);
        l.earX = w / 2f;
        l.camR = Math.min(w * 0.014f, free * 0.085f);
        if (top > edge) {
            // the real camera sits above: the drawn one goes beside the earpiece
            l.earY = top + free * 0.46f;
            l.camX = l.earX - l.earW / 2 - l.camR * 3.4f;
            l.camY = l.earY;
        } else {
            l.camX = w / 2f;
            l.camY = top + free * 0.33f;
            l.earY = top + free * 0.64f;
        }
        float below = h - l.screenB;
        l.homeX = w / 2f;
        l.homeY = l.screenB + below * 0.49f;
        l.homeR = Math.min(below * 0.34f, w * 0.096f);
        l.hitHalf = Math.max(l.homeR * 1.35f, 26 * density);
        return l;
    }

    private static Layout body(int w, int h, float density) {
        Layout l = new Layout();
        l.mode = BODY;
        float bh = h * 0.965f, bw = bh * ASPECT;
        if (bw > w * 0.92f) {
            bw = w * 0.92f;
            bh = bw / ASPECT;
        }
        l.bodyL = (w - bw) / 2;
        l.bodyT = (h - bh) / 2;
        l.bodyR = l.bodyL + bw;
        l.bodyB = l.bodyT + bh;
        parts(l, bw, bh);
        l.hitHalf = Math.max(l.homeR * 1.4f, 26 * density);
        return l;
    }

    /** The parts of a whole phone in the body already set, @bw x @bh: the home page's device has them too (DeviceView). */
    static void parts(Layout l, float bw, float bh) {
        float cx = l.bodyL + bw / 2;
        l.corner = bw * 0.158f;
        int sw = Math.max(1, Math.round(bw * SCREEN));
        int sh = Math.max(1, Math.round(sw * (float) HostedDisplay.IOS7_FRAME_H / HostedDisplay.IOS7_FRAME_W));
        l.screenL = Math.round(cx - sw / 2f);
        l.screenT = Math.round(l.bodyT + (bh - sh) / 2);
        l.screenR = l.screenL + sw;
        l.screenB = l.screenT + sh;
        l.camX = l.earX = l.homeX = cx;
        l.camY = l.bodyT + bh * 0.050f;
        l.camR = bw * 0.022f;
        l.earY = l.bodyT + bh * 0.087f;
        l.earW = bw * 0.19f;
        l.earH = bw * 0.030f;
        l.homeY = (l.screenB + l.bodyB) / 2;
        l.homeR = bw * 0.096f;
    }
}
