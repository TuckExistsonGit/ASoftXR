package com.asoft.ios;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.widget.Toast;

/**
 * visionOS's Room setting: its own living room (the default, no camera), or what the phone's camera sees. Read when visionOS starts: the
 * guest is told to leave its room out (HostedRun.CAMERA_ROOM). The camera's permission is asked for when it is chosen, never before.
 */
final class VisionCameraMode {
    static final int REQ_CAMERA = 32;

    private VisionCameraMode() {
    }

    private static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    /** Chosen, and the permission is still there. */
    static boolean on(Context c) {
        return HostedPrefs.visionCamera(c) && allowed(c);
    }

    static String value(Context c) {
        return on(c) ? "Phone's camera" : "Living room";
    }

    /** The settings row was tapped. */
    static void tap(Activity a) {
        if (on(a)) {
            HostedPrefs.setVisionCamera(a, false);
            Toast.makeText(a, "Living room, from the next start of visionOS", Toast.LENGTH_SHORT).show();
            return;
        }
        new Ask(a).setTitle("Use your own room?")
                .setMessage("visionOS shows what the phone's camera sees in place of its living room. The camera is on while visionOS is on the "
                        + "screen; this app does not store or send its pictures. The phone gets warmer and the battery lasts less. With Walking "
                        + "on, the room's picture is narrower.\n\n"
                        + "Experimental. It begins with the next start of visionOS.")
                .setPositiveButton("Use the camera", (d, w) -> {
                    if (allowed(a)) {
                        turnOn(a);
                    } else {
                        a.requestPermissions(new String[] {Manifest.permission.CAMERA}, REQ_CAMERA);
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    /** The answer to the camera question. */
    static void answered(Activity a, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            turnOn(a);
        } else {
            Toast.makeText(a, "The living room stays: the camera was not allowed. Android's settings for this app can allow it.", Toast.LENGTH_LONG).show();
        }
    }

    private static void turnOn(Activity a) {
        HostedPrefs.setVisionCamera(a, true);
        Toast.makeText(a, "Phone's camera, from the next start of visionOS", Toast.LENGTH_SHORT).show();
    }
}
