package com.asoft.ios;

/**
 * One part of a picture pack played by the clock, as numbers: which frames show at {@code q} (0 to 1) of it. No Android
 * classes. The part's frames sample it from its start to one step before its end; the pack's last frame is the end
 * picture, which stays once the part has played. Used for the rootless "after", the rooted "away" and the way back.
 */
final class BootClip {
    private final int pack, first, count, last;
    private final long durationMs;

    private int a, b, c;
    private float fraction;

    /** {@code first}, {@code count} and {@code durationMs} of the part; {@code last}: its end picture: a frame after the part, or its first one (a loop). */
    BootClip(int pack, int first, int count, long durationMs, int last) {
        if (count < 1 || durationMs < 1 || first < 0 || (last < first + count && last != first)) {
            throw new IllegalArgumentException("clip");
        }
        this.pack = pack;
        this.first = first;
        this.count = count;
        this.durationMs = durationMs;
        this.last = last;
        set(0.0);
    }

    long durationMs() {
        return durationMs;
    }

    /** Takes the frames for {@code q} of the part: below 0 is its start, 1 and over is the last frame. */
    void set(double q) {
        if (q >= 1.0) {
            a = b = c = BootFrames.id(pack, last);
            fraction = 0f;
            return;
        }
        double at = Math.max(0.0, q) * count;
        int k = Math.min(count - 1, (int) Math.floor(at));
        int next = k + 1 < count ? first + k + 1 : last;
        a = BootFrames.id(pack, first + k);
        b = BootFrames.id(pack, next);
        c = BootFrames.id(pack, next == last ? last : next + 1 < first + count ? next + 1 : last);
        fraction = (float) (at - Math.floor(at));
    }

    int frameA() {
        return a;
    }

    int frameB() {
        return b;
    }

    int frameAhead() {
        return c;
    }

    float fraction() {
        return fraction;
    }
}
