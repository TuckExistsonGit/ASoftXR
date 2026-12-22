package com.asoft.ios;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

/**
 * visionOS's Walking setting: off (seated, no camera) until the user turns it on in the visionOS settings, where the camera is asked
 * for too. Looking whether the phone can do it asks only this phone: which version of Google Play Services for AR is installed.
 */
final class HostedWalkMode {
    static final int REQ_CAMERA = 31;
    private static final String AR = "com.google.ar.core", MIN = "com.google.ar.core.min_apk_version";
    static final int READY = 0, MISSING = 1, OLD = 2;

    private HostedWalkMode() {
    }

    /** What the installed version @have (-1: not there, or turned off) means for a client that needs @min. */
    static int state(long have, long min) {
        return have < 0 ? MISSING : have < min ? OLD : READY;
    }

    static int state(Context c) {
        PackageManager pm = c.getPackageManager();
        long have = -1, min = Long.MAX_VALUE;
        try {
            Bundle own = pm.getApplicationInfo(c.getPackageName(), PackageManager.GET_META_DATA).metaData;
            min = own == null ? min : own.getInt(MIN, Integer.MAX_VALUE);
            PackageInfo p = pm.getPackageInfo(AR, 0);
            have = p.applicationInfo != null && p.applicationInfo.enabled ? p.getLongVersionCode() : -1;
        } catch (PackageManager.NameNotFoundException e) {
            // not on this phone
        }
        return state(have, min);
    }

    private static boolean camera(Context c) {
        return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    /** The mode is on: chosen, and the phone and the permission are still there for it. */
    static boolean on(Context c) {
        return HostedPrefs.walking(c) && camera(c) && state(c) == READY;
    }

    /** The settings row's value. */
    static String value(Context c) {
        int s = state(c);
        return on(c) ? "On" : s == READY ? "Off" : s == OLD ? "Needs an update" : "Not on this phone";
    }

    /** The settings row was tapped. */
    static void tap(Activity a) {
        int s = state(a);
        if (s != READY) {
            new Ask(a).setTitle("Walking")
                    .setMessage((s == MISSING ? "Walking needs Google Play Services for AR, which is not on this phone (or is turned off)."
                            : "Walking needs a newer Google Play Services for AR than this phone has: update it in the Play Store.")
                            + " Head tracking works without it, seated.")
                    .setPositiveButton("OK", null).show();
        } else if (on(a)) {
            HostedPrefs.setWalking(a, false);
            Toast.makeText(a, "Walking off: the camera stays closed", Toast.LENGTH_SHORT).show();
        } else {
            new Ask(a).setTitle("Turn Walking on?")
                    .setMessage("Lean, crouch and walk, and you move in visionOS too. The phone finds its place with its camera, so the camera is on "
                            + "while visionOS is on the screen. This app does not store or send its pictures. The phone gets warmer and the battery "
                            + "lasts less. You see visionOS and not the room: walk only where nothing is in the way.\n\n"
                            + "This application runs on Google Play Services for AR (ARCore), which is provided by Google LLC and governed by the "
                            + "Google Privacy Policy.")
                    .setPositiveButton("Turn on", (d, w) -> {
                        if (camera(a)) {
                            turnOn(a);
                        } else {
                            a.requestPermissions(new String[] {Manifest.permission.CAMERA}, REQ_CAMERA);
                        }
                    })
                    .setNegativeButton("Cancel", null).show();
        }
    }

    /** The answer to the camera question. */
    static void answered(Activity a, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            turnOn(a);
        } else {
            Toast.makeText(a, "Walking stays off: it needs the camera. Android's settings for this app can allow it.", Toast.LENGTH_LONG).show();
        }
    }

    private static void turnOn(Activity a) {
        HostedPrefs.setWalking(a, true);
        Toast.makeText(a, "Walking on", Toast.LENGTH_SHORT).show();
    }
}
