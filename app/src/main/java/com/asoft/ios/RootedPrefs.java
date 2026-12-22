package com.asoft.ios;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * What the rooted mode keeps on the phone, in its own preferences file: that root was allowed once, iOS 27's start
 * mode, the app version whose warnings the user has read, what the next start takes (the render size, the frame rate,
 * the frame counter, the mobile network: one set for each system, see {@link #key}), the marker of the image set root last listed,
 * a started session that nothing has accounted for yet, with the system it started (RootedReturnNote), and when a session was last
 * started and the how-did-it-go report last opened (PortStatusReport).
 */
final class RootedPrefs {
    private final SharedPreferences p;

    RootedPrefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("rooted", Context.MODE_PRIVATE);
    }

    private boolean getBoolean(String key) {
        return p.getBoolean(key, false);
    }

    private void putBoolean(String key, boolean value) {
        p.edit().putBoolean(key, value).apply();
    }

    /** A rooted session was started and nothing has said yet how it ended. */
    boolean sessionPending() {
        return p.contains("session_boot");
    }

    /** The phone's boot count when that session was started. */
    int sessionBootCount() {
        return p.getInt("session_boot", 0);
    }

    /** When it was started, in epoch seconds: a return recorded before that is an earlier session's. */
    long sessionAt() {
        return p.getLong("session_at", 0);
    }

    /**
     * Written at once: the app is ended seconds after a start. @s is the system that was started: the notice after the session
     * names it (the return's own lines say nothing about which guest ran, and the stage's guest.set is root's to read).
     */
    void sessionStarted(int bootCount, long epochSeconds, HostedSystem s) {
        sessionStarted(bootCount, epochSeconds, s, false);
    }

    /** The same; @madeUp: the phone's port for this start was one the app made up (MadePort), which the app asks about by itself afterwards. */
    void sessionStarted(int bootCount, long epochSeconds, HostedSystem s, boolean madeUp) {
        p.edit().putInt("session_boot", bootCount).putLong("session_at", epochSeconds).putLong("last_start_at", epochSeconds)
                .putString("session_system", s.id).putString("last_session_system", s.id)
                .putBoolean("last_start_madeup", madeUp).remove("session_inplace").commit();
    }

    /** The last start was made with a made-up port. */
    boolean lastStartMadeUp() {
        return getBoolean("last_start_madeup");
    }

    /** The start (its lastStartAt) that "How did it go?" was asked about by itself, answered or put off with "Not now"; 0 = none. */
    long askedFor() {
        return p.getLong("asked_for", 0);
    }

    void setAskedFor(long lastStartAt) {
        p.edit().putLong("asked_for", lastStartAt).apply();
    }

    /** The made-up port the person accepted, as MadeUp.encode wrote it; "" = none. */
    String madeUp() {
        return p.getString("made_up", "");
    }

    void setMadeUp(String encoded) {
        p.edit().putString("made_up", encoded == null ? "" : encoded).apply();
    }

    /**
     * When a rooted session was last started on this phone, in epoch seconds; 0 = never. Kept after the session is accounted
     * for (sessionSaid), and also when the start failed: the how-did-it-go report is for both.
     */
    long lastStartAt() {
        return p.getLong("last_start_at", 0);
    }

    /** When the how-did-it-go report was last opened on GitHub, in epoch seconds; 0 = never. */
    long reportedAt() {
        return p.getLong("reported_at", 0);
    }

    void setReported(long epochSeconds) {
        p.edit().putLong("reported_at", epochSeconds).apply();
    }

    /** The key of the last rooted session that got a crash record (RootedEnd.keyOf); "" = none yet. */
    String endRecorded() {
        return p.getString("end_recorded", "");
    }

    void setEndRecorded(String key) {
        p.edit().putString("end_recorded", key == null ? "" : key).commit();
    }

    /** The system of the session that is unaccounted for; iOS 27 when the record has none (an older build's start was iOS 27's). */
    HostedSystem sessionSystem() {
        return systemOf("session_system");
    }

    /**
     * The system of the last session this app started, kept after the notice has been said (the page's "Most recent session"
     * names the system by it); iOS 27 when none is kept, as for a start an older build made.
     */
    HostedSystem lastSessionSystem() {
        return systemOf("last_session_system");
    }

    private HostedSystem systemOf(String key) {
        HostedSystem s = HostedSystem.of(p.getString(key, null));
        return s == null ? HostedSystem.IOS27 : s;
    }

    /** Android's framework came up again in the same boot: that session came back in place. */
    void sessionCameBackInPlace() {
        putBoolean("session_inplace", true);
    }

    boolean sessionBackInPlace() {
        return getBoolean("session_inplace");
    }

    void sessionSaid() {
        p.edit().remove("session_boot").remove("session_at").remove("session_inplace").remove("session_system").apply();
    }

    /** Root was allowed at least once (the entry stays on home even where the su file is hidden again). */
    boolean grantedBefore() {
        return getBoolean("granted");
    }

    void setGranted(boolean v) {
        putBoolean("granted", v);
    }

    /**
     * iOS 27's start mode as the first Start's question or the panel's switch left it: the word of a [StartChoice.Mode]
     * ("rooted", "rootless"), "" when it was never chosen.
     */
    String startMode() {
        return p.getString("start_mode", "");
    }

    void setStartMode(String word) {
        p.edit().putString("start_mode", word == null ? "" : word).apply();
    }

    /**
     * A rooted copy (the stage) was seen on this phone: root's status said so. Cleared when it is removed. The app cannot see
     * the stage without root, so this is what it knows without asking.
     */
    boolean stageMade() {
        return getBoolean("stage_made");
    }

    void setStageMade(boolean v) {
        putBoolean("stage_made", v);
    }

    /** A rooted copy is recorded: seen by a status, or an image set (iOS 27's or macOS's) was listed for it (an earlier version did not keep the first). */
    boolean stageKnown() {
        return stageMade() || !imageStamp().isEmpty() || !imageStamp(HostedSystem.MACOS).isEmpty();
    }

    /** The app version (versionCode) whose warnings were read to the end; 0 = never. */
    int warningsRead() {
        return p.getInt("warnings", 0);
    }

    void setWarningsRead(int versionCode) {
        p.edit().putInt("warnings", versionCode).apply();
    }

    /**
     * The word the next start of @s takes (RootedLauncher.screen, one of RootedLauncher.RENDERS): the four below, @s's own.
     * macOS's takes its input switches too (RootedLauncher.macInput).
     */
    String render(HostedSystem s) {
        String screen = RootedLauncher.screen(fast(s), hz60(s), fps(s), cell(s), !ramLock(s), coverScreen(), !fastMemory(s));
        return s == HostedSystem.MACOS ? screen + RootedLauncher.macInput(macTrackpad(), macSpeed(), macKeyboard(), macKeyboardLook())
                : screen;
    }

    /**
     * The key of a setting that each system keeps for itself (the render size, the frame rate, the frame counter, the mobile
     * network): iOS 27's keeps the name it always had, another system's has its id after it, as the image stamp's does.
     */
    static String key(String base, HostedSystem s) {
        return s.keyed(base);
    }

    /**
     * Before @s's first read of a per-system setting: a system other than iOS 27 starts with the value iOS 27's has then (these
     * were one set for both), written as its own, so that a change on either side does not move the other. @dflt is what
     * reading gave while nothing was kept.
     */
    private void own(String base, HostedSystem s, Object dflt) {
        if (s.ios27()) {
            return;
        }
        Object first = PrefsCarry.inherit(p.getAll(), key(base, s), p.getAll(), base, dflt);
        if (first != null) {
            SharedPreferences.Editor e = p.edit();
            HostedShared.put(e, key(base, s), first);
            e.apply();
        }
    }

    /** The speed slider's ends and step, in percent. */
    static final int MAC_SPEED_MIN = 40, MAC_SPEED_MAX = 300, MAC_SPEED_STEP = 10;

    /** macOS starts with the panel as a trackpad; off (the default): you touch what you want to click. */
    boolean macTrackpad() {
        return getBoolean("mac_trackpad");
    }

    void setMacTrackpad(boolean v) {
        putBoolean("mac_trackpad", v);
    }

    /** The trackpad's pointer speed in percent, within the slider's ends. */
    int macSpeed() {
        return speedWithin(p.getInt("mac_trackpad_speed", 100));
    }

    void setMacSpeed(int percent) {
        p.edit().putInt("mac_trackpad_speed", speedWithin(percent)).apply();
    }

    static int speedWithin(int percent) {
        return Math.max(MAC_SPEED_MIN, Math.min(MAC_SPEED_MAX, percent));
    }

    /** macOS has a keyboard on its screen, behind a round button. */
    boolean macKeyboard() {
        return p.getBoolean("mac_keyboard", true);
    }

    void setMacKeyboard(boolean v) {
        putBoolean("mac_keyboard", v);
    }

    /** The screen keyboard's look: 'a' silver, 'b' black, 'c' glass (the default). */
    char macKeyboardLook() {
        String kept = p.getString("mac_keyboard_look", "c");
        return "a".equals(kept) || "b".equals(kept) ? kept.charAt(0) : 'c';
    }

    void setMacKeyboardLook(char look) {
        p.edit().putString("mac_keyboard_look", String.valueOf(look)).apply();
    }

    /**
     * The render size: fast (two thirds of each side, @2x) or full. Kept as the word "fast" or "full", as before. Fast until
     * the user chooses full: about half of the GPU's work for a frame, and a cooler phone.
     */
    boolean fast(HostedSystem s) {
        own("render", s, "fast");
        return !"full".equals(p.getString(key("render", s), null));
    }

    void setFast(HostedSystem s, boolean v) {
        p.edit().putString(key("render", s), v ? "fast" : "full").apply();
    }

    /**
     * The guest is told the panel runs at 60 Hz, so it draws at most 60 frames a second; false: the panel's own rate. macOS
     * starts at 60 Hz until it is switched (see hz60Default); the others take iOS 27's choice, off until it is switched.
     */
    boolean hz60(HostedSystem s) {
        if (s == HostedSystem.MACOS) {
            Boolean once = macHz60Once(p.getAll());
            if (once != null) {
                p.edit().putBoolean(key("hz60", s), once).putBoolean(MAC_HZ60_SET, true).apply();
                return once;
            }
            return p.getBoolean(key("hz60", s), hz60Default(s));
        }
        own("hz60", s, Boolean.FALSE);
        return p.getBoolean(key("hz60", s), hz60Default(s));
    }

    /**
     * What a system's frame rate is until it is switched. macOS: 60 Hz. Its 3120x1440 frame at the panel's 120 Hz drew
     * about a quarter more power once warm, the case ended 2.8 C hotter and the guest used 40 % more CPU (S25 Ultra,
     * the same 15 minutes of pointer moves, 2026-12-21). The others: the panel's rate, as always.
     */
    static boolean hz60Default(HostedSystem s) {
        return s == HostedSystem.MACOS;
    }

    /** The line under the frame rate's switch: macOS's warns of the panel's rate, since 60 Hz is its default. */
    static String frameRateLine(HostedSystem s) {
        return s == HostedSystem.MACOS
                ? "60 Hz by default. The panel's rate can make the phone much hotter and use much more battery"
                : "60 Hz: at most 60 frames a second, less heat and battery";
    }

    /** Marks that macOS's frame rate was set to its 60 Hz default once (macHz60Once). */
    static final String MAC_HZ60_SET = "hz60_mac_default_set";

    /**
     * Once per install, before macOS's first read: macOS's frame rate becomes its default (60 Hz). Builds before this one
     * wrote iOS 27's value (off) as macOS's own at its first read, so a kept "off" says nothing about a choice. Returns the
     * value to write, or null when that was done already (afterwards the switch is the user's).
     */
    static Boolean macHz60Once(java.util.Map<String, ?> all) {
        return all.containsKey(MAC_HZ60_SET) ? null : hz60Default(HostedSystem.MACOS);
    }

    void setHz60(HostedSystem s, boolean v) {
        p.edit().putBoolean(key("hz60", s), v).apply();
    }

    /** The engine's frame counter: a line a second in its log of the session. */
    boolean fps(HostedSystem s) {
        own("fps", s, Boolean.FALSE);
        return p.getBoolean(key("fps", s), false);
    }

    void setFps(HostedSystem s, boolean v) {
        p.edit().putBoolean(key("fps", s), v).apply();
    }

    /**
     * The guest gets the phone's modem and SIM (the engine's baseband=auto): signal, and what the port carries of calls, SMS and
     * mobile data. On until it is switched off; off is the engine's own default, with which iOS shows no signal at all.
     */
    boolean cell(HostedSystem s) {
        own("cell", s, Boolean.TRUE);
        return p.getBoolean(key("cell", s), true);
    }

    void setCell(HostedSystem s, boolean v) {
        p.edit().putBoolean(key("cell", s), v).apply();
    }

    /**
     * The engine keeps the guest's RAM out of the phone's swap (the session script's ASOFT_RAM_LOCK=1; the engine takes the lock
     * only while the phone's free memory covers it and gives it up for good under 200 MiB). On until it is switched off, as
     * every session had it before there was a switch; off for a guest the lock starves: a 6 GiB macOS with the lock was ended
     * by the kernel for want of memory about 2 minutes in (S25 Ultra, 2026-12-14). Each system has its own.
     */
    boolean ramLock(HostedSystem s) {
        return p.getBoolean(key("ram_lock", s), true);
    }

    void setRamLock(HostedSystem s, boolean v) {
        p.edit().putBoolean(key("ram_lock", s), v).apply();
    }

    /**
     * @s's "Fast memory": 16 KiB pages and iOS 27's cache file. On until it is switched off (the word's ",nofastmem"); each system
     * has its own, and the mode without root keeps its own switches (HostedPrefs.fastMemory).
     */
    boolean fastMemory(HostedSystem s) {
        return p.getBoolean(key("fast_memory", s), true);
    }

    void setFastMemory(HostedSystem s, boolean v) {
        p.edit().putBoolean(key("fast_memory", s), v).apply();
    }

    /** The marker of the image set root last listed ({@link RootedRuntime#imageStamp}); "" = never kept. */
    String imageStamp() {
        return imageStamp(HostedSystem.IOS27);
    }

    void setImageStamp(String v) {
        setImageStamp(HostedSystem.IOS27, v);
    }

    /** The same for @s's set: the stage keeps one pair of image lists a system (R-14.13). */
    String imageStamp(HostedSystem s) {
        return p.getString(stampKey(s), "");
    }

    void setImageStamp(HostedSystem s, String v) {
        p.edit().putString(stampKey(s), v == null ? "" : v).apply();
    }

    private static String stampKey(HostedSystem s) {
        return key("image_stamp", s);
    }

    /**
     * A folding phone's cover screen shows the guest instead of the inner one (the start's word ,cover): the display helper
     * takes the smaller of the phone's panels and the engine the touch panel of that shape. Off until chosen, and one choice
     * for every system: it is about the phone. Never run on a folding phone so far (2026-12-16).
     */
    boolean coverScreen() {
        return getBoolean("cover_screen");
    }

    void setCoverScreen(boolean v) {
        putBoolean("cover_screen", v);
    }
}
