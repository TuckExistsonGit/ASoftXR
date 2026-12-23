package android.graphics;
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1, FILTER_BITMAP_FLAG = 2;
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }
    public enum Align { LEFT, CENTER, RIGHT }
    Style style = Style.FILL; Cap cap = Cap.BUTT; Join join = Join.MITER; Align align = Align.LEFT;
    int color = 0xff000000; float width = 0, textSize = 12; Shader shader;
    public Paint() {}
    public Paint(int flags) {}
    public void setStyle(Style s) { style = s; }
    public void setStrokeCap(Cap c) { cap = c; }
    public void setStrokeJoin(Join j) { join = j; }
    public void setStrokeWidth(float w) { width = w; }
    public void setColor(int c) { color = c; }
    public void setAlpha(int a) { color = (color & 0xffffff) | (a << 24); }
    public Shader setShader(Shader s) { shader = s; return s; }
    public void setTextAlign(Align a) { align = a; }
    public void setTextSize(float s) { textSize = s; }
    public Typeface setTypeface(Typeface t) { return t; }
}
