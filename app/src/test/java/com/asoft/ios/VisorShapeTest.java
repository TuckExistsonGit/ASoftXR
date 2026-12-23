package com.asoft.ios;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The headset's outline: inside its view, symmetric, the picture in the glass, sane from 40 dp to 600 dp. */
public class VisorShapeTest {
    /** Views as the app makes them: 40 dp to 600 dp wide at the stage's aspect (density 3.75), and two odd ones. */
    private static final float[][] VIEWS = {
            {40 * 3.75f, 20 * 3.75f}, {40, 20}, {1152, 562}, {600 * 3.75f, 600 * 3.75f / DeviceViewAspect.VISION},
            {1000, 1000}, {2000, 200},
    };

    /** DeviceView.VISION_ASPECT, copied: DeviceView is an Android class. */
    private static final class DeviceViewAspect {
        static final float VISION = 2.05f;
    }

    /** The outline as points along its curves. */
    private static float[][] points(VisorShape v) {
        float[] o = v.outline();
        int per = 100;
        float[][] out = new float[6 * per + 1][];
        out[0] = new float[] {o[0], o[1]};
        for (int c = 0, i = 2; c < 6; c++, i += 6) {
            float x0 = o[i - 2], y0 = o[i - 1];
            for (int k = 1; k <= per; k++) {
                float t = (float) k / per, m = 1 - t;
                out[c * per + k] = new float[] {
                        m * m * m * x0 + 3 * m * m * t * o[i] + 3 * m * t * t * o[i + 2] + t * t * t * o[i + 4],
                        m * m * m * y0 + 3 * m * m * t * o[i + 1] + 3 * m * t * t * o[i + 3] + t * t * t * o[i + 5]};
            }
        }
        return out;
    }

    private static boolean inside(float[][] poly, float x, float y) {
        boolean in = false;
        for (int i = 0, j = poly.length - 1; i < poly.length; j = i++) {
            if ((poly[i][1] > y) != (poly[j][1] > y)
                    && x < (poly[j][0] - poly[i][0]) * (y - poly[i][1]) / (poly[j][1] - poly[i][1]) + poly[i][0]) {
                in = !in;
            }
        }
        return in;
    }

    @Test
    public void fitsItsViewWithItsFrameKnobsAndSeal() {
        for (float[] view : VIEWS) {
            VisorShape v = VisorShape.fit(view[0], view[1]);
            assertTrue(v.hw > 0 && v.gh > 0);
            for (float[] p : points(v)) {
                assertTrue(p[0] - v.frame() >= 0 && p[0] + v.frame() <= view[0]);
                assertTrue(p[1] - v.frame() >= 0 && p[1] + VisorShape.SEAL * v.gh <= view[1] + 0.001f);
            }
            assertTrue(v.top - v.frame() - VisorShape.KNOB * v.gh >= -0.001f);
            assertEquals(view[0] / 2, v.cx, 0.001f);
        }
    }

    @Test
    public void fillsItsViewAtTheStagesAspect() {
        for (float w : new float[] {150, 1152, 2250}) {
            VisorShape v = VisorShape.fit(w, w / DeviceViewAspect.VISION);
            float share = (2 * v.hw + 2 * v.frame()) / w;
            assertTrue("share " + share, share > 0.76f && share <= VisorShape.WIDTH_SHARE + 0.001f);
        }
    }

    @Test
    public void isSymmetricAndClosed() {
        for (float[] view : VIEWS) {
            VisorShape v = VisorShape.fit(view[0], view[1]);
            float[] o = v.outline();
            assertEquals(38, o.length);
            assertEquals(o[0], o[36], 0.001f);
            assertEquals(o[1], o[37], 0.001f);
            float[][] p = points(v);
            for (int i = 0; i < p.length; i++) {
                float[] a = p[i], b = p[p.length - 1 - i];
                assertEquals(v.cx, (a[0] + b[0]) / 2, 0.01f);
                assertEquals(a[1], b[1], 0.01f);
            }
        }
    }

    @Test
    public void isWideAtTheBrowAndHasTheNosesCutOut() {
        VisorShape v = VisorShape.fit(1152, 562);
        float[][] p = points(v);
        // the nose: the middle of the bottom is out of the glass, the lobes beside it are in
        assertTrue(!inside(p, v.cx, v.top + 0.93f * v.gh));
        assertTrue(inside(p, v.cx - 0.56f * v.hw, v.top + 0.93f * v.gh));
        assertTrue(inside(p, v.cx + 0.56f * v.hw, v.top + 0.93f * v.gh));
        // a broad brow, not a stadium's round end: near the top the glass is already most of its width
        assertTrue(inside(p, v.cx + 0.64f * v.hw, v.top + 0.10f * v.gh));
        assertTrue(!inside(p, v.cx + 0.97f * v.hw, v.top + 0.10f * v.gh));
    }

    @Test
    public void thePictureFillsTheGlassAndItsMiddleIsSeen() {
        for (float[] view : VIEWS) {
            VisorShape v = VisorShape.fit(view[0], view[1]);
            assertTrue(v.left() >= 0 && v.right() <= view[0] && v.top >= 0 && v.bottom() <= view[1]);
            float[][] p = points(v);
            // the middle 70 % of the picture each way lies in the glass
            for (float x = -0.7f; x <= 0.71f; x += 0.1f) {
                assertTrue(inside(p, v.cx + x * v.hw, v.top + 0.15f * v.gh));
                assertTrue(inside(p, v.cx + x * v.hw, v.top + 0.80f * v.gh));
            }
        }
    }

    @Test
    public void cropsA16to9PictureCentredAndLittle() {
        VisorShape v = VisorShape.fit(1152, 562);
        int[] c = v.crop(300, 169);
        assertEquals(0, c[0]);
        assertEquals(300, c[2]);
        assertEquals(169 - c[3], c[1], 1);
        assertTrue("kept " + (c[3] - c[1]), c[3] - c[1] >= 160);
        // a taller picture loses top and bottom, a wider one its sides
        int[] wide = v.crop(400, 100);
        assertEquals(186, wide[2] - wide[0]);
        assertEquals(100, wide[3]);
    }

    @Test
    public void anInsetRimKeepsItsWidthAtTheNose() {
        VisorShape v = new VisorShape(100, 10, 50, 56, VisorShape.NOSE_SMALL), in = v.inset(4);
        assertEquals(4, (v.top + v.nose * v.gh) - (in.top + in.nose * in.gh), 0.001f);
        assertEquals(4, v.bottom() - in.bottom(), 0.001f);
        assertEquals(4, v.right() - in.right(), 0.001f);
    }

    @Test
    public void theKnobsStandOnTheTopEdge() {
        VisorShape v = VisorShape.fit(1152, 562);
        float[] left = v.onTop(0.36f, -1, 0), right = v.onTop(0.36f, 1, 0);
        assertEquals(v.cx, (left[0] + right[0]) / 2, 0.01f);
        assertEquals(left[1], right[1], 0.01f);
        assertEquals(-left[2], right[2], 0.01f);
        assertTrue(left[2] < 0 && left[0] < v.cx && left[1] > v.top && left[1] < v.top + 0.2f * v.gh);
        assertTrue(v.onTop(0.36f, -1, 10)[1] < left[1]);
    }
}
