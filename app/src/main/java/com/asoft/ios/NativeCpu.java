package com.asoft.ios;

import java.io.File;
import java.io.IOException;

/** What this phone's CPU has of the instructions the helper VM's native engine needs. */
final class NativeCpu {
    private NativeCpu() {}

    /**
     * What the helper VM's apps may run that this phone's CPU cannot: the native EL0 engine runs them on the CPU as they are,
     * and the guest CPU (cortex-a76, ARMv8.2) tells the helper's Linux it has LSE atomics, RDM, dot product, FP16, RCpc and DC
     * CVAP, so its libraries use them. Without one of them a process would die of an undefined instruction: such a phone (an
     * ARMv8.0 Cortex-A53/A73, say) runs the helper VM under TCG only. Empty when the CPU has them all.
     */
    static String missing() {
        String[] need = {"atomics", "asimdrdm", "asimddp", "fphp", "asimdhp", "lrcpc", "dcpop"};
        java.util.Set<String> have = new java.util.HashSet<>();
        try {
            for (String l : java.nio.file.Files.readAllLines(new File("/proc/cpuinfo").toPath())) {
                if (l.startsWith("Features")) {
                    have.addAll(java.util.Arrays.asList(l.substring(l.indexOf(':') + 1).trim().split("\\s+")));
                    break;     // every core of a phone has the same feature list
                }
            }
        } catch (IOException e) {
            return "a readable /proc/cpuinfo";
        }
        StringBuilder m = new StringBuilder();
        for (String f : need) {
            if (!have.contains(f)) {
                m.append(m.length() > 0 ? " " : "").append(f);
            }
        }
        return m.toString();
    }

    /** The cores process @p may run on (Cpus_allowed_list of /proc/PID/status: the cpuset's doing), "-" when unreadable. */
    static String cpusOf(int p) {
        try {
            for (String l : java.nio.file.Files.readAllLines(new File("/proc/" + p + "/status").toPath(), java.nio.charset.StandardCharsets.ISO_8859_1)) {
                if (l.startsWith("Cpus_allowed_list:")) {
                    return l.substring(18).trim();
                }
            }
        } catch (IOException | RuntimeException e) {
            // gone already
        }
        return "-";
    }
}