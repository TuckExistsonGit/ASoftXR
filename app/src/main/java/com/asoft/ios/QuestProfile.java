// SPDX-License-Identifier: MIT
package com.asoft.ios;

import android.app.Activity;
import android.os.Build;
import android.widget.EditText;
import android.widget.Toast;

/**
 * Meta Quest 3 / 3S hardware detection, engine defaults, guest RAM floor dialog,
 * and one-time phantom-process ADB notice.
 */
final class QuestProfile {
    static final String QUEST_VISION_CPUS = "cpus=6";
    static final String PHANTOM_ADB_COMMANDS =
            "adb shell settings put global settings_enable_monitor_phantom_procs false\n"
                    + "adb shell device_config set_sync_disabled_for_tests persistent\n"
                    + "adb shell device_config put activity_manager max_phantom_processes 2147483647";

    private QuestProfile() {
    }

    /** True on Meta / Oculus headsets (case-insensitive Build.MANUFACTURER check). */
    static boolean isQuest() {
        String m = Build.MANUFACTURER;
        if (m == null) {
            return false;
        }
        String lower = m.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("oculus") || lower.contains("meta");
    }

    /** Class to open for the hosted session's display (2D stays the default). */
    static Class<? extends Activity> screenActivity(android.content.Context c, HostedSystem sys) {
        return sys != null && sys.vision() && HostedPrefs.questVrMode(c)
                ? VisionVrActivity.class
                : HostedScreenActivity.class;
    }

    /** One-time notice on Quest explaining the required ADB phantom-process commands. */
    static void showPhantomNoticeIfNeeded(Activity activity, Runnable then) {
        if (!isQuest() || HostedPrefs.questPhantomShown(activity)) {
            then.run();
            return;
        }
        HostedPrefs.setQuestPhantomShown(activity, true);
        new Ask(activity)
                .setTitle("Quest phantom process limit")
                .setMessage("xnuhost runs 200+ child processes, which Horizon OS's default 32-process cap will kill. "
                        + "Before starting visionOS on Quest, run these ADB commands once from a computer (this app does not change them for you):\n\n"
                        + PHANTOM_ADB_COMMANDS)
                .setPositiveButton("Continue", (d, w) -> then.run())
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Label for the guest RAM floor setting row. */
    static String ramFloorLabel(android.content.Context c) {
        String v = HostedPrefs.ramHostFloor(c);
        return v == null || v.isEmpty() ? "Default (1.5 GiB)" : v;
    }

    /** Dialog to edit ram-host-floor (empty string restores engine default). */
    static void askRamFloor(Activity activity, Runnable changed) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setHint("e.g. 1536M or 2G (blank = default)");
        String cur = HostedPrefs.ramHostFloor(activity);
        if (cur != null && !cur.isEmpty()) {
            input.setText(cur);
        }
        new Ask(activity)
                .setTitle("Guest RAM floor (ram-host-floor)")
                .setMessage("Amount of host RAM xnuhost keeps free for Android when sizing guest RAM. Leave blank for the engine default (1.5 GiB).")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (!val.isEmpty() && !val.matches("[0-9]+[kKmMgG]?")) {
                        Toast.makeText(activity, "Invalid size (use e.g. 1536M or 2G)", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    HostedPrefs.setRamHostFloor(activity, val);
                    if (changed != null) {
                        changed.run();
                    }
                })
                .setNeutralButton("Reset", (d, w) -> {
                    HostedPrefs.setRamHostFloor(activity, "");
                    if (changed != null) {
                        changed.run();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
