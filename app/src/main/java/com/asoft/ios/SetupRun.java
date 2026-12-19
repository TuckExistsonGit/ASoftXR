package com.asoft.ios;

import java.util.Locale;

/**
 * What the setup's ring page says (DESIGN.md "Setup"): a title, what the setup does now, how much is left (only when the code
 * knows it), the ring's fill, and the one button. A stall (no internet, waiting for Wi-Fi, paused, held for heat, stopped by an
 * error) is a title, what will happen, and the one button. Pure: no Android, so SetupRunTest covers it; SetupRunPage draws it
 * from SetupService.state and the step lists (SetupState.Plan). The sentences are the ones the setup screens already used.
 */
final class SetupRun {
    private SetupRun() {}

    /** What the page is told. */
    static final class Input {
        /** "iOS 27", "iOS 16", "iOS 26", "watchOS" or "iOS 26 and watchOS". */
        String name = "";
        boolean running, paused, held, waitingForNetwork, waitingForWifi, pauseAfter;
        String holdNote, error, text = "";
        /** The step's percent, -1 for none. */
        int pct = -1;
        /** 1-based place of the step that runs among m steps; 0 when the list is not known. */
        int n, m;
        /** The download: bytes got of size, and its speed in MB/s (0 when it is not running). */
        long got, size;
        double mbps;
        /** The primary button's word from the setup's own logic (PauseAfter.label): "Pause", "Resume", "Pause after this step" ... */
        String buttonWord = "Pause";
    }

    /** What the page shows. */
    static final class Model {
        String title = "", now = "", left = "", button = "", centre = "";
        /** Ring fill in parts, 0 to 10. */
        float ring;
        /** The state is a stall: its button is the white capsule; while it works the button is the quiet outline. */
        boolean stall;
        /** The download waits for Wi-Fi because the user's switch says so: the page offers mobile data right there. */
        boolean wifiWait;
    }

    static Model of(Input in) {
        Model m = new Model();
        float overall = in.m > 0 ? Math.min(1f, (Math.max(0, in.n - 1) + Math.max(0, in.pct) / 100f) / in.m) : 0f;
        m.ring = overall * SetupRing.PARTS;
        int percent = Math.round(overall * 100);
        m.centre = in.m > 0 ? percent + "%" : "";
        if (!in.running && in.error != null) {
            m.title = "It stopped";
            m.now = in.error;
            m.button = "Try again";
            m.stall = true;
            m.centre = in.m > 0 ? percent + "%" : "";
            return m;
        }
        if (in.running && in.waitingForNetwork) {
            m.title = "No internet";
            m.now = "It goes on by itself when the phone is online again.";
            m.stall = true;
            m.centre = "Waiting";
        } else if (in.running && in.waitingForWifi) {
            m.title = "Waiting for Wi-Fi";
            m.now = "Download on Wi-Fi only is on. It goes on by itself on Wi-Fi.";
            m.stall = true;
            m.wifiWait = true;
            m.centre = "Waiting";
        } else if (in.running && in.held) {
            m.title = "On hold";
            m.now = in.holdNote != null ? in.holdNote
                    : in.paused ? "Paused." : "The phone is hot. It goes on by itself when it cools down.";
            m.stall = true;
            m.centre = "Paused";
        } else if (in.running && in.paused) {
            m.title = "Paused";
            m.now = "What came stays. Resume goes on from there.";
            m.stall = true;
            m.centre = "Paused";
        } else {
            m.title = "Getting " + in.name;
            m.now = in.pauseAfter ? PauseAfter.PENDING_TEXT : in.text == null || in.text.isEmpty() ? "Working" : in.text;
            if (in.size > 0 && in.mbps > 0) {
                m.left = String.format(Locale.ROOT, "%s of %s · about %s left", gb(in.got), gb(in.size), minutes((in.size - in.got) / 1e6 / in.mbps));
            } else if (in.m > 0) {
                m.left = "Step " + in.n + " of " + in.m;
            }
        }
        m.button = in.buttonWord;
        return m;
    }

    static String gb(long b) {
        return b >= 1e9 ? String.format(Locale.ROOT, "%.1f GB", b / 1e9)
                : b >= 1e6 ? String.format(Locale.ROOT, "%.0f MB", b / 1e6) : String.format(Locale.ROOT, "%.0f KB", b / 1e3);
    }

    /** "less than a minute", "40 min", "1 h 5 min". */
    static String minutes(double s) {
        if (s < 60) {
            return "a minute";
        }
        long m = Math.round(s / 60);
        return m < 60 ? m + " min" : (m / 60) + " h " + (m % 60) + " min";
    }

    /** The part of the ring that is filled by @value (0 to 10 parts) for part @i: 0 to 1. */
    static float partShare(float value, int i) {
        return Math.max(0f, Math.min(1f, value - i));
    }
}
