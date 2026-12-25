package com.asoft.ios;

/**
 * What the phone's accelerometer says to the tree: that the phone was shaken, and which way is down on the screen. A shake is
 * three hard swings within a moment; one knock against a table, or a phone that is put down, is none. No Android classes.
 */
final class OrchardShake {
    static final float G = 9.81f;
    private static final float HARD = 5.5f;
    private static final long WITHIN_MS = 900, APART_MS = 60, AGAIN_MS = 900;
    private static final int SWINGS = 3;

    private final long[] at = new long[SWINGS];
    private long shaken = -AGAIN_MS;
    private int swings;
    private float restX, restY, restZ, lastX, lastY, lastZ, downX, downY = 1f;
    private boolean any;

    /** One reading (m/s2, the screen's axes: x right, y up); true when it completes a shake. */
    boolean feed(long now, float ax, float ay, float az) {
        if (!any) {
            any = true;
            restX = ax;
            restY = ay;
            restZ = az;
        }
        restX += (ax - restX) * 0.08f;
        restY += (ay - restY) * 0.08f;
        restZ += (az - restZ) * 0.08f;
        float x = ax - restX, y = ay - restY, z = az - restZ;
        boolean hard = x * x + y * y + z * z > HARD * HARD;
        // apples feel the shaking itself, and else the phone's lean; lying flat it still has a floor
        downX = clamp(-(hard ? ax : restX) / G, 3f);
        downY = hard ? clamp(ay / G, 3f) : Math.max(0.35f, clamp(restY / G, 1.2f));
        if (!hard) {
            return false;
        }
        boolean turned = swings == 0 || x * lastX + y * lastY + z * lastZ < 0;
        if (swings > 0 && now - at[(swings - 1) % SWINGS] > WITHIN_MS) {
            swings = 0;
            turned = true;
        }
        if (!turned || swings > 0 && now - at[(swings - 1) % SWINGS] < APART_MS) {
            return false;
        }
        lastX = x;
        lastY = y;
        lastZ = z;
        at[swings % SWINGS] = now;
        swings++;
        if (swings < SWINGS || now - at[swings % SWINGS] > WITHIN_MS || now - shaken < AGAIN_MS) {
            return false;
        }
        shaken = now;
        swings = 0;
        return true;
    }

    private static float clamp(float v, float most) {
        return Math.max(-most, Math.min(most, v));
    }

    /** The pull to the right of the screen, 1 = all of it. */
    float downX() {
        return downX;
    }

    /** The pull to its bottom edge. */
    float downY() {
        return downY;
    }
}
