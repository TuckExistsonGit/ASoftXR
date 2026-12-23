package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/**
 * The home page's systems by device: sideways the stage and the strip go from one kind of device to the next, and a device with
 * more than one version (the iPhone: iOS 27, 16 and 7) has them above each other. The iPhone Duo is a device of its own. A group
 * stands where its first system stands in the page's list. No Android, so a JVM test can check it.
 */
final class HomeGroups {
    /** Per group the indices of its systems in the page's list, in the list's order. */
    final List<List<Integer>> of = new ArrayList<>();
    private final int[] group, rank;

    HomeGroups(List<HomeSystem.Device> devices) {
        group = new int[devices.size()];
        rank = new int[devices.size()];
        int phones = -1;
        for (int i = 0; i < devices.size(); i++) {
            boolean phone = phone(devices.get(i));
            int g = phone ? phones : -1;
            if (g < 0) {
                g = of.size();
                of.add(new ArrayList<>());
                if (phone) {
                    phones = g;
                }
            }
            group[i] = g;
            rank[i] = of.get(g).size();
            of.get(g).add(i);
        }
    }

    static boolean phone(HomeSystem.Device d) {
        return d == HomeSystem.Device.IPHONE || d == HomeSystem.Device.IPHONE_NOTCH || d == HomeSystem.Device.IPHONE_HOME;
    }

    int size() {
        return of.size();
    }

    int group(int system) {
        return group[system];
    }

    /** The place of @system among its device's versions, 0 at the top. */
    int rank(int system) {
        return rank[system];
    }

    int versions(int g) {
        return of.get(g).size();
    }

    int system(int g, int rank) {
        return of.get(g).get(rank);
    }

    /**
     * The version a device shows before the user came to it: the one @remembered when it is listed, else the newest that is set up
     * (the list has the newest first), else the first.
     */
    static int start(List<String> names, List<Boolean> present, String remembered) {
        int i = names.indexOf(remembered);
        if (i < 0) {
            i = present.indexOf(true);
        }
        return Math.max(0, i);
    }

    /** What the list of versions beside the device calls a system: "iOS 27" is "27". */
    static String version(String name) {
        return name.substring(name.lastIndexOf(' ') + 1);
    }
}
