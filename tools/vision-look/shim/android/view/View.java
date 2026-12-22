package android.view;
import android.content.Context;
import android.graphics.Canvas;
public class View {
    private final Context c; private int w, h;
    public View(Context c) { this.c = c; }
    public Context getContext() { return c; }
    public int getWidth() { return w; }
    public int getHeight() { return h; }
    public void invalidate() {}
    public void setContentDescription(CharSequence s) {}
    public boolean postDelayed(Runnable r, long ms) { return true; }
    public boolean removeCallbacks(Runnable r) { return true; }
    public boolean performHapticFeedback(int k) { return true; }
    public boolean onTouchEvent(MotionEvent e) { return false; }
    protected void onDraw(Canvas canvas) {}
    /** Preview only. */
    public void previewDraw(Canvas canvas, int width, int height) { w = width; h = height; onDraw(canvas); }
}
