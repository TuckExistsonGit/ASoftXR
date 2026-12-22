package android.graphics;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** A stand-in for Android's Canvas on Java2D, only what the drawings use: for previews on the PC. */
public class Canvas {
    private static final class Saved {
        final Graphics2D under; final BufferedImage layer; final int alpha;
        Saved(Graphics2D u, BufferedImage l, int a) { under = u; layer = l; alpha = a; }
    }
    private final int w, h;
    private Graphics2D g;
    private final List<Saved> stack = new ArrayList<>();

    public Canvas(BufferedImage img) {
        w = img.getWidth(); h = img.getHeight();
        g = setup(img.createGraphics());
    }
    private static Graphics2D setup(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        return g;
    }
    public int save() {
        stack.add(new Saved(g, null, 255));
        g = (Graphics2D) g.create();
        return stack.size() - 1;
    }
    public int saveLayerAlpha(float l, float t, float r, float b, int alpha) {
        BufferedImage layer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        stack.add(new Saved(g, layer, alpha));
        Graphics2D n = setup(layer.createGraphics());
        n.setTransform(g.getTransform());
        g = n;
        return stack.size() - 1;
    }
    public void restore() {
        Saved s = stack.remove(stack.size() - 1);
        g.dispose();
        g = s.under;
        if (s.layer != null) {
            Graphics2D o = (Graphics2D) g.create();
            o.setTransform(new java.awt.geom.AffineTransform());
            o.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, s.alpha / 255f));
            o.drawImage(s.layer, 0, 0, null);
            o.dispose();
        }
    }
    public void restoreToCount(int n) { while (stack.size() > n) restore(); }
    public void translate(float x, float y) { g.translate(x, y); }
    public void rotate(float deg) { g.rotate(Math.toRadians(deg)); }
    public void rotate(float deg, float px, float py) { g.rotate(Math.toRadians(deg), px, py); }
    public void clipPath(Path p) { g.clip(p.g); }
    public void clipRect(float l, float t, float r, float b) { g.clip(new java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t)); }

    private void paint(java.awt.Shape s, Paint p) {
        g.setPaint(p.shader != null ? p.shader.awt(p.color >>> 24) : Shader.color(p.color, 255));
        if (p.style != Paint.Style.STROKE) g.fill(s);
        if (p.style != Paint.Style.FILL) {
            g.setStroke(new BasicStroke(p.width == 0 ? 1 : p.width,
                    p.cap == Paint.Cap.ROUND ? BasicStroke.CAP_ROUND : p.cap == Paint.Cap.SQUARE ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT,
                    p.join == Paint.Join.ROUND ? BasicStroke.JOIN_ROUND : BasicStroke.JOIN_MITER));
            g.draw(s);
        }
    }
    public void drawPath(Path path, Paint p) { paint(path.g, p); }
    public void drawRect(RectF r, Paint p) { drawRect(r.left, r.top, r.right, r.bottom, p); }
    public void drawRect(float l, float t, float r, float b, Paint p) { paint(new java.awt.geom.Rectangle2D.Float(l, t, r - l, b - t), p); }
    public void drawRoundRect(RectF r, float rx, float ry, Paint p) { drawRoundRect(r.left, r.top, r.right, r.bottom, rx, ry, p); }
    public void drawRoundRect(float l, float t, float r, float b, float rx, float ry, Paint p) {
        float aw = Math.min(2 * rx, r - l), ah = Math.min(2 * ry, b - t);
        paint(new RoundRectangle2D.Float(l, t, r - l, b - t, aw, ah), p);
    }
    public void drawCircle(float x, float y, float r, Paint p) { paint(new Ellipse2D.Float(x - r, y - r, 2 * r, 2 * r), p); }
    public void drawLine(float x0, float y0, float x1, float y1, Paint p) {
        Paint.Style keep = p.style; p.style = Paint.Style.STROKE;
        paint(new java.awt.geom.Line2D.Float(x0, y0, x1, y1), p);
        p.style = keep;
    }
    public void drawArc(RectF r, float start, float sweep, boolean center, Paint p) {
        paint(new java.awt.geom.Arc2D.Float(r.left, r.top, r.width(), r.height(), -start, -sweep, java.awt.geom.Arc2D.OPEN), p);
    }
    public void drawBitmap(Bitmap b, Rect s, RectF d, Paint p) {
        Graphics2D o = (Graphics2D) g.create();
        o.clip(new java.awt.geom.Rectangle2D.Float(d.left, d.top, d.width(), d.height()));
        o.translate(d.left, d.top);
        o.scale(d.width() / (s.right - s.left), d.height() / (s.bottom - s.top));
        o.translate(-s.left, -s.top);
        o.drawImage(b.img, 0, 0, null);
        o.dispose();
    }
    public void drawText(String t, float x, float y, Paint p) {
        g.setPaint(Shader.color(p.color, 255));
        g.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, Math.round(p.textSize)));
        int tw = g.getFontMetrics().stringWidth(t);
        g.drawString(t, p.align == Paint.Align.CENTER ? x - tw / 2f : x, y);
    }
}
