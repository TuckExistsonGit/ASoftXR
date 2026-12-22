package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the apples of the first run's tree hang (assets/boot/boot-orchard.track, written with the frames by
 * tools/boot-anim/render_packs.py): the frames carry no apples, because which of them ripen depends on the phone. A place is x and
 * y of the stalk's top and the size of one scene unit, all in 1/1000 of the ring's radius from the picture's middle, as the
 * pack's box is. "hook X Y S": the four at the end, in the order of OnboardingPick's systems on the tree ({@link OrchardStage}).
 * "at FRAME X Y S": the first apple on its way from the jar to its bough. No Android classes: a JVM test covers it.
 */
final class OrchardTrack {
    static final int HOOKS = 4;

    private final float[][] hooks;
    private final float[][] at;

    private OrchardTrack(float[][] hooks, float[][] at) {
        this.hooks = hooks;
        this.at = at;
    }

    /** The track in @text for a pack of @frames frames, or null when a line or a place is wrong or missing. */
    static OrchardTrack parse(String text, int frames) {
        if (text == null || frames < 1) {
            return null;
        }
        List<float[]> hooks = new ArrayList<>();
        float[][] at = new float[frames][];
        try {
            for (String line : text.split("\n")) {
                String[] w = line.trim().split(" ");
                if (w.length == 4 && w[0].equals("hook")) {
                    hooks.add(place(w, 1));
                } else if (w.length == 5 && w[0].equals("at")) {
                    at[Integer.parseInt(w[1])] = place(w, 2);
                } else if (!line.trim().isEmpty()) {
                    return null;
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        return hooks.size() == HOOKS ? new OrchardTrack(hooks.toArray(new float[0][]), at) : null;
    }

    private static float[] place(String[] w, int from) {
        return new float[] {Float.parseFloat(w[from]), Float.parseFloat(w[from + 1]), Float.parseFloat(w[from + 2])};
    }

    /** Where apple @i hangs once the tree stands: {x, y, unit}. Not to be written to. */
    float[] hook(int i) {
        return hooks[i];
    }

    /** The first apple's place between frames @a and @b into @out; false where it is not there yet. */
    boolean first(int a, int b, float fraction, float[] out) {
        float[] p = a >= 0 && a < at.length ? at[a] : null, q = b >= 0 && b < at.length ? at[b] : null;
        if (p == null && q == null) {
            return false;
        }
        if (p == null) {
            // it comes out of nothing on its first frame
            p = new float[] {q[0], q[1], 0f};
        }
        if (q == null) {
            q = p;
        }
        for (int i = 0; i < 3; i++) {
            out[i] = p[i] + (q[i] - p[i]) * fraction;
        }
        return true;
    }
}
