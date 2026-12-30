// SPDX-License-Identifier: MIT
package com.asoft.ios;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.WindowManager;

import java.io.File;

/**
 * OpenXR VR host activity for Meta Quest 3 / 3S (opt-in via "Quest VR mode").
 * Runs the native xrWaitFrame / xrBeginFrame / xrEndFrame loop (libasoftxr.so),
 * sends head pose as XHP2 when runtime.json reports engine.head_position else XHP1,
 * and maps /interaction_profiles/oculus/touch_controller through HostedPad.
 *
 * Logging rule: NEVER log head, hand, or controller positions/orientations.
 */
public class VisionVrActivity extends Activity {
    private static final String TAG = "asoftxr";
    private static final int BTN_A = 1 << 0;
    private static final int BTN_B = 1 << 1;
    private static final int BTN_X = 1 << 2;
    private static final int BTN_Y = 1 << 3;
    private static final int BTN_MENU = 1 << 4;
    private static final float STICK_DEADZONE = 0.25f;
    private static final float SNAP_TURN_THRESHOLD = 0.7f;
    private static final double SNAP_TURN_RAD = Math.toRadians(30.0);

    static {
        System.loadLibrary("asoftxr");
    }

    private native boolean nStart(Activity activity, String displaySockPath);
    private native void nStop();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private HostedInputLink input;
    private HostedPad pad;
    private boolean takesPosition;
    private boolean started;
    private volatile float curU = 0.5f;
    private volatile float curV = 0.5f;
    private volatile boolean onQuad;
    private int prevButtons;
    private boolean snapLatched;
    private double yawAccum;
    private double walkX;
    private double walkZ;

    private final HostedPad.Host padHost = new HostedPad.Host() {
        @Override
        public void home() {
            sendKey(HostedInputLink.KEY_HOMEPAGE);
        }

        @Override
        public void recentre() {
            yawAccum = 0.0;
            walkX = 0.0;
            walkZ = 0.0;
            Log.i(TAG, "recentre requested");
        }

        @Override
        public boolean guestAwake() {
            return HostedService.running(HostedSystem.VISIONOS);
        }

        @Override
        public boolean guestAsleep() {
            return false;
        }

        @Override
        public void look(double yaw, double pitch) {
            yawAccum = yaw;
        }

        @Override
        public void walk(double x, double z) {
            walkX = x;
            walkZ = z;
        }

        @Override
        public boolean canWalk() {
            return takesPosition;
        }

        @Override
        public double[] ahead() {
            return new double[] { -Math.sin(yawAccum), -Math.cos(yawAccum) };
        }

        @Override
        public void sideBar() {
            // No 2D overlay sidebar inside the OpenXR quad session.
        }

        @Override
        public void goggles() {
            // Already running in native OpenXR mode.
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        HostedSystem sys = HostedService.system();
        if (sys == null || !sys.vision()) {
            sys = HostedSystem.VISIONOS;
        }
        File root = HostedRun.root(this, sys);
        File session = HostedRun.session(root);
        String displaySock = new File(session, "display.sock").getPath();
        String inputSock = new File(session, "input.sock").getPath();

        takesPosition = HostedWalkMode.engineTakesPosition(HostedRun.runtimeJson(this));
        input = new HostedInputLink(inputSock);

        HostedScreenView dummyView = new HostedScreenView(this);
        pad = new HostedPad(this, dummyView, padHost);

        Log.i(TAG, "starting OpenXR session (head_position=" + takesPosition + ")");
        started = nStart(this, displaySock);
        if (!started) {
            Log.e(TAG, "OpenXR session failed to start; returning");
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        if (started) {
            nStop();
            started = false;
        }
        if (input != null) {
            input.close();
            input = null;
        }
        super.onDestroy();
    }

    private void sendKey(int keyCode) {
        if (input == null) {
            return;
        }
        int[] down = { HostedInputLink.EV_KEY, keyCode, 1, HostedInputLink.EV_SYN, HostedInputLink.SYN_REPORT, 0 };
        int[] up = { HostedInputLink.EV_KEY, keyCode, 0, HostedInputLink.EV_SYN, HostedInputLink.SYN_REPORT, 0 };
        input.post(HostedInputLink.encode(down, 2));
        input.post(HostedInputLink.encode(up, 2));
    }

    // ---- Callbacks from native xr_host.c (NO positions/orientations logged) ----

    void onXrPose(int w, int x, int y, int z, int px, int py, int pz) {
        if (input == null) {
            return;
        }
        if (takesPosition) {
            input.postPose(w, x, y, z, px, py, pz);
        } else {
            input.postPose(w, x, y, z);
        }
    }

    void onXrRecentre() {
        ui.post(padHost::recentre);
    }

    void onXrPointer(float u, float v, boolean visible) {
        curU = u;
        curV = v;
        onQuad = visible;
        ui.post(() -> {
            if (pad != null) {
                pad.pointer(u, v, visible);
            }
        });
    }

    void onXrTrigger(boolean pressed) {
        final double u = curU;
        final double v = curV;
        final boolean vis = onQuad;
        ui.post(() -> {
            if (pad != null && vis) {
                pad.pinch(pressed ? PadCore.DOWN : PadCore.UP, u, v);
            }
        });
    }

    void onXrAxes(float lx, float ly, float rx, float ry, boolean gripHeld) {
        final double u = curU;
        final double v = curV;
        ui.post(() -> {
            if (pad == null) {
                return;
            }
            if (gripHeld && (Math.abs(ly) > STICK_DEADZONE || Math.abs(ry) > STICK_DEADZONE)) {
                float sy = Math.abs(ry) > Math.abs(ly) ? ry : ly;
                pad.wheel(u, v, sy > 0 ? 1 : -1);
                return;
            }
            if (!padHost.canWalk()) {
                return;
            }
            if (Math.abs(lx) > STICK_DEADZONE || Math.abs(ly) > STICK_DEADZONE) {
                walkX += lx * 0.02;
                walkZ -= ly * 0.02;
                pad.walk(walkX, walkZ);
            }
            if (Math.abs(rx) > SNAP_TURN_THRESHOLD) {
                if (!snapLatched) {
                    snapLatched = true;
                    yawAccum += rx > 0 ? -SNAP_TURN_RAD : SNAP_TURN_RAD;
                    pad.look(yawAccum, 0.0);
                }
            } else {
                snapLatched = false;
            }
        });
    }

    void onXrButtons(int mask) {
        int pressed = mask & ~prevButtons;
        prevButtons = mask;
        if (pressed == 0) {
            return;
        }
        final double u = curU;
        final double v = curV;
        ui.post(() -> {
            if (pad == null) {
                return;
            }
            if ((pressed & (BTN_A | BTN_X)) != 0 && onQuad) {
                pad.pinch(PadCore.DOWN, u, v);
                pad.pinch(PadCore.UP, u, v);
            }
            if ((pressed & (BTN_B | BTN_Y)) != 0) {
                sendKey(HostedInputLink.KEY_POWER);
            }
            if ((pressed & BTN_MENU) != 0) {
                pad.home();
            }
        });
    }

    void onXrState(int state) {
        Log.i(TAG, "XR session state=" + state);
    }
}
