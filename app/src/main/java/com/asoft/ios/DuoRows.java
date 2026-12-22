package com.asoft.ios;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.util.List;

/** The Duo's own rows in its Details: how it is folded, which screen when it is not, and the frame rate. All for the next start or opening. */
final class DuoRows {
    private DuoRows() {}

    static void add(Activity a, List<HomeSystem.Row> rows, Runnable changed) {
        DuoMode m = DuoMode.of(a);
        rows.add(HomeSystem.Row.of("Fold", m.label(), () -> askWay(a, changed)));
        if (m.way == DuoMode.Way.ONE) {
            rows.add(HomeSystem.Row.of("Screen", m.screen.label, () -> askScreen(a, changed)));
        }
        boolean hz60 = HostedPrefs.hz60(a, HostedSystem.DUO);
        rows.add(HomeSystem.Row.of(HostedPrefs.FRAME_RATE_TITLE, hz60 ? "60 Hz" : "The panel's", () -> new Ask(a)
                .setTitle(HostedPrefs.FRAME_RATE_TITLE)
                .setMessage(HostedPrefs.frameRateExplain(HostedSystem.DUO))
                .setPositiveButton(hz60 ? "Use the panel's" : "Use 60 Hz", (d, w) -> {
                    HostedPrefs.setHz60(a, HostedSystem.DUO, !hz60);
                    next(a);
                    changed.run();
                })
                .setNegativeButton("Cancel", null)
                .show()));
    }

    private static void askWay(Activity a, Runnable changed) {
        final DuoMode.Way[] ways = DuoMode.phoneFolds(a) ? new DuoMode.Way[] {DuoMode.Way.HINGE, DuoMode.Way.BAR, DuoMode.Way.ONE}
                : new DuoMode.Way[] {DuoMode.Way.BAR, DuoMode.Way.ONE};
        String[] labels = new String[ways.length];
        int now = 0;
        for (int i = 0; i < ways.length; i++) {
            labels[i] = DuoMode.label(ways[i]);
            now = ways[i] == DuoMode.of(a).way ? i : now;
        }
        new AlertDialog.Builder(a).setTitle("Fold").setSingleChoiceItems(labels, now, (d, which) -> {
            d.dismiss();
            DuoMode.keep(a, ways[which]);
            changed.run();
            if (ways[which] == DuoMode.Way.ONE) {
                askScreen(a, changed);
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private static void askScreen(Activity a, Runnable changed) {
        final DuoMode.Screen[] all = DuoMode.Screen.values();
        String[] labels = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            labels[i] = all[i].label;
        }
        new AlertDialog.Builder(a).setTitle("Screen").setSingleChoiceItems(labels, DuoMode.of(a).screen.ordinal(), (d, which) -> {
            d.dismiss();
            DuoMode.keep(a, all[which]);
            changed.run();
        }).setNegativeButton("Cancel", null).show();
    }

    private static void next(Activity a) {
        if (HostedService.running(HostedSystem.DUO)) {
            Toast.makeText(a, "For the next start", Toast.LENGTH_SHORT).show();
        }
    }
}
