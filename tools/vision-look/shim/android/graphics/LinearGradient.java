package android.graphics;
public class LinearGradient extends Shader {
    private final float x0, y0, x1, y1; private final int[] c; private final float[] at;
    public LinearGradient(float x0, float y0, float x1, float y1, int[] colors, float[] positions, TileMode m) {
        this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; c = colors.clone(); at = stops(positions, colors.length);
    }
    public LinearGradient(float x0, float y0, float x1, float y1, int a, int b, TileMode m) { this(x0, y0, x1, y1, new int[] {a, b}, null, m); }
    @Override java.awt.Paint awt(int alpha) {
        if (x0 == x1 && y0 == y1) return color(c[0], alpha);
        java.awt.Color[] col = new java.awt.Color[c.length];
        for (int i = 0; i < c.length; i++) col[i] = color(c[i], alpha);
        return new java.awt.LinearGradientPaint(x0, y0, x1, y1, at, col);
    }
}
