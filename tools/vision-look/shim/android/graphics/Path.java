package android.graphics;
public class Path {
    public enum Direction { CW, CCW }
    final java.awt.geom.Path2D.Float g = new java.awt.geom.Path2D.Float(java.awt.geom.Path2D.WIND_NON_ZERO);
    public void reset() { g.reset(); }
    public void moveTo(float x, float y) { g.moveTo(x, y); }
    public void lineTo(float x, float y) { g.lineTo(x, y); }
    public void quadTo(float a, float b, float c, float d) { g.quadTo(a, b, c, d); }
    public void cubicTo(float a, float b, float c, float d, float e, float f) { g.curveTo(a, b, c, d, e, f); }
    public void close() { g.closePath(); }
    public void addRoundRect(RectF r, float rx, float ry, Direction d) {
        g.append(new java.awt.geom.RoundRectangle2D.Float(r.left, r.top, r.width(), r.height(), 2 * rx, 2 * ry), false);
    }
}
