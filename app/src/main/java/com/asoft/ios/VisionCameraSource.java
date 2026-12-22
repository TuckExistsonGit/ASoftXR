package com.asoft.ios;

import android.hardware.HardwareBuffer;

/**
 * Where the camera pictures behind visionOS come from: the phone's camera (VisionCamera2). While Walking runs ARCore has the camera
 * open and nobody else can: VisionWalkCamera, over ARCore's pictures, takes its place, and the view does not know the difference.
 */
interface VisionCameraSource {
    final class Picture {
        /** The picture, in the sensor's own orientation; valid until {@link #done} runs. */
        final HardwareBuffer buffer;
        /** The time of the first row's exposure, in SystemClock.elapsedRealtimeNanos' time, as the rotation sensor's. */
        final long timeNs;
        final int width, height, orientation;
        /** Focal lengths and centre in the picture's pixels. */
        final double fx, fy, cx, cy;
        /** Gives the picture back; called once, when the GPU no longer reads it. */
        final Runnable done;

        Picture(HardwareBuffer buffer, long timeNs, int width, int height, int orientation, double fx, double fy, double cx, double cy, Runnable done) {
            this.buffer = buffer;
            this.timeNs = timeNs;
            this.width = width;
            this.height = height;
            this.orientation = orientation;
            this.fx = fx;
            this.fy = fy;
            this.cx = cx;
            this.cy = cy;
            this.done = done;
        }
    }

    interface Sink {
        /** On the handler given to start. */
        void picture(Picture p);

        /** The camera is gone and no more pictures come (@why for the log); on the same handler. */
        void ended(String why);

        /** The pictures stop for now (ARCore's camera is being started again): what was given is let go; on the same handler. */
        default void paused() {
        }
    }

    /** Opens the camera; pictures and errors come to @sink on @handler's thread. */
    void start(android.os.Handler handler, Sink sink);

    /** Closes it. On the handler's thread; no picture comes after it. */
    void stop();
}
