package com.asoft.ios;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The account macOS opens with, made by the app from the setup form and handed to the seed job as account.json
 * (setup_seed.py reads it). Whoever sets macOS up writes their own name and password, so macOS's Data seed is another one on each
 * phone; the plan's reference account (asoft, what the PC's set has) is the one account whose seed is the pinned reference.
 *
 * What is kept: the derived values only (the password's PBKDF2-HMAC-SHA512, and loginwindow's XOR form of it when "Log in
 * automatically" is on, which is what kcpassword is: the guest needs it to log in, so it is the one reversible value). The password
 * itself is used inside make() and wiped there; it is never written, logged, put in a command line or kept. Nothing here puts an
 * account value in a message, an exception text or a toString: the words say what is wrong and not what was typed (HostedMacAccountTest
 * holds that). The file is owner-only where the file system has permissions.
 *
 * Where it lives: files/hostedmac/account.json, beside kernel.own; once the seed is placed, account.seed holds that seed's SHA-256,
 * which is how the account of a Data store is found again. decide() is the one question asked before a setup begins; cancel(),
 * remove() and erase() are what each of those does with the two files. No Android classes.
 */
final class HostedMacAccount {
    static final int ITERATIONS = 50000;
    /** Names macOS has already: the ones its template's users and groups have, as far as they are known, and anything with a leading underscore. */
    /**
     * Names macOS 27.2.1's Data template already has as a user or group (its dslocal, read from 26B131: the plain ones; every name
     * that starts with "_" is refused apart), and "shared": setup_seed.py refuses these too, but only after the download.
     */
    static final String[] TAKEN = {
            "accessibility", "admin", "amavisd", "appowner", "appserver", "appserveradm", "appserverusr", "atsserver", "authedusers", "bin",
            "calendar", "certusers", "clamav", "consoleusers", "ctkd", "cyrusimap", "daemon", "devdocs", "dialer", "eppc", "everyone",
            "ftp", "group", "guest", "interactusers", "jabber", "kmem", "localaccounts", "lp", "lpadmin", "mail", "mailman", "mcxalr",
            "mysql", "netaccounts", "netusers", "network", "nobody", "nogroup", "operator", "owner", "postdrop", "postfix", "procmod",
            "procview", "qtss", "root", "sandbox", "securityagent", "shared", "spotlight", "sshd", "staff", "sys", "teamsserver", "tokend",
            "tty", "unknown", "utmp", "uucp", "wheel", "windowserver", "www"};
    static final String FILE = "account.json", SEED_RECORD = "account.seed";
    /**
     * The wallpaper a new Mac starts with: a still that changes with the time of day. macOS's own default is a video whose first frame
     * stops the screen for minutes on the phone. It is in the account, and an account without it stays without it: the account file
     * decides the seed's bytes, and a set made again for a Mac that has data must get the seed that data was made from.
     */
    static final String NEW_WALLPAPER = "sequoia";
    /**
     * A new Mac does not reopen the windows of the last session at login ("Reopen windows when logging in" in the Shut Down dialog is
     * off: loginwindow's TALLogoutSavesState false in the account's preferences). It is in the account like the wallpaper, and for
     * the same reason: an account without the key stays without it. The key only changes the bytes of one seed member (the boot job
     * that makes the home), no member is added, so the seed's counts and the pins do not change.
     */
    static final String NEW_REOPEN_WINDOWS = "reopenWindows";
    /** loginwindow's obfuscation key for kcpassword. */
    private static final int[] KC_KEY = {0x7D, 0x89, 0x52, 0x23, 0xD2, 0xBC, 0xDD, 0xEA, 0xA3, 0xB9, 0x1F};

    /** What the form asked for is not possible; the message says what to change and never what was typed. */
    static final class Refused extends Exception {
        Refused(String message) {
            super(message);
        }
    }

    final String name, realname, guid, salt, entropy, kcpassword;
    /** NEW_WALLPAPER, or null: macOS's own default (the reference account, and accounts made before the key). */
    final String wallpaper;
    /** FALSE: no windows are reopened at login (new accounts); null: macOS's own default (the reference account, accounts made before the key). */
    final Boolean reopenWindows;

    private HostedMacAccount(String name, String realname, String guid, String salt, String entropy, String kcpassword, String wallpaper,
                             Boolean reopenWindows) {
        this.name = name;
        this.realname = realname;
        this.guid = guid;
        this.salt = salt;
        this.entropy = entropy;
        this.kcpassword = kcpassword;
        this.wallpaper = wallpaper;
        this.reopenWindows = reopenWindows;
    }

    /** The account logs in by itself (kcpassword and the loginwindow preference go into the seed). */
    boolean autoLogin() {
        return kcpassword != null;
    }

    /** No value of the account: a log line that prints it prints this. */
    @Override
    public String toString() {
        return "a Mac account" + (autoLogin() ? " (logs in automatically)" : "");
    }

    // -- the checks ---------------------------------------------------------------------------------------------

    private static boolean control(CharSequence s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isISOControl(s.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** Why @name cannot be the account name (plain words, no value), or null. */
    static String nameProblem(String name) {
        if (name == null || name.isEmpty()) {
            return "Write an account name.";
        }
        if (name.charAt(0) == '_') {
            return "Account names that start with an underscore belong to macOS itself. Choose another.";
        }
        if (!name.matches("[a-z][a-z0-9_-]{0,30}")) {
            return "The account name has to be 1 to 31 characters: small letters a to z, digits, - and _, starting with a letter.";
        }
        for (String t : TAKEN) {
            if (t.equals(name)) {
                return "macOS already has an account or group with that name. Choose another.";
            }
        }
        return null;
    }

    static String realnameProblem(String realname) {
        if (realname == null || realname.trim().isEmpty()) {
            return "Write your full name.";
        }
        if (realname.length() > 255) {
            return "The full name can have 255 characters at most.";
        }
        if (control(realname)) {
            return "The full name cannot have control characters.";
        }
        return null;
    }

    static String passwordProblem(char[] password, char[] again) {
        if (password == null || password.length < 4) {
            return "The password needs at least 4 characters (macOS's own rule).";
        }
        if (control(java.nio.CharBuffer.wrap(password))) {
            return "The password cannot have control characters.";
        }
        if (again != null && !Arrays.equals(password, again)) {
            return "The two passwords are not the same.";
        }
        return null;
    }

    /** The first thing wrong with the form, in plain words, or null. */
    static String problem(String realname, String name, char[] password, char[] again) {
        String p = realnameProblem(realname);
        if (p == null) {
            p = nameProblem(name);
        }
        return p != null ? p : passwordProblem(password, again);
    }

    /** An account name from a full name: small letters and digits only, Turkish and other accented letters as plain ones ("Ömer Çağ" -> "omercag"). */
    static String suggest(String fullName) {
        if (fullName == null) {
            return "";
        }
        String s = fullName.replace('ı', 'i').replace('İ', 'i').replace("ß", "ss").replace('ø', 'o').replace('đ', 'd').replace('ł', 'l');
        s = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < 31; i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' && b.length() > 0) {
                b.append(c);
            }
        }
        return b.toString();
    }

    // -- making ---------------------------------------------------------------------------------------------------

    /** PBKDF2-HMAC-SHA512 of @password (UTF-8), 128 bytes. */
    static byte[] pbkdf2(byte[] password, byte[] salt, int iterations) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(password, "HmacSHA512"));
            byte[] out = new byte[128];
            for (int block = 1; block <= 2; block++) {
                mac.update(salt);
                mac.update(ByteBuffer.allocate(4).putInt(block).array());
                byte[] u = mac.doFinal(), t = u.clone();
                for (int i = 1; i < iterations; i++) {
                    u = mac.doFinal(u);
                    for (int j = 0; j < t.length; j++) {
                        t[j] ^= u[j];
                    }
                }
                System.arraycopy(t, 0, out, (block - 1) * 64, 64);
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("no HMAC-SHA512 here");
        }
    }

    /** loginwindow's XOR form of the password for the automatic login (private/etc/kcpassword). */
    static byte[] kcpassword(byte[] password) {
        int n = password.length + 1;
        byte[] data = new byte[n + (12 - n % 12) % 12];
        System.arraycopy(password, 0, data, 0, password.length);
        for (int i = 0; i < data.length; i++) {
            data[i] ^= (byte) KC_KEY[i % KC_KEY.length];
        }
        return data;
    }

    static String hex(byte[] b) {
        return HostedHashList.hex(b);
    }

    /**
     * The account of a form. The checks are problem()'s (a failure is a Refused with those words); guid and salt are random. @password is
     * wiped before this returns, whatever happens.
     */
    static HostedMacAccount make(String realname, String name, char[] password, char[] again, boolean autoLogin, SecureRandom random)
            throws Refused {
        byte[] pw = null;
        try {
            String why = problem(realname, name, password, again);
            if (why != null) {
                throw new Refused(why);
            }
            // (encoded straight from the char[]: no String of the password is made, and the encoder's buffer is wiped below)
            ByteBuffer enc = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(password));
            pw = new byte[enc.remaining()];
            enc.get(pw);
            if (enc.hasArray()) {
                Arrays.fill(enc.array(), (byte) 0);
            }
            byte[] salt = new byte[32], g = new byte[16];
            random.nextBytes(salt);
            random.nextBytes(g);
            ByteBuffer bb = ByteBuffer.wrap(g);
            String guid = new UUID(bb.getLong(), bb.getLong()).toString().toUpperCase(Locale.ROOT);
            return new HostedMacAccount(name, realname.trim(), guid, hex(salt), hex(pbkdf2(pw, salt, ITERATIONS)),
                    autoLogin ? hex(kcpassword(pw)) : null, NEW_WALLPAPER, Boolean.FALSE);
        } finally {
            Arrays.fill(password, '\0');
            if (again != null) {
                Arrays.fill(again, '\0');
            }
            if (pw != null) {
                Arrays.fill(pw, (byte) 0);
            }
        }
    }

    // -- the file -------------------------------------------------------------------------------------------------

    private static boolean hex(String s, int len) {
        return s != null && s.length() == len && s.matches("[0-9a-f]+");
    }

    /** account.json's object as the script reads it. */
    Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", 1L);
        m.put("name", name);
        m.put("realname", realname);
        m.put("guid", guid);
        m.put("salt", salt);
        m.put("iterations", (long) ITERATIONS);
        m.put("entropy", entropy);
        m.put("kcpassword", kcpassword == null ? MiniJson.JNULL : kcpassword);
        if (wallpaper != null) {
            m.put("wallpaper", wallpaper);
        }
        if (reopenWindows != null) {
            m.put(NEW_REOPEN_WINDOWS, reopenWindows);
        }
        return m;
    }

    String toJson() {
        return HostedManifest.dumps(toMap(), 1) + "\n";
    }

    /** The account of an object (account.json's, or the plan's reference.account); an IOException that names the field, never its value. */
    static HostedMacAccount fromMap(Map<?, ?> m) throws IOException {
        if (MiniJson.num(m, "format", -1) != 1) {
            throw new IOException("the account is not of the format this app reads");
        }
        String name = MiniJson.str(m, "name"), real = MiniJson.str(m, "realname"), guid = MiniJson.str(m, "guid"),
                salt = MiniJson.str(m, "salt"), entropy = MiniJson.str(m, "entropy");
        Object kc = m.get("kcpassword");
        if (nameProblem(name) != null || realnameProblem(real) != null) {
            throw new IOException("the account has a name or full name that is not usable");
        }
        if (!guid.matches("[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}")) {
            throw new IOException("the account has no usable guid");
        }
        if (!hex(salt, 64) || !hex(entropy, 256) || MiniJson.num(m, "iterations", -1) != ITERATIONS) {
            throw new IOException("the account has no usable salt, iterations or entropy");
        }
        String kcp = null;
        if (kc instanceof String) {
            kcp = (String) kc;
            if (kcp.isEmpty() || kcp.length() % 24 != 0 || !hex(kcp, kcp.length())) {
                throw new IOException("the account has no usable kcpassword");
            }
        } else if (kc != null && kc != MiniJson.JNULL) {
            throw new IOException("the account has no usable kcpassword");
        }
        if (m.containsKey("wallpaper") && !NEW_WALLPAPER.equals(m.get("wallpaper"))) {
            throw new IOException("the account has a wallpaper this app does not know");
        }
        if (m.containsKey(NEW_REOPEN_WINDOWS) && !Boolean.FALSE.equals(m.get(NEW_REOPEN_WINDOWS))) {
            throw new IOException("the account has a reopenWindows this app does not know");
        }
        return new HostedMacAccount(name, real, guid, salt, entropy, kcp, (String) m.get("wallpaper"), (Boolean) m.get(NEW_REOPEN_WINDOWS));
    }

    static HostedMacAccount parse(String json) throws IOException {
        Object o = MiniJson.parse(json);
        if (!(o instanceof Map)) {
            throw new IOException("the account file is not an account");
        }
        return fromMap((Map<?, ?>) o);
    }

    static File file(File root) {
        return new File(root, FILE);
    }

    static File seedRecord(File root) {
        return new File(root, SEED_RECORD);
    }

    /** Writes the account to @f through a .part file; owner-only where the file system has permissions. */
    void write(File f) throws IOException {
        File part = new File(f.getPath() + ".part");
        part.getParentFile().mkdirs();
        part.delete();
        try {
            try {
                Files.createFile(part.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException e) {
                Files.createFile(part.toPath());
                part.setReadable(false, false);
                part.setReadable(true, true);
                part.setWritable(false, false);
                part.setWritable(true, true);
            }
            Files.write(part.toPath(), toJson().getBytes(StandardCharsets.UTF_8));
            Files.move(part.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            part.delete();
        }
    }

    /** The account kept in @f, or null when there is none or it is not usable (a damaged file asks again). */
    static HostedMacAccount read(File f) {
        try {
            if (!f.isFile() || f.length() > 4096) {
                return null;
            }
            return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The SHA-256 account.seed holds, or null. */
    static String seedOf(File root) {
        File f = seedRecord(root);
        try {
            if (!f.isFile() || f.length() > 200) {
                return null;
            }
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim();
            return s.matches("[0-9a-f]{64}") ? s : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Records that the set's seed (@sha256) was made with the kept account. */
    static void writeSeedRecord(File root, String sha256) throws IOException {
        Files.write(seedRecord(root).toPath(), (sha256 + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    // -- the reference account ------------------------------------------------------------------------------------

    /** This is the plan's reference account (every derived value the same), so its seed is the reference seed. */
    boolean isReference(HostedSetupPlan plan) {
        HostedMacAccount r = reference(plan);
        return r != null && r.guid.equals(guid) && r.salt.equals(salt) && r.entropy.equals(entropy) && java.util.Objects.equals(r.kcpassword, kcpassword)
                && r.name.equals(name) && r.realname.equals(realname) && java.util.Objects.equals(r.wallpaper, wallpaper)
                && java.util.Objects.equals(r.reopenWindows, reopenWindows);
    }

    /** The plan's reference account (asoft, what the PC's set has), or null for a plan that has none. */
    static HostedMacAccount reference(HostedSetupPlan plan) {
        return plan.seed == null ? null : plan.seed.referenceAccount;
    }

    // -- the question before a setup ----------------------------------------------------------------------------------

    enum Kind {
        /** No account is kept and no store needs one: the form asks. */
        ASK,
        /** The account of an unfinished setup, or of the set's seed, is used again; nothing is asked. */
        KEPT,
        /** The store was made from the reference seed: the reference account is used; nothing is asked. */
        REFERENCE,
        /** Set up must not begin: a Data store is there that this setup's seed cannot be the seed of. */
        REFUSED
    }

    static final class Decision {
        final Kind kind;
        /** KEPT and REFERENCE: the account to make the seed with. */
        final HostedMacAccount account;
        /** REFUSED: why, in words for the screen. */
        final String reason;

        Decision(Kind kind, HostedMacAccount account, String reason) {
            this.kind = kind;
            this.account = account;
            this.reason = reason;
        }

        @Override
        public String toString() {
            return kind.toString();
        }
    }

    /**
     * Which account Set up makes the seed with, or why it must not begin, from the Data store (run/data) and its record, account.json,
     * account.seed and the plan. No store: the account of an unfinished setup (account.json) goes on, else the form asks. A store
     * whose record R is account.seed: the kept account again; R is the plan's reference seed: the reference account; anything else, or
     * no record at all: refused, because a seed made now would start the Mac over with another one and erase its data.
     */
    static Decision decide(File root, HostedSetupPlan plan) {
        HostedMacAccount kept = read(file(root));
        if (!HostedData.exists(HostedRun.data(root))) {
            return kept != null ? new Decision(Kind.KEPT, kept, null) : new Decision(Kind.ASK, null, null);
        }
        String record = HostedStoreSeed.recorded(HostedRun.data(root));
        if (record != null) {
            if (kept != null && record.equals(seedOf(root))) {
                return new Decision(Kind.KEPT, kept, null);
            }
            HostedMacAccount ref = reference(plan);
            if (ref != null && record.equalsIgnoreCase(plan.seed.referenceSeedSha256)) {
                return new Decision(Kind.REFERENCE, ref, null);
            }
        }
        return new Decision(Kind.REFUSED, null, "The " + plan.system.device + " has data on this phone, and " + (record == null
                ? "the app has no note of which account it was made with"
                : "it was made with another account than this setup could make")
                + ": a seed made now would start it over and erase that data. Nothing was changed. To set it up again, erase the "
                + plan.system.device + " first (its menu on the home screen), then tap Set up.");
    }

    // -- what Cancel, Remove and Erase do with the two files --------------------------------------------------------

    private static boolean store(File root) {
        return HostedData.exists(HostedRun.data(root));
    }

    private static boolean seedPlaced(File root) {
        return seedRecord(root).isFile() || new File(HostedRun.image(root), "data.seed").isFile();
    }

    /** What the files are for once the set is gone or never was: delete both. */
    private static void drop(File root) {
        file(root).delete();
        seedRecord(root).delete();
    }

    /** Cancel of a setup: account.json goes when no seed was placed and no store is there. Returns whether it was deleted. */
    static boolean cancel(File root) {
        if (seedPlaced(root) || store(root)) {
            return false;
        }
        return file(root).delete();
    }

    /** Remove of the set: both files go unless a Data store is there (its account is still the one that opens it). */
    static boolean remove(File root) {
        if (store(root)) {
            return false;
        }
        drop(root);
        return true;
    }

    /** After Erase of the Mac's store: both files stay while the set is there (its seed has that account), else they go. */
    static boolean erase(File root) {
        if (new File(HostedRun.image(root), "data.seed").isFile()) {
            return false;
        }
        drop(root);
        return true;
    }

    /** The names the form must refuse, as a list for the screen's own checks. */
    static List<String> takenNames() {
        return new ArrayList<>(Arrays.asList(TAKEN));
    }
}
