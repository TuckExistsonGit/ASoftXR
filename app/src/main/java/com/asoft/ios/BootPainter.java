package com.asoft.ios;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;

import java.util.List;

/**
 * One picture of the boot screen: the ground, the light along the panel's edges, the ten-part ring, the middle picture,
 * the texts and the round opening (iOS 7's: the screen slides aside). Both boot screens draw with it: the rooted mode's (RootedBootScreen, a process of
 * its own that has no Context) and the rootless one's (BootView). Nothing here needs a Context or the app's resources.
 *
 * <p>One painter per screen, used from one thread: it keeps its paints, so a picture allocates little. It must be made
 * after the system's fonts are loaded, as it takes its typeface at once.
 */
final class BootPainter {
    // ASoftware's own colours, as on its site: violet-blue to blue to cyan.
    static final int BRAND_A = 0xFF7A7CFF;
    static final int BRAND_B = 0xFF4F9DFF;
    static final int BRAND_C = 0xFF38C6F4;

    /** What moves in one picture; see {@link RootedBootMotion}. */
    static final class Motion {
        /** The ring's fill in parts. */
        float ring;
        /** The logo while it arrives. */
        float logoScale;
        float logoAlpha;
        /** 0 = this screen covers the panel, up to 1 = a round opening has grown over all of it. */
        float opening;
        /** How black the ground is (below 1 while the screen comes over what the panel shows). */
        float black;
        /** The return's screen: how much of the panel is still open (1 = all), shrinking to 0. */
        float closing;
        /** How bright the light along the panel's edges is. */
        float edge;
        /** How much of the ring and the texts shows while the screen comes up. */
        float arrive = 1f;
        /** That light's turn, in degrees. */
        float turn;
        /** The panel's corner radius in pixels. */
        float corner;
        /**
         * The small window (picture-in-picture): the ring is as large as the window allows and sits in its middle, and
         * there are no texts.
         */
        boolean small;
        /**
         * The round opening is made by leaving that disc out of everything drawn (a clip), not by clearing it
         * afterwards: for a view that is drawn over a surface, which must show through, without a layer of its own.
         */
        boolean holeByClip;
        /**
         * Where the box stories (watchOS, iOS 16, macOS, visionOS) put the ring, the texts and the opening's start (BootLayout); null for
         * iOS 27, whose numbers are this painter's own.
         */
        BootLayout layout;
    }

    /**
     * The picture in the ring's middle, drawn before the ring so the ring stays on top. {@code side} is the square's
     * side in pixels, {@code share} its opacity (0 to 1).
     */
    interface Scene {
        void draw(Canvas canvas, float centreX, float centreY, float side, float share);

        /** True for a picture with alpha that is drawn over the ring (the box packs); iOS 27's is under it. */
        default boolean overRing() {
            return false;
        }
    }

    /** The scene's square is this many ring radii across. */
    static final float SCENE_SIDE = 2.2f;

    /** The ring's radius for a panel of {@code width} x {@code height}. */
    static float ringRadius(int width, int height, boolean small) {
        if (small) {
            return 0.4f * Math.min(width, height);
        }
        return Math.min(0.4f * width, 112f * RootedBootFrame.unit(width, height));
    }

    /** The ring's radius around a scene: larger, as the picture in it is the screen's subject, and clear of the panel's top. */
    static float sceneRingRadius(int width, int height) {
        return Math.min(0.4f * width, 0.3f * height);
    }

    /** The ring's centre height as a share of the panel's. */
    static float ringCentreShare(boolean small) {
        return small ? 0.5f : 0.36f;
    }

    private final Paint titlePaint = text(true);
    private final Paint linePaint = text(false);
    private final Paint secondsPaint = text(false);
    private final Paint hintPaint = text(false);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint filtered = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF circle = new RectF();
    private final RectF frame = new RectF();
    private final RectF square = new RectF();
    private final RectF holeBox = new RectF();
    private final RectF panelBox = new RectF();
    private final Paint leading = new Paint();
    private final Matrix matrix = new Matrix();
    private final Path holePath = new Path();
    private final float[][] edgeLayers = {{14f, 0.10f}, {8f, 0.18f}, {3f, 0.9f}};
    private final float[] edgeStops = {0f, 0.25f, 0.5f, 0.75f, 1f};
    private final float[] brandStops = {0f, 0.35f, 0.7f, 1f};
    private final int[] brandColours = new int[4];
    private final int[] edgeColours = {BRAND_A, 0x0038C6F4, BRAND_C, 0x007A7CFF, BRAND_A};

    // the folded lines are kept while the text and the width stay the same: they are asked for every picture
    private String foldedText;
    private float foldedWidth;
    private int foldedMax;
    private float foldedSize;
    private List<String> folded;

    BootPainter() {
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        rim.setStyle(Paint.Style.STROKE);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeCap(Paint.Cap.ROUND);
        edgeLine.setStyle(Paint.Style.STROKE);
    }

    private static Paint text(boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    private static Paint textPaint(Paint p, int color, float size) {
        p.setColor(color);
        p.setTextSize(size);
        return p;
    }

    /** The colour with its opacity scaled by {@code share} (0 to 1). */
    static int faded(int color, float share) {
        int alpha = Math.round((color >>> 24) * Math.max(0f, Math.min(1f, share)));
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    /** The brand's colours once round the point, starting at the top; {@code share} scales the opacity. */
    private SweepGradient brandRound(float x, float y, float share) {
        brandColours[0] = faded(BRAND_A, share);
        brandColours[1] = faded(BRAND_B, share);
        brandColours[2] = faded(BRAND_C, share);
        brandColours[3] = faded(BRAND_A, share);
        SweepGradient g = new SweepGradient(x, y, brandColours, brandStops);
        matrix.setRotate(-90f, x, y);
        g.setLocalMatrix(matrix);
        return g;
    }

    /** The paint's own measure, at the size the paint draws with. */
    private static RootedBootFrame.Ruler ruler(final Paint paint) {
        return new RootedBootFrame.Ruler() {
            @Override
            public float width(String text) {
                return paint.measureText(text);
            }
        };
    }

    private List<String> fold(String text, float maxWidth, int maxLines, Paint p) {
        if (folded == null || !text.equals(foldedText) || maxWidth != foldedWidth || maxLines != foldedMax
                || p.getTextSize() != foldedSize) {
            folded = RootedBootFrame.fold(text, maxWidth, maxLines, ruler(p));
            foldedText = text;
            foldedWidth = maxWidth;
            foldedMax = maxLines;
            foldedSize = p.getTextSize();
        }
        return folded;
    }

    /**
     * One picture; what moves in it is in {@code m}. {@code logo} (drawn over the ring, popping in) and {@code scene}
     * (drawn under the ring, no pop) are both optional.
     */
    void paint(Canvas canvas, int width, int height, Bitmap logo, Scene scene, RootedBootFrame.Picture picture,
            Motion m) {
        BootLayout lay = m.layout;
        float u = RootedBootFrame.unit(width, height);
        float middle = lay != null ? lay.anchorX : width / 2f;
        float centreY = lay != null ? lay.anchorY : ringCentreShare(m.small) * height;
        // iOS 7 has no disc: {@code opening} is how far the whole screen has slid out to the right
        boolean slides = lay != null && lay.slide;
        float opening = slides ? 0f : m.opening;
        float radius = lay != null ? lay.anchorR
                : scene != null && !m.small ? sceneRingRadius(width, height) : ringRadius(width, height, m.small);
        float stroke = lay != null ? lay.stroke() : Math.max(2f, 4f * u);
        float far = (float) Math.hypot(Math.max(middle, width - middle), Math.max(centreY, height - centreY));
        float open = slides ? 0f : Math.max(opening, m.closing);
        boolean boxHole = lay != null && lay.hole != null;
        float hole = open * (far + stroke);
        if (boxHole) {
            // the opening is the display's rectangle growing into the whole panel
            panelBox.set(0f, 0f, width, height);
            holeBox.set(lay.hole[0], lay.hole[1], lay.hole[2], lay.hole[3]);
            holeBox.set(holeBox.left + (panelBox.left - holeBox.left) * open, holeBox.top + (panelBox.top - holeBox.top) * open,
                    holeBox.right + (panelBox.right - holeBox.right) * open,
                    holeBox.bottom + (panelBox.bottom - holeBox.bottom) * open);
            hole = lay.holeCorner + (m.corner - lay.holeCorner) * open;
        }
        boolean clipped = m.holeByClip && open > 0f;
        if (clipped) {
            // Everything below leaves the disc alone, so what lies under this view shows in it
            holePath.rewind();
            if (boxHole) {
                holePath.addRoundRect(holeBox, hole, hole, Path.Direction.CW);
            } else {
                holePath.addCircle(middle, centreY, hole, Path.Direction.CW);
            }
            canvas.save();
            canvas.clipOutPath(holePath);
        }
        float slid = slides ? Math.max(0f, Math.min(1f, m.opening)) * (width + 1f) : 0f;
        if (slid > 0f) {
            canvas.save();
            if (m.holeByClip) {
                canvas.clipOutRect(0f, 0f, slid, height);
            }
            canvas.translate(slid, 0f);
        }
        // The whole layer is written, so nothing of the frame before is left where this one is clear. While the
        // screen comes up its ground is not yet black, and what the panel showed before is seen through it.
        canvas.drawColor(faded(Color.BLACK, m.black), PorterDuff.Mode.SRC);
        // While the opening grows, the ring and the texts go and the logo grows a little and goes too.
        float staying = (1f - Math.min(1f, opening * 2f)) * m.arrive;

        if (m.edge > 0f) {
            // The light along the panel's edges: the brand's colours on two opposite sides, turning slowly, as a
            // sharp line with two wide faint ones under it. It follows the panel's own corner radius.
            float inset = 2f * u;
            frame.set(inset, inset, width - inset, height - inset);
            float corner = Math.max(0f, m.corner - inset);
            SweepGradient light = new SweepGradient(width / 2f, height / 2f, edgeColours, edgeStops);
            matrix.setRotate(m.turn, width / 2f, height / 2f);
            light.setLocalMatrix(matrix);
            edgeLine.setShader(light);
            for (float[] layer : edgeLayers) {
                edgeLine.setStrokeWidth(layer[0] * u);
                edgeLine.setAlpha(Math.round(255f * Math.min(1f, m.edge * layer[1])));
                canvas.drawRoundRect(frame, corner, corner, edgeLine);
            }
        }

        float sceneShare = m.logoAlpha * (1f - Math.min(1f, opening * 1.5f));
        // iOS 27's picture is under the ring; the box stories' (alpha, the watch's arm crosses the ring) is over it
        boolean over = scene != null && scene.overRing();
        if (scene != null && sceneShare > 0f && !over) {
            scene.draw(canvas, middle, centreY, SCENE_SIDE * radius, Math.min(1f, sceneShare));
        }

        if (staying > 0f) {
            float filled = picture.emptying ? RootedBootStage.TOP - m.ring : m.ring;
            float own = lay != null ? lay.ringAlpha : 1f;
            float white = lay != null ? lay.white : 0f;
            if (own > 0f) {
                ring(canvas, middle, centreY, radius, stroke, filled, staying * own, white);
            }
        }
        if (scene != null && sceneShare > 0f && over) {
            scene.draw(canvas, middle, centreY, SCENE_SIDE * radius, Math.min(1f, sceneShare));
        }
        // the small ring stands with the texts, over the picture: visionOS's orchard goes on behind both
        if (staying > 0f && lay != null && lay.ring2 && lay.ring2Alpha > 0f) {
            float filled = picture.emptying ? RootedBootStage.TOP - m.ring : m.ring;
            ring(canvas, lay.ring2X, lay.ring2Y, lay.ring2R, lay.stroke2(), filled, staying * lay.ring2Alpha, lay.white);
        }

        float logoShare = m.logoAlpha * (1f - Math.min(1f, opening * 1.5f));
        if (logo != null && logoShare > 0f && m.logoScale > 0f) {
            float side = radius * 150f / 112f * m.logoScale * (1f + 0.3f * opening);
            square.set(middle - side / 2f, centreY - side / 2f, middle + side / 2f, centreY + side / 2f);
            filtered.setAlpha(Math.round(255f * Math.min(1f, logoShare)));
            canvas.drawBitmap(logo, null, square, filtered);
        }

        if (staying > 0f && !m.small && (lay == null || lay.texts)) {
            // The texts keep their places whether there is a logo or not.
            float tu = lay != null ? lay.textUnit : u;
            float k = lay != null ? lay.textK : 1f;
            float textX = lay != null ? lay.textX : middle;
            float white = lay != null ? lay.white : 0f;
            float titleBase = lay != null ? lay.titleBase : centreY + radius + 56f * u;
            canvas.drawText(picture.title, textX, titleBase, textPaint(titlePaint, faded(0xFFFFFFFF, staying), 22f * tu * k));

            float lineStart = lay != null ? lay.lineStart : titleBase + 34f * u;
            float lastBase = lineStart;
            if (!picture.line.isEmpty()) {
                final Paint p = textPaint(linePaint, faded(picture.warn ? 0xFFFFB454 : mix(0xFFB8BCC4, 0xEBFFFFFF, white), staying), 16.5f * tu * k);
                List<String> lines = fold(picture.line, lay != null ? lay.foldWidth : width - 48f * u, 3, p);
                for (int i = 0; i < lines.size(); i++) {
                    lastBase = lineStart + 23f * tu * k * i;
                    canvas.drawText(lines.get(i), textX, lastBase, p);
                }
            }

            if (picture.bar > 0 && picture.seconds > 0) {
                canvas.drawText(picture.seconds + " s", textX, lastBase + 22f * tu * k,
                        textPaint(secondsPaint, faded(mix(0xFF666B73, 0xAEFFFFFF, white), staying), 12f * tu * k));
            }

            if (picture.hint) {
                Paint hint = textPaint(hintPaint, faded(0xFF8A8F98, staying), 14f * tu * k);
                float hintWidth = lay != null ? lay.hintWidth : width - 56f * u;
                List<String> hintLines = RootedBootFrame.fold(RootedBootFrame.HINT, hintWidth, 2, ruler(hint));
                float hintBase = lay != null ? lay.hintBase : height - 56f * u;
                float hintX = lay != null ? lay.hintX : middle;
                for (int i = 0; i < hintLines.size(); i++) {
                    float base = hintBase - 21f * tu * k * (hintLines.size() - 1 - i);
                    canvas.drawText(hintLines.get(i), hintX, base, hint);
                }
            }
        }

        // A round opening, from the ring's middle: it grows over the panel when iOS has drawn (what is under this
        // screen shows in it), and on the return's screen it shrinks from the whole panel to nothing.
        if (clipped) {
            canvas.restore();
        }
        if (slid > 0f) {
            canvas.restore();
            if (!m.holeByClip) {
                canvas.drawRect(0f, 0f, slid, height, clear);
            }
            if (slid < width) {
                // the field's leading edge: a thin line of light and its glow on what comes into view
                leading.setShader(new LinearGradient(slid - 14f * u, 0f, slid, 0f, 0x00FFFFFF, 0x59FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRect(slid - 14f * u, 0f, slid, height, leading);
                leading.setShader(null);
                leading.setColor(0xFFFFFFFF);
                canvas.drawRect(slid - 0.5f * u, 0f, slid + 0.5f * u, height, leading);
            }
        }
        if (open > 0f && boxHole) {
            if (!m.holeByClip) {
                canvas.drawRoundRect(holeBox, hole, hole, clear);
            }
            float rimShare = m.closing > 0f ? 1f - m.closing : 1f - Math.min(1f, opening / 0.6f);
            if (rimShare > 0f && holeBox.width() > 6f * stroke) {
                rim.setStrokeWidth(Math.max(2f, 5f * u));
                rim.setColor(0xFFFFFFFF);
                rim.setShader(brandRound(holeBox.centerX(), holeBox.centerY(), rimShare));
                canvas.drawRoundRect(holeBox, hole, hole, rim);
            }
        } else if (open > 0f) {
            if (!m.holeByClip) {
                canvas.drawCircle(middle, centreY, hole, clear);
            }
            float rimShare = m.closing > 0f ? 1f - m.closing : 1f - Math.min(1f, opening / 0.6f);
            // a rim round a hole still smaller than the ring's stroke would show as a dot in the picture's middle
            if (rimShare > 0f && hole > 3f * stroke) {
                rim.setStrokeWidth(Math.max(2f, 5f * u));
                rim.setColor(0xFFFFFFFF);
                rim.setShader(brandRound(middle, centreY, rimShare));
                canvas.drawCircle(middle, centreY, hole, rim);
            }
        }
    }

    /** Colour {@code a} towards {@code b} by {@code q} (0 to 1), channel by channel. */
    static int mix(int a, int b, float q) {
        float k = Math.max(0f, Math.min(1f, q));
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = (a >>> shift) & 0xFF, y = (b >>> shift) & 0xFF;
            out |= Math.round(x + (y - x) * k) << shift;
        }
        return out;
    }

    /** The ring: ten parts, each a track with the brand's colours over it as far as {@code filled} (in parts); {@code share} is its opacity, {@code white} how far it has turned white. */
    private void ring(Canvas canvas, float x, float y, float radius, float stroke, float filled, float share, float white) {
        circle.set(x - radius, y - radius, x + radius, y + radius);
        track.setStrokeWidth(stroke);
        track.setColor(faded(mix(0xFF2A2A2A, 0x42FFFFFF, white), share));
        lit.set(track);
        lit.setColor(0xFFFFFFFF);
        lit.setShader(brandRound(x, y, share));
        if (white >= 1f) {
            lit.setShader(null);
            lit.setColor(faded(0xFFFFFFFF, share));
        }
        int parts = RootedBootStage.TOP;
        float part = 360f / parts;
        float gap = 3f;
        for (int i = 0; i < parts; i++) {
            float from = -90f + i * part + gap;
            float sweep = part - 2f * gap;
            canvas.drawArc(circle, from, sweep, false, track);
            float done = Math.max(0f, Math.min(1f, filled - i));
            if (done > 0f) {
                canvas.drawArc(circle, from, sweep * done, false, lit);
                if (white > 0f && white < 1f) {
                    // on the way to white: white over the brand's colours
                    Shader brand = lit.getShader();
                    lit.setShader(null);
                    lit.setColor(faded(0xFFFFFFFF, share * white));
                    canvas.drawArc(circle, from, sweep * done, false, lit);
                    lit.setColor(0xFFFFFFFF);
                    lit.setShader(brand);
                }
            }
        }
    }
}
