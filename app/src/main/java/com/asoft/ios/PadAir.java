package com.asoft.ios;

/**
 * A controller's gyroscope as an air mouse: turn rates (radians a second) in, the rates to move by out. Drift is kept out by
 * finding rest: rates that stay together for a while, and are small, are the gyroscope's own zero and are taken off.
 * No Android in here (PadAirTest).
 */
final class PadAir {
    /** Rates this close to their own mean are one rest; a mean above MAX_BIAS is a turn, however even. */
    static final double SPREAD = 0.03, MAX_BIAS = 0.15, DEAD = 0.025;
    static final double REST_S = 0.7;

    private double biasYaw, biasPitch, sumYaw, sumPitch, time;
    private int n;

    /** {yaw, pitch} to move by for this sample of @dt seconds; {0, 0} at rest. */
    double[] sample(double yaw, double pitch, double dt) {
        if (n > 0 && (Math.abs(yaw - sumYaw / n) > SPREAD || Math.abs(pitch - sumPitch / n) > SPREAD)) {
            n = 0;
        }
        if (n == 0) {
            sumYaw = sumPitch = time = 0;
        }
        sumYaw += yaw;
        sumPitch += pitch;
        n++;
        time += Math.max(0, Math.min(dt, PadPointer.MAX_STEP_S));
        if (time >= REST_S && Math.abs(sumYaw / n) < MAX_BIAS && Math.abs(sumPitch / n) < MAX_BIAS) {
            biasYaw = sumYaw / n;
            biasPitch = sumPitch / n;
            return new double[] {0, 0};
        }
        return new double[] {dead(yaw - biasYaw), dead(pitch - biasPitch)};
    }

    private static double dead(double r) {
        return Math.abs(r) < DEAD ? 0 : r - Math.signum(r) * DEAD;
    }
}
