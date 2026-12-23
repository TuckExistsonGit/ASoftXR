package com.asoft.ios;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Debug builds only (it lives in src/debug, so a release build does not carry it): the home page with five made-up systems, to
 * look at the stage, the swipe and the strip without any engine. Start it with
 * adb -s emulator-5554 shell am start -n com.asoft.ios.dev/com.asoft.ios.HomePreviewActivity [--ei sel 0..4] [--ei n 1..5]
 * [--ez nopic true] [--ez noset7 true]. The five: iOS 27 ready with a picture (with nopic: ready without one), macOS ready without
 * a picture, watchOS running, iOS 16 not set up, iOS 7 ready without a picture (with noset7: not set up). Buttons only show a toast.
 */
public class HomePreviewActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            v.setPadding(0, ins.getSystemWindowInsetTop(), 0, ins.getSystemWindowInsetBottom());
            return ins;
        });
        setContentView(root);
        LinearLayout home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        // the same top bar space as the home: the logo and the name
        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 4));
        bar.addView(Ui.logo(this, 30));
        home.addView(bar);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        scroll.addView(box, new FrameLayout.LayoutParams(-1, -2));
        home.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        SystemPage page = new SystemPage(this, 220, 400);
        box.addView(page, new LinearLayout.LayoutParams(-1, 0, 1f));
        home.addView(page.strip(), new LinearLayout.LayoutParams(-1, -2));

        boolean nopic = getIntent().getBooleanExtra("nopic", false);
        List<HomeSystem> all = new ArrayList<>();
        all.add(new Fake("iOS 27", HomeSystem.Device.IPHONE, new int[] {0xffff9a5a, 0xffe8478b, 0xff7a4bd6}, nopic ? null : picture(750, 1334, 0xff2a5bd7, 0xffe0527a),
                true, SystemLine.Kind.READY, "on this phone's own chip", "Start"));
        all.add(new Fake("macOS", HomeSystem.Device.MAC, MacHomeSystem.TINT, null, true, SystemLine.Kind.READY, "on this phone's own chip", "Start"));
        all.add(new Fake("watchOS", HomeSystem.Device.WATCH, HostedGuestPanel.TINT_WATCH, null, true, SystemLine.Kind.RUNNING, "", "Open"));
        all.add(new Fake("iOS 16", HomeSystem.Device.IPHONE_NOTCH, HostedGuestPanel.TINT_16, null, false, SystemLine.Kind.NOT_THERE, "from Apple", "Set up"));
        boolean noset7 = getIntent().getBooleanExtra("noset7", false);
        all.add(new Fake("iOS 7", HomeSystem.Device.IPHONE_HOME, HostedGuestPanel.TINT_7, null, !noset7,
                noset7 ? SystemLine.Kind.NOT_THERE : SystemLine.Kind.READY, noset7 ? "from Apple" : "on this phone's Snapdragon 8 Elite",
                noset7 ? "Set up" : "Start"));
        Bitmap cover = Bitmap.createBitmap(466, 678, Bitmap.Config.ARGB_8888), inner = Bitmap.createBitmap(951, 669, Bitmap.Config.ARGB_8888);
        DuoPreviewActivity.Fake.paint(new Canvas(cover), 466, 678, false);
        DuoPreviewActivity.Fake.paint(new Canvas(inner), 951, 669, true);
        boolean open = getIntent().getBooleanExtra("open", false), none = getIntent().getBooleanExtra("none", false);
        all.add(new Fake("iPhone Duo", HomeSystem.Device.DUO, HostedGuestPanel.TINT_DUO, none ? null : open ? inner : cover, !none,
                none ? SystemLine.Kind.NOT_THERE : SystemLine.Kind.READY, none ? "from Apple" : "on this phone's own chip", none ? "Set up" : "Start"));
        all.add(new Fake("visionOS", HomeSystem.Device.VISION, null, null, false, SystemLine.Kind.NOT_THERE, "from Apple", "Set up"));
        int n = Math.max(1, Math.min(7, getIntent().getIntExtra("n", 7)));
        List<HomeSystem> list = new ArrayList<>(all.subList(0, n));
        // the n=1 case keeps the first system; a way to see just the macOS or the watch: --ei only 1
        if (getIntent().hasExtra("only")) {
            list = Collections.singletonList(all.get(getIntent().getIntExtra("only", 0)));
        }
        page.setSystems(list, list.get(Math.min(getIntent().getIntExtra("sel", 0), list.size() - 1)).name());
    }

    /** A made-up screen that is not flat: a diagonal wash with rows of rounded icons. */
    private static Bitmap picture(int w, int h, int c1, int c2) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, w, h, c1, c2, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(0x66ffffff);
        for (int r = 0; r < 5; r++) {
            for (int k = 0; k < 4; k++) {
                float x = w * 0.08f + k * w * 0.23f, y = h * 0.18f + r * h * 0.13f;
                c.drawRoundRect(x, y, x + w * 0.17f, y + w * 0.17f, w * 0.04f, w * 0.04f, p);
            }
        }
        return bm;
    }

    private final class Fake implements HomeSystem {
        private final String name;
        private final Device device;
        private final int[] tint;
        private final Bitmap shot;
        private final boolean present;
        private final SystemLine.Kind kind;
        private final String text, button;

        Fake(String name, Device device, int[] tint, Bitmap shot, boolean present, SystemLine.Kind kind, String text, String button) {
            this.name = name;
            this.device = device;
            this.tint = tint;
            this.shot = shot;
            this.present = present;
            this.kind = kind;
            this.text = text;
            this.button = button;
        }

        @Override public String name() { return name; }
        @Override public int[] tint() { return tint; }
        @Override public Device device() { return device; }
        @Override public Bitmap thumbnail() { return shot; }
        @Override public boolean present() { return present; }
        @Override public SystemLine line() {
            return SystemLine.of(kind, name, text, button, kind == SystemLine.Kind.RUNNING ? 12 * 60_000L : 0, true, kind == SystemLine.Kind.RUNNING);
        }
        @Override public void onButton() { Toast.makeText(HomePreviewActivity.this, name + ": " + button, Toast.LENGTH_SHORT).show(); }
        @Override public void onLink(SystemLine.Link link) { }
        @Override public boolean hasDetails() { return true; }
        @Override public String detailText() { return ""; }
        @Override public List<Row> detailRows() { return new ArrayList<>(); }
        @Override public void setListener(Runnable l) { }
    }
}
