package com.asoft.ios;

import android.graphics.Bitmap;
import java.io.File;
import java.nio.ByteBuffer;

/**
 * The boot pictures' AV1 decoder (dav1d inside libbootvideo.so, bootvideo_core.c): one temporal unit in, one picture out.
 * No MediaCodec, no Looper and no Context, so the rooted boot screen's process can use it too: there the library is loaded
 * from the app's native library folder next to the apk ({@link #useApk}), in the app by its name. Used by {@link BootFrames}
 * from its decoding thread only. A library that does not load is an error of the first decoder made: BootFrames counts it
 * as a frame that could not be made, and the screens fall back as for a bad pack.
 */
final class BootVideo implements AutoCloseable {
    private static String apk;
    private static boolean loaded;

    private long handle;

    /** A process with no Context (the rooted boot screen): the library is beside this apk (extractNativeLibs), in lib/arm64. */
    static synchronized void useApk(String apkPath) {
        apk = apkPath;
    }

    private static synchronized void load() {
        if (loaded) {
            return;
        }
        if (apk != null) {
            System.load(new File(new File(apk).getParentFile(), "lib/arm64/libbootvideo.so").getPath());
        } else {
            System.loadLibrary("bootvideo");
        }
        loaded = true;
    }

    BootVideo(int threads) {
        load();
        handle = nOpen(threads);
        if (handle == 0) {
            throw new IllegalStateException("dav1d did not open");
        }
    }

    /**
     * Decodes the unit at {@code offset} of the direct buffer. {@code into} (ARGB_8888, the picture's size) gets the picture,
     * its colours multiplied by its alpha as a Bitmap wants them; null drops the picture (a frame on the way to the one
     * wanted). {@code alpha}: the video carries the alpha beside the colours. 0: done; anything else: no picture.
     */
    int decode(ByteBuffer direct, int offset, int length, Bitmap into, boolean alpha) {
        return nDecode(handle, direct, offset, length, into, alpha);
    }

    /** Before a jump: the next unit decoded must be a keyframe's. */
    void flush() {
        nFlush(handle);
    }

    @Override
    public void close() {
        if (handle != 0) {
            nClose(handle);
            handle = 0;
        }
    }

    private static native long nOpen(int threads);

    private static native void nFlush(long h);

    private static native void nClose(long h);

    private static native int nDecode(long h, ByteBuffer unit, int off, int len, Bitmap bmp, boolean alpha);
}
