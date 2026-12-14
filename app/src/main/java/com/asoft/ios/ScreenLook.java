package com.asoft.ios;

/**
 * Whether a system's last picture is worth drawing on its device, and the number its own wallpaper carries. The rooted mode and a
 * turned-off iOS leave a picture that is missing or one flat colour; drawn as it is, the device shows a brown-grey slab, so the
 * devices draw their own calm wallpaper instead. Pure, so a JVM test can check it.
 */
final class ScreenLook {
    private ScreenLook() {}

    /** A picture whose brightness varies by less than this (standard deviation, 0..255) is flat. A real screen with a clock or icons is far above. */
    static final double FLAT_DEVIATION = 6.0;
    /** A light slab: at least this share of the picture within SLAB_BAND of a median brighter than SLAB_LIGHT, and its colours within SLAB_GREY of each other. */
    static final double SLAB_SHARE = 0.85, SLAB_BAND = 5.0, SLAB_LIGHT = 150.0, SLAB_GREY = 24.0;

    /**
     * @param argb sampled pixels of the picture (a coarse grid is enough); null or empty: no picture
     * @return true when there is no picture, or its brightness is nearly one value
     */
    static boolean unusable(int[] argb) {
        if (argb == null || argb.length < 4) {
            return true;
        }
        double sum = 0, sq = 0;
        for (int p : argb) {
            double l = luma(p);
            sum += l;
            sq += l * l;
        }
        double mean = sum / argb.length;
        double var = Math.max(0, sq / argb.length - mean * mean);
        return Math.sqrt(var) < FLAT_DEVIATION || lightSlab(argb);
    }

    /**
     * A light grey slab with a few marks on it (a status line, a clock): most of the picture is one light, nearly colourless
     * value. It varies enough to pass the flat check but reads as an empty grey screen, so the wallpaper is drawn instead. A
     * dark picture with a bright clock is not this.
     */
    static boolean lightSlab(int[] argb) {
        int n = argb.length;
        double[] l = new double[n];
        for (int i = 0; i < n; i++) {
            l[i] = luma(argb[i]);
        }
        double[] sorted = l.clone();
        java.util.Arrays.sort(sorted);
        double med = sorted[n / 2];
        if (med < SLAB_LIGHT) {
            return false;
        }
        int near = 0;
        double r = 0, g = 0, b = 0;
        for (int i = 0; i < n; i++) {
            if (Math.abs(l[i] - med) <= SLAB_BAND) {
                near++;
                r += (argb[i] >> 16) & 0xff;
                g += (argb[i] >> 8) & 0xff;
                b += argb[i] & 0xff;
            }
        }
        if (near < SLAB_SHARE * n) {
            return false;
        }
        double hi = Math.max(r, Math.max(g, b)) / near, lo = Math.min(r, Math.min(g, b)) / near;
        return hi - lo <= SLAB_GREY;
    }

    private static double luma(int p) {
        return 0.299 * ((p >> 16) & 0xff) + 0.587 * ((p >> 8) & 0xff) + 0.114 * (p & 0xff);
    }

    /** The faint number of a system's wallpaper: "iOS 27" -> "27", "iOS 16" -> "16"; none for a name without one (macOS, watchOS). */
    static String label(String systemName) {
        if (systemName == null) {
            return null;
        }
        int end = systemName.length();
        int i = end;
        while (i > 0 && Character.isDigit(systemName.charAt(i - 1))) {
            i--;
        }
        return i < end && i > 0 && systemName.charAt(i - 1) == ' ' ? systemName.substring(i) : null;
    }

    /** The three colours a system's own wallpaper falls back to; its tint, or this blue and violet into teal when it has none. */
    static final int[] DEFAULT_TINT = {0xff2fb6c4, 0xff4a3fc0, 0xff1a1d6a};

    /**
     * The wallpaper's three stops, top-left to bottom-right, for a system whose device tint is @tint (bright, light to deep): deep
     * and calm, so a missing picture reads as a quiet screen and not a bright slab. The tint's deep end starts, its light end ends.
     */
    static int[] quietStops(int[] tint) {
        int[] t = tint != null && tint.length >= 3 ? tint : DEFAULT_TINT;
        return new int[] {scale(t[2], 0.30f), scale(t[1], 0.62f), scale(t[0], 0.78f)};
    }

    /** @argb with its colour channels times @k (0..1), still opaque. */
    static int scale(int argb, float k) {
        int r = Math.round(((argb >> 16) & 0xff) * k), g = Math.round(((argb >> 8) & 0xff) * k), b = Math.round((argb & 0xff) * k);
        return 0xff000000 | r << 16 | g << 8 | b;
    }
}

