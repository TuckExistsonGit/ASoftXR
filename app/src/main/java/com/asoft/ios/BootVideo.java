package com.asoft.ios;

import android.graphics.Bitmap;
import java.nio.ByteBuffer;

/**
 * The boot pictures' AV1 decoder (dav1d inside libbootvideo.so, bootvideo_core.c): one temporal unit in, one RGBA picture out.
 * No MediaCodec, no Looper and no Context, so the rooted boot screen's process can use it too: there the library is loaded
 * with {@link #loadFrom} (the app's native library folder next to the apk), in the app with {@link #load}. A spike: nothing
 * calls it yet.
 */
final class BootVideo implements AutoCloseable {
    private long handle;

    static void load() { System.loadLibrary("bootvideo"); }

    /** The rooted boot screen's process: the apk is /data/app/.../base.apk, the library (extractNativeLibs) is in lib/arm64 beside it. */
    static void loadFrom(String apkPath) {
        java.io.File dir = new java.io.File(apkPath).getParentFile();
        System.load(new java.io.File(dir, "lib/arm64/libbootvideo.so").getPath());
    }

    BootVideo(int threads) {
        handle = nOpen(threads);
        if (handle == 0) throw new IllegalStateException("dav1d did not open");
    }

    /** 0: the bitmap (ARGB_8888, at least as big as the video) holds the picture; 1: no picture from this unit; negative: an error. */
    int decode(ByteBuffer direct, int offset, int length, Bitmap into) { return nDecodeBitmap(handle, direct, offset, length, into); }

    /** The same into a direct buffer of RGBA bytes, stride bytes a row. */
    int decode(ByteBuffer direct, int offset, int length, ByteBuffer rgba, int stride, int width, int height) {
        return nDecodeBuffer(handle, direct, offset, length, rgba, stride, width, height);
    }

    /** Before a seek: the next unit decoded must be a keyframe's. */
    void flush() { nFlush(handle); }

    @Override public void close() {
        if (handle != 0) { nClose(handle); handle = 0; }
    }

    private static native long nOpen(int threads);
    private static native void nFlush(long h);
    private static native void nClose(long h);
    private static native int nDecodeBitmap(long h, ByteBuffer unit, int off, int len, Bitmap bmp);
    private static native int nDecodeBuffer(long h, ByteBuffer unit, int off, int len, ByteBuffer out, int stride, int w, int h2);
}
