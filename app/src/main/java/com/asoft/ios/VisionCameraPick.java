package com.asoft.ios;

import java.util.List;

/**
 * Which of the phone's cameras stands in for visionOS's room, at which size and rate: pure logic, no Android class (VisionCameraTest).
 * visionOS's view is 90 degrees wide. A phone's main camera is about 72 (24 mm equivalent), an ultra-wide about 106 (13 mm): only the
 * ultra-wide fills the view, with some left at the edges for the turn between the picture and the view.
 */
final class VisionCameraPick {
    /** What Camera2 says of one camera. */
    static final class Lens {
        String id;
        boolean back;
        int orientation;
        double focalMm, sensorWmm, sensorHmm;
        int pixelW, pixelH, activeW, activeH;
        /** LENS_INTRINSIC_CALIBRATION (fx, fy, cx, cy, skew) in the active array's pixels, or null. */
        float[] intrinsics;
        /** The sizes and frame rate ranges it offers. */
        int[][] sizes = {}, rates = {};

        /** The focal length in the active array's pixels: the calibration when it is near the lens's own data, else that data. */
        double focalPixels() {
            double nominal = sensorWmm > 0 && pixelW > 0 ? focalMm / sensorWmm * pixelW : 0;
            double said = intrinsics != null && intrinsics.length >= 4 ? intrinsics[0] : 0;
            return said > 0 && (nominal <= 0 || Math.abs(said / nominal - 1) < 0.2) ? said : nominal;
        }

        /** The tangent of half the angle its whole width sees; 0: it does not say. */
        double tanX() {
            double f = focalPixels();
            return f > 0 ? activeW / (2 * f) : 0;
        }
    }

    /** The picture asked for, with its intrinsics in its own pixels. */
    static final class Choice {
        Lens lens;
        int width, height;
        int[] rate;
        double fx, fy, cx, cy;

        double tanX() {
            return width / (2 * fx);
        }
    }

    private static final int RATE = 30;
    /** The most pixels of a picture: more is finer than visionOS's own 1920 x 1080 over 90 degrees can use, and heat. */
    private static final int MOST = 1920 * 1440;

    private VisionCameraPick() {
    }

    /** Null when no camera on the back says enough of itself. @needTanX: the tangent of half the width to fill. */
    static Choice choose(List<Lens> lenses, double needTanX) {
        Lens best = null;
        for (Lens l : lenses) {
            double t = l.tanX();
            if (!l.back || t <= 0 || size(l) == null) {
                continue;
            }
            if (best == null) {
                best = l;
                continue;
            }
            double b = best.tanX();
            boolean fills = t >= needTanX, bestFills = b >= needTanX;
            if (fills != bestFills ? fills : fills ? t < b : t > b) {
                best = l;
            }
        }
        if (best == null) {
            return null;
        }
        Choice c = new Choice();
        int[] s = size(best);
        c.lens = best;
        c.width = s[0];
        c.height = s[1];
        c.rate = rate(best.rates);
        // the whole width is kept, rows are cut at the top and the bottom
        double scale = (double) s[0] / best.activeW;
        c.fx = c.fy = best.focalPixels() * scale;
        boolean said = best.intrinsics != null && best.focalPixels() == best.intrinsics[0];
        c.cx = s[0] / 2.0 + (said ? (best.intrinsics[2] - best.activeW / 2.0) * scale : 0);
        c.cy = s[1] / 2.0 + (said ? (best.intrinsics[3] - best.activeH / 2.0) * scale : 0);
        return c;
    }

    /** The largest size of the sensor's whole width that is not above MOST; the taller of two as wide. Null: none. */
    static int[] size(Lens l) {
        int[] best = null;
        if (l.activeW <= 0 || l.activeH <= 0) {
            return null;
        }
        for (int[] s : l.sizes) {
            boolean wholeWidth = (long) s[0] * l.activeH * 100 >= (long) s[1] * l.activeW * 98;
            if (!wholeWidth || (long) s[0] * s[1] > MOST) {
                continue;
            }
            if (best == null || s[0] > best[0] || (s[0] == best[0] && s[1] > best[1])) {
                best = s;
            }
        }
        return best;
    }

    /** The range nearest to a steady 30 a second, or null for none. */
    static int[] rate(int[][] rates) {
        int[] best = null;
        for (int[] r : rates) {
            if (best == null || Math.abs(r[1] - RATE) < Math.abs(best[1] - RATE) || (r[1] == best[1] && r[0] > best[0])) {
                best = r;
            }
        }
        return best;
    }
}
