package com.asoft.ios;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Which camera VisionCameraView is fed by: none, the phone's own (Camera2), or ARCore's while Walking runs (HostedHeadSensor.
 * walkCamera). The same answer is the same object, so that the view changes its source only when the owner changes; CameraGate
 * makes sure that the new one opens only after the old one is closed. Pure Java; the UI thread's.
 */
final class VisionCameraFeed {
    private final Supplier<VisionCameraSource> phone;
    private final Function<HostedWalkCamera, VisionCameraSource> walk;
    private HostedWalkCamera held;
    private Supplier<VisionCameraSource> ofHeld;

    VisionCameraFeed(Supplier<VisionCameraSource> phone, Function<HostedWalkCamera, VisionCameraSource> walk) {
        this.phone = phone;
        this.walk = walk;
    }

    /** @wanted: the room is the camera's and the screen is there; @walking: ARCore's camera, null while it does not run. */
    Supplier<VisionCameraSource> choose(boolean wanted, HostedWalkCamera walking) {
        if (!wanted || walking == null) {
            held = null;
            ofHeld = null;
            return wanted ? phone : null;
        }
        if (walking != held) {
            held = walking;
            ofHeld = () -> walk.apply(walking);
        }
        return ofHeld;
    }
}
