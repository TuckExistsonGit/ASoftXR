package com.asoft.ios;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * What the rooted mode keeps on the phone, in its own preferences file: that root was allowed once, iOS 27's start
 * mode, the app version whose warnings the user has read, what the next start takes (the render size, the frame rate,
 * the frame counter, the mobile network), the marker of the image set root last listed, and a started session that nothing has accounted for
 * yet (RootedReturnNote).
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

    /** Written at once: the app is ended seconds after a start. */
    void sessionStarted(int bootCount, long epochSeconds) {
        p.edit().putInt("session_boot", bootCount).putLong("session_at", epochSeconds).remove("session_inplace").commit();
    }

    /** Android's framework came up again in the same boot: that session came back in place. */
    void sessionCameBackInPlace() {
        putBoolean("session_inplace", true);
    }

    boolean sessionBackInPlace() {
        return getBoolean("session_inplace");
    }

    void sessionSaid() {
        p.edit().remove("session_boot").remove("session_at").remove("session_inplace").apply();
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

    /** The app version (versionCode) whose warnings were read to the end; 0 = never. */
    int warningsRead() {
        return p.getInt("warnings", 0);
    }

    void setWarningsRead(int versionCode) {
        p.edit().putInt("warnings", versionCode).apply();
    }

    /** The word the next start takes (RootedLauncher.screen, one of RootedLauncher.RENDERS): the four below. */
    String render() {
        return RootedLauncher.screen(fast(), hz60(), fps(), cell());
    }

    /** As above for @s: macOS's takes its input switches too (RootedLauncher.macInput). */
    String render(HostedSystem s) {
        return s == HostedSystem.MACOS ? render() + RootedLauncher.macInput(macTrackpad(), macSpeed(), macKeyboard(), macKeyboardLook())
                : render();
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
    boolean fast() {
        return !"full".equals(p.getString("render", null));
    }

    void setFast(boolean v) {
        p.edit().putString("render", v ? "fast" : "full").apply();
    }

    /** iOS is told the panel runs at 60 Hz, so it draws at most 60 frames a second; false: the panel's own rate. */
    boolean hz60() {
        return getBoolean("hz60");
    }

    void setHz60(boolean v) {
        putBoolean("hz60", v);
    }

    /** The engine's frame counter: a line a second in its log of the session. */
    boolean fps() {
        return getBoolean("fps");
    }

    void setFps(boolean v) {
        putBoolean("fps", v);
    }

    /**
     * iOS gets the phone's modem and SIM (the engine's baseband=auto): signal, and what the port carries of calls, SMS and
     * mobile data. On until it is switched off; off is the engine's own default, with which iOS shows no signal at all.
     */
    boolean cell() {
        return p.getBoolean("cell", true);
    }

    void setCell(boolean v) {
        putBoolean("cell", v);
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
        return s.ios27() ? "image_stamp" : "image_stamp_" + s.id;
    }
}
