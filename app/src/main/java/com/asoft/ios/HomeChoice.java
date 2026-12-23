package com.asoft.ios;

import android.content.Context;

import java.util.List;

/**
 * Which system the home page opens on: the newest of each listed system's last run (its "Last run" time; a system that is running
 * now counts as now) and the user's last selection (the name and the time it was made, kept in the shared file). With neither
 * known it is the first system, as the page always was. A rooted run kills the app's process and a rootless one can too, so the
 * page cannot keep its own choice in memory: this is read again whenever the page is built.
 */
final class HomeChoice {
    private HomeChoice() {}

    private static final String KEY = "home-selected";
    private static final String KEY_AT = "home-selected-at";
    private static final String KEY_VERSION = "home-version";

    /**
     * The name to select, of @names. @runAt is the time each one's last run ended (0 for none, same order). The saved name, when it
     * is listed, wins if @savedAt is newer than every run end; else the system with the newest run end (the earlier one wins a tie);
     * else the saved name when it is listed; else the first. null when there are no names.
     */
    static String pick(List<String> names, long[] runAt, String saved, long savedAt) {
        String best = null;
        long newest = 0;
        for (int i = 0; i < names.size(); i++) {
            long at = i < runAt.length ? runAt[i] : 0;
            if (at > newest) {
                newest = at;
                best = names.get(i);
            }
        }
        boolean listed = saved != null && names.contains(saved);
        if (listed && (best == null || savedAt > newest)) {
            return saved;
        }
        if (best != null) {
            return best;
        }
        return names.isEmpty() ? null : names.get(0);
    }

    /** The system the page opens on, read from what each system kept (@front is the page's list, in its order). */
    static String forHome(Context c, List<HomeSystem> front) {
        HostedSystem[] all = HostedSystem.ALL;
        java.util.ArrayList<String> names = new java.util.ArrayList<>();
        long[] at = new long[front.size()];
        long now = System.currentTimeMillis();
        for (int i = 0; i < front.size(); i++) {
            String n = front.get(i).name();
            names.add(n);
            for (HostedSystem s : all) {
                if (s.name.equals(n)) {
                    at[i] = HostedService.running(s) ? now : HostedService.lastEndAt(c, s);
                }
            }
        }
        android.content.SharedPreferences p = HostedShared.prefs(c);
        return pick(names, at, p.getString(KEY, null), p.getLong(KEY_AT, 0));
    }

    /** The user selected @name on the home page; @version: it is one of several versions of its device, which opens on it again. */
    static void keep(Context c, String name, boolean version) {
        android.content.SharedPreferences.Editor e = HostedShared.prefs(c).edit();
        e.putString(KEY, name).putLong(KEY_AT, System.currentTimeMillis());
        if (version) {
            e.putString(KEY_VERSION, name);
        }
        e.apply();
    }

    /** The version the user looked at last, or null. */
    static String version(Context c) {
        return HostedShared.prefs(c).getString(KEY_VERSION, null);
    }
}
