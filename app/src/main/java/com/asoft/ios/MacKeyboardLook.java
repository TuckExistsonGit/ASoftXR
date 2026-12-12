package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * The three looks of macOS's keyboard on the screen (the engine's asoft-osk-style: 'a' silver, 'b' black, 'c' glass) as the settings
 * page draws them small, and the keys' places: the engine's layout (runtime/xnuhost/src/asoft_osk.c) in a panel of 3120 x 835 units,
 * so a thumbnail is the real keyboard's shape. The colours are the display helper's (AsoftKeyboard.colours); a change to one of them
 * is a change to the other.
 */
final class MacKeyboardLook {
    static final char SILVER = 'a', BLACK = 'b', GLASS = 'c';
    /** The panel the keys are placed in, in the units of the engine's frame (3120 x 1440 is the S25 Ultra's macOS frame). */
    static final float PANEL_W = 3120, PANEL_H = 835;
    /** Key kinds in {@link #keys}'s fifth number: a key with a letter, a key with a word or a sign, and the space bar (nothing). */
    static final int LETTER = 1, MARK = 2, BLANK = 0;

    private MacKeyboardLook() {
    }

    static char valid(char look) {
        return look == SILVER || look == BLACK ? look : GLASS;
    }

    static String name(char look) {
        return valid(look) == SILVER ? "Silver" : valid(look) == BLACK ? "Black" : "Glass";
    }

    /** ARGB: the panel, its top edge, a key, a key's shadow, a key's legend. */
    static int panel(char look) {
        return valid(look) == SILVER ? 0xffd0d3d8 : valid(look) == BLACK ? 0xff1d1d1f : 0xb4181a20;
    }

    static int edge(char look) {
        return valid(look) == SILVER ? 0xffaaadb3 : valid(look) == BLACK ? 0xff3a3a3d : 0x3cffffff;
    }

    static int key(char look) {
        return valid(look) == SILVER ? 0xfffcfcfd : valid(look) == BLACK ? 0xff303033 : 0x2affffff;
    }

    static int shadow(char look) {
        return valid(look) == SILVER ? 0xff92959c : valid(look) == BLACK ? 0xff080809 : 0x3c000000;
    }

    static int ink(char look) {
        return valid(look) == SILVER ? 0xff262628 : valid(look) == BLACK ? 0xfff2f2f5 : 0xfaffffff;
    }

    private static final class Row {
        final double high;
        final double[] units;
        final int[] kind;

        Row(double high, double[] units, int[] kind) {
            this.high = high;
            this.units = units;
            this.kind = kind;
        }
    }

    private static double[] ones(int n, double first, double last) {
        double[] u = new double[n];
        java.util.Arrays.fill(u, 1.0);
        if (first > 0) {
            u[0] = first;
        }
        if (last > 0) {
            u[n - 1] = last;
        }
        return u;
    }

    private static int[] kinds(int n, int from, int to) {
        int[] k = new int[n];
        java.util.Arrays.fill(k, MARK);
        for (int i = from; i < to; i++) {
            k[i] = LETTER;
        }
        return k;
    }

    /**
     * The keys of a panel w x h, as {x, y, w, h, kind}: the top row (esc, F1..F10, and the keyboard's move, speed, mode and hide
     * keys), the four rows of the Mac layout, and the bottom row with the arrows as an inverted T. The same numbers as the engine's.
     */
    static List<float[]> keys(float w, float h) {
        final double gap = Math.round(w * 0.0045), pad = Math.round(w * 0.008);
        final double unit = (w - 2 * pad + gap) / 14.5;
        final double row = (h - 2 * pad - 5 * gap) / (0.62 + 4 + 1.15);
        final Row[] rows = {
            new Row(0.62 * row, ones(15, 1.5, 0), kinds(15, 0, 0)),
            new Row(row, ones(14, 0, 1.5), kinds(14, 1, 11)),
            new Row(row, ones(14, 1.5, 0), kinds(14, 1, 11)),
            new Row(row, new double[] {1.75, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1.75}, kinds(13, 1, 10)),
            new Row(row, new double[] {2.25, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 2.25}, kinds(12, 1, 8)),
            new Row(1.15 * row, new double[] {1.25, 1.25, 1.5, 5, 1.5, 1}, new int[] {MARK, MARK, MARK, BLANK, MARK, MARK}),
        };
        List<float[]> keys = new ArrayList<>();
        double y = pad;
        for (int r = 0; r < rows.length; r++) {
            // the top row is as wide as the others whatever it holds: its own unit
            double u = unit;
            if (r == 0) {
                double sum = 0;
                for (double v : rows[0].units) {
                    sum += v;
                }
                u = (w - 2 * pad + gap) / sum;
            }
            double x = pad;
            for (int i = 0; i < rows[r].units.length; i++) {
                keys.add(new float[] {(float) x, (float) y, (float) (rows[r].units[i] * u - gap), (float) rows[r].high, rows[r].kind[i]});
                x += rows[r].units[i] * u;
            }
            if (r < rows.length - 1) {
                y += rows[r].high + gap;
            } else {
                // the arrows: halves of the bottom row, left, up, down, right
                double half = (rows[r].high - gap / 2) / 2, low = y + half + gap / 2;
                keys.add(new float[] {(float) x, (float) low, (float) (unit - gap), (float) half, MARK});
                keys.add(new float[] {(float) (x + unit), (float) y, (float) (unit - gap), (float) half, MARK});
                keys.add(new float[] {(float) (x + unit), (float) low, (float) (unit - gap), (float) half, MARK});
                keys.add(new float[] {(float) (x + 2 * unit), (float) low, (float) (unit - gap), (float) half, MARK});
            }
        }
        return keys;
    }
}
