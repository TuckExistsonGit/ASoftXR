package com.asoft.ios;

/** When a bottom sheet (Sheet) that is dragged down closes: no Android, so a JVM test checks it. */
final class SheetDrag {
    private SheetDrag() {}

    /** A drag that ended @dy px down on a sheet @h px high, moving at @vy px/s: far enough (over 28% of its height), or a downward fling. */
    static boolean closes(float dy, float h, float vy) {
        return dy > h * 0.28f || (vy > 1400f && dy > 0f);
    }
}
