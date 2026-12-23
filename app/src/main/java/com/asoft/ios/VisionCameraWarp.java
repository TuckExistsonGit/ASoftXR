package com.asoft.ios;

/**
 * Where a point of visionOS's picture is in the phone camera's: pure math, no Android class, so that JVM tests run it
 * (VisionCameraTest). The camera's picture is older than the view it is shown behind; between the two the phone turned. A turn alone
 * moves every direction the same whatever its distance, so one 3 x 3 matrix (a homography) puts the old picture where its things are
 * now. A move of the phone does not: near things then stand off until the next picture.
 *
 * Axes: the display's (x right, y up, looking along -z) and the device's (the same for the phone held upright). Quaternions are
 * (w, x, y, z), device to world, as Android's rotation sensors give them; only the turn between two of them is used, so where the world
 * has its zero does not matter, nor does visionOS's recentring.
 */
final class VisionCameraWarp {
    /**
     * The tangent of half visionOS's horizontal field of view. Measured: the pictures of the 2026-12-22 yaw sweep fit 1.00 (90 degrees)
     * with 0.2 to 0.6 pixels left; wakeboardd's own projection is 1, 16/9. The vertical one follows from 1920 x 1080.
     */
    static final double GUEST_TAN_X = 1.0, GUEST_TAN_Y = 9.0 / 16.0;

    private VisionCameraWarp() {
    }

    /**
     * Fills @m (9, rows first): (u w, v w, w) = m (nx, ny, 1), nx and ny the view's normalized coordinates (-1 to 1, y up), u and v the
     * camera buffer's texture coordinates (0 to 1, v down), a point behind the camera where w is not positive.
     *
     * @param viewTanX     the tangent of half the angle the view spans, across and up
     * @param shown        the phone's rotation at the time the view shows
     * @param taken        the phone's rotation when the picture was taken
     * @param rotation     the display's rotation (Surface.ROTATION_*)
     * @param orientation  the camera's SENSOR_ORIENTATION: the clockwise turn that puts its buffer upright on the upright phone
     */
    static void matrix(double[] m, double viewTanX, double viewTanY, double[] shown, double[] taken, int rotation, int orientation,
                       double fx, double fy, double cx, double cy, double width, double height) {
        double[] turn = multiply(transpose(rows(taken)), rows(shown));
        // the display's axes in the device's: about z by 0, -90, 180, 90 degrees
        double[][] display = {{1, 0, 0, 1}, {0, 1, -1, 0}, {-1, 0, 0, -1}, {0, -1, 1, 0}};
        double[] d = display[rotation & 3];
        double[] ray = multiply(turn, new double[] {d[0], d[1], 0, d[2], d[3], 0, 0, 0, 1});
        // down the camera's axis: right, down and depth of the upright picture
        double a = Math.toRadians(orientation), c = Math.rint(Math.cos(a)), s = Math.rint(Math.sin(a));
        double[] view = {viewTanX, viewTanY, -1};
        for (int j = 0; j < 3; j++) {
            double x = ray[j] * view[j], y = ray[3 + j] * view[j], z = ray[6 + j] * view[j];
            double right = x, down = -y, depth = -z;
            double bx = right * c + down * s, by = -right * s + down * c;
            m[j] = (cx * depth + fx * bx) / width;
            m[3 + j] = (cy * depth + fy * by) / height;
            m[6 + j] = depth;
        }
    }

    /** The rotation matrix of a quaternion, rows first. */
    static double[] rows(double[] q) {
        double n = Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        double w = q[0] / n, x = q[1] / n, y = q[2] / n, z = q[3] / n;
        return new double[] {1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y),
                2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
                2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y)};
    }

    private static double[] transpose(double[] a) {
        return new double[] {a[0], a[3], a[6], a[1], a[4], a[7], a[2], a[5], a[8]};
    }

    private static double[] multiply(double[] a, double[] b) {
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[3 * i + j] = a[3 * i] * b[j] + a[3 * i + 1] * b[3 + j] + a[3 * i + 2] * b[6 + j];
            }
        }
        return r;
    }

    /** The phone's last rotations by their time: one thread adds, any thread asks. */
    static final class History {
        private static final int KEPT = 128;       // 0.6 s at 200 samples a second
        private final long[] times = new long[KEPT];
        private final double[][] turns = new double[KEPT][4];
        private int count, next;

        /** A sample; one that is not newer than the last is dropped. */
        synchronized void add(long timeNs, double w, double x, double y, double z) {
            double n = Math.sqrt(w * w + x * x + y * y + z * z);
            if (!(n > 1e-6) || Double.isInfinite(n) || (count > 0 && timeNs <= times[(next + KEPT - 1) % KEPT])) {
                return;
            }
            times[next] = timeNs;
            double[] q = turns[next];
            q[0] = w / n;
            q[1] = x / n;
            q[2] = y / n;
            q[3] = z / n;
            next = (next + 1) % KEPT;
            count = Math.min(count + 1, KEPT);
        }

        /** The rotation at @timeNs into @out, between its two neighbours; the oldest or the newest outside them. False: none yet. */
        synchronized boolean at(long timeNs, double[] out) {
            if (count == 0) {
                return false;
            }
            int later = -1;
            for (int i = 1; i <= count; i++) {
                int k = (next + KEPT - i) % KEPT;
                if (times[k] <= timeNs) {
                    if (later < 0) {
                        System.arraycopy(turns[k], 0, out, 0, 4);
                        return true;
                    }
                    double t = (double) (timeNs - times[k]) / (times[later] - times[k]);
                    double[] a = turns[k], b = turns[later];
                    double sign = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3] < 0 ? -1 : 1, n = 0;
                    for (int j = 0; j < 4; j++) {
                        out[j] = (1 - t) * a[j] + t * sign * b[j];
                        n += out[j] * out[j];
                    }
                    n = Math.sqrt(n);
                    for (int j = 0; j < 4; j++) {
                        out[j] /= n;
                    }
                    return true;
                }
                later = k;
            }
            System.arraycopy(turns[later], 0, out, 0, 4);
            return true;
        }
    }

    /**
     * What one phone run may have to set by eye, from the text of session/camera-tune (a debug aid: "lag=30 mid=12 zoom=1.0"); a word
     * that is missing or no number keeps the default.
     */
    static final class Tune {
        /**
         * How much older the rotation is that visionOS's shown frame was drawn with than the one at the camera layer's own drawing, in
         * ms. Not measured: the guest uses a pose 6 to 7 ms old, then draws, composes and is copied, two to three frames; the camera
         * layer is one buffer queue from the screen.
         */
        double lagMs = 30;
        /** From the camera's time stamp (the first row's exposure begins) to the middle row's middle, in ms. */
        double midMs = 12;
        /** The camera's focal length is this times what it says. */
        double zoom = 1;

        static Tune of(String text) {
            Tune t = new Tune();
            for (String word : text == null ? new String[0] : text.trim().split("\\s+")) {
                int eq = word.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                double v;
                try {
                    v = Double.parseDouble(word.substring(eq + 1));
                } catch (NumberFormatException e) {
                    continue;
                }
                switch (word.substring(0, eq)) {
                    case "lag":
                        t.lagMs = v >= -100 && v <= 300 ? v : t.lagMs;
                        break;
                    case "mid":
                        t.midMs = v >= -100 && v <= 100 ? v : t.midMs;
                        break;
                    case "zoom":
                        t.zoom = v >= 0.5 && v <= 2 ? v : t.zoom;
                        break;
                    default:
                        break;
                }
            }
            return t;
        }
    }
}
