package android.graphics;
import java.awt.MultipleGradientPaint.*;
public class RadialGradient extends Shader {
    private final float x, y, r; private final int[] c; private final float[] at;
    public RadialGradient(float x, float y, float radius, int[] colors, float[] positions, TileMode m) {
        this.x = x; this.y = y; r = radius; c = colors.clone(); at = stops(positions, colors.length);
    }
    @Override java.awt.Paint awt(int alpha) {
        java.awt.Color[] col = new java.awt.Color[c.length];
        for (int i = 0; i < c.length; i++) col[i] = color(c[i], alpha);
        java.awt.geom.AffineTransform t = local == null ? new java.awt.geom.AffineTransform() : new java.awt.geom.AffineTransform(local.t);
        return new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Float(x, y), r, new java.awt.geom.Point2D.Float(x, y), at, col,
                CycleMethod.NO_CYCLE, ColorSpaceType.SRGB, t);
    }
}
