package com.asoft.ios;

import java.io.File;
import java.util.List;

/**
 * What is the iPhone Duo's own in a start (HostedService): its set in files/hostedduo carries the kernel, the GPU plug-in and,
 * beside the image, a folder cfg/ with duo.conf (the engine's settings of this device: the x1 instruction rewrite, the identity,
 * the panels), identity.adt and the code map. Nothing here reads or writes iOS 27's files.
 */
final class HostedDuo {
    private HostedDuo() {}

    static final String CFG = "cfg", CONF = "duo.conf", IDENTITY = "identity.adt", CODE_MAP = "cache-x1.dpcm";
    /** The kernel's word for the arm64e.x1 userland (the engine's side of it is duo.conf's x1=on). */
    static final String KERNEL_WORDS = "asoft-x1=1";

    static File conf(File root) {
        return new File(new File(root, CFG), CONF);
    }

    /** Why the set under @root cannot start on this phone (null: it can); @self the engine's own check of the CPU, or null. */
    static String refusal(File root, HostedSelftest.Result self) {
        return refusal(conf(root).isFile(), self != null && self.runsWithoutPac());
    }

    static String refusal(boolean confThere, boolean withoutPac) {
        if (withoutPac) {
            // iOS 27's way for such a CPU is a code map made for its own set; the Duo's was made for one with it
            return "This phone's CPU has no pointer authentication (Armv8.3 and newer cores have it); the iPhone Duo needs it.";
        }
        return confThere ? null : "The iPhone Duo's set is not whole: " + CFG + "/" + CONF + " is missing";
    }

    /**
     * Puts the set's duo.conf into @cmd (argv, the engine first) before every other argument, and after them the two files it names
     * by a full path, at the place they have under @root: the conf's own paths are of the build that wrote them. With a --config
     * among @devArgs (a dev build's dev-args.txt) nothing is added: that one is the user's.
     */
    static void configure(List<String> cmd, File root, List<String> devArgs) {
        File conf = conf(root);
        if (devArgs.contains("--config") || !conf.isFile()) {
            return;
        }
        cmd.add(1, "--config");
        cmd.add(2, conf.getPath());
        File map = new File(conf.getParentFile(), CODE_MAP), identity = new File(conf.getParentFile(), IDENTITY);
        if (map.isFile()) {
            cmd.add("--set");
            cmd.add("depac-map=" + map.getPath());
        }
        if (identity.isFile()) {
            cmd.add("--set");
            cmd.add("identity=" + identity.getPath());
        }
    }
}
