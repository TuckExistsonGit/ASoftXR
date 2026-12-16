// com.asoft.ios.BootVideo: the boot video's decoder for Java (BootVideo.java). Loaded with System.loadLibrary("bootvideo") in the app
// and with System.load(<apk folder>/lib/arm64/libbootvideo.so) in the rooted boot screen's app_process (no Context there).
#include "bootvideo_core.h"
#include <android/bitmap.h>
#include <jni.h>

static jlong n_open(JNIEnv *e, jclass k, jint threads) { (void)e; (void)k; return (jlong)(intptr_t)bv_new(threads); }
static void n_flush(JNIEnv *e, jclass k, jlong h) { (void)e; (void)k; bv_flush((bv_ctx *)(intptr_t)h); }
static void n_close(JNIEnv *e, jclass k, jlong h) { (void)e; (void)k; bv_free((bv_ctx *)(intptr_t)h); }

/** Direct ByteBuffer unit (off, len) -> Bitmap (ARGB_8888, big enough). 0 picture, 1 none, negative error. */
static jint n_decode_bitmap(JNIEnv *e, jclass k, jlong h, jobject unit, jint off, jint len, jobject bmp) {
    (void)k;
    uint8_t *src = (*e)->GetDirectBufferAddress(e, unit);
    if (!src || off < 0 || len <= 0 || (*e)->GetDirectBufferCapacity(e, unit) < (jlong)off + len) return -2;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(e, bmp, &info) < 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return -3;
    void *px;
    if (AndroidBitmap_lockPixels(e, bmp, &px) < 0) return -4;
    int w, hh;
    int r = bv_decode((bv_ctx *)(intptr_t)h, src + off, (size_t)len, px, info.stride, (int)info.width, (int)info.height, &w, &hh);
    AndroidBitmap_unlockPixels(e, bmp);
    return r;
}

/** Same into a direct ByteBuffer of RGBA bytes (stride = 4 * width of the buffer's picture: the caller passes it). */
static jint n_decode_buffer(JNIEnv *e, jclass k, jlong h, jobject unit, jint off, jint len, jobject out, jint stride, jint capW, jint capH) {
    (void)k;
    uint8_t *src = (*e)->GetDirectBufferAddress(e, unit), *dst = (*e)->GetDirectBufferAddress(e, out);
    if (!src || !dst || off < 0 || len <= 0 || (*e)->GetDirectBufferCapacity(e, unit) < (jlong)off + len
            || (*e)->GetDirectBufferCapacity(e, out) < (jlong)stride * capH) return -2;
    int w, hh;
    return bv_decode((bv_ctx *)(intptr_t)h, src + off, (size_t)len, dst, (size_t)stride, capW, capH, &w, &hh);
}

static const JNINativeMethod METHODS[] = {
    {"nOpen", "(I)J", (void *)n_open},
    {"nFlush", "(J)V", (void *)n_flush},
    {"nClose", "(J)V", (void *)n_close},
    {"nDecodeBitmap", "(JLjava/nio/ByteBuffer;IILandroid/graphics/Bitmap;)I", (void *)n_decode_bitmap},
    {"nDecodeBuffer", "(JLjava/nio/ByteBuffer;IILjava/nio/ByteBuffer;III)I", (void *)n_decode_buffer},
};

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *e;
    if ((*vm)->GetEnv(vm, (void **)&e, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass k = (*e)->FindClass(e, "com/asoft/ios/BootVideo");
    if (!k || (*e)->RegisterNatives(e, k, METHODS, sizeof METHODS / sizeof *METHODS) < 0) return JNI_ERR;
    return JNI_VERSION_1_6;
}
