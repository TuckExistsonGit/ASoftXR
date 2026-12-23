package com.asoft.ios;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Display;

import java.io.FileDescriptor;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

/**
 * The phone's cameras for iOS, with Camera2 in this process: Android's question, its camera light and its rule that only an app in
 * front gets pictures are then this app's own. A picture goes from the camera straight into memory shared with the engine
 * (session/camera.sock); none is written to a file or a log, and the memory is emptied when the camera closes. HostedCameraRules
 * says when a camera is open. All work runs on this class's thread.
 */
final class HostedCamera implements HostedCameraRules.Acts {
    private static final String TAG = "hosted";
    private static final long RETRY_MS = 500;

    /** Shows Android's permission question; the answer comes to answered(). */
    interface Asker {
        void askCamera();
    }

    /** The user's no, kept while this app's process lives. */
    private static volatile boolean refusedInThisRun;

    private final Context context;
    private final Display display;
    /** The engine's socket; null: the debug build's check, which only counts. */
    private final String path;
    private final Asker asker;
    private final CameraManager manager;
    private final HandlerThread thread = new HandlerThread("hosted-camera");
    private final Handler handler;
    private final HostedCameraRules rules;
    private final Runnable connect = this::connect;
    private volatile boolean asking;
    // the thread's
    private boolean front, closed;
    private long ring;
    private LocalSocket socket;
    private ParcelFileDescriptor sendTo;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HostedCameraWire.Request now;
    /** Which opening a callback belongs to: one that comes after its camera was closed is of no use. */
    private int turn;
    private int sensor, rangeEnd;
    private boolean facesUser;
    private long sequence, frames, firstAt, openedAt;

    HostedCamera(Context context, Display display, String path, Asker asker) {
        this.context = context;
        this.display = display;
        this.path = path;
        this.asker = asker;
        manager = context.getSystemService(CameraManager.class);
        thread.start();
        handler = new Handler(thread.getLooper());
        rules = new HostedCameraRules(this, refusedInThisRun);
    }

    /** From the screen: it is in front with a run that goes on (true), or not. */
    void front(boolean on) {
        handler.post(() -> {
            if (closed || on == front) {
                return;
            }
            front = on;
            rules.front(on);
            if (on) {
                connect();
            } else {
                drop();
            }
        });
    }

    /** Android's answer (null: the question was cancelled). */
    void answered(Boolean granted) {
        asking = false;
        handler.post(() -> {
            rules.answered(granted);
            refusedInThisRun = rules.refused();
            Log.i(TAG, "camera: Android's permission: " + (granted == null ? "not answered" : granted ? "given" : "refused"));
        });
    }

    /** Android's question is up: leaving the screen for it is no leaving. */
    boolean asking() {
        return asking;
    }

    /** The screen is gone for good. */
    void release() {
        handler.post(() -> {
            closed = true;
            front = false;
            rules.front(false);
            drop();
            if (ring != 0) {
                HostedCameraRing.close(ring);
                ring = 0;
            }
            // a camera that is being opened right now is handed over later and closed then (onOpened): the thread waits for it
            handler.postDelayed(thread::quitSafely, 5000);
        });
    }

    /** The debug build's check of the Android side alone: @role runs for @seconds, its frames are counted, nothing is kept. */
    void check(int role, int seconds) {
        handler.post(() -> {
            front = true;
            rules.front(true);
            makeRing();
            rules.start(new HostedCameraWire.Request(role, 1920, 1080, 30));
        });
        handler.postDelayed(rules::stop, seconds * 1000L);
    }

    // -- the engine's socket

    private boolean makeRing() {
        if (ring == 0) {
            ring = HostedCameraRing.create();
        }
        return ring != 0;
    }

    private void connect() {
        if (closed || !front || socket != null || path == null) {
            return;
        }
        LocalSocket s = new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
        ParcelFileDescriptor ringFd = null;
        try {
            if (!makeRing()) {
                throw new IOException("no memory for the pictures");
            }
            s.connect(new LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM));
            ringFd = ParcelFileDescriptor.fromFd(HostedCameraRing.fd(ring));
            s.setFileDescriptorsForSend(new FileDescriptor[] {ringFd.getFileDescriptor()});
            s.getOutputStream().write(HostedCameraWire.message(HostedCameraWire.HELLO, 0, HostedCameraWire.RING_VERSION, 0, 0, 0, 0));
            s.setFileDescriptorsForSend(null);
            sendTo = ParcelFileDescriptor.dup(s.getFileDescriptor());
            socket = s;
            Log.i(TAG, "camera: connected; no camera is open");
            read(s);
        } catch (IOException | RuntimeException e) {
            shut(s);
            again();       // the engine makes its socket a moment after its start
        } finally {
            shut(ringFd);
        }
    }

    private void again() {
        handler.removeCallbacks(connect);
        handler.postDelayed(connect, RETRY_MS);
    }

    private void read(LocalSocket s) {
        Thread t = new Thread(() -> {
            byte[] m = new byte[64];
            try {
                java.io.InputStream in = s.getInputStream();
                for (int n; (n = in.read(m)) > 0; ) {
                    int kind = HostedCameraWire.kind(m, n);
                    HostedCameraWire.Request r = HostedCameraWire.request(m, n);
                    handler.post(() -> {
                        if (socket != s) {
                            return;
                        }
                        if (kind == HostedCameraWire.START) {
                            Log.i(TAG, "camera: iOS asks for " + (r == null ? "nothing this knows" : name(r.role) + " " + r.width + "x" + r.height + " at " + r.fps));
                            rules.start(r);
                        } else if (kind == HostedCameraWire.STOP) {
                            rules.stop();
                        }
                    });
                }
            } catch (IOException | RuntimeException e) {
                // closed
            }
            handler.post(() -> {
                if (socket == s) {
                    rules.front(false);         // the engine is gone: its camera is closed now
                    drop();
                    rules.front(front);
                    again();
                }
            });
        }, "hosted-camera-read");
        t.setDaemon(true);
        t.start();
    }

    private void drop() {
        LocalSocket s = socket;
        socket = null;
        if (s != null) {
            try {
                s.shutdownInput();              // a read that waits ends; a close alone does not wake it
            } catch (IOException ignored) {
                // gone
            }
            shut(s);
        }
        shut(sendTo);
        sendTo = null;
    }

    private static void shut(java.io.Closeable c) {
        try {
            if (c != null) {
                c.close();
            }
        } catch (IOException ignored) {
            // gone
        }
    }

    private void tell(byte[] message) {
        if (sendTo != null) {
            HostedCameraRing.send(sendTo.getFd(), message);
        }
    }

    // -- HostedCameraRules.Acts

    @Override
    public boolean permitted() {
        return context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void ask() {
        Log.i(TAG, "camera: iOS opens a camera for the first time: Android's permission is asked");
        asking = true;
        asker.askCamera();
    }

    @Override
    public void state(int errno, boolean running) {
        if (errno != 0) {
            Log.i(TAG, "camera: no camera for iOS now (errno " + errno + ")");
        }
        HostedCameraWire.Request r = now;
        tell(HostedCameraWire.message(HostedCameraWire.STATE, errno, running ? 1 : 0, r == null ? 0 : r.width, r == null ? 0 : r.height, r == null ? 0 : r.fps, 0));
    }

    @Override
    public void open(HostedCameraWire.Request r) {
        final int mine = ++turn;
        try {
            facesUser = r.role == HostedCameraWire.FRONT;
            String id = null;
            CameraCharacteristics c = null;
            for (String s : manager.getCameraIdList()) {          // Android lists the main camera of each side first
                CameraCharacteristics x = manager.getCameraCharacteristics(s);
                Integer facing = x.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == (facesUser ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) {
                    id = s;
                    c = x;
                    break;
                }
            }
            StreamConfigurationMap map = c == null ? null : c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.YUV_420_888);
            Range<Integer>[] ranges = c == null ? null : c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            int[] size = sizes == null ? null : HostedCameraWire.size(Arrays.stream(sizes).map(s -> new int[] {s.getWidth(), s.getHeight()}).toArray(int[][]::new),
                    r.width == 0 ? 1920 : r.width, r.height == 0 ? 1080 : r.height);
            if (size == null) {
                later(mine, HostedCameraWire.ENODEV);
                return;
            }
            int[] range = ranges == null ? null : HostedCameraWire.rate(Arrays.stream(ranges).map(x -> new int[] {x.getLower(), x.getUpper()}).toArray(int[][]::new),
                    r.fps == 0 ? 30 : r.fps);
            Integer turned = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensor = turned == null ? 0 : turned;
            rangeEnd = range == null ? 30 : range[1];
            now = new HostedCameraWire.Request(r.role, size[0], size[1], rangeEnd);
            frames = 0;
            openedAt = SystemClock.elapsedRealtime();
            reader = ImageReader.newInstance(size[0], size[1], ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(from -> picture(mine, from), handler);
            Log.i(TAG, "camera: opening " + name(r.role) + " (Android's " + id + ") " + size[0] + "x" + size[1] + " at " + rangeEnd + ", the sensor is turned by " + sensor);
            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (mine != turn) {
                        d.close();
                        return;
                    }
                    device = d;
                    stream(mine, d, range);
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    end(mine, HostedCameraWire.EBUSY);          // another app has it now
                }

                @Override
                public void onError(CameraDevice d, int error) {
                    d.close();
                    end(mine, error == ERROR_CAMERA_IN_USE || error == ERROR_MAX_CAMERAS_IN_USE ? HostedCameraWire.EBUSY
                            : error == ERROR_CAMERA_DISABLED ? HostedCameraWire.EACCES : HostedCameraWire.EIO);
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            later(mine, errno(e));
        }
    }

    @SuppressWarnings("deprecation")            // createCaptureSession(List, ...): the newer call says nothing more here
    private void stream(int mine, CameraDevice d, int[] range) {
        try {
            CaptureRequest.Builder b = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            b.addTarget(reader.getSurface());
            if (range != null) {
                b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(range[0], range[1]));
            }
            final CaptureRequest request = b.build();
            d.createCaptureSession(Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (mine != turn) {
                        return;
                    }
                    try {
                        session = s;
                        s.setRepeatingRequest(request, null, handler);
                        rules.running();
                    } catch (CameraAccessException | RuntimeException e) {
                        end(mine, errno(e));
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    end(mine, HostedCameraWire.EIO);
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            end(mine, errno(e));
        }
    }

    private void end(int mine, int errno) {
        if (mine == turn) {
            rules.ended(errno);
        }
    }

    /** An opening that failed at once: told after open() has returned to the rules. */
    private void later(int mine, int errno) {
        handler.post(() -> end(mine, errno));
    }

    private static int errno(Exception e) {
        if (e instanceof SecurityException) {
            return HostedCameraWire.EACCES;
        }
        int why = e instanceof CameraAccessException ? ((CameraAccessException) e).getReason() : 0;
        return why == CameraAccessException.CAMERA_IN_USE || why == CameraAccessException.MAX_CAMERAS_IN_USE ? HostedCameraWire.EBUSY
                : why == CameraAccessException.CAMERA_DISABLED ? HostedCameraWire.EACCES : HostedCameraWire.EIO;
    }

    private void picture(int mine, ImageReader from) {
        if (mine != turn) {
            return;                             // the reader is closed
        }
        try (Image i = from.acquireLatestImage()) {
            if (i == null) {
                return;
            }
            Image.Plane[] p = i.getPlanes();
            int up = HostedCameraWire.upright(sensor, display.getRotation() * 90, facesUser);
            int rc = HostedCameraRing.put(ring, p[0].getBuffer(), p[1].getBuffer(), p[2].getBuffer(), p[0].getRowStride(), p[1].getRowStride(),
                    p[1].getPixelStride(), i.getWidth(), i.getHeight(), ++sequence, i.getTimestamp(), now.role, up, rangeEnd);
            if (rc != 0) {
                Log.i(TAG, "camera: a picture of a shape this does not know (errno " + rc + ")");
                rules.ended(HostedCameraWire.EIO);
                return;
            }
            if (frames++ == 0) {
                firstAt = SystemClock.elapsedRealtime();
                Log.i(TAG, "camera: the first picture after " + (firstAt - openedAt) + " ms, to be turned by " + up);
            }
            tell(HostedCameraWire.message(HostedCameraWire.FRAME, 0, 0, 0, 0, 0, sequence));
        } catch (RuntimeException e) {
            // the picture went away with its camera
        }
    }

    @Override
    public void close() {
        turn++;
        try {
            if (session != null) {
                session.close();
            }
            if (device != null) {
                device.close();
            }
        } catch (RuntimeException e) {
            // it went away by itself
        }
        if (reader != null) {
            reader.close();
        }
        if (ring != 0) {
            HostedCameraRing.clear(ring);
        }
        if (now != null) {
            long ms = frames == 0 ? 0 : SystemClock.elapsedRealtime() - firstAt;
            Log.i(TAG, "camera: closed (" + frames + " frames in " + ms + " ms)");
        }
        session = null;
        device = null;
        reader = null;
        now = null;
    }

    private static String name(int role) {
        return role == HostedCameraWire.FRONT ? "the front camera" : role == HostedCameraWire.WIDE ? "the back camera" : "camera " + role;
    }
}
