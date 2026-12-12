package com.asoft.ios;

/**
 * What a hosted system's home card says about its SETUP: the state line, the one primary button and what the button does, for the
 * situations a phone without a finished set is in (macOS today; a card for another system can ask the same). Pure: no Android views and no
 * Context, so that the card now and the rebrand's HomeSystem later both call it (HostedSetupHomeTest). The card collects the Facts off the
 * UI thread and draws the Line; it asks nothing else about setup.
 *
 * line() answers null when the setup has nothing to say and the card's own states apply: the set is whole (a set made here, or copied from a
 * PC, shows as it always did) or something is there that is not whole and not a setup's (the card's old words say where it goes).
 */
final class HostedSetupHome {
    private HostedSetupHome() {}

    /** What the button does. */
    enum Action {
        /** No button. */
        NONE,
        /** Opens the setup page at the system's section: Set up, Resume and watching a run are all there. */
        OPEN_SETUP,
        /** Asks the phone's checks again. */
        CHECK
    }

    /** What the card knows, collected off the UI thread. */
    static final class Facts {
        HostedSystem system = HostedSystem.MACOS;
        /** The first check has not come back. */
        boolean checking;
        /** Why this phone cannot run the system now (HostedGate's words); null when it can. */
        String gate;
        /** This build has no plan for the system (assets/setup/<id>.json). */
        boolean noPlan;
        /** HostedImage.check: the set is whole (made here or copied from a PC). */
        boolean setWhole;
        /** The check's words when it is not whole. */
        String imageProblem = "";
        /** A setup of this system was begun here and has not finished (PhoneSetupHosted.started). */
        boolean started;
        /** SetupService runs (or holds) a setup or an update of this system. */
        boolean running, paused, updating;
        /** The service's "step 3 of 8, 42%", or null. */
        String progress;
        /** The setup of this system stopped with an error (its plain words). */
        String error;
    }

    /** How the card colours the state's dot. */
    enum Tone { PLAIN, WORKING, BAD }

    /** The card's setup line: the state in a few words, what is to know after it, the one button. */
    static final class Line {
        final String status, detail, button;
        final Tone tone;
        final Action action;
        /** The button takes a tap. */
        final boolean buttonOn;

        Line(String status, String detail, Tone tone, String button, Action action, boolean buttonOn) {
            this.status = status;
            this.detail = detail;
            this.tone = tone;
            this.button = button;
            this.action = action;
            this.buttonOn = buttonOn;
        }

        /** The whole line as one sentence (the rebrand's one state line). */
        String text() {
            return detail.isEmpty() ? status : status + ": " + detail;
        }

        boolean hasButton() {
            return action != Action.NONE;
        }
    }

    static final String NOT_SET_UP = "Not set up on this phone";
    static final String SET_UP = "Set up", RESUME = "Resume", OPEN = "Open", CHECK_AGAIN = "Check again";

    /** The setup's line for @f, or null when the card's own states apply (the set is whole, or a set is there that setup did not make). */
    static Line line(Facts f) {
        if (f.running) {
            String what = (f.updating ? "Updating " : "Setting up ") + f.system.name + (f.paused ? ", paused" : "");
            return new Line(what, f.progress != null && !f.updating ? f.progress : "", Tone.WORKING, OPEN, Action.OPEN_SETUP, true);
        }
        if (f.checking || f.setWhole) {
            return null;
        }
        if (f.error != null && f.started) {
            return new Line("The setup stopped", HostedCard.first(f.error), Tone.BAD, OPEN, Action.OPEN_SETUP, true);
        }
        if (f.started) {
            return new Line("The setup is not finished", "", Tone.PLAIN, RESUME, Action.OPEN_SETUP, true);
        }
        if (f.noPlan) {
            return new Line(HostedSetupWords.noSetup(f.system), "", Tone.PLAIN, "", Action.NONE, false);
        }
        if (f.gate != null) {
            // the phone cannot run it: the gate's words, as the system's own card says them, and a way to ask again
            return new Line("Not ready", HostedCard.first(f.gate), Tone.PLAIN, CHECK_AGAIN, Action.CHECK, true);
        }
        if (f.imageProblem.startsWith(HostedSetupText.NOTHING)) {
            return new Line(NOT_SET_UP, "", Tone.PLAIN, SET_UP, Action.OPEN_SETUP, true);
        }
        // something is in the image folder that is not a whole set and not a setup's: the card's old words say where it goes
        return null;
    }

    /**
     * Whether a set is one this phone made, for macOS (so that an update may be offered): the kernel this phone made (kernel.made,
     * HostedSetupCore.madeKernel) is the one the set's manifest lists. A set copied from a PC, one whose kernel was replaced and one
     * with a brought kernel are not: they are never updated, whatever the step markers say.
     */
    static boolean madeHere(String madeKernelSha256, HostedCurrency.SetFacts set) {
        return madeKernelSha256 != null && set != null && set.problem == null && set.kernel != null
                && madeKernelSha256.equalsIgnoreCase(set.kernel.sha256);
    }
}
