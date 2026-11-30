package com.asoft.ios;

/**
 * A system the hosted XNU mode (xnuhost) runs: iOS 27, whose set Set up makes in files/hosted27, or macOS, whose set is copied
 * into files/hostedmac by hand (a macOS 27 restore image made into a OneiOS image set on a PC: its own kernel collection,
 * device tree and xnuhost.conf with task-va=macos are in the set, so the engine's command line is the same as iOS 27's). One
 * hosted system runs at a time (HostedService). The id is the folder under the app's files and the word the rooted mode's
 * stage keeps in bin/guest.set (R-14.13); everything iOS 27's own (its setup, the update of its pins, the seed question, the
 * crash records and works report under number 127) stays with IOS27.
 */
final class HostedSystem {
    /** The folder under files/, and the stage's guest.set word. */
    final String id;
    /** What the screens call it. */
    final String name;
    /** The preference file of its run lines (HostedPrefs: the last end, the run marker, the last start's first picture). */
    final String prefs;
    /** Its guest RAM in MiB when the system fixes it (0: the user's choice, HostedPrefs.ramMiB). */
    final int ramMiB;

    private HostedSystem(String id, String name, String prefs, int ramMiB) {
        this.id = id;
        this.name = name;
        this.prefs = prefs;
        this.ramMiB = ramMiB;
    }

    static final HostedSystem IOS27 = new HostedSystem("hosted27", "iOS 27", "hosted27", 0);
    /**
     * macOS 27 (VirtualMac2,1): 4 GiB as its first runs on the S25 had (2026-11-30); it has no picture yet (its Metal plug-in is
     * not built), so the screen shows what xnuhost draws, and a run is followed by its log.
     */
    static final HostedSystem MACOS = new HostedSystem("hostedmac", "macOS", "hostedmac", 4096);

    static final HostedSystem[] ALL = {IOS27, MACOS};

    /** The system of @id; null for an unknown word, IOS27 for null (an intent or a stage from before macOS). */
    static HostedSystem of(String id) {
        if (id == null) {
            return IOS27;
        }
        for (HostedSystem s : ALL) {
            if (s.id.equals(id)) {
                return s;
            }
        }
        return null;
    }

    boolean ios27() {
        return this == IOS27;
    }

    @Override
    public String toString() {
        return id;
    }
}
