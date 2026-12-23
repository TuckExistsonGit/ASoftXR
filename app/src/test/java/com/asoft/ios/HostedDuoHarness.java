package com.asoft.ios;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The iPhone Duo's setup on a PC JVM, every step through the class the phone runs (no unit test: it needs the images, run it by hand):
 *
 *   java -Djava.library.path=DIR_OF_libunpack.so -Dasoft.setup.tool=TOOL -Dasoft.setup.assets=ASSETS \
 *        -cp CLASSES:TESTCLASSES:android.jar com.asoft.ios.HostedDuoHarness ROOT PLAN HELPER_KIT KERNEL_KIT [steps]
 *
 * ROOT has files/hostedduo's layout. With os.img and systemos.img in ROOT/image already, fetch brings only the small members (about
 * 37 MB from Apple) and decrypt finds nothing to do, as on a phone the images were pushed to. TOOL is the PC build of the setup's
 * native tool. A step's result is what the steps after it and the caller compare; the exit code is 0 when none failed.
 */
public final class HostedDuoHarness {
    private HostedDuoHarness() {}

    private static void say(String s) {
        System.out.println(String.format(Locale.ROOT, "%tT %s", System.currentTimeMillis(), s));
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        HostedSetupPlan plan = HostedSetupPlan.load(new File(args[1]));
        File marks = new File(root, "setup/phone");
        marks.mkdirs();
        SetupProgress p = new SetupProgress() {
            private String last = "";

            @Override
            public void step(String step, int pct, String text) {
                String l = step + " " + text;
                if (!l.equals(last)) {
                    say("[" + step + " " + pct + "%] " + text);
                }
                last = l;
            }

            @Override
            public void fetch(List<IpswFetch.Item> items, IpswFetch f) {
            }

            @Override
            public void log(String line) {
                say("  " + line);
            }
        };
        HostedSetupCore.Env e = new HostedSetupCore.Env(root, plan, p, () -> false, new IpswFetch[1], null, null,
                step -> new File(marks, step + ".done").delete(), plan.url);
        e.kitUrl = args[2];
        e.kernelKitUrl = args[3];
        e.kernelJob = (env, kitDir, to) -> HostedKernelJob.run(null, env, kitDir, to);
        List<String> only = args.length > 4 ? Arrays.asList(args[4].split(",")) : null;
        for (String[] s : HostedSetupWords.steps(plan.system, plan)) {
            File mark = new File(marks, s[0] + ".done");
            if (only != null && !only.contains(s[0]) || mark.isFile()) {
                continue;
            }
            say("== " + s[0] + ": " + s[1]);
            long t0 = System.currentTimeMillis();
            try {
                switch (s[0]) {
                    case "fetch": HostedSetupCore.fetch(e); break;
                    case "decrypt": HostedSetupCore.decrypt(e); break;
                    case "hashes": HostedSetupCore.hashes(e); break;
                    case "verify": HostedSetupCore.verify(e); break;
                    case "kit": HostedKit.run(e); break;
                    case "seed": HostedSeedJob.run(null, e, 4); break;
                    case HostedDuoSetup.MARK: HostedDuoSetup.run(e, HostedDuoSetup.reader(NativeTool.path(null))); break;
                    case "kernel": HostedSetupCore.kernel(e); break;
                    case "manifest": HostedSetupCore.manifest(e); break;
                    default: throw new IOException("no step " + s[0]);
                }
            } catch (IOException x) {
                say("!! " + s[0] + " failed: " + x);
                System.exit(1);
            }
            new FileOutputStream(mark).close();
            say(String.format(Locale.ROOT, "== %s done in %.1f s", s[0], (System.currentTimeMillis() - t0) / 1e3));
        }
        HostedImage.Check whole = HostedImage.check(HostedSetupCore.image(root), plan.system);
        say("the set: " + (whole.ok ? "whole" : whole.problem) + "; tables: " + HostedDuo.tablesRefusal(HostedSetupCore.image(root)));
        for (File f : HostedDuoPlan.made(root)) {
            say(f.getName() + " " + (f.isFile() ? Files.size(f.toPath()) + " " + Unpack.sha256(f) : "missing"));
        }
        System.exit(whole.ok || only != null ? 0 : 1);
    }
}
