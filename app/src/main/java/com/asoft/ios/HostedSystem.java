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
    /** Its guest RAM in MiB on a phone where that fits and nothing else is chosen: the top of its default (HostedRam, HostedPrefs.ramMiB). */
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

    static final HostedSystem IOS27 = new HostedSystem("hosted27", "iOS 27", "iOS", "iPhone", "about 250", "hosted27", 4096);
    /**
     * macOS 27 (VirtualMac2,1): 4 GiB as its first runs on the S25 had (2026-11-30). It draws its desktop on the host GPU like
     * iOS 27 does (since 2026-12-01), without root and with it; the panel's Log is for the boot before that.
     */
    static final HostedSystem MACOS = new HostedSystem("hostedmac", "macOS", "macOS", "Mac", "about 500", "hostedmac", 4096);
    /**
     * watchOS 27.2 (24S118, Watch7,1): 3 GiB as its runs on the PC had, a 352 x 430 screen, rootless only, its set put into
     * files/hostedwatch from a PC (tools/watch/put-watch-set.sh). It runs on the one engine (libxnuhost.so), started the lean way
     * (own()). Its set carries no SystemOS and no AppOS (one OS volume).
     */
    static final HostedSystem WATCHOS = new HostedSystem("hostedwatch", "watchOS", "watchOS", "Apple Watch", "many", "hostedwatch", 3072);

    /**
     * iOS 16.7.16 (20H392, iPhone10,3, 1125 x 2436 @3x, plain arm64), the fourth: 3 GiB as its PC runs had, rootless only, its set
     * put into files/hosted16 from a PC (tools/ios16/put-ios16-set.sh). It runs on the one engine, which adds the iOS 16 boot
     * arguments for an image of build 20H392 (and nothing for another build). It has a SystemOS and an AppOS volume like iOS 27's
     * set, so the manifest lists the same five roles.
     */
    static final HostedSystem IOS16 = new HostedSystem("hosted16", "iOS 16", "iOS", "iPhone", "many", "hosted16", 3072);

    /**
     * The iPhone Duo (iPhone19,4, iOS 27.3 24C69): a system of its own beside iOS 27, with its own set, store, preferences and
     * logs in files/hostedduo; nothing of it is read from or written to files/hosted27. 4 GiB as its first runs on the S25 had
     * (2026-12-23), rootless only. It starts the way iOS 27 does (full()), with its own kernel and GPU plug-in from its set and the
     * settings of its cfg/duo.conf (HostedDuo). Set up makes its set from Apple's files (setup/hosted-duo.json); a whole set put in
     * files/hostedduo from a PC is used as it is.
     */
    static final HostedSystem DUO = new HostedSystem("hostedduo", "iPhone Duo", "iOS", "iPhone", "about 250", "hostedduo", 4096);

    /** The systems that have a setup, a kit or a store seed to talk about (the loops of HostedKit and HostedSetupText). */
    static final HostedSystem[] ALL = {IOS27, MACOS, WATCHOS, IOS16, DUO};
    /** Every system the hosted mode starts. */
    static final HostedSystem[] EVERY = {IOS27, MACOS, WATCHOS, IOS16, DUO};

    /** The system of @id; null for an unknown word, IOS27 for null (an intent or a stage from before macOS). */
    static HostedSystem of(String id) {
        if (id == null) {
            return IOS27;
        }
        for (HostedSystem s : EVERY) {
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

    boolean mac() {
        return this == MACOS;
    }

    /**
     * The file of its setup plan under assets/setup (and in the repository's setup/): hosted27.json, hostedmac.json, hosted-watch.json,
     * hosted16.json, hosted-duo.json (the id is the folder under files/; the watch's and the Duo's plan files have a dash).
     */
    String planFile() {
        return (watch() ? "hosted-watch" : duo() ? "hosted-duo" : id) + ".json";
    }

    boolean watch() {
        return this == WATCHOS;
    }

    boolean ios16() {
        return this == IOS16;
    }

    boolean duo() {
        return this == DUO;
    }

    /** The start of iOS 27's kind: its boot words, Wi-Fi, keyboard, GPU pool and frame rate (HostedRun.command): iOS 27 and the Duo. */
    boolean full() {
        return ios27() || duo();
    }

    /** It has a card of its own that asks no "with root or without": the lean systems and the Duo (HostedGuestPanel). */
    boolean guest() {
        return own() || duo();
    }

    /**
     * The lean start (no Wi-Fi, no keyboard or pointer, no render=fast, no GPU plug-in or depac of iOS 27's; the set's settings, the
     * phone's zone and the CPU layout of the PC runs): watchOS and iOS 16 (HostedRun.command, HostedService).
     */
    boolean own() {
        return watch() || ios16();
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
