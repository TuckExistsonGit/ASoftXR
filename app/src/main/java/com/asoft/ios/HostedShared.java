package com.asoft.ios;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The hosted mode's preference file for what belongs to the phone or to the mode, not to one system: the record of Android's child
 * process limit (HostedPhantomAccess), the engine self-test's kept answer (HostedDevice) and the small window's two switches
 * (HostedPrefs). These were in iOS 27's own file ("hosted27") while iOS 27 was the only system; macOS shares them, so they have
 * a file of their own now ("hosted"). {@link #prefs} copies what an older install has in "hosted27" the first time it is
 * asked, before anything reads or writes these keys (PrefsCarry decides what), and writes the copy with commit: the phantom
 * record is what puts the phone's old limit back, and losing it would leave the limit lifted for good.
 */
final class HostedShared {
    private HostedShared() {}

    /** The file's name. */
    static final String FILE = "hosted";
    private static final String OLD = "hosted27";
    private static final Object LOCK = new Object();

    /** The keys that moved, in the old file under the same names. */
    static final List<String> KEYS = Arrays.asList(
            HostedPhantomAccess.APPLIED, HostedPhantomAccess.BEFORE_MONITOR, HostedPhantomAccess.BEFORE_MAX,
            HostedDevice.SELFTEST_KEY, HostedDevice.SELFTEST_OUT, HostedDevice.SELFTEST_STATUS,
            HostedPrefs.KEY_SMALL_WINDOW, HostedPrefs.KEY_SMALL_WINDOW_TOLD);

    /** The shared file, with the one-time carry-over from iOS 27's file done. */
    static SharedPreferences prefs(Context c) {
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        SharedPreferences neu = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        if (neu.contains(PrefsCarry.DONE)) {
            return neu;
        }
        synchronized (LOCK) {
            if (neu.contains(PrefsCarry.DONE)) {
                return neu;
            }
            Map<String, Object> copy = PrefsCarry.once(neu.getAll(), app.getSharedPreferences(OLD, Context.MODE_PRIVATE).getAll(), KEYS);
            SharedPreferences.Editor e = neu.edit();
            for (Map.Entry<String, Object> kv : copy.entrySet()) {
                put(e, kv.getKey(), kv.getValue());
            }
            e.putBoolean(PrefsCarry.DONE, true).commit();
        }
        return neu;
    }

    /** Writes a value of the kind a preference file holds. */
    @SuppressWarnings("unchecked")
    static void put(SharedPreferences.Editor e, String key, Object v) {
        if (v instanceof Boolean) {
            e.putBoolean(key, (Boolean) v);
        } else if (v instanceof Integer) {
            e.putInt(key, (Integer) v);
        } else if (v instanceof Long) {
            e.putLong(key, (Long) v);
        } else if (v instanceof Float) {
            e.putFloat(key, (Float) v);
        } else if (v instanceof String) {
            e.putString(key, (String) v);
        } else if (v instanceof Set) {
            e.putStringSet(key, (Set<String>) v);
        }
    }
}
