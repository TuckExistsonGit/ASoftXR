package com.asoft.ios;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * One short line per page across the top of a paged screen (what's new, the first run), in the ring's colours: full for the
 * pages behind, filling for this one.
 */
final class StorySegments extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int page, pages = 1;
    private float part;

    StorySegments(Context c) {
        super(c);
    }

    /** @page of @pages is showing and its own line is @part full (0..1); the pages behind it are full. */
    void set(int page, float part, int pages) {
        this.page = page;
        this.part = part;
        this.pages = pages;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = Ui.dp(getContext(), 1), gap = 5 * d, h = Math.max(2, 2 * d), y = (getHeight() - h) / 2f;
        float w = (getWidth() - gap * (pages - 1)) / pages;
        for (int i = 0; i < pages; i++) {
            float x = i * (w + gap);
            p.setShader(null);
            p.setColor(Ui.LINE);
            c.drawRoundRect(x, y, x + w, y + h, h / 2, h / 2, p);
            float f = i < page ? 1f : i == page ? Math.max(0f, Math.min(1f, part)) : 0f;
            if (f > 0f) {
                p.setShader(new LinearGradient(0, 0, getWidth(), 0, Ui.RING_A, Ui.RING_B, Shader.TileMode.CLAMP));
                c.drawRoundRect(x, y, x + w * f, y + h, h / 2, h / 2, p);
            }
        }
    }
}
