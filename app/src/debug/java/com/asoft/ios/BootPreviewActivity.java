package com.asoft.ios;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Debug builds only: one picture of a boot screen at a chosen moment, with no guest. Start it with
 * adb -s emulator-5554 shell am start -n com.asoft.ios.dev/com.asoft.ios.BootPreviewActivity --es sys ios27|mac|watch|ios16|ios7|duo|vision
 * --es mode rootless|rooted|back --ef t SECONDS [--ez land true] [--ef open 0..1] [--ez small true].
 * The story is played from 0 to t in 33 ms steps against a made-up boot (the stages come at the seconds the drafts show: 1, 3, 5,
 * 9, 10, 14, 18, 30, 41, 52; rooted: four times faster), so the playhead, the hold and the tail are the real code's.
 * iOS 7's {@code open} is how far its whole end has played (the robot slides the line, then the screen slides out).
 * It draws with the same painter, layout and scene as the screens. The rooted hint (both volume keys) is not drawn here.
 */
public class BootPreviewActivity extends Activity {
    private static final int[] STAGE_AT = {1, 3, 5, 9, 10, 14, 18, 30, 41, 52};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (getIntent().getBooleanExtra("land", false)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
        setContentView(new Preview(this));
    }

    private static final class Preview extends View {
        private final BootPainter painter = new BootPainter();
        private final BootScene scene = new BootScene();
        private final String sys, mode;
        private final float t, open;
        private final boolean small;
        private BootPack pack;
        private BootFrames frames;
        private BootStory story;
        private BootClip clip;
        private final BootSet set;

        Preview(Context c) {
            super(c);
            android.content.Intent i = ((Activity) c).getIntent();
            sys = i.hasExtra("sys") ? i.getStringExtra("sys") : "ios27";
            mode = i.hasExtra("mode") ? i.getStringExtra("mode") : "rootless";
            t = i.getFloatExtra("t", 0f);
            open = i.getFloatExtra("open", 0f);
            small = i.getBooleanExtra("small", false);
            HostedSystem s = "mac".equals(sys) ? HostedSystem.MACOS : "watch".equals(sys) ? HostedSystem.WATCHOS
                    : "ios16".equals(sys) ? HostedSystem.IOS16 : "ios7".equals(sys) ? HostedSystem.IOS7 : "vision".equals(sys) ? HostedSystem.VISIONOS : HostedSystem.IOS27;
            set = "duo".equals(sys) ? BootSet.duo(s) : BootSet.of(s);
            String asset = set.pack;
            if ("rooted".equals(mode)) {
                asset = set.mac ? "boot/boot-mac-rooted.pack" : "boot/boot-seed-rooted.pack";
            } else if ("back".equals(mode)) {
                asset = set.mac ? "boot/boot-mac-back.pack" : "boot/boot-back.pack";
            }
            try (InputStream in = c.getAssets().open(asset)) {
                pack = BootPack.parse(ByteBuffer.wrap(Io.readAll(in)));
            } catch (Exception e) {
                pack = null;
            }
            if (pack != null) {
                frames = new BootFrames(new BootPack[] {pack}, id -> frames.decode(id), 0, 8);
                if ("back".equals(mode)) {
                    clip = new BootClip(0, pack.firstFrame(0), pack.frameCount(0), pack.durationMs(0), pack.frames() - 1);
                } else {
                    story = new BootStory(pack, "rooted".equals(mode) ? BootStory.ROOTED_HOLD_MS : BootStory.ROOTLESS_HOLD_MS,
                            "rooted".equals(mode));
                }
            }
        }

        /** {@code open} as the time since the guest drew, for iOS 7's end. */
        private long openMs() {
            return (long) (open * (RootedBootMotion.SLIDE_AT_MS + RootedBootMotion.SLIDE_MS));
        }

        private int stageAt(float seconds) {
            float k = "rooted".equals(mode) ? 4f : 1f;
            int n = 0;
            for (int s : STAGE_AT) {
                if (seconds * k >= s) {
                    n++;
                }
            }
            return n;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            try {
                int w = getWidth(), h = getHeight();
                android.content.Intent in = ((Activity) getContext()).getIntent();
                int ow = in.getIntExtra("w", w), oh = in.getIntExtra("h", h);
                // drawn into a bitmap of the asked size and written to files/<out>.png (the emulator's screen capture is not relied on)
                android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(ow, oh, android.graphics.Bitmap.Config.ARGB_8888);
                draw2(new Canvas(bm), ow, oh);
                try (java.io.FileOutputStream fo = new java.io.FileOutputStream(new java.io.File(getContext().getFilesDir(), in.hasExtra("out") ? in.getStringExtra("out") + ".png" : "boot.png"))) {
                    bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo);
                }
                canvas.drawBitmap(bm, null, new android.graphics.Rect(0, 0, w, h), null);
            } catch (Throwable e) {
                android.util.Log.e("bootpreview", "draw failed", e);
                canvas.drawColor(0xFFFF0000);
            }
        }

        private void draw2(Canvas canvas, int w, int h) {
            boolean back = "back".equals(mode);
            RootedBootMotion motion = new RootedBootMotion();
            float ring = 0f;
            long end = (long) (t * 1000);
            for (long now = 0; now <= end; now += 33) {
                int stage = back ? 0 : stageAt(now / 1000f);
                ring = motion.ring(now, stage);
                if (story != null) {
                    story.tick(now, ring, false);
                }
            }
            if (frames != null) {
                for (int pass = 0; pass < 3; pass++) {
                    if (back) {
                        clip.set(end / (double) clip.durationMs());
                        frames.choose(clip.frameA(), clip.frameB(), clip.frameAhead(), end, scene, clip.fraction());
                    } else {
                        if (open > 0f && story.hasOpening()) {
                            story.open(openMs());
                        }
                        frames.choose(story.frameA(), story.frameB(), story.frameAhead(), end, scene, story.fraction());
                    }
                }
                scene.setSleeping(story != null && "rooted".equals(mode) && story.sleeping(), end, story == null ? 0 : BootZ.lid(story.position()));
            }
            int stage = stageAt(t);
            RootedBootFrame.Picture picture = back
                    ? RootedBootFrame.picture(RootedBootFrame.TITLE_BACK, RootedBootFrame.returnCaption(3, set.mac ? RootedBootFrame.Guest.MAC : RootedBootFrame.Guest.IOS), RootedBootStage.TOP - (int) (Math.min(1f, t / 3.1f) * 9), (long) t)
                    : RootedBootFrame.picture(set.title, set.caption(stage), stage, (long) (t * ("rooted".equals(mode) ? 1 : 1)));
            BootPainter.Motion m = new BootPainter.Motion();
            m.ring = back ? RootedBootStage.TOP * (1f - Math.min(1f, t / 3.1f)) : ring;
            m.logoScale = 1f;
            m.logoAlpha = 1f;
            m.black = 1f;
            m.arrive = 1f;
            m.opening = set.slides ? (open > 0f ? RootedBootMotion.slide(openMs()) : 0f) : open;
            m.small = small;
            m.corner = 60f;
            m.layout = set.layout(w, h, small, scene.param(), pack, getContext() instanceof Activity && ((Activity) getContext()).getIntent().getBooleanExtra("lg", false));
            painter.paint(canvas, w, h, null, scene, picture, m);
        }
    }
}
