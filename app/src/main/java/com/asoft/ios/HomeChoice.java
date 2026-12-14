package com.asoft.ios;

import android.content.Context;

import java.util.List;

/**
 * Which system the home page opens on. The one that ran last: the newest "Last run" time among the systems the page lists (a
 * system that is running now counts as now). With no run known it is the one the user selected last (kept in the shared file),
 * else the first, as the page always did. A rooted run kills the app's process and a rootless one can too, so the page cannot
 * keep its own choice in memory: this is read again whenever the page is built.
 */
final class HomeChoice {
    private HomeChoice() {}

    private static final String KEY = "home-selected";

    /**
     * The name to select: of @names the one with the largest of @runAt (the time its last run ended, 0 for none; the earlier one
     * wins a tie), else @saved when it is one of @names, else the first. null when there are no names.
     */
    static String pick(List<String> names, long[] runAt, String saved) {
        String best = null;
        long newest = 0;
        for (int i = 0; i < names.size(); i++) {
            long at = i < runAt.length ? runAt[i] : 0;
            if (at > newest) {
                newest = at;
                best = names.get(i);
            }
        }
        if (best != null) {
            return best;
        }
        if (saved != null && names.contains(saved)) {
            return saved;
        }
        return names.isEmpty() ? null : names.get(0);
    }

    /** The system the page opens on, read from what each system kept (@front is the page's list, in its order). */
    static String forHome(Context c, List<HomeSystem> front) {
        HostedSystem[] all = {HostedSystem.IOS27, HostedSystem.MACOS, HostedSystem.WATCHOS, HostedSystem.IOS16};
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
        return pick(names, at, saved(c));
    }

    static String saved(Context c) {
        return HostedShared.prefs(c).getString(KEY, null);
    }

    /** The user selected @name on the home page. */
    static void keep(Context c, String name) {
        HostedShared.prefs(c).edit().putString(KEY, name).apply();
    }
}
