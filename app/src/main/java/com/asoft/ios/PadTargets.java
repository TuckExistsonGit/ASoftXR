package com.asoft.ios;

/**
 * The sensitivity page's test field: a few targets to hit with the ring, and what scrolling and looking do. Places are {u, v}
 * of the field, 0 to 1. No Android in here (PadTargetsTest).
 */
final class PadTargets {
    /** Where the targets are: the middle, and near the four corners. */
    static final double[][] AT = {{0.5, 0.5}, {0.12, 0.18}, {0.88, 0.18}, {0.12, 0.82}, {0.88, 0.82}};
    /** A target's radius as a share of the field's width. */
    static final double RADIUS = 0.045;

    private final boolean[] hit = new boolean[AT.length];
    /** How far the field was scrolled, in wheel notches. */
    double across, up;

    /** A pinch at (@u, @v) of a field @aspect wide over high. True when it hit a target not hit before; all hit: they are
     * there again. */
    boolean pinch(double u, double v, double aspect) {
        for (int i = 0; i < AT.length; i++) {
            if (!hit[i] && Math.hypot(u - AT[i][0], (v - AT[i][1]) / aspect) <= RADIUS) {
                hit[i] = true;
                if (count() == AT.length) {
                    for (int k = 0; k < AT.length; k++) {
                        hit[k] = false;
                    }
                }
                return true;
            }
        }
        return false;
    }

    boolean hit(int i) {
        return hit[i];
    }

    int count() {
        int n = 0;
        for (boolean h : hit) {
            n += h ? 1 : 0;
        }
        return n;
    }

    void scroll(double a, double u) {
        across += a;
        up += u;
    }
}
