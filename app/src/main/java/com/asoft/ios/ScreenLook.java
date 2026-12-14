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
        return Math.sqrt(var) < FLAT_DEVIATION;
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
}
