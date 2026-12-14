package com.asoft.ios;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The setup's own native tool (tools/setup-native, built by tools/build-setup-native.sh): OneiOS's prelink and image code and the
 * setup jobs written over it, packed as libasoftsetup.so (an executable under a library's name, run from nativeLibraryDir like
 * libioslog.so). It replaces the helper VM the setups used to boot under QEMU: a job is one process here, its console lines are the
 * ones the jobs' scripts printed ("ASOFT: progress N TEXT", "ASOFT: TAG-fail STAGE: WHY"), its answer is a folder, and a stop is
 * the process ended (its own children go with it: the tool asks Linux to kill them with their parent).
 *
 * run() is plain Java: it takes the executable's path, so the tests run it with a shell script and a PC harness with the tool under
 * qemu-aarch64.
 */
final class NativeTool {
    private NativeTool() {}

    static final String LIB = "libasoftsetup.so";

    /** The system property a PC harness or a test sets to run another executable (a wrapper script over qemu-aarch64, say). */
    static final String PROPERTY = "asoft.setup.tool";

    /** The tool of this build: nativeLibraryDir/libasoftsetup.so, or what the property names (never on a phone). */
    static String path(Context c) {
        String p = System.getProperty(PROPERTY);
        if (p != null && !p.isEmpty()) {
            return p;
        }
        return c.getApplicationInfo().nativeLibraryDir + "/" + LIB;
    }

    /** What the tool's console says while a job runs. */
    interface Listener {
        /** A progress line of the job (0-100, its text). */
        void progress(int pct, String text);

        /** Any other line the job printed (a timing, a check, a failure line "ASOFT: ..."), as it printed it. */
        void line(String text);
    }

    static final class Result {
        /** The tool's exit code; 128 + n when signal n ended it (137: killed, by Android's memory killer when the app did not do it). */
        int rc = -1;
        long seconds;
        /** The last lines of the console (at most 12), for a failure the job printed no line for. */
        final List<String> tail = new ArrayList<>();

        /** Killed by signal 9 that the app did not send. */
        boolean killed() {
            return rc == 137;
        }
    }

    /** "ASOFT: progress 40 Pairing what is left" -> {40, "Pairing what is left"}, null for any other line. */
    static Object[] parseProgress(String line) {
        String head = "ASOFT: progress ";
        if (!line.startsWith(head)) {
            return null;
        }
        String rest = line.substring(head.length());
        int sp = rest.indexOf(' ');
        String num = sp < 0 ? rest : rest.substring(0, sp);
        if (num.isEmpty() || num.length() > 3) {
            return null;
        }
        for (int i = 0; i < num.length(); i++) {
            if (num.charAt(i) < '0' || num.charAt(i) > '9') {
                return null;
            }
        }
        return new Object[] {Math.min(100, Integer.parseInt(num)), sp < 0 ? "" : rest.substring(sp + 1)};
    }

    /**
     * Runs @exe with @args in @dir and waits for it, handing every console line to @l. @cancelled is looked at every 250 ms: when it
     * says stop, the process is ended and the call throws IOException("stopped") (what every step's stop is). An IOException too
     * when the process cannot be started (the build has no tool: the message says what to do).
     */
    static Result run(String exe, List<String> args, File dir, Listener l, BooleanSupplier cancelled) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe);
        cmd.addAll(args);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true);
        pb.environment().put("TMPDIR", dir.getPath());
        pb.environment().put("RUST_BACKTRACE", "0");
        long t0 = System.currentTimeMillis();
        final Process p;
        try {
            p = pb.start();
        } catch (IOException e) {
            throw new IOException("the setup tool cannot be started (" + exe + "): " + e.getMessage()
                    + (new File(exe).exists() ? "" : " - this build has no " + LIB + " (tools/build-setup-native.sh)"), e);
        }
        final boolean[] stopped = {false};
        Thread watch = new Thread(() -> {
            try {
                while (p.isAlive()) {
                    if (cancelled.getAsBoolean()) {
                        stopped[0] = true;
                        p.destroyForcibly();
                        return;
                    }
                    Thread.sleep(250);
                }
            } catch (InterruptedException ignored) {
                // the job ended
            }
        }, "native-tool-watch");
        watch.setDaemon(true);
        watch.start();
        Result r = new Result();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                r.tail.add(line);
                if (r.tail.size() > 12) {
                    r.tail.remove(0);
                }
                Object[] pr = parseProgress(line);
                if (pr != null) {
                    l.progress((Integer) pr[0], (String) pr[1]);
                } else {
                    l.line(line);
                }
            }
            r.rc = p.waitFor();
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
        } finally {
            watch.interrupt();
        }
        r.seconds = (System.currentTimeMillis() - t0 + 500) / 1000;
        if (stopped[0] || cancelled.getAsBoolean()) {
            throw new IOException("stopped");
        }
        // (a process ended by a signal reads as 128 + n on Android's and Linux's JVMs)
        return r;
    }
}
