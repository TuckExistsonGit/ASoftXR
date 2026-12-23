package com.asoft.ios;

import android.hardware.HardwareBuffer;

/**
 * The camera picture of visionOS's walking mode, for who wants to show it. ARCore has the camera open while the mode runs, and nobody
 * else can: this is the way to the picture then (HostedWalkTracker; HostedHeadSensor.walkCamera). With no consumer no picture is
 * fetched.
 */
interface HostedWalkCamera {
    /** One picture. {@link #buffer} is the consumer's: it closes it. */
    final class Picture {
        /** The picture (a YUV external format), for eglCreateImageKHR (EGL_NATIVE_BUFFER_ANDROID) or Vulkan. */
        final HardwareBuffer buffer;
        /** Its size as the camera sees it (landscape). */
        final int width, height;
        /** The camera's time (ARCore's Frame.getTimestamp). */
        final long timestampNs;
        /** The start of the exposure in SystemClock.elapsedRealtimeNanos' time, as the rotation sensor's. */
        final long bootNs;
        /** The camera's SENSOR_ORIENTATION: the clockwise turn that puts the buffer upright on the upright phone. */
        final int orientation;
        /** Texture coordinates (u, v) of the screen's corners (-1, -1), (1, -1), (-1, 1), (1, 1), as the display is turned now. */
        final float[] uv;
        /** The picture's focal lengths and centre in its pixels. */
        final float fx, fy, cx, cy;
        /** False: the position is held, ARCore does not know where the phone is. */
        final boolean tracking;

        Picture(HardwareBuffer buffer, int width, int height, long timestampNs, long bootNs, int orientation, float[] uv, float[] focal,
                float[] centre, boolean tracking) {
            this.buffer = buffer;
            this.width = width;
            this.height = height;
            this.timestampNs = timestampNs;
            this.bootNs = bootNs;
            this.orientation = orientation;
            this.uv = uv;
            fx = focal[0];
            fy = focal[1];
            cx = centre[0];
            cy = centre[1];
            this.tracking = tracking;
        }
    }

    interface Consumer {
        /** 30 a second, on the tracker's thread, whose EGL context (of no surface) is current. */
        void onCameraFrame(Picture p);

        /** No more pictures come (the mode stopped, the screen went away, the camera is lost); on the tracker's thread. */
        void onCameraStopped();
    }

    /**
     * @c gets the pictures from now on, null: nobody. The GPU picture is at least @minTextureHeight pixels on its short side when the
     * phone has such a configuration; another number than before starts the camera again. One thread at a time (VisionWalkCamera's
     * is the view's camera thread).
     */
    void setCameraConsumer(Consumer c, int minTextureHeight);
}
