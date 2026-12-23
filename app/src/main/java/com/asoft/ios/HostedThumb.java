package com.asoft.ios;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * A small picture of what iOS 27 last showed, for the device on its home card (HostedPanel), as the other systems have
 * (Guest.thumbFile, ScreenActivity.keepThumb). HostedScreenActivity keeps it while iOS's picture is live in its full-screen
 * view and when that screen is left; a black picture (a start, a display just off) is not kept, the one before stays. It is
 * of the user's own iPhone, so it goes with it: "Erase the iPhone" deletes it, and it lies in the mode's folder, which Remove
 * deletes whole. The rooted mode has no screen of the app's and keeps none: the card then shows the last one from the app.
 *
 * The picture is read from the frame's own memory (HostedScreen.snapshot), not copied off the view's surface: on a phone
 * where the frames go to a child layer in xnuhost's own buffers (the S25 Ultra), the view's surface holds only the black
 * frame behind them, and every PixelCopy of it came back black.
 */
final class HostedThumb {
    private HostedThumb() {}

    private static final String TAG = "hosted";
    static final int WIDTH = 300;
    /** visionOS's: its picture fills the headset's glass, about 900 pixels across on the card (half its 1920 frame). */
    static final int WIDTH_VISION = 960;
    /** Below this mean of the sampled colour channels (0-255) a picture counts as black. */
    static final int DARK = 14;

    /** files/hosted27/thumb.jpg. */
    static File file(File root) {
        return new File(root, "thumb.jpg");
    }

    /** The picture's height for a frame of @frameW x @frameH at @across pixels across (at least 1; 0 for no frame). */
    static int height(int width, int frameW, int frameH) {
        return frameW <= 0 || frameH <= 0 ? 0 : Math.max(1, Math.round(width * (float) frameH / frameW));
    }

    /**
     * Whether the pixels (ARGB) are a picture and not a black screen: the mean of the colour channels of every @step-th one is
     * at least DARK. No pixels: not a picture.
     */
    static boolean lit(int[] argb, int step) {
        if (argb == null || argb.length == 0 || step <= 0) {
            return false;
        }
        long sum = 0, n = 0;
        for (int i = 0; i < argb.length; i += step) {
            int c = argb[i];
            sum += (c >> 16 & 0xff) + (c >> 8 & 0xff) + (c & 0xff);
            n += 3;
        }
        return sum / n >= DARK;
    }

    /**
     * Keeps a small picture of @view's frame, @across pixels across, in @to when it is lit; @kept then runs on the UI
     * thread (null: nobody waits). Returns at once: the read and the file are a thread's work.
     */
    static void keep(HostedScreenView view, int across, File to, Runnable kept) {
        // a wide picture (the open Duo) is drawn over the card's whole width: it gets twice the pixels
        final int width = across == WIDTH && view.shownWidth() > view.shownHeight() ? 2 * WIDTH : across;
        final int h = height(width, view.shownWidth(), view.shownHeight());
        if (h <= 0) {
            return;
        }
        new Thread(() -> {
            int[] pixels = view.snapshot(width, h);
            if (pixels == null) {
                return;         // no connection now (iOS is starting, or it ended)
            }
            // (a step that is no divisor of the width, so the samples do not fall into columns)
            if (!lit(pixels, 37)) {
                Log.i(TAG, "thumb: a black screen, not kept");
                return;
            }
            File tmp = new File(to.getPath() + ".new");
            Bitmap b = Bitmap.createBitmap(pixels, width, h, Bitmap.Config.ARGB_8888);
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                b.compress(Bitmap.CompressFormat.JPEG, 86, o);
            } catch (IOException e) {
                tmp.delete();
            } finally {
                b.recycle();
            }
            if (tmp.length() > 0 && tmp.renameTo(to)) {
                Log.i(TAG, "thumb: kept (" + to.length() + " bytes)");
                if (kept != null) {
                    new Handler(Looper.getMainLooper()).post(kept);
                }
            } else {
                tmp.delete();
            }
        }, "hosted-thumb").start();
    }
}
