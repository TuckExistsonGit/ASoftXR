package com.asoft.ios;

import java.io.IOException;
import java.util.List;

/** What a setup reports to its service while it runs (SetupService implements it; the hosted setups call it). */
interface SetupProgress {
    /** @step is a step of the setup, @pct its progress (-1: unknown), @text what it does now. */
    void step(String step, int pct, String text);

    /** The download's members (with their bytes so far) and the fetcher (speed, connections). */
    void fetch(List<IpswFetch.Item> items, IpswFetch f);

    void log(String line);

    /**
     * The step waits (a decrypt between clusters) for the phone to cool down or for the charger: @note says why
     * (HoldRule.Hold.note) for the screens and the notification; null when it goes on. The helper VM's holds do
     * not come here (SetupService's Helper.hold sets the same state itself).
     */
    default void hold(String note) {
    }

    /**
     * Called between two steps, when the next one is about to start (and only if it will run): the setup may ask for a
     * pause there ("Pause after this step") by throwing IOException("stopped") after it has set its pause. Nothing is
     * running at that moment, so nothing is stopped or held.
     */
    default void between() throws IOException {
    }
}
