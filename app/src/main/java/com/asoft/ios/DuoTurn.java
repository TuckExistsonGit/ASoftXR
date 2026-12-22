package com.asoft.ios;

/**
 * A frame shown turned by quarter turns clockwise (the Duo's inner panel is mounted turned: its frame is 2007 x 2853 and what is
 * on it is meant to be seen 2853 x 2007). Frame pixels are what the guest's touches are in; "shown" pixels are the turned
 * picture's, as the eye has them. Pure.
 */
final class DuoTurn {
    private DuoTurn() {}

    static int shownW(int turn, int w, int h) {
        return (turn & 1) == 0 ? w : h;
    }

    static int shownH(int turn, int w, int h) {
        return (turn & 1) == 0 ? h : w;
    }

    /** The frame's x under the shown pixel (@x, @y), for a frame of @w x @h. */
    static int frameX(int turn, int x, int y, int w, int h) {
        switch (turn & 3) {
            case 1:
                return y;
            case 2:
                return w - 1 - x;
            case 3:
                return w - 1 - y;
            default:
                return x;
        }
    }

    static int frameY(int turn, int x, int y, int w, int h) {
        switch (turn & 3) {
            case 1:
                return h - 1 - x;
            case 2:
                return h - 1 - y;
            case 3:
                return x;
            default:
                return y;
        }
    }

    /** @frame (@w x @h pixels, as the guest drew it) turned into what is seen. */
    static int[] pixels(int turn, int[] frame, int w, int h) {
        if ((turn & 3) == 0 || frame == null) {
            return frame;
        }
        int sw = shownW(turn, w, h), sh = shownH(turn, w, h);
        int[] out = new int[frame.length];
        for (int y = 0; y < sh; y++) {
            for (int x = 0; x < sw; x++) {
                out[y * sw + x] = frame[frameY(turn, x, y, w, h) * w + frameX(turn, x, y, w, h)];
            }
        }
        return out;
    }
}
