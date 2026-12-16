package com.asoft.ios;

import android.app.Activity;
import android.widget.Toast;

import java.util.Locale;

/**
 * The question of a system's guest RAM, the one dialog for every hosted system (iOS 27's in HostedPanel, the others' in their
 * Details): the sizes it offers (HostedRam), the ones this phone cannot take shown dimmed with the reason (a size that stays open there says its warning and can be picked), the one it starts with
 * marked. The start reads the choice (HostedService), so a run that is on keeps its own until the next start.
 */
final class HostedRamChoice {
    private HostedRamChoice() {}

    static void ask(Activity activity, HostedSystem s, Runnable changed) {
        final int[] ch = HostedRam.choices(s);
        final long total = HostedPrefs.totalMem(activity);
        int now = HostedPrefs.ramMiB(activity, s), def = HostedPrefs.ramDefault(activity, s);
        String[] labels = new String[ch.length];
        boolean[] off = new boolean[ch.length];
        int pick = 0;
        for (int i = 0; i < ch.length; i++) {
            labels[i] = HostedRam.label(s, ch[i], def, total);
            off[i] = !HostedRam.selectable(s, ch[i], total);
            if (ch[i] == now) {
                pick = i;
            }
        }
        new Ask(activity)
                .setTitle(String.format(Locale.ROOT, "%s's memory (this phone: %.1f GB; less leaves Android more)", s.name,
                        HostedDevice.ramBytes(activity) / 1e9))
                .setSingleChoiceItems(labels, pick, (d, which) -> {
                    HostedPrefs.setRamMiB(activity, s, ch[which]);
                    d.dismiss();
                    Toast.makeText(activity, s.name + " gets " + ch[which] / 1024 + " GB"
                            + (HostedService.running() ? " from its next start." : "."), Toast.LENGTH_LONG).show();
                    if (changed != null) {
                        changed.run();
                    }
                })
                .setDisabledItems(off)
                .setNegativeButton("Cancel", null)
                .show();
    }
}
