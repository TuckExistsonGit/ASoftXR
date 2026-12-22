package com.asoft.ios;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Preview only: draws the devices into PNGs (the classes are package-private, so this lives beside them). */
public final class Scenes {
    private static final Context CTX = new Context();

    public static void run(String out, Bitmap room) throws Exception {
        int[] vision = HostedTint.VISION, watch = {0xff49d6b8, 0xff2a8f9e, 0xff243b7a},
                sixteen = {0xff5ad1c8, 0xff2f8fe0, 0xff3a56c9};
        // the stage's box on the S25 in portrait (1440 px wide), and on a low stage in landscape
        int[][] sizes = {{1152, 562}, {1128, 550}};
        device(out, "card-shot", DeviceView.VISION, vision, room, true, true, 1152, 562);
        device(out, "card-asleep", DeviceView.VISION, vision, room, true, false, 1152, 562);
        device(out, "card-wash", DeviceView.VISION, vision, null, true, false, 1152, 562);
        device(out, "card-missing", DeviceView.VISION, vision, null, false, false, 1152, 562);
        device(out, "card-land", DeviceView.VISION, vision, room, true, true, sizes[1][0], sizes[1][1]);
        device(out, "card-dp600", DeviceView.VISION, vision, room, true, true, 2250, 1098);
        device(out, "card-dp40", DeviceView.VISION, vision, room, true, true, 150, 75);
        device(out, "fam-island", DeviceView.ISLAND, vision, null, true, false, 300, 562);
        device(out, "fam-notch", DeviceView.NOTCH, sixteen, null, true, false, 300, 562);
        device(out, "fam-watch", DeviceView.WATCH, watch, null, true, false, 348, 562);

        for (String state : new String[] {"shot", "wash"}) {
            BufferedImage img = new BufferedImage(1152, 562, BufferedImage.TYPE_INT_ARGB);
            alt(new Canvas(img), 1152, 562, state.equals("shot") ? room : null);
            ImageIO.write(img, "png", new File(out, "alt-" + state + ".png"));
        }

        HomeSystem.Device[] kinds = {HomeSystem.Device.IPHONE, HomeSystem.Device.MAC, HomeSystem.Device.WATCH,
                HomeSystem.Device.IPHONE_NOTCH, HomeSystem.Device.VISION};
        for (HomeSystem.Device k : kinds) {
            for (String state : new String[] {"sel", "other", "missing"}) {
                MiniDevice m = new MiniDevice(CTX, k);
                m.setLook(state.equals("sel") ? 1f : state.equals("other") ? 0.72f : 0.38f,
                        !state.equals("missing"));
                m.setOn(state.equals("sel") && k == HomeSystem.Device.VISION);
                int[] dp = MiniDevice.sizeDp(k);
                save(m, Math.round(dp[0] * 3.75f), Math.round(dp[1] * 3.75f), new File(out, "mini-" + k + "-" + state + ".png"));
            }
        }
        HostedVisionCrown crown = new HostedVisionCrown(CTX, null);
        save(crown, Math.round(30 * 3.75f), Math.round(96 * 3.75f), new File(out, "crown.png"));
    }

    /** The other direction (AltArt); left out when an older revision, without VisorShape, is drawn. */
    private static void alt(Canvas c, int w, int h, Bitmap shot) throws Exception {
        Class<?> art;
        try {
            art = Class.forName("com.asoft.ios.AltArt");
        } catch (ClassNotFoundException e) {
            return;
        }
        java.lang.reflect.Constructor<?> make = art.getDeclaredConstructor();
        make.setAccessible(true);
        java.lang.reflect.Method draw = art.getDeclaredMethod("draw", Canvas.class, float.class, float.class, Bitmap.class, boolean.class);
        draw.setAccessible(true);
        draw.invoke(make.newInstance(), c, (float) w, (float) h, shot, true);
    }

    private static void device(String out, String name, int kind, int[] tint, Bitmap shot, boolean present, boolean awake,
            int w, int h) throws Exception {
        DeviceView v = new DeviceView(CTX, kind, tint);
        v.show(shot, present, awake);
        save(v, w, h, new File(out, name + ".png"));
    }

    private static void save(View v, int w, int h, File to) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        v.previewDraw(new Canvas(img), w, h);
        ImageIO.write(img, "png", to);
    }
}
