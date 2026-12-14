package com.asoft.ios;

/**
 * The numbers the app's records give the systems an older version ran in QEMU (iOS 16, iOS 26, watchOS): a record of one
 * of those runs, kept in files/run, is still read and shown by Logs. This version runs none of them; the hosted systems have
 * their own numbers (HostedService.OS).
 */
final class GuestOs {
    private GuestOs() {}

    static final int IOS16 = 16, IOS26 = 26, WATCH = 27;

    /** What the screens call @os. */
    static String osName(int os) {
        return os == WATCH ? "watchOS" : "iOS " + os;
    }
}
