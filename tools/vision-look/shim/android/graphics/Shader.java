package android.graphics;
public class Shader {
    public enum TileMode { CLAMP }
    Matrix local;
    public void setLocalMatrix(Matrix m) { local = m; }
    java.awt.Paint awt(int alpha) { return null; }
    static java.awt.Color color(int c, int alpha) {
        return new java.awt.Color((c >> 16) & 255, (c >> 8) & 255, c & 255, (c >>> 24) * alpha / 255);
    }
    static float[] stops(float[] at, int n) {
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = at == null ? (float) i / (n - 1) : at[i];
        for (int i = 1; i < n; i++) if (out[i] <= out[i - 1]) out[i] = out[i - 1] + 1e-5f;
        return out;
    }
}
