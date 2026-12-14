package com.asoft.ios;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;

/**
 * The Mac keys above Android's keyboard, drawn as a Mac keyboard's (the rooted keyboard's black one): esc, tab, Spotlight
 * (Command + Space), the four modifiers, the arrows in their inverted T, and the key that hides the keyboard.
 *
 * <pre>
 *   esc    tab    (search)                       ▲     (hide)
 *   shift  control  option  command          ◀   ▼    ▶
 * </pre>
 */
final class HostedKeyRow extends View {
    private static final int SEARCH = -1, HIDE = -2;
    /** The two rows' widths in units; the arrows' column is the same in both. */
    private static final float UNITS = 8.5f;

    private static final class Key {
        final int code, row;
        final float at, width;
        final String label, symbol;
        final RectF box = new RectF();

        Key(int code, int row, float at, float width, String label, String symbol) {
            this.code = code;
            this.row = row;
            this.at = at;
            this.width = width;
            this.label = label;
            this.symbol = symbol;
        }
    }

    private final Key[] keys = {
        new Key(HostedMacKeys.ESC, 0, 0f, 1.3f, "esc", null),
        new Key(HostedMacKeys.TAB, 0, 1.3f, 1.3f, "tab", null),
        new Key(SEARCH, 0, 2.6f, 1.3f, null, null),
        new Key(HostedMacKeys.UP, 0, 6.5f, 1f, null, "▲"),
        new Key(HIDE, 0, 7.5f, 1f, null, null),
        new Key(HostedMacKeys.SHIFT, 1, 0f, 1.3f, "shift", "⇧"),
        new Key(HostedMacKeys.CONTROL, 1, 1.3f, 1.3f, "control", "⌃"),
        new Key(HostedMacKeys.OPTION, 1, 2.6f, 1.3f, "option", "⌥"),
        new Key(HostedMacKeys.COMMAND, 1, 3.9f, 1.6f, "command", "⌘"),
        new Key(HostedMacKeys.LEFT, 1, 5.5f, 1f, null, "◀"),
        new Key(HostedMacKeys.DOWN, 1, 6.5f, 1f, null, "▼"),
        new Key(HostedMacKeys.RIGHT, 1, 7.5f, 1f, null, "▶"),
    };

    private final HostedMacKeys macKeys;
    private final Runnable hide;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    /** The key each finger (pointer id) is on. */
    private final SparseArray<Key> down = new SparseArray<>();
    private final float dp;

    HostedKeyRow(Context context, HostedMacKeys macKeys, Runnable hide) {
        super(context);
        this.macKeys = macKeys;
        this.hide = hide;
        dp = getResources().getDisplayMetrics().density;
        macKeys.onChange(this::invalidate);
        setFocusable(false);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        setMeasuredDimension(Math.round(Math.min(MeasureSpec.getSize(widthSpec), widthDp(wide) * dp)), Math.round(heightDp(wide) * dp));
    }

    /** The row's height in dp: two rows of keys, lower in landscape where Android's keyboard leaves little of the picture. */
    static float heightDp(boolean landscape) {
        return landscape ? 2 * 34 + 8 : 2 * 46 + 8;
    }

    /** The row's widest size in dp: a landscape window is wider than the Mac keys need (no cap upright, where the phone is narrow). */
    static float widthDp(boolean landscape) {
        return landscape ? 520 : Float.MAX_VALUE / 4096;
    }

    // the window turned (the activity keeps its guest through it): measured again for the new shape
    @Override
    protected void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        requestLayout();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float edge = 4 * dp, gap = 2.5f * dp, unit = (w - 2 * edge) / UNITS, row = (h - 2 * edge) / 2;
        for (Key k : keys) {
            k.box.set(edge + k.at * unit + gap, edge + k.row * row + gap,
                    edge + (k.at + k.width) * unit - gap, edge + (k.row + 1) * row - gap);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xff1d1d1f);
        for (Key k : keys) {
            boolean pressed = down.indexOfValue(k) >= 0, modifier = HostedMacKeys.isModifier(k.code);
            int state = modifier ? macKeys.state(k.code) : HostedMacKeys.OFF;
            float radius = 6 * dp, drop = pressed ? 0 : 1.5f * dp;
            RectF b = k.box;
            fill(0xff080809);
            canvas.drawRoundRect(b.left, b.top + 1.5f * dp, b.right, b.bottom, radius, radius, paint);
            fill(pressed ? 0xff5c5c61 : state == HostedMacKeys.LOCKED ? 0xff78787e : 0xff303033);
            float top = b.top + 1.5f * dp - drop, bottom = b.bottom - drop, cx = b.centerX(), cy = (top + bottom) / 2;
            canvas.drawRoundRect(b.left, top, b.right, bottom, radius, radius, paint);
            fill(0xfff2f2f5);
            if (k.code == SEARCH) {
                stroke(1.6f * dp);
                canvas.drawCircle(cx - 2 * dp, cy - 2 * dp, 6 * dp, paint);
                canvas.drawLine(cx + 2.5f * dp, cy + 2.5f * dp, cx + 8 * dp, cy + 8 * dp, paint);
            } else if (k.code == HIDE) {
                hideIcon(canvas, cx, cy);
            } else if (modifier) {
                paint.setTextAlign(Paint.Align.RIGHT);
                paint.setTextSize(14 * dp);
                canvas.drawText(k.symbol, b.right - 6 * dp, top + 16 * dp, paint);
                paint.setTextAlign(Paint.Align.LEFT);
                paint.setTextSize(11 * dp);
                canvas.drawText(k.label, b.left + 6 * dp, bottom - 7 * dp, paint);
                if (state != HostedMacKeys.OFF) {
                    fill(0xff30d158);
                    if (state == HostedMacKeys.LATCHED) {
                        stroke(1.5f * dp);
                    }
                    canvas.drawCircle(b.left + 9 * dp, top + 9 * dp, 3 * dp, paint);
                }
            } else {
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize((k.label != null ? 13 : 12) * dp);
                canvas.drawText(k.label != null ? k.label : k.symbol, cx, cy + 4.5f * dp, paint);
            }
        }
    }

    private void fill(int colour) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
    }

    private void stroke(float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(width);
    }

    /** A keyboard with a chevron under it. */
    private void hideIcon(Canvas canvas, float cx, float cy) {
        stroke(1.5f * dp);
        canvas.drawRoundRect(cx - 11 * dp, cy - 10 * dp, cx + 11 * dp, cy + 3 * dp, 2.5f * dp, 2.5f * dp, paint);
        path.rewind();
        path.moveTo(cx - 4 * dp, cy + 7 * dp);
        path.lineTo(cx, cy + 11 * dp);
        path.lineTo(cx + 4 * dp, cy + 7 * dp);
        canvas.drawPath(path, paint);
        fill(0xfff2f2f5);
        for (int i = -2; i <= 2; i++) {
            canvas.drawCircle(cx + i * 4 * dp, cy - 6 * dp, dp, paint);
        }
        canvas.drawRoundRect(cx - 5 * dp, cy - 2 * dp, cx + 5 * dp, cy - 0.5f * dp, dp, dp, paint);
    }

    private Key at(float x, float y) {
        for (Key k : keys) {
            if (k.box.contains(x, y)) {
                return k;
            }
        }
        return null;
    }

    private void pressed(Key k) {
        if (HostedMacKeys.isModifier(k.code)) {
            macKeys.modifier(k.code, SystemClock.uptimeMillis());
        } else if (k.code > 0) {
            macKeys.press(k.code);
        }
    }

    private void lifted(Key k, boolean inside) {
        if (k.code > 0) {
            if (!HostedMacKeys.isModifier(k.code)) {
                macKeys.release(k.code);
            }
        } else if (inside && k.code == SEARCH) {
            macKeys.spotlight();
        } else if (inside && k.code == HIDE) {
            hide.run();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int index = e.getActionIndex(), id = e.getPointerId(index);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                Key k = at(e.getX(index), e.getY(index));
                if (k != null && down.indexOfValue(k) < 0) {
                    down.put(id, k);
                    pressed(k);
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                Key k = down.get(id);
                if (k != null) {
                    down.remove(id);
                    lifted(k, k.box.contains(e.getX(index), e.getY(index)));
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                cancel();
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    /** No finger counts any more: the keys held are released. */
    void cancel() {
        for (int i = down.size() - 1; i >= 0; i--) {
            Key k = down.valueAt(i);
            down.removeAt(i);
            lifted(k, false);
        }
        invalidate();
    }
}
