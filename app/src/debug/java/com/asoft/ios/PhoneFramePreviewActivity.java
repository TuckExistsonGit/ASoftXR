package com.asoft.ios;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/**
 * Debug builds only: the frame around iOS 7's running screen with a test picture in it, without any engine.
 * adb -s emulator-5554 shell am start -n com.asoft.ios.ios7/com.asoft.ios.PhoneFramePreviewActivity [--ei finish 0..2]
 * The picture is a grid with a border one pixel wide, so that a picture that is moved or cut shows. Home presses are logged.
 */
public class PhoneFramePreviewActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        HostedPhoneFrame frame = new HostedPhoneFrame(this, down -> Log.i("phoneframe", "home " + (down ? "down" : "up")));
        frame.addView(new View(this) {
            @Override
            protected void onDraw(Canvas c) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                float w = getWidth(), h = getHeight();
                c.drawColor(0xff20406a);
                p.setColor(0x55ffffff);
                for (float x = 0; x <= w; x += w / 8) {
                    c.drawRect(x, 0, x + 2, h, p);
                }
                for (float y = 0; y <= h; y += w / 8) {
                    c.drawRect(0, y, w, y + 2, p);
                }
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(6);
                p.setColor(0xffffd040);
                c.drawRect(3, 3, w - 3, h - 3, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xffffffff);
                p.setTextSize(w / 16);
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText("640 x 1136 test picture", w / 2, h / 2, p);
                c.drawText((int) w + " x " + (int) h, w / 2, h / 2 + w / 12, p);
                c.drawText("top", w / 2, w / 10, p);
                c.drawText("bottom", w / 2, h - w / 20, p);
            }
        }, new ViewGroup.LayoutParams(-1, -1));
        frame.setFinish(getIntent().getIntExtra("finish", Phone5s.SPACE_GREY));
        setContentView(frame);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(lp);
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
        }
    }
}
