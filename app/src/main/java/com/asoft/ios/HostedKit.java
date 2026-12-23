package com.asoft.ios;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;

/**
 * The kit step of the hosted setup: the OneiOS text files and the signed iOS binaries that the seed job runs, fetched as
 * one tar from the release the plan names (HostedSetupPlan.Kit), checked against the pins and unpacked into setup/kit/.
 * Nothing in it is Apple's. The tar is 36.8 MB, so there is no resume: it is written to kit.tar.part and renamed once its
 * size and SHA-256 are the pinned ones, and a stop or a damaged transfer starts it again.
 *
 * Where a kit is published: an asset of a release of the app's own repository whose tag is the tar's name without ".tar", a
 * dash and the first eight hex digits of the tar's SHA-256 (hosted27-kit-24A446-d7368375). A kit that changes gets a new tag,
 * so a build always finds the tar it pins, however many kits came after it (HostedSetupPlanTest and HostedKernelKitPlanTest
 * hold the real pins to that).
 *
 * The plan's system (HostedSetupPlan.system) gives the words and the step ids: "iOS 27 helper files" or "macOS helper files", under
 * "hosted27:kit" or "hostedmac:kit". A macOS plan's helper kit is the OneiOS image tool and the seed script, small enough to be an
 * asset of every build.
 *
 * The kernel job's kit (HostedSetupPlan.KernelKit, setup/kernelkit/) is the same thing with other pins, words and folders:
 * the code here is written for a Spec, which says which kit, where it goes, what it is called to the user and what source it
 * has. run(Env) is the helper kit's; run(Env, Spec) takes any. The kernel kit holds the hosted kernel (xnu.macho), which is
 * never an asset of an APK (decided before OneiOS's tree had its MIT LICENSE of 2026-11-29; still so): its Spec has no stream, only a file in import/ and the download.
 *
 * Idempotent: a setup/kit/ that holds exactly the pinned files (every size and SHA-256) is the result and nothing is
 * fetched; a whole kit.tar that was not unpacked yet is unpacked without a new download. Any file the tar has and the
 * pins do not list, or the other way round, is an error. The url may be a local path (the tests', the PC harness'), and
 * the shell may hand in a stream instead (Env.kitStream: the copy a dev build carries); both are checked the same way.
 *
 * No Android classes: it runs on a PC JVM for the tests (HostedKitTest).
 */
final class HostedKit {
    private HostedKit() {}

    static final String STEP = "hosted27:kit";
    /**
     * What a 404 from the release says. The kit is published by the app's owner and a build may be made before that: the
     * message is its own answer (OwnAnswer), a stop with no record to share.
     */
    static final String NOT_PUBLISHED = notPublished(HostedSystem.IOS27);
    /** The same for the kernel kit (its stop is an own answer too). */
    static final String KERNEL_NOT_PUBLISHED = kernelNotPublished(HostedSystem.IOS27);

    static String notPublished(HostedSystem s) {
        return "The " + s.name + " helper files are not published yet";
    }

    static String kernelNotPublished(HostedSystem s) {
        return "The " + s.name + " kernel files are not published yet";
    }

    /** Whether @message is a 404 of one of the systems' kits (OwnAnswer: no record is kept for it). */
    static boolean isNotPublished(String message) {
        for (HostedSystem s : HostedSystem.ALL) {
            if (message.contains(notPublished(s)) || message.contains(kernelNotPublished(s))) {
                return true;
            }
        }
        return message.contains(HostedAddonVision.NOT_PUBLISHED);
    }

    static File tar(File root) {
        return new File(root, "setup/kit.tar");
    }

    static File dir(File root) {
        return new File(root, "setup/kit");
    }

    /** The kernel kit's tar and folder (the tar is deleted once it is unpacked, as the helper kit's). */
    static File kernelTar(File root) {
        return new File(root, "setup/kernelkit.tar");
    }

    static File kernelDir(File root) {
        return new File(root, "setup/kernelkit");
    }

    /** Which kit a run makes, and everything that differs between the helper kit and the kernel kit. */
    static final class Spec {
        /** The progress step id the lines are reported under. */
        final String step;
        /** What the screens call the files: "iOS 27 helper files", "macOS helper files". */
        final String noun;
        /** What the text of a 404 starts with, and what it says after it. */
        final String notPublished, notPublishedTail;
        final HostedSetupPlan.Kit kit;
        final File tar, dir, tmp;
        /**
         * A local path that stands in for the plan's url (the file the user put in import/, a test's), or null. A file that is not the pinned tar
         * is not a dead end: it is said and left out, and the stream or the download takes its place.
         */
        final String url;
        /** A stream of the whole tar when there is no local file or it was not the pinned one, or null (never for the kernel kit). */
        final HostedSetupCore.KitStream stream;
        /** Maps this class's 0-100 of progress into the caller's own (the kernel step shows the kit as its first part). */
        final IntUnaryOperator pct;
        /** The system the kit is for (the words of a failed download say it, the User-Agent too). */
        final HostedSystem system;

        Spec(String step, String noun, String notPublished, String notPublishedTail, HostedSetupPlan.Kit kit, File tar, File dir,
                File tmp, String url, HostedSetupCore.KitStream stream, IntUnaryOperator pct) {
            this(step, noun, notPublished, notPublishedTail, kit, tar, dir, tmp, url, stream, pct, HostedSystem.IOS27);
        }

        Spec(String step, String noun, String notPublished, String notPublishedTail, HostedSetupPlan.Kit kit, File tar, File dir,
                File tmp, String url, HostedSetupCore.KitStream stream, IntUnaryOperator pct, HostedSystem system) {
            this.system = system;
            this.step = step;
            this.noun = noun;
            this.notPublished = notPublished;
            this.notPublishedTail = notPublishedTail;
            this.kit = kit;
            this.tar = tar;
            this.dir = dir;
            this.tmp = tmp;
            this.url = url;
            this.stream = stream;
            this.pct = pct;
        }
    }

    /** The helper kit of @e: setup/kit, the plan's "kit", the url or stream the shell gave. */
    static Spec helper(HostedSetupCore.Env e) throws IOException {
        HostedSystem s = e.plan.system;
        return new Spec(HostedSetupCore.step(e.plan, "kit"), s.name + " helper files", notPublished(s),
                " This build knows where they will be, but nobody has uploaded them yet.", e.plan.needKit(), tar(e.root), dir(e.root),
                new File(e.root, "setup/kit.tmp"), e.kitUrl, e.kitStream, p -> p, s);
    }

    /**
     * The kernel kit of @e: setup/kernelkit, the plan's "kernelKit", the file in import/ (Env.kernelKitUrl) or the download. Its
     * percent goes to 0-@top of the kernel step, so that the job after it has the rest.
     */
    static Spec kernel(HostedSetupCore.Env e, int top) throws IOException {
        HostedSystem s = e.plan.system;
        return new Spec(HostedSetupCore.step(e.plan, "kernel"), s.name + " kernel files", kernelNotPublished(s),
                " This build knows where they will be, but nobody has uploaded them yet. Until then, choose a kernel.kc that was built "
                        + "on a PC, or copy the file under that name to the import folder and tap Resume.",
                e.plan.needKernelKit().kit, kernelTar(e.root), kernelDir(e.root), new File(e.root, "setup/kernelkit.tmp"), e.kernelKitUrl,
                e.kernelKitStream, p -> p * top / 100, s);
    }

    /** The kernel kit for the iPhone Duo's device step (HostedDuoSetup), which comes before the kernel step and leaves it the folder. */
    static Spec device(HostedSetupCore.Env e, int top) throws IOException {
        Spec k = kernel(e, top);
        return new Spec(HostedSetupCore.step(e.plan, HostedDuoSetup.MARK), k.noun, k.notPublished, k.notPublishedTail, k.kit, k.tar, k.dir, k.tmp, k.url,
                k.stream, k.pct, k.system);
    }

    /**
     * visionOS's plug-in package (the plan's "gpuAddon"): setup/gpuaddon, the file in import/ under the package's name
     * (Env.gpuAddonUrl), the build's own copy (Env.gpuAddonStream) or the download. Its lines are the kernel step's.
     */
    static Spec gpuAddon(HostedSetupCore.Env e) {
        HostedSystem s = e.plan.system;
        return new Spec(HostedSetupCore.step(e.plan, "kernel"), HostedAddonVision.NOUN, HostedAddonVision.NOT_PUBLISHED,
                HostedAddonVision.NOT_PUBLISHED_TAIL, e.plan.gpuAddon().pack, new File(e.root, "setup/gpuaddon.tar"),
                new File(e.root, "setup/gpuaddon"), new File(e.root, "setup/gpuaddon.tmp"), e.gpuAddonUrl, e.gpuAddonStream, p -> p, s);
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f", bytes / 1e6);
    }

    // -- before the big download ----------------------------------------------------------------------------

    /**
     * Whether @s's kit can be had without a download that fails: it is unpacked and whole, its tar is whole, a file under the release's name
     * is in import/ (Spec.url), the build carries it (Spec.stream), or the release's address answers (a HEAD). Only a 404 or 410 says no
     * (the kit is not published): any other answer, or none, leaves the fetch to say what is wrong in its own words.
     */
    static String missing(HostedSetupCore.Env e, Spec s) throws IOException {
        if (problem(s.dir, s.kit, e.cancelled) == null || tarWhole(s.tar, s.kit) || s.stream != null) {
            return null;
        }
        boolean httpUrl = s.url != null && (s.url.startsWith("https://") || s.url.startsWith("http://"));
        if (s.url != null && !httpUrl && new File(s.url).isFile()) {
            return null;
        }
        String url = s.kit.url;
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return new File(url).isFile() ? null : s.notPublished + " (" + new File(url).getName() + " is not there)." + s.notPublishedTail;
        }
        try {
            for (int hop = 0; hop < 6; hop++) {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setRequestMethod("HEAD");
                c.setConnectTimeout(10_000);
                c.setReadTimeout(10_000);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "ASoftware-" + s.system.shortName + "-setup");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (code / 100 == 3 && loc != null) {
                    url = hop(url, loc, s.noun);
                    continue;
                }
                if (code == 404 || code == 410) {
                    return s.notPublished + " (the server answers " + code + " for " + url.substring(url.lastIndexOf('/') + 1) + ")." + s.notPublishedTail;
                }
                return null;
            }
        } catch (IOException ex) {
            // (no network, a refusing server: the real download says it)
        }
        return null;
    }

    /**
     * Asks for the kits a setup will need before it fetches anything big (macOS's 13.7 GB): the helper kit, and the kernel kit unless the
     * kernel and every file placed beside it are already in the set or in import/. A kit that is not published stops the setup here, at once,
     * with the same words the kit step would use after the download (an own answer: HostedKit.isNotPublished).
     */
    static void preflight(HostedSetupCore.Env e) throws IOException {
        String why = e.plan.needKit().fetched() ? missing(e, helper(e)) : null;
        if (why == null && e.plan.kernelKit != null && kernelKitNeeded(e)) {
            why = missing(e, kernel(e, 100));
        }
        if (why == null) {
            why = HostedAddonVision.missing(e);
        }
        if (why != null) {
            throw new IOException(why);
        }
    }

    /** The kernel kit is needed: no good kernel is in the set or in import/, or a file that goes beside it is neither. */
    private static boolean kernelKitNeeded(HostedSetupCore.Env e) {
        File image = HostedSetupCore.image(e.root), imp = HostedKernelImport.importDir(e.root);
        if (!new File(image, HostedKernelImport.KERNEL).isFile() && !new File(imp, HostedKernelImport.KERNEL).isFile()) {
            return true;
        }
        for (HostedSetupPlan.Place p : e.plan.kernelKit.place) {
            if (!new File(image, p.to).isFile() && !new File(imp, p.to.substring(p.to.lastIndexOf('/') + 1)).isFile()) {
                return true;
            }
        }
        return false;
    }

    // -- the check ------------------------------------------------------------------------------------------

    /** Every regular file under @dir, as a relative path with "/" (folders are not listed); false in @only when something else is there. */
    private static List<String> walk(File dir, String rel, boolean[] only) {
        List<String> out = new ArrayList<>();
        File[] all = dir.listFiles();
        if (all == null) {
            return out;
        }
        Arrays.sort(all);
        for (File f : all) {
            String name = rel + f.getName();
            if (Files.isSymbolicLink(f.toPath())) {
                only[0] = false;
                out.add(name);
            } else if (f.isDirectory()) {
                out.addAll(walk(f, name + "/", only));
            } else if (f.isFile()) {
                out.add(name);
            } else {
                only[0] = false;
                out.add(name);
            }
        }
        return out;
    }

    /**
     * Why @dir is not exactly the kit @kit names (the first thing wrong, in words), null when it is: the same files, no
     * more and no fewer, regular, at the pinned size and SHA-256.
     */
    static String problem(File dir, HostedSetupPlan.Kit kit, BooleanSupplier cancelled) throws IOException {
        if (!dir.isDirectory()) {
            return dir.getName() + " is not there";
        }
        boolean[] plain = {true};
        List<String> found = walk(dir, "", plain);
        Set<String> want = new HashSet<>();
        for (HostedSetupPlan.KitFile k : kit.files) {
            want.add(k.path);
        }
        for (String f : found) {
            if (!want.contains(f)) {
                return "the kit has a file that the pins do not list: " + f;
            }
        }
        for (HostedSetupPlan.KitFile k : kit.files) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new IOException("stopped");
            }
            File f = new File(dir, k.path);
            if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                return "the kit lacks " + k.path;
            }
            if (f.length() != k.size) {
                return k.path + " is " + f.length() + " bytes, " + k.size + " pinned";
            }
            String got = HostedSetupCore.digest(f, "SHA-256");
            if (!got.equals(k.sha256)) {
                return k.path + " has SHA-256 " + got.substring(0, 16) + "..., " + k.sha256.substring(0, 16) + "... pinned";
            }
        }
        return plain[0] ? null : "the kit has something that is not a regular file";
    }

    // -- the step -------------------------------------------------------------------------------------------

    /** The kit step: setup/kit/ made and checked. */
    static void run(HostedSetupCore.Env e) throws IOException {
        if (!e.plan.needKit().fetched()) {
            return; // nothing to get (HostedSetupPlan.Kit.fetched)
        }
        run(e, helper(e));
    }

    /** The step for any kit: @s's folder made and checked. */
    static void run(HostedSetupCore.Env e, Spec s) throws IOException {
        HostedSetupPlan.Kit kit = s.kit;
        File tar = s.tar, dir = s.dir, tmp = s.tmp;
        tar.getParentFile().mkdirs();
        HostedSetupCore.stopCheck(e);
        e.progress.step(s.step, -1, "Checking the " + s.noun);
        if (problem(dir, kit, e.cancelled) == null) {
            e.progress.step(s.step, s.pct.applyAsInt(100), "The " + s.noun + " are here");
            HostedSetupCore.deleteTree(tar);
            return;
        }
        HostedSetupCore.deleteTree(dir);
        HostedSetupCore.deleteTree(tmp);
        if (!tarWhole(tar, kit)) {
            tar.delete();
            fetch(e, s);
        }
        HostedSetupCore.stopCheck(e);
        e.progress.step(s.step, s.pct.applyAsInt(95), "Unpacking the " + s.noun);
        try {
            TarIo.read(tar, tar.length(), tmp);
            String why = problem(tmp, kit, e.cancelled);
            if (why != null) {
                throw new IOException("The " + s.noun + " are not what the pins say: " + why);
            }
            Files.move(tmp.toPath(), dir.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            HostedSetupCore.deleteTree(tmp);
        }
        // the tar did its work: the folder is the result
        tar.delete();
        e.progress.step(s.step, s.pct.applyAsInt(100), "The " + s.noun + " are here (" + kit.files.size() + " files)");
    }

    /** @tar is the whole pinned tar (size and SHA-256), from a download that finished before the unpack was. */
    private static boolean tarWhole(File tar, HostedSetupPlan.Kit kit) throws IOException {
        return tar.isFile() && tar.length() == kit.size && HostedSetupCore.digest(tar, "SHA-256").equals(kit.sha256);
    }

    /**
     * The local file that stands in for the download (Spec.url: the file in import/, a test's) is not the pinned tar. It is not a dead
     * end: the step says so, does not use it, and goes on to the build's own copy or the download.
     */
    private static final class WrongFile extends IOException {
        WrongFile(String message) {
            super(message);
        }
    }

    private static void fetch(HostedSetupCore.Env e, Spec s) throws IOException {
        String rejected = null;
        boolean http = s.url != null && (s.url.startsWith("https://") || s.url.startsWith("http://"));
        if (http) {
            // an address given in place of the plan's (a test's, the PC harness'): it is the source, with no other to fall back to
            fetchFrom(e, s, s.url, null, false);
            return;
        }
        if (s.url != null) {
            try {
                fetchFrom(e, s, s.url, null, true);
                return;
            } catch (WrongFile w) {
                rejected = w.getMessage();
                e.progress.log(rejected + " The " + s.noun + " are fetched from where this build knows them instead.");
            }
        }
        try {
            fetchFrom(e, s, s.kit.url, s.stream, false);
        } catch (IOException ex) {
            if (rejected == null || "stopped".equals(ex.getMessage())) {
                throw ex;
            }
            // whatever stops the download, the user also needs to know that the file they put there was not used
            throw new IOException(ex.getMessage() + " " + rejected);
        }
    }

    /**
     * The tar from @source (@own's stream when there is one, else a url or a local path) into the .part file, checked against the pins and
     * renamed. @local: @source is the user's file, whose mismatch is a WrongFile and not a damaged transfer.
     */
    private static void fetchFrom(HostedSetupCore.Env e, Spec s, String source, HostedSetupCore.KitStream own, boolean local)
            throws IOException {
        HostedSetupPlan.Kit kit = s.kit;
        String url = own != null ? "the app's own copy" : source;
        String doing = own != null ? "Copying the " + s.noun + ": " : "Downloading the " + s.noun + ": ";
        File part = new File(s.tar.getPath() + ".part");
        part.delete();
        e.progress.step(s.step, s.pct.applyAsInt(0), doing + "0.0 of " + mb(kit.size) + " MB");
        MessageDigest d = sha256();
        long got = 0;
        boolean ok = false;
        InputStream in = null;
        try (OutputStream out = new FileOutputStream(part)) {
            in = own != null ? own.open() : open(url, s);
            byte[] buf = new byte[1 << 18];
            long lastReport = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                HostedSetupCore.stopCheck(e);
                got += n;
                if (got > kit.size) {
                    if (local) {
                        throw new WrongFile(wrongFile(s, url, "more than the pinned " + kit.size + " bytes"));
                    }
                    throw new IOException("The " + s.noun + " are bigger than the pinned " + kit.size + " bytes: " + url
                            + " is not the file this build was made for");
                }
                d.update(buf, 0, n);
                out.write(buf, 0, n);
                long now = System.nanoTime();
                if (now - lastReport > 250_000_000L) {
                    lastReport = now;
                    e.progress.step(s.step, s.pct.applyAsInt((int) Math.min(90, 90 * got / kit.size)),
                            doing + mb(got) + " of " + mb(kit.size) + " MB");
                }
            }
            ok = true;
        } catch (UnknownHostException ex) {
            throw new IOException("The phone could not look up the server of the " + s.noun + " (" + host(url) + "): no internet "
                    + "connection, or a Private DNS, VPN or ad blocker that does not answer for it. Tap Resume once it is reachable.");
        } catch (SocketTimeoutException ex) {
            throw new IOException("The server of the " + s.noun + " (" + host(url) + ") stopped answering. Tap Resume to try again.");
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // the download is over either way
                }
            }
            if (!ok) {
                part.delete();
            }
        }
        String sha = HostedHashList.hex(d.digest());
        if (got != kit.size || !sha.equals(kit.sha256)) {
            part.delete();
            if (local) {
                throw new WrongFile(wrongFile(s, url, got + " bytes, SHA-256 " + sha.substring(0, 16) + "...; pinned " + kit.size + " bytes, "
                        + kit.sha256.substring(0, 16) + "..."));
            }
            throw new IOException("The " + s.noun + ": damaged in transfer (" + got + " bytes, SHA-256 " + sha.substring(0, 16)
                    + "...; pinned " + kit.size + " bytes, " + kit.sha256.substring(0, 16) + "...); they will be fetched again");
        }
        Files.move(part.toPath(), s.tar.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static String wrongFile(Spec s, String path, String what) {
        return "The file " + path + " is not the " + s.noun + " this build expects (" + what + "): it was not used. Delete it or replace it with "
                + "the right file.";
    }

    private static MessageDigest sha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IOException(ex);
        }
    }

    private static String host(String url) {
        try {
            return new URL(url).getHost();
        } catch (IOException ex) {
            return url;
        }
    }

    /**
     * Where a redirect from @from to @location leads. An https address never goes on to a plain http one: the pins would still
     * catch a changed tar, but the phone would have said what it fetches, and from where, in the clear.
     */
    static String hop(String from, String location, String noun) throws IOException {
        String to = new URL(new URL(from), location).toString();
        if (from.startsWith("https://") && !to.startsWith("https://")) {
            throw new IOException("The server of the " + noun + " (" + host(from) + ") sent the phone on to an address that is not https ("
                    + host(to) + "): not followed");
        }
        return to;
    }

    private static InputStream open(String url, Spec s) throws IOException {
        return open(url, s.noun, s.notPublished, s.notPublishedTail, s.system);
    }

    /**
     * The body of @url: an http(s) GET with the redirects followed by hand (a release asset goes through one), or a local file.
     * @noun, @notPublished and @notPublishedTail are the words of the errors (a 404 is "not published yet"); HostedAddon's
     * download of the GPU plug-in comes through here too.
     */
    static InputStream open(String url, String noun, String notPublished, String notPublishedTail) throws IOException {
        return open(url, noun, notPublished, notPublishedTail, HostedSystem.IOS27);
    }

    /** As above, for @system's files (the User-Agent says whose setup asks). */
    static InputStream open(String url, String noun, String notPublished, String notPublishedTail, HostedSystem system)
            throws IOException {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return new FileInputStream(new File(url));
        }
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(20_000);
            c.setReadTimeout(30_000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "ASoftware-" + system.shortName + "-setup");
            int code = c.getResponseCode();
            if (code / 100 == 3) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) {
                    throw new IOException("The server of the " + noun + " sent HTTP " + code + " without a place to go to");
                }
                url = hop(url, loc, noun);
                continue;
            }
            if (code == 404 || code == 410) {
                c.disconnect();
                throw new IOException(notPublished + " (the server answers " + code + " for " + url.substring(url.lastIndexOf('/') + 1)
                        + ")." + notPublishedTail);
            }
            if (code != 200) {
                c.disconnect();
                throw new IOException("The server of the " + noun + " (" + host(url) + ") refused the download (HTTP " + code
                        + "). Tap Resume to try again.");
            }
            InputStream in = c.getInputStream();
            return new InputStream() {
                @Override
                public int read() throws IOException {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int o, int n) throws IOException {
                    return in.read(b, o, n);
                }

                @Override
                public void close() {
                    c.disconnect();
                }
            };
        }
        throw new IOException("The server of the " + noun + " sent the phone round in circles (too many redirects)");
    }
}
