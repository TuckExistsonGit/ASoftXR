package com.asoft.ios;

import android.hardware.HardwareBuffer;
import android.os.Handler;

import java.util.function.Predicate;

/**
 * The camera behind visionOS while Walking is on: ARCore has the camera then, and this passes its pictures (HostedWalkCamera) on to
 * VisionCameraView. It opens nothing itself. Not tracking changes nothing here: the pictures go on, only the position is held.
 *
 * ARCore's camera is the main one, not the ultra-wide that VisionCameraPick would take: it sees less than visionOS's view is wide,
 * and the rest stays black.
 */
final class VisionWalkCamera implements VisionCameraSource, HostedWalkCamera.Consumer {
    /** The least short side of ARCore's GPU picture that is asked for. */
    static final int MIN_TEXTURE = 1080;

    private final HostedWalkCamera from;
    /** Runs on the view's camera thread; false: that thread is gone. */
    private volatile Predicate<Runnable> post;
    private volatile Sink sink;
    private volatile boolean stopped;

    VisionWalkCamera(HostedWalkCamera from) {
        this.from = from;
    }

    @Override
    public void start(Handler handler, Sink to) {
        begin(handler::post, to);
    }

    void begin(Predicate<Runnable> on, Sink to) {
        post = on;
        sink = to;
        from.setCameraConsumer(this, MIN_TEXTURE);
    }

    @Override
    public void stop() {
        stopped = true;
        from.setCameraConsumer(null, MIN_TEXTURE);
    }

    @Override
    public void onCameraFrame(HostedWalkCamera.Picture p) {
        if (stopped || !post.test(() -> pass(p))) {
            close(p.buffer);
        }
    }

    @Override
    public void onCameraStopped() {
        if (!stopped) {
            post.test(() -> {
                if (!stopped) {
                    sink.paused();
                }
            });
        }
    }

    private void pass(HostedWalkCamera.Picture p) {
        if (stopped) {
            close(p.buffer);
            return;
        }
        HardwareBuffer b = p.buffer;
        sink.picture(new Picture(b, p.bootNs, p.width, p.height, p.orientation, p.fx, p.fy, p.cx, p.cy, () -> close(b)));
    }

    private static void close(HardwareBuffer b) {
        if (b != null) {
            b.close();
        }
    }
}
