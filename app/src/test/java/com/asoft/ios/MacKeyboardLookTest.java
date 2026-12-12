package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/** The settings page's keyboard looks: the keys' places (the engine's layout) and the three palettes. */
public class MacKeyboardLookTest {
    @Test
    public void theLayoutIsTheEngines() {
        List<float[]> keys = MacKeyboardLook.keys(MacKeyboardLook.PANEL_W, MacKeyboardLook.PANEL_H);
        // asoft_osk.c with the trackpad's keys: 15 + 14 + 14 + 13 + 12 + 6 + 4 arrows (test_asoft_osk.c checks the same 78)
        assertEquals(78, keys.size());
        for (int i = 0; i < keys.size(); i++) {
            float[] a = keys.get(i);
            assertTrue("key " + i + " inside the panel", a[0] >= 0 && a[1] >= 0 && a[0] + a[2] <= MacKeyboardLook.PANEL_W + 0.5f
                    && a[1] + a[3] <= MacKeyboardLook.PANEL_H + 0.5f && a[2] > 0 && a[3] > 0);
            for (int j = i + 1; j < keys.size(); j++) {
                float[] b = keys.get(j);
                boolean apart = a[0] + a[2] <= b[0] + 0.01f || b[0] + b[2] <= a[0] + 0.01f || a[1] + a[3] <= b[1] + 0.01f
                        || b[1] + b[3] <= a[1] + 0.01f;
                assertTrue("keys " + i + " and " + j + " overlap", apart);
            }
        }
    }

    @Test
    public void everyRowEndsWhereTheOthersDo() {
        List<float[]> keys = MacKeyboardLook.keys(MacKeyboardLook.PANEL_W, MacKeyboardLook.PANEL_H);
        // the rows hold 15, 14, 14, 13 and 12 keys; the last key of each ends at the same place (the top row has its own unit)
        float[] first = keys.get(14);
        float right = first[0] + first[2];
        int at = 15;
        for (int count : new int[] {14, 14, 13, 12}) {
            float[] last = keys.get(at + count - 1);
            assertEquals("row ending at key " + (at + count - 1), right, last[0] + last[2], 2f);
            at += count;
        }
        // the bottom row's six keys and the arrows' four follow; the right arrow ends there too
        assertEquals(at + 10, keys.size());
        float[] arrow = keys.get(keys.size() - 1);
        assertEquals(right, arrow[0] + arrow[2], 2f);
    }

    @Test
    public void thePalettes() {
        for (char look : new char[] {MacKeyboardLook.SILVER, MacKeyboardLook.BLACK, MacKeyboardLook.GLASS}) {
            assertEquals(look, MacKeyboardLook.valid(look));
            assertNotEquals(MacKeyboardLook.key(look), MacKeyboardLook.ink(look));
        }
        // glass is the one that lets the screen through, and the default
        assertTrue((MacKeyboardLook.panel(MacKeyboardLook.GLASS) >>> 24) < 0xff);
        assertEquals(0xff, MacKeyboardLook.panel(MacKeyboardLook.SILVER) >>> 24);
        assertEquals(0xff, MacKeyboardLook.panel(MacKeyboardLook.BLACK) >>> 24);
        assertEquals(MacKeyboardLook.GLASS, MacKeyboardLook.valid('x'));
        assertEquals(MacKeyboardLook.GLASS, MacKeyboardLook.valid('\0'));
        assertEquals("Silver", MacKeyboardLook.name('a'));
        assertEquals("Black", MacKeyboardLook.name('b'));
        assertEquals("Glass", MacKeyboardLook.name('c'));
        assertEquals("Glass", MacKeyboardLook.name('?'));
        assertNotEquals(MacKeyboardLook.panel('a'), MacKeyboardLook.panel('b'));
        assertNotEquals(MacKeyboardLook.panel('b'), MacKeyboardLook.panel('c'));
    }

    /**
     * Writes the three looks as SVG files (app/build/mac-keyboard-looks) for looking at them off the phone: the same geometry and
     * colours as MacKeyboardPreview draws, with the page's own sizes (91 x 64 dp, at 4x). A drawing of the code's numbers, not a screenshot.
     */
    @Test
    public void theLooksCanBeDrawnForReview() throws IOException {
        File dir = new File("build/mac-keyboard-looks");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        for (char look : new char[] {MacKeyboardLook.SILVER, MacKeyboardLook.BLACK, MacKeyboardLook.GLASS}) {
            File f = new File(dir, MacKeyboardLook.name(look).toLowerCase(Locale.ROOT) + ".svg");
            Files.write(f.toPath(), svg(look, 364, 256).getBytes(StandardCharsets.UTF_8));
            assertTrue(f.length() > 1000);
        }
    }

    private static String c(int argb) {
        return String.format(Locale.ROOT, "fill=\"#%06x\" fill-opacity=\"%.3f\"", argb & 0xffffff, (argb >>> 24) / 255f);
    }

    static String svg(char look, float w, float h) {
        StringBuilder s = new StringBuilder();
        s.append(String.format(Locale.ROOT, "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%.0f\" height=\"%.0f\" viewBox=\"0 0 %.0f %.0f\">\n", w, h, w, h));
        float corner = h * 0.12f;
        s.append("<defs><linearGradient id=\"d\" gradientUnits=\"userSpaceOnUse\" x1=\"0\" y1=\"0\" x2=\"").append((int) w).append("\" y2=\"")
                .append((int) h).append("\"><stop offset=\"0\" stop-color=\"#35507f\"/><stop offset=\"0.5\" stop-color=\"#7d6c9a\"/>")
                .append("<stop offset=\"1\" stop-color=\"#c98a67\"/></linearGradient><clipPath id=\"r\"><rect width=\"").append((int) w)
                .append("\" height=\"").append((int) h).append("\" rx=\"").append(corner).append("\"/></clipPath></defs>\n");
        s.append("<g clip-path=\"url(#r)\"><rect width=\"").append((int) w).append("\" height=\"").append((int) h).append("\" fill=\"url(#d)\"/>\n");
        float scale = w / MacKeyboardLook.PANEL_W, panelH = h * 0.64f, sy = panelH / MacKeyboardLook.PANEL_H, top = h - panelH;
        s.append(String.format(Locale.ROOT, "<rect x=\"0\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" %s/>\n", top, w, panelH, c(MacKeyboardLook.panel(look))));
        float edge = Math.max(1f, 0.75f * 4);
        s.append(String.format(Locale.ROOT, "<rect x=\"0\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" %s/>\n", top, w, edge, c(MacKeyboardLook.edge(look))));
        float radius = 16 * scale, drop = 4 * sy;
        for (float[] k : MacKeyboardLook.keys(MacKeyboardLook.PANEL_W, MacKeyboardLook.PANEL_H)) {
            float x = k[0] * scale, y = top + k[1] * sy, kw = k[2] * scale, kh = k[3] * sy;
            s.append(String.format(Locale.ROOT, "<rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" rx=\"%.2f\" %s/>\n", x, y + drop, kw, kh - drop, radius,
                    c(MacKeyboardLook.shadow(look))));
            s.append(String.format(Locale.ROOT, "<rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" rx=\"%.2f\" %s/>\n", x, y, kw, kh - drop, radius,
                    c(MacKeyboardLook.key(look))));
            if (k[4] != MacKeyboardLook.BLANK) {
                float lw = k[4] == MacKeyboardLook.LETTER ? kh * 0.34f : Math.min(kw * 0.45f, kh * 0.6f), lh = Math.max(edge, kh * 0.17f);
                s.append(String.format(Locale.ROOT, "<rect x=\"%.2f\" y=\"%.2f\" width=\"%.2f\" height=\"%.2f\" rx=\"%.2f\" %s/>\n", x + kw / 2 - lw / 2,
                        y + (kh - drop) / 2 - lh / 2, lw, lh, lh / 2, c(MacKeyboardLook.ink(look))));
            }
        }
        s.append("</g></svg>\n");
        return s.toString();
    }
}
