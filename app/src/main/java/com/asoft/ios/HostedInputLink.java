package com.asoft.ios;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The connection to session/input.sock (xnuhost's input-socket=1; one client at a time, a newer connection replaces
 * the older). One message = one touch frame:
 * { "XHI1", u32 count, u32 flags = 0 } then count x { u16 type, u16 code, i32 value }, little-endian.
 * All socket calls run on this class's own thread; callers only post. While there is no socket, frames are dropped.
 */
final class HostedInputLink implements HostedTouch.Sink {
    private static final String TAG = "hosted";
    static final int EV_SYN = 0, EV_KEY = 1, EV_REL = 2, EV_ABS = 3;
    // a mouse as a pointer (xnuhost's mouse=1)
    static final int ABS_X = 0, ABS_Y = 1, REL_WHEEL = 8, BTN_LEFT = 0x110;
    static final int SYN_REPORT = 0;
    static final int ABS_MT_SLOT = 0x2f, ABS_MT_POSITION_X = 0x35, ABS_MT_POSITION_Y = 0x36, ABS_MT_TRACKING_ID = 0x39;
    static final int BTN_TOUCH = 0x14a, KEY_VOLUMEDOWN = 114, KEY_VOLUMEUP = 115;
    // Home: the guest's buttons device has it as Consumer / Menu; iOS wakes its display on it (as a keyboard key)
    static final int KEY_HOMEPAGE = 172;
    // the side button: the guest's buttons device has it as Consumer / Power (a Consumer Control collection since the
    // kernel kit of 2026-11-23, so iOS takes it as its lock button: it locks, and wakes a display that is off)
    static final int KEY_POWER = 116;
    /** Events in one message, SYN_REPORT included. */
    static final int MAX_EVENTS = 64;
    private static final int MAX_PENDING = 256;          // a blocked guest must not make the queue grow without bound
    private static final long RETRY_MS = 250;
    private static final long REPORT_MS = 5000;

    private final String path;
    private final HandlerThread thread = new HandlerThread("hosted-input");
    private final Handler handler;
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicInteger droppedFull = new AtomicInteger();
    // only touched on the input thread
    private LocalSocket socket;
    private OutputStream out;
    private long lastAttempt = -RETRY_MS;
    private int sent, dropped;
    private volatile boolean closed;

    /** Told of the panel the engine lights (DuoLink.Panel), on the link's reader thread. */
    interface Panels {
        void panel(DuoLink.Panel p);
    }

    private Panels panels;                               // set once by listen(); null: nothing is ever read
    private int foldLast = -1;                           // the input thread's: the newest angle, sent again on a new connection
    private final java.util.concurrent.atomic.AtomicInteger foldWaiting = new java.util.concurrent.atomic.AtomicInteger(-1);

    HostedInputLink(String path) {
        this.path = path;
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.postDelayed(this::report, REPORT_MS);
    }

    /** Encodes events (triples type, code, value in ev, n triples) into one message. */
    static byte[] encode(int[] ev, int n) {
        ByteBuffer b = ByteBuffer.allocate(12 + 8 * n).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'X').put((byte) 'H').put((byte) 'I').put((byte) '1');
        b.putInt(n).putInt(0);
        for (int i = 0; i < n; i++) {
            b.putShort((short) ev[3 * i]).putShort((short) ev[3 * i + 1]).putInt(ev[3 * i + 2]);
        }
        return b.array();
    }

    /** The Duo's: connects by itself, stays connected, and tells @p each lit panel the engine names. */
    void listen(Panels p) {
        handler.post(() -> {
            panels = p;
            stay();
        });
    }

    private void stay() {
        if (closed) {
            return;
        }
        if (socket == null) {
            connect();
        }
        handler.postDelayed(this::stay, RETRY_MS + 10);
    }

    /** The hinge's angle, from any thread. Only the newest unsent one is kept: a slow guest gets fewer steps, never late ones. */
    void fold(int centidegrees) {
        if (!closed && foldWaiting.getAndSet(centidegrees) < 0) {
            handler.post(() -> {
                foldLast = foldWaiting.getAndSet(-1);
                if (socket != null) {
                    send(DuoLink.fold(foldLast));
                }
            });
        }
    }

    // One thread a connection: it ends when the socket does (drop() closes it).
    private void read(LocalSocket s) {
        final Panels told = panels;
        Thread t = new Thread(() -> {
            byte[] m = new byte[64];
            try {
                java.io.InputStream in = s.getInputStream();
                for (int n; (n = in.read(m)) > 0; ) {
                    DuoLink.Panel p = DuoLink.panel(m, n);
                    if (p != null) {
                        Log.i(TAG, "duo: the lit panel is " + (p.panel == DuoGeometry.INNER ? "inner" : "cover") + ", " + p.width + "x" + p.height);
                        told.panel(p);
                    }
                }
            } catch (IOException | RuntimeException e) {
                // closed
            }
            handler.post(() -> {
                if (socket == s) {
                    drop();
                }
            });
        }, "hosted-input-read");
        t.setDaemon(true);
        t.start();
    }

    /** Called from any thread (the UI thread); never blocks. */
    @Override
    public void post(byte[] message) {
        if (closed) {
            return;
        }
        if (pending.incrementAndGet() > MAX_PENDING) {
            pending.decrementAndGet();
            droppedFull.incrementAndGet();
            return;
        }
        handler.post(() -> {
            pending.decrementAndGet();
            send(message);
        });
    }

    void close() {
        closed = true;
        handler.post(() -> {
            drop();
            thread.quitSafely();
        });
    }

    private void drop() {
        try {
            if (socket != null) {
                if (panels != null) {
                    socket.shutdownInput();         // a read that waits in read() ends; a close alone does not wake it
                }
                socket.close();
            }
        } catch (IOException ignored) {
            // gone
        }
        socket = null;
        out = null;
    }

    private boolean connect() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastAttempt < RETRY_MS) {
            return false;
        }
        lastAttempt = now;
        LocalSocket s = null;
        try {
            s = new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
            s.connect(new LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM));
            out = s.getOutputStream();
            socket = s;
            Log.i(TAG, "input: connected");
            if (panels != null) {
                read(s);
                if (foldLast >= 0) {
                    send(DuoLink.fold(foldLast));
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {
            try {
                if (s != null) {
                    s.close();
                }
            } catch (IOException ignored) {
                // gone
            }
            return false;
        }
    }

    /**
     * Sends one message. A connection of an engine that has ended since fails at its first write only: that message goes out again on
     * a new connection (nothing of it was taken: SEQPACKET). Dropped, the guest got a key's release without its press.
     */
    private void send(byte[] message) {
        for (int tries = 0; tries < 2; tries++) {
            if (socket == null && !connect()) {
                break;
            }
            try {
                out.write(message);
                out.flush();
                sent++;
                return;
            } catch (IOException e) {
                Log.i(TAG, "input: send failed (" + e.getMessage() + "), reconnecting");
                drop();
            }
        }
        dropped++;
    }

    private void report() {
        int full = droppedFull.getAndSet(0);
        if (sent != 0 || dropped != 0 || full != 0) {
            Log.i(TAG, "input: " + sent + " frames sent, " + (dropped + full) + " dropped in 5 s");
        }
        sent = 0;
        dropped = 0;
        if (!closed) {
            handler.postDelayed(this::report, REPORT_MS);
        }
    }
}
