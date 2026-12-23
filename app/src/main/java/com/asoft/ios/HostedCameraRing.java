package com.asoft.ios;

import java.nio.ByteBuffer;

/** cpp/camera/camlink.c: the pictures' shared memory that the engine reads, and the messages beside it (HostedCamera). */
final class HostedCameraRing {
    private HostedCameraRing() {}

    static {
        System.loadLibrary("xhscreen");
    }

    /** A new ring, 0 when there is no memory for it. */
    static native long create();

    static native int fd(long ring);

    /** One picture; 0 or an errno. */
    static native int put(long ring, ByteBuffer y, ByteBuffer cb, ByteBuffer cr, int yStride, int cStride, int cStep, int width, int height,
            long sequence, long timestampNs, int role, int orientation, int fps);

    /** Empties the ring: no picture stays in it. */
    static native void clear(long ring);

    static native void close(long ring);

    /** One message (HostedCameraWire), never waiting; 0 or an errno. */
    static native int send(int fd, byte[] message);
}
