package com.asoft.ios;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.util.List;

/**
 * The Duo's own rows in its Details: how it is folded, which screen when it is not, the crease and the cracked screen (those two at
 * once), the sharper picture and the frame rate (the others for the next start or opening).
 */
final class DuoRows {
    private DuoRows() {}

    static void add(Activity a, List<HomeSystem.Row> rows, Runnable changed) {
        DuoMode m = DuoMode.of(a);
        rows.add(HomeSystem.Row.of("Fold", m.label(), () -> askWay(a, changed)));
        if (m.way == DuoMode.Way.ONE) {
            rows.add(HomeSystem.Row.of("Screen", m.screen.label, () -> askScreen(a, changed)));
        }
        boolean crease = DuoMode.crease(a), cracks = DuoMode.cracks(a), drawn = m.drawn();
        rows.add(HomeSystem.Row.of(DuoMenu.CREASE, crease ? "On" : "Off", () -> {
            DuoMode.keepCrease(a, !DuoMode.crease(a));
            changed.run();
        }));
        rows.add(HomeSystem.Row.of(DuoMenu.CRACK, !drawn ? "Fold bar only" : cracks ? "On" : "Off", () -> {
            if (!drawn) {
                Toast.makeText(a, DuoMenu.REAL, Toast.LENGTH_LONG).show();
                return;
            }
            new Ask(a)
                    .setTitle(DuoMenu.CRACK)
                    .setMessage(DuoMenu.PRICE)
                    .setPositiveButton(cracks ? "Turn off" : "Turn on", (d, w) -> {
                        DuoMode.keepCracks(a, !cracks);
                        changed.run();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }));
        boolean sharp = !HostedPrefs.renderFast(a, HostedSystem.DUO);
        rows.add(HomeSystem.Row.of(HostedDisplay.SHARPER, sharp ? "On" : "Off", () -> new Ask(a)
                .setTitle(HostedDisplay.SHARPER)
                .setMessage("Both screens at three pixels for each point instead of two. It needs more of the phone's memory and draws slower.")
                .setPositiveButton(sharp ? "Turn off" : "Turn on", (d, w) -> {
                    HostedPrefs.setRenderFast(a, HostedSystem.DUO, sharp);
                    next(a);
                    changed.run();
                })
                .setNegativeButton("Cancel", null)
                .show()));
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

    /** The long press on the fold bar: the two screen settings, and the repair while the screen is broken. */
    static void menu(Activity a, boolean broken, Runnable repair) {
        List<DuoMenu.Item> items = DuoMenu.items(broken);
        boolean crease = DuoMode.crease(a), cracks = DuoMode.cracks(a);
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = DuoMenu.label(items.get(i), crease, cracks);
        }
        new Ask(a).setTitle("Screen").setMessage(DuoMenu.PRICE).setItems(labels, (d, which) -> {
            d.dismiss();
            switch (items.get(which)) {
                case CREASE:
                    DuoMode.keepCrease(a, !crease);
                    break;
                case CRACK:
                    DuoMode.keepCracks(a, !cracks);
                    break;
                default:
                    repair.run();
                    break;
            }
        }).show();
    }

    /** The long press on the repair chip: no more breaking. */
    static void never(Activity a) {
        new Ask(a).setTitle(DuoMenu.CRACK).setItems(new String[] {DuoMenu.NEVER}, (d, which) -> {
            d.dismiss();
            DuoMode.keepCracks(a, false);
        }).show();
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
