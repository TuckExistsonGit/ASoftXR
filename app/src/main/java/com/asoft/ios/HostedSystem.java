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
    /** What a sentence calls it when "iOS 27" would be more than it needs: "iOS" or "macOS". */
    final String shortName;
    /** What its data belongs to, as the erase and the store's refusals say it: "iPhone" or "Mac". */
    final String device;
    /**
     * How many tasks of its own the system runs as processes of this app, as the limit's words say it ("about 250"): every
     * one of its tasks is a child process, which is what Android's child process limit counts (HostedLimitText).
     */
    final String taskProcesses;
    /** The preference file of its run lines (HostedPrefs: the last end, the run marker, the last start's first picture). */
    final String prefs;
    /** Its guest RAM in MiB when the system fixes it (0: the user's choice, HostedPrefs.ramMiB). */
    final int ramMiB;

    private HostedSystem(String id, String name, String shortName, String device, String taskProcesses, String prefs, int ramMiB) {
        this.id = id;
        this.name = name;
        this.shortName = shortName;
        this.device = device;
        this.taskProcesses = taskProcesses;
        this.prefs = prefs;
        this.ramMiB = ramMiB;
    }

    static final HostedSystem IOS27 = new HostedSystem("hosted27", "iOS 27", "iOS", "iPhone", "about 250", "hosted27", 0);
    /**
     * macOS 27 (VirtualMac2,1): 4 GiB as its first runs on the S25 had (2026-11-30). It draws its desktop on the host GPU like
     * iOS 27 does (since 2026-12-01), without root and with it; the panel's Log is for the boot before that.
     */
    static final HostedSystem MACOS = new HostedSystem("hostedmac", "macOS", "macOS", "Mac", "about 500", "hostedmac", 4096);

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

    /** The id of its notification channel (HostedService): iOS 27's is "hosted" as it was, another system's has its id after it. */
    String channelId() {
        return keyed("hosted");
    }

    boolean ios27() {
        return this == IOS27;
    }

    /**
     * @base as this system's own name for it: iOS 27 keeps @base as it always was (a preference key, a notification channel's id),
     * another system's has its id after it ("image_stamp_hostedmac"), so that one rule makes every per-system name.
     */
    String keyed(String base) {
        return ios27() ? base : base + "_" + id;
    }

    @Override
    public String toString() {
        return id;
    }
}
