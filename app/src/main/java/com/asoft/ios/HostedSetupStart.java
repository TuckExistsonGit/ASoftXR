package com.asoft.ios;

import java.io.IOException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * What happens when Set up is tapped for a system that needs an answer first (macOS: its account). The checks run in one order, each only
 * when the ones before it passed, and nothing is changed by any of them: the phone's gate, the account decision (HostedMacAccount.decide:
 * a Data store that this setup's seed cannot be the seed of refuses at once), the kits (HostedKit.preflight: a kit that is not published
 * stops before the 13.7 GB, and before the user writes a password for it), and the free space. Only then does the form open, or the setup
 * start. No Android classes: HostedSetupStartTest runs it on a PC JVM with stand-ins for the phone's facts.
 */
final class HostedSetupStart {
    private HostedSetupStart() {}

    enum Kind {
        /** Stop with the words; nothing was changed. */
        STOP,
        /** Open the account form; the setup starts with what it gives. */
        ASK,
        /** Start the setup (the account is kept or the reference one). */
        GO
    }

    static final class Outcome {
        final Kind kind;
        /** STOP: the words. */
        final String words;

        Outcome(Kind kind, String words) {
            this.kind = kind;
            this.words = words;
        }

        @Override
        public String toString() {
            return kind + (words == null ? "" : ": " + words);
        }
    }

    /** The kits' check (HostedKit.preflight): an IOException's message is the words. */
    interface Preflight {
        void run() throws IOException;
    }

    /**
     * Runs the checks in order. @gate: the phone's problem or null; @decision: HostedMacAccount.decide; @preflight: the kits; @free and
     * @need: bytes. A STOP names which check stopped it by its own words.
     */
    static Outcome check(Supplier<String> gate, Supplier<HostedMacAccount.Decision> decision, Preflight preflight, LongSupplier free,
            LongSupplier need, HostedSystem system) {
        String why = gate.get();
        if (why != null) {
            return new Outcome(Kind.STOP, why);
        }
        HostedMacAccount.Decision d = decision.get();
        if (d.kind == HostedMacAccount.Kind.REFUSED) {
            return new Outcome(Kind.STOP, d.reason);
        }
        try {
            preflight.run();
        } catch (IOException e) {
            return new Outcome(Kind.STOP, String.valueOf(e.getMessage()));
        }
        long have = free.getAsLong(), want = need.getAsLong();
        if (have < want) {
            return new Outcome(Kind.STOP, HostedSetupWords.noRoom(have, want, "Set up"));
        }
        return new Outcome(d.kind == HostedMacAccount.Kind.ASK ? Kind.ASK : Kind.GO, null);
    }

    /**
     * What the service's run does before it fetches anything for a system that asks these questions, as the words of the IOException that
     * stops it, or null to go on: a whole set that no setup of this phone made is not started over; an account that was never asked for stops
     * the run (the form comes before the service); a refusal stops it. @wholeAndNotMine: the set is whole and the kernel step never ran
     * here; @needsAccount: the seed is not placed yet, so the account matters.
     */
    static String runRefusal(HostedSystem system, boolean wholeAndNotMine, boolean needsAccount, HostedMacAccount.Decision d) {
        if (wholeAndNotMine) {
            return system.name + " is already set up on this phone: a whole image set is there. Nothing was changed.";
        }
        if (needsAccount && d != null) {
            if (d.kind == HostedMacAccount.Kind.REFUSED) {
                return d.reason;
            }
            if (d.kind == HostedMacAccount.Kind.ASK) {
                return "Set up has not been given the " + system.device + "'s account yet: tap Set up and fill it in.";
            }
        }
        return null;
    }
}
