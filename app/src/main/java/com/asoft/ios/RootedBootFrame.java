package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Everything the boot screen decides that needs no phone: reading the session's files, following the run, what one
 * picture says, folding text into lines. It has no Android classes, no clock and no threads, so a test covers it.
 */
final class RootedBootFrame {
    private RootedBootFrame() {}

    static final String HINT = "To go back to Android, press both volume keys together for 3 seconds.";
    static final String TITLE = "iOS 27";
    static final String TITLE_MAC = "macOS 27";
    static final String TITLE_BACK = "Returning to Android";
    static final String LOGO_ENTRY = "assets/rooted/bootlogo.webp";
    /** The picture packs of iOS 27's story (RootedBootArt), as the apk holds them (stored, not compressed). */
    static final String PACK_ROOTED_ENTRY = "assets/boot/boot-seed-rooted.pack";
    static final String PACK_BACK_ENTRY = "assets/boot/boot-back.pack";
    /** macOS's own story for the rooted mode, and its way back (box packs, BootPack version 2). */
    static final String PACK_MAC_ROOTED_ENTRY = "assets/boot/boot-mac-rooted.pack";
    static final String PACK_MAC_BACK_ENTRY = "assets/boot/boot-mac-back.pack";

    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static final int TAKE_LIMIT = 1048576;
    private static final int END_LIMIT = 131072;
    private static final int WORD_LIMIT = 4096;
    private static final long DEFAULT_BOUND = 1800;
    private static final long MIN_BOUND = 10;
    private static final long MAX_BOUND = 7200;
    private static final long DRAWS_GRACE_MS = 1500;
    private static final long BACK_GRACE_MS = 20000;
    private static final String NATIVE_MARK = "oneios-display: display projection set to the active mode";
    /** The display helper's line when xnuhost's rotate= made it turn the display's projection. */
    private static final String TURN_MARK = "oneios-display: display turned by ";
    private static final String TURN_TAIL = " degrees";
    private static final int CONF_LIMIT = 65536;
    private static final String STEP_MARK = "=== [";
    private static final String STEP_TAIL = "/5] ";

    /** The command line. Immutable. */
    static final class Order {
        final String apk;
        final String stage;
        final long boundSeconds;
        final boolean alone;
        /** The return's own screen: it follows the return's log, not a boot. */
        final boolean back;

        private Order(String apk, String stage, long boundSeconds, boolean alone, boolean back) {
            this.apk = apk;
            this.stage = stage;
            this.boundSeconds = boundSeconds;
            this.alone = alone;
            this.back = back;
        }
    }

    /** The command line as an order, or null when it cannot be used. */
    static Order order(String[] args) {
        if (args == null || args.length < 2) {
            return null;
        }
        String apk = args[0];
        String stage = args[1];
        if (apk == null || apk.isEmpty() || stage == null || stage.isEmpty()) {
            return null;
        }
        long bound = DEFAULT_BOUND;
        if (args.length >= 3 && args[2] != null) {
            bound = parseBound(args[2]);
        }
        boolean alone = args.length >= 4 && "alone".equals(args[3]);
        boolean back = args.length >= 4 && "back".equals(args[3]);
        return new Order(apk, stage, bound, alone, back);
    }

    /**
     * A number of 1 to 18 ASCII digits (nothing else: no sign, no space) held between the bounds; anything else gives
     * the default. 18 digits always fit a long.
     */
    private static long parseBound(String word) {
        if (word.isEmpty() || word.length() > 18) {
            return DEFAULT_BOUND;
        }
        long number = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c < '0' || c > '9') {
                return DEFAULT_BOUND;
            }
            number = number * 10 + (c - '0');
        }
        return Math.max(MIN_BOUND, Math.min(MAX_BOUND, number));
    }

    /**
     * Adds the whole lines that a growing log gained since position {@code from} and returns the position to go on
     * from. An unfinished last line stays unread until its end arrives.
     */
    static long take(File file, long from, List<String> into) {
        long start = Math.max(0, from);
        if (file == null) {
            return start;
        }
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            if (length == start) {
                return start;
            }
            if (length < start) {
                // The log was started again: read it from its beginning.
                start = 0;
                if (length == 0) {
                    return 0;
                }
            }
            int count = (int) Math.min(length - start, TAKE_LIMIT);
            byte[] piece = new byte[count];
            in.seek(start);
            in.readFully(piece);
            int last = count - 1;
            while (last >= 0 && piece[last] != '\n') {
                last--;
            }
            if (last < 0) {
                // No line end: a full piece is one endless line, which is dropped; a short one may still grow.
                return count == TAKE_LIMIT ? start + count : start;
            }
            if (into != null) {
                splitLines(piece, last, into);
            }
            return start + last + 1;
        } catch (IOException e) {
            return start;
        }
    }

    /** Splits {@code piece[0..lastEnd)} at each LF; the byte at lastEnd is the LF that ends the final line. */
    private static void splitLines(byte[] piece, int lastEnd, List<String> into) {
        int from = 0;
        for (int i = 0; i <= lastEnd; i++) {
            if (piece[i] == '\n') {
                into.add(new String(piece, from, i - from, UTF8).replace("\u0000", ""));
                from = i + 1;
            }
        }
    }

    /** The last 131,072 bytes of a file (all when shorter) as text; "" when it cannot be read. */
    static String end(File file) {
        if (file == null) {
            return "";
        }
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            int count = (int) Math.min(length, END_LIMIT);
            byte[] bytes = new byte[count];
            in.seek(length - count);
            in.readFully(bytes);
            return new String(bytes, UTF8);
        } catch (IOException e) {
            return "";
        }
    }

    /** The first 4096 bytes of a file as trimmed text; "" when it cannot be read. */
    static String word(File file) {
        if (file == null) {
            return "";
        }
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            int count = (int) Math.min(in.length(), WORD_LIMIT);
            byte[] bytes = new byte[count];
            in.readFully(bytes);
            return new String(bytes, UTF8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * The system the session runs, as the stage's {@code bin/guest.set} names it (R-14.13): iOS 27 (no file, or
     * {@code hosted27}) or macOS ({@code hostedmac}). Immutable.
     */
    static final class Guest {
        static final Guest IOS = new Guest("iOS", TITLE, false);
        static final Guest MAC = new Guest("macOS", TITLE_MAC, true);

        /** The system's name in the texts. */
        final String name;
        /** The screen's title while the system starts. */
        final String title;
        /** macOS: its own stages 8 and 9, its own picture, and the set's turn. */
        final boolean mac;

        private Guest(String name, String title, boolean mac) {
            this.name = name;
            this.title = title;
            this.mac = mac;
        }
    }

    /** The system of a {@code bin/guest.set} word; anything but macOS's word is iOS 27, as the session takes it. */
    static Guest guest(String guestSetWord) {
        return HostedSystem.MACOS.id.equals(guestSetWord) ? Guest.MAC : Guest.IOS;
    }

    /**
     * The image set's folder as the phone names it, from {@code bin/app.path}'s word (the app's data folder, one of
     * the two packages) and the set's word; null when either is not one the session accepts.
     */
    static String imageFolder(String appPath, String guestSetWord) {
        if (!"/data/data/com.asoft.ios".equals(appPath) && !"/data/data/com.asoft.ios.dev".equals(appPath)) {
            return null;
        }
        String set = guestSetWord == null || guestSetWord.isEmpty() ? HostedSystem.IOS27.id : guestSetWord;
        if (HostedSystem.of(set) == null) {
            return null;
        }
        return appPath + "/files/" + set + "/image";
    }

    /**
     * The quarter turns (0 to 3) a text of xnuhost.conf settings asks for with {@code rotate=}, or -1 when it does not
     * set it. Read as the engine reads the file: one {@code key=value} per line, blank lines and {@code #} lines
     * skipped, the last setting wins; a value other than 0, 90, 180 or 270 is no turn the engine would start with.
     */
    static int confTurn(String conf) {
        if (conf == null) {
            return -1;
        }
        int turn = -1;
        for (String raw : conf.split("\n", -1)) {
            String line = raw.trim();
            if (line.isEmpty() || line.charAt(0) == '#' || !line.startsWith("rotate=")) {
                continue;
            }
            String value = line.substring("rotate=".length());
            if ("0".equals(value) || "90".equals(value) || "180".equals(value) || "270".equals(value)) {
                turn = Integer.parseInt(value) / 90;
            }
        }
        return turn;
    }

    /**
     * The turn the engine gives the guest's picture, in quarter turns as Android's Surface.ROTATION_* (1 = the phone
     * turned a quarter counter-clockwise, its top to the left): the runtime's xnuhost.conf (applied as the command
     * line, so it wins), else the image set's overlay/userland/xnuhost.conf, else the set's own xnuhost.conf, else 0.
     */
    static int setTurn(String runtimeConf, String overlayConf, String imageConf) {
        for (String conf : new String[] {runtimeConf, overlayConf, imageConf}) {
            int turn = confTurn(conf);
            if (turn >= 0) {
                return turn;
            }
        }
        return 0;
    }

    /** The set's turn read from the stage and the set's files; 0 when nothing says otherwise. */
    static int setTurn(File stage, String root) {
        if (stage == null) {
            return 0;
        }
        String image = imageFolder(word(new File(stage, "bin/app.path")), word(new File(stage, "bin/guest.set")));
        String prefix = root == null ? "" : root;
        String imageConf = image == null ? null : head(new File(prefix + image + "/xnuhost.conf"));
        String overlayConf = image == null ? null : head(new File(prefix + image + "/overlay/userland/xnuhost.conf"));
        return setTurn(head(new File(stage, "runtime/xnuhost.conf")), overlayConf, imageConf);
    }

    /** The first 65,536 bytes of a file as text; null when it cannot be read. */
    static String head(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            int count = (int) Math.min(in.length(), CONF_LIMIT);
            byte[] bytes = new byte[count];
            in.readFully(bytes);
            return new String(bytes, UTF8);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The quarter turns of the display helper's projection after xnuhost's rotate= (its log line {@code display
     * turned by <degrees> degrees ...}); 0 when the text has no such line.
     */
    static int displayTurn(String displayLog) {
        if (displayLog == null) {
            return 0;
        }
        int at = displayLog.indexOf(TURN_MARK);
        if (at < 0) {
            return 0;
        }
        int from = at + TURN_MARK.length();
        int end = from;
        while (end < displayLog.length() && end - from < 4 && displayLog.charAt(end) >= '0'
                && displayLog.charAt(end) <= '9') {
            end++;
        }
        if (end == from || !displayLog.startsWith(TURN_TAIL, end)) {
            return 0;
        }
        int degrees = Integer.parseInt(displayLog.substring(from, end));
        return degrees % 90 == 0 ? (degrees / 90) % 4 : 0;
    }

    /**
     * Where a picture drawn upright for the person holding the phone goes in the layer: the layer's own space may lie
     * turned against the panel (Android's rotation, or the display helper's turn), the picture is wanted at
     * {@code contentTurn}. The canvas is moved by (dx, dy) and turned by {@code degrees} clockwise; the picture is drawn
     * {@code width} x {@code height} in it. Immutable.
     */
    static final class Placement {
        final int quarters;
        final int width;
        final int height;
        final float dx;
        final float dy;
        final float degrees;

        private Placement(int quarters, int width, int height, float dx, float dy) {
            this.quarters = quarters;
            this.width = width;
            this.height = height;
            this.dx = dx;
            this.dy = dy;
            this.degrees = 90f * quarters;
        }

        /** Where a point of the picture lands in the layer's buffer. */
        float[] map(float x, float y) {
            switch (quarters) {
                case 1:
                    return new float[] {dx - y, dy + x};
                case 2:
                    return new float[] {dx - x, dy - y};
                case 3:
                    return new float[] {dx + y, dy - x};
                default:
                    return new float[] {x, y};
            }
        }
    }

    /** The placement of a picture wanted at {@code contentTurn} into a buffer of a layer space at {@code layerTurn}. */
    static Placement place(int bufferWidth, int bufferHeight, int contentTurn, int layerTurn) {
        int q = (((contentTurn - layerTurn) % 4) + 4) % 4;
        switch (q) {
            case 1:
                return new Placement(1, bufferHeight, bufferWidth, bufferWidth, 0);
            case 2:
                return new Placement(2, bufferWidth, bufferHeight, bufferWidth, bufferHeight);
            case 3:
                return new Placement(3, bufferHeight, bufferWidth, 0, bufferHeight);
            default:
                return new Placement(0, bufferWidth, bufferHeight, 0, 0);
        }
    }

    /**
     * Where macOS's picture puts its parts, in pixels of a picture {@code width} x {@code height}: the home card's
     * notebook with the boot ring and the logo on its black screen, the texts beside it when the picture is wide (left
     * edge at {@link #textX}) and under it when it is not (centred on {@link #textX}), the way back at the bottom. The
     * room the texts and the way back take is kept for three lines and two lines, so nothing moves when a longer line
     * comes. Immutable.
     */
    static final class MacPlace {
        /** The notebook's outline height is this share of its lid's width (lid 1 : 1.52 plus a base of 0.05). */
        static final float OUTLINE_HIGH = 1f / 1.52f + 0.05f;
        /** The base stands out of the lid by this share of the lid's width on each side. */
        static final float BASE_OVER = 0.045f;

        final boolean wide;
        final float u;
        final float lidLeft;
        final float lidTop;
        final float lidWidth;
        final float lidHeight;
        final float baseHeight;
        /** The lid's corner radius, its metal edge, and the black front's border round the screen. */
        final float corner;
        final float edge;
        final float border;
        final float screenLeft;
        final float screenTop;
        final float screenRight;
        final float screenBottom;
        final float screenCorner;
        final float ringX;
        final float ringY;
        final float ringRadius;
        final float ringStroke;
        final float textX;
        final float titleBase;
        final float lineStart;
        final float foldWidth;
        /** The way back: its last line's baseline, its fold width, and the top of its two lines' room. */
        final float hintBase;
        final float hintWidth;
        final float hintTop;

        MacPlace(int width, int height) {
            u = unit(width, height);
            wide = width > height;
            float margin = 24f * u;
            hintBase = height - (wide ? 40f : 56f) * u;
            hintWidth = width - 56f * u;
            hintTop = hintBase - 14f * u - 21f * u;
            // title, three lines and the seconds under the first line's baseline
            float textsBelow = 2f * 23f * u + 22f * u;
            float lw;
            float cx;
            float cy;
            if (wide) {
                float column = Math.min(0.40f * width, 320f * u);
                float gap = 32f * u;
                float byWidth = (width - column - gap - 2f * margin) / (1f + 2f * BASE_OVER);
                float byHeight = (hintTop - 2f * margin) / OUTLINE_HIGH;
                lw = Math.max(60f * u, Math.min(300f * u, Math.min(byWidth, byHeight)));
                float outline = (1f + 2f * BASE_OVER) * lw;
                float left = (width - (outline + gap + column)) / 2f;
                cx = left + outline / 2f;
                // the middle of the room between the top margin and the margin above the way back
                cy = hintTop / 2f;
                textX = left + outline + gap;
                foldWidth = column;
                titleBase = cy - 6f * u;
                lineStart = cy + 30f * u;
            } else {
                float textsRoom = 56f * u + 34f * u + textsBelow + margin;
                float byHeight = (hintTop - margin - textsRoom) / OUTLINE_HIGH;
                lw = Math.max(60f * u, Math.min(Math.min(0.8f * width, 272f * u), byHeight));
                float half = OUTLINE_HIGH * lw / 2f;
                cx = width / 2f;
                cy = Math.max(margin + half, Math.min(0.33f * height, hintTop - textsRoom - half));
                textX = cx;
                foldWidth = width - 48f * u;
                titleBase = cy + half + 56f * u;
                lineStart = titleBase + 34f * u;
            }
            lidWidth = lw;
            lidHeight = lw / 1.52f;
            baseHeight = Math.max(3f, lw * 0.05f);
            corner = lw * 0.045f;
            edge = Math.max(1f, lw * 0.012f);
            border = Math.max(2f, lw * 0.022f);
            lidLeft = cx - lw / 2f;
            lidTop = cy - (lidHeight + baseHeight) / 2f;
            screenLeft = lidLeft + edge + border;
            screenTop = lidTop + edge + border;
            screenRight = lidLeft + lw - edge - border;
            screenBottom = lidTop + lidHeight - border * 0.6f;
            screenCorner = Math.max(0f, corner - edge - border);
            ringX = (screenLeft + screenRight) / 2f;
            ringY = (screenTop + screenBottom) / 2f;
            ringRadius = 0.30f * (screenBottom - screenTop);
            // the iOS ring's line: 4 units on a radius of 112
            ringStroke = Math.max(2f, ringRadius / 28f);
        }

        /** The bottom of everything the texts may take (title, three lines, seconds). */
        float textsBottom() {
            return lineStart + 2f * 23f * u + 22f * u;
        }
    }

    /** What one picture shows. Immutable. */
    static final class Picture {
        final String title;
        final String line;
        final boolean warn;
        final int bar;
        final long seconds;
        /** The way-back hint (both volume keys) is shown. */
        final boolean hint;
        /** The ring empties as the bar grows (the return's screen) instead of filling. */
        final boolean emptying;

        private Picture(String title, String line, boolean warn, int bar, long seconds, boolean hint,
                boolean emptying) {
            this.title = title;
            this.line = line;
            this.warn = warn;
            this.bar = bar;
            this.seconds = seconds;
            this.hint = hint;
            this.emptying = emptying;
        }

        /** Two pictures with equal keys look the same (the seconds count in steps of 5). */
        String key() {
            // Each text is written with its length in front, so no two different pictures can share a key.
            return title.length() + ":" + title + line.length() + ":" + line + (warn ? "W" : "N") + (hint ? "H" : "-")
                    + bar + "," + (seconds / 5);
        }
    }

    /**
     * A picture of a boot that is read from the engine's log, shown by the rootless screen: a title, one line, no
     * warning, no hint about the volume keys, a ring filling with {@code bar}.
     */
    static Picture picture(String title, String line, int bar, long seconds) {
        return new Picture(title, line, false, bar, Math.max(0, seconds), false, false);
    }

    /**
     * The rootless screen's way back (HostedBackView), drawn as the rooted return's: its title, the return's line for {@code step}
     * (1: the system ends, 2: nothing of it is left), and the ring emptying by the step, as the return's screen has it.
     */
    static Picture backPicture(int step, Guest guest, long seconds) {
        int bar = Math.min(RootedBootStage.TOP, Math.max(1, step) * 2);
        return new Picture(TITLE_BACK, returnCaption(step, guest), false, bar, Math.max(0, seconds), false, true);
    }

    /**
     * The step number of a step line of the return's log ({@code === [<digit>/5] <title> ===}, with or without the
     * time in front of it), else 0.
     */
    static int returnStep(String line) {
        if (line == null) {
            return 0;
        }
        int at = line.indexOf(STEP_MARK);
        if (at < 0 || line.length() < at + STEP_MARK.length() + 3) {
            return 0;
        }
        char digit = line.charAt(at + STEP_MARK.length());
        if (digit < '1' || digit > '9' || !line.startsWith(STEP_TAIL, at + STEP_MARK.length() + 1)) {
            return 0;
        }
        return digit - '0';
    }

    /** The return's screen's line for a step of the return; 0 is before its first step line was read. */
    static String returnCaption(int step) {
        return returnCaption(step, Guest.IOS);
    }

    /** {@link #returnCaption(int)} with the name of the system that ran. */
    static String returnCaption(int step, Guest guest) {
        switch (step) {
            case 0:
            case 1:
                return "Ending " + guest.name;
            case 2:
                return "Making sure nothing of " + guest.name + " is left running";
            case 3:
                return "Starting Android's display again";
            default:
                return "Starting Android";
        }
    }

    /** Follows one run. One per run, used from one thread. */
    static final class Watch {
        private final long startMs;
        private final boolean alone;
        private final long boundMs;
        private final boolean returning;

        private int stage;
        private int returnStep;
        private final RootedBootStage.Reading kept = new RootedBootStage.Reading();
        private boolean back;
        private long backSinceMs;
        private boolean drawing;
        private long drawingSinceMs;
        private boolean nativePanel;
        private int panelTurn;
        private final Guest guest;

        private Watch(long startMs, boolean alone, long boundMs, boolean returning, Guest guest) {
            this.startMs = startMs;
            this.alone = alone;
            this.boundMs = boundMs;
            this.returning = returning;
            this.guest = guest == null ? Guest.IOS : guest;
            kept.guest = this.guest.name;
        }

        /** A session is watched. */
        Watch(long startMs) {
            this(startMs, Guest.IOS);
        }

        /** A session of {@code guest} is watched. */
        Watch(long startMs, Guest guest) {
            this(startMs, false, 0, false, guest);
        }

        /** "alone": the stages by the clock. */
        Watch(long startMs, long boundMs) {
            this(startMs, boundMs, Guest.IOS);
        }

        /** "alone" with the texts of {@code guest}. */
        Watch(long startMs, long boundMs, Guest guest) {
            this(startMs, true, boundMs, false, guest);
        }

        /** The return's own screen: it follows the step lines of the return's log and never leaves by itself. */
        static Watch forReturn(long startMs) {
            return forReturn(startMs, Guest.IOS);
        }

        /** The return's screen after a session of {@code guest}. */
        static Watch forReturn(long startMs, Guest guest) {
            return new Watch(startMs, false, 0, true, guest);
        }

        /** Takes new lines of the engine's log (of the return's log for the return's screen). */
        void lines(List<String> newLogLines) {
            if (alone || newLogLines == null || newLogLines.isEmpty()) {
                return;
            }
            if (returning) {
                for (String line : newLogLines) {
                    returnStep = Math.max(returnStep, returnStep(line));
                }
                return;
            }
            RootedBootStage.Reading r = RootedBootStage.follow(newLogLines, stage, guest.mac);
            stage = r.stage;
            if (r.bootBegan) {
                kept.panic = "";
                kept.cause = "";
                kept.exitCode = "";
                kept.lastFault = "";
                kept.rebootFlags = -1;
                kept.systemHalt = false;
            }
            if (r.rebootFlags >= 0) {
                kept.rebootFlags = r.rebootFlags;
                kept.systemHalt = r.systemHalt;
            } else if (r.systemHalt) {
                kept.systemHalt = true;
            }
            if (kept.panic.isEmpty()) {
                kept.panic = r.panic;
            }
            if (!r.cause.isEmpty()) {
                kept.cause = r.cause;
            }
            if (!r.exitCode.isEmpty()) {
                kept.exitCode = r.exitCode;
            }
            if (!r.lastFault.isEmpty()) {
                kept.lastFault = r.lastFault;
            }
        }

        /**
         * Takes what the session's other files say at {@code nowMs}. The return's screen takes only the display
         * helper's turn (the turned projection stays until the return restarts the display).
         */
        void look(long nowMs, String stateWord, String displayLogEnd, boolean ready) {
            if (alone) {
                return;
            }
            if (panelTurn == 0) {
                panelTurn = displayTurn(displayLogEnd);
            }
            if (returning) {
                return;
            }
            String state = stateWord == null ? "" : stateWord;
            String display = displayLogEnd == null ? "" : displayLogEnd;
            if (!back && ("returning".equals(state) || "returned".equals(state) || "failed".equals(state))) {
                back = true;
                backSinceMs = nowMs;
            }
            // The engine's ready sign: iOS's compositor has shown a frame of its own. Before it the display helper
            // shows the console's frame (black), which this screen covers.
            if (!drawing && ready) {
                drawing = true;
                drawingSinceMs = nowMs;
            }
            if (display.contains(NATIVE_MARK)) {
                nativePanel = true;
            }
        }

        /** True once the display helper has put the panel on its native mode. */
        boolean panelIsNative() {
            return nativePanel;
        }

        /**
         * The quarter turns of the display's projection that the display helper made for xnuhost's rotate= (the
         * layer space is the panel turned so); 0 while it has made none.
         */
        int panelTurn() {
            return panelTurn;
        }

        /** Null to stay; else why the boot screen leaves. */
        String leave(long nowMs) {
            if (alone || returning) {
                return null;
            }
            if (drawing && nowMs - drawingSinceMs > DRAWS_GRACE_MS) {
                return guest.name + " draws";
            }
            if (back && nowMs - backSinceMs > BACK_GRACE_MS) {
                return "back in Android";
            }
            return null;
        }

        /** How long ago iOS drew its first picture, as seen by {@link #look}; -1 while it has not. */
        long drawsForMs(long nowMs) {
            return drawing ? Math.max(0, nowMs - drawingSinceMs) : -1;
        }

        /** What the screen shows at {@code nowMs}. */
        Picture picture(long nowMs) {
            long seconds = Math.max(0, (nowMs - startMs) / 1000);
            if (returning) {
                int bar = Math.min(RootedBootStage.TOP, Math.max(1, returnStep) * 2);
                return new Picture(TITLE_BACK, returnCaption(returnStep, guest), false, bar, seconds, false, true);
            }
            int shownStage = stage;
            String ending = kept.howEnded();
            boolean goingBack = back;
            if (alone) {
                RootedBootStage.Sample sample = RootedBootStage.sample(nowMs - startMs, boundMs);
                shownStage = sample.stage;
                ending = sample.notice;
                goingBack = sample.goingBack;
            }
            String line;
            if (goingBack) {
                line = ending;
            } else if (!ending.isEmpty()) {
                line = ending;
            } else {
                line = RootedBootStage.caption(shownStage, guest.mac);
            }
            boolean warn = goingBack || !ending.isEmpty();
            int bar = goingBack ? 0 : shownStage;
            return new Picture(goingBack ? TITLE_BACK : guest.title, line, warn, bar, seconds, !goingBack, false);
        }
    }

    /** Measures a text; the screen gives a real one, a test a simple one. */
    interface Ruler {
        float width(String text);
    }

    /** The text as lines of whole words, at most {@code maxLines} of them (the last ends in an ellipsis if cut). */
    static List<String> fold(String text, float maxWidth, int maxLines, Ruler ruler) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty() || maxLines < 1) {
            return lines;
        }
        StringBuilder current = new StringBuilder();
        int at = 0;
        while (at < text.length()) {
            int next = text.indexOf(' ', at);
            int stop = next < 0 ? text.length() : next;
            if (stop > at) {
                String word = text.substring(at, stop);
                if (current.length() == 0) {
                    current.append(word);
                } else {
                    String joined = current + " " + word;
                    if (measure(ruler, joined) <= maxWidth) {
                        current.append(' ').append(word);
                    } else {
                        lines.add(current.toString());
                        current.setLength(0);
                        current.append(word);
                    }
                }
            }
            at = stop + 1;
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
        if (lines.size() > maxLines) {
            lines = new ArrayList<>(lines.subList(0, maxLines));
            lines.set(maxLines - 1, lines.get(maxLines - 1) + "\u2026");
        }
        return lines;
    }

    private static float measure(Ruler ruler, String text) {
        if (ruler == null) {
            return text.length();
        }
        try {
            float width = ruler.width(text);
            // A value that is not a number is taken as "fits".
            return Float.isNaN(width) ? 0f : width;
        } catch (RuntimeException e) {
            return 0f;
        }
    }

    /** One layout unit in pixels: the smaller side of the panel over 360, so every panel looks alike. */
    static float unit(int width, int height) {
        return Math.min(width, height) / 360f;
    }
}
