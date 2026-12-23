package com.asoft.ios;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;

/**
 * launchd's job cache (the OS volume's /System/Library/xpc/launchd.plist, a binary property list) with listed jobs made on-demand, and
 * the NGPUADD2 add-on that carries it to the kernel (asoft-jobs-cache=1) as xpc/launchd.plist. The same as kernel/jobs/asoft-jobs.py
 * of the kernel tree, byte for byte in the property list, so that the phone makes it from its own copy of Apple's file and no kit
 * carries that file.
 *
 * The list: one label a line, '#' comments. A job named loses RunAtLoad, KeepAlive and LaunchEvents; "keep-events LABEL" leaves the
 * events; "env LABEL KEY=VALUE" adds a variable. Labels that must stay eager (NEVER) are refused; one that the cache does not have
 * is passed over.
 */
final class LaunchdJobs {
    private LaunchdJobs() {}

    static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "com.apple.CommCenter", "com.apple.CommCenterRootHelper", "com.apple.CommCenterMobileHelper",
            "com.apple.telephonyutilities.callservicesd", "com.apple.akd", "com.apple.apsd", "com.apple.sharingd",
            "com.apple.chronod", "com.apple.backboardd", "com.apple.SpringBoard", "com.apple.mobile.keybagd",
            "com.apple.bluetoothd", "com.apple.wifid", "com.apple.imagent", "com.apple.identityservicesd",
            "com.apple.mDNSResponder", "com.apple.configd", "com.apple.securityd", "com.apple.notifyd",
            "com.apple.usernotificationsd", "com.apple.runningboardd", "com.apple.lsd", "com.apple.cfprefsd.xpc.daemon",
            "com.apple.mobile.installd", "com.apple.coreservices.useractivityd", "com.apple.locationd"));

    /** The changed cache and how many changes were made to it. */
    static final class Result {
        final byte[] plist;
        final int changes;

        Result(byte[] plist, int changes) {
            this.plist = plist;
            this.changes = changes;
        }
    }

    static Result edit(byte[] cache, String list) throws IOException {
        List<String> full = new ArrayList<>(), events = new ArrayList<>();
        List<String[]> env = new ArrayList<>();
        for (String raw : list.split("\r?\n")) {
            String line = raw.split("#", 2)[0].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] w = line.split("\\s+");
            if (w[0].equals("keep-events") && w.length == 2) {
                events.add(w[1]);
            } else if (w[0].equals("env") && w.length == 3 && w[2].indexOf('=') > 0) {
                int eq = w[2].indexOf('=');
                env.add(new String[] {w[1], w[2].substring(0, eq), w[2].substring(eq + 1)});
            } else if (w.length == 1) {
                full.add(line);
            } else {
                throw new IOException("the job list has a line that is not a label: " + line);
            }
        }
        List<String> named = new ArrayList<>(full);
        named.addAll(events);
        for (String l : named) {
            if (NEVER.contains(l)) {
                throw new IOException("the job list names " + l + ", which must stay as it is");
            }
        }
        Object top = read(cache);
        Object daemons = top instanceof Map ? ((Map<?, ?>) top).get("LaunchDaemons") : null;
        if (!(daemons instanceof Map)) {
            throw new IOException("launchd's job cache has no LaunchDaemons");
        }
        Map<Object, Map<Object, Object>> byLabel = new HashMap<>();
        for (Object v : ((Map<?, ?>) daemons).values()) {
            if (v instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> job = (Map<Object, Object>) v;
                byLabel.put(job.get("Label"), job);
            }
        }
        int changes = 0;
        for (String l : named) {
            Map<Object, Object> job = byLabel.get(l);
            if (job == null) {
                continue;
            }
            // (& and not &&: every key goes)
            boolean gone = job.remove("RunAtLoad") != null | job.remove("KeepAlive") != null;
            if (full.contains(l)) {
                gone |= job.remove("LaunchEvents") != null;
            }
            changes += gone ? 1 : 0;
        }
        for (String[] e : env) {
            Map<Object, Object> job = byLabel.get(e[0]);
            if (job != null) {
                Object vars = job.get("EnvironmentVariables");
                if (!(vars instanceof Map)) {
                    vars = new LinkedHashMap<>();
                    job.put("EnvironmentVariables", vars);
                }
                @SuppressWarnings("unchecked")
                Map<Object, Object> v = (Map<Object, Object>) vars;
                v.put(e[1], e[2]);
                changes++;
            }
        }
        return new Result(write(top), changes);
    }

    /** The line the kernel's log shows about the cache it took (xpc/asoft-jobs.txt), as asoft-jobs.py writes it. */
    static String note(String listName, byte[] list, byte[] cache, Result r) {
        return "asoft-jobs: list " + listName + " (" + sha16(list) + "), cache " + sha16(cache) + " -> " + sha16(r.plist) + ", " + r.changes + " changes\n";
    }

    private static String sha16(byte[] b) {
        return HostedSetupCore.digestOf(b, "SHA-256").substring(0, 16);
    }

    // -- the add-on -----------------------------------------------------------------------------------------------

    private static final byte[] ADDON_MAGIC = "NGPUADD2".getBytes(StandardCharsets.US_ASCII);

    /**
     * @base (an NGPUADD2 add-on with no xpc/ entry) with @plist and @note added as xpc/launchd.plist and xpc/asoft-jobs.txt; the
     * entries of @base stay byte for byte.
     */
    static byte[] addon(byte[] base, byte[] plist, String note) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(base).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        if (base.length < 24 || !Arrays.equals(Arrays.copyOf(base, 8), ADDON_MAGIC) || b.getLong(16) != base.length) {
            throw new IOException("the Metal add-on of the kernel kit is not one");
        }
        int count = b.getInt(8);
        long at = 24;
        for (int i = 0; i < count; i++) {
            if (at + 24 > base.length) {
                throw new IOException("the Metal add-on of the kernel kit is not whole");
            }
            long name = b.getInt((int) at) & 0xffffffffL, packed = b.getLong((int) at + 16);
            if (name < 2 || name > 160 || packed < 0 || packed > base.length || at + 24 + name > base.length) {
                throw new IOException("the Metal add-on of the kernel kit is not whole");
            }
            if (new String(base, (int) at + 24, (int) name - 1, StandardCharsets.UTF_8).startsWith("xpc/")) {
                throw new IOException("the Metal add-on of the kernel kit already has a job cache");
            }
            at += 24 + (name + 7 & ~7L) + (packed + 7 & ~7L);
        }
        if (at != base.length) {
            throw new IOException("the Metal add-on of the kernel kit is not whole");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(base.length + plist.length / 2);
        out.write(base, 0, base.length);
        entry(out, "xpc/launchd.plist", plist);
        entry(out, "xpc/asoft-jobs.txt", note.getBytes(StandardCharsets.UTF_8));
        byte[] all = out.toByteArray();
        ByteBuffer h = ByteBuffer.wrap(all).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt(8, count + 2);
        h.putLong(16, all.length);
        return all;
    }

    private static void entry(ByteArrayOutputStream out, String path, byte[] data) {
        byte[] name = (path + "\0").getBytes(StandardCharsets.UTF_8), packed = deflate(data);
        ByteBuffer h = ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt(name.length).putInt(0644).putLong(data.length).putLong(packed.length);
        out.write(h.array(), 0, 24);
        for (byte[] b : new byte[][] {name, packed}) {
            out.write(b, 0, b.length);
            for (int i = 0; i < (-b.length & 7); i++) {
                out.write(0);
            }
        }
    }

    private static byte[] deflate(byte[] data) {
        Deflater d = new Deflater(9);
        try {
            d.setInput(data);
            d.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length / 2);
            byte[] buf = new byte[1 << 16];
            while (!d.finished()) {
                out.write(buf, 0, d.deflate(buf));
            }
            return out.toByteArray();
        } finally {
            d.end();
        }
    }

    // -- the binary property list, read and written as Python's plistlib does ---------------------------------------
    // (objects: String, Long, Double, Boolean, byte[], Date, List, LinkedHashMap; a container that two others name is one object)

    /** A date: the double's bits, kept as they are. */
    private static final class Date {
        final long bits;

        Date(long bits) {
            this.bits = bits;
        }
    }

    private static final class Reader {
        final byte[] d;
        final int[] offsets;
        final int refSize;
        final Object[] made;

        Reader(byte[] d) throws IOException {
            this.d = d;
            if (d.length < 40 || !new String(d, 0, 8, StandardCharsets.US_ASCII).equals("bplist00")) {
                throw broken();
            }
            int t = d.length - 32, offSize = d[t + 6];
            refSize = d[t + 7];
            long n = num(t + 8, 8), table = num(t + 24, 8);
            if (n < 1 || n > d.length || table < 8 || table > t || offSize < 1 || offSize > 8 || refSize < 1 || refSize > 8 || table + n * offSize > t) {
                throw broken();
            }
            offsets = new int[(int) n];
            made = new Object[(int) n];
            for (int i = 0; i < n; i++) {
                long o = num((int) table + i * offSize, offSize);
                if (o < 8 || o >= table) {
                    throw broken();
                }
                offsets[i] = (int) o;
            }
        }

        long num(long at, int size) throws IOException {
            if (at < 0 || size > 8 || at + size > d.length) {
                throw broken();
            }
            long v = 0;
            for (int i = 0; i < size; i++) {
                v = v << 8 | d[(int) at + i] & 0xff;
            }
            return v;
        }

        Object object(long ref, int depth) throws IOException {
            if (ref < 0 || ref >= offsets.length || depth > 200) {
                throw broken();
            }
            int r = (int) ref;
            if (made[r] != null) {
                return made[r];
            }
            long at = offsets[r];
            int token = d[(int) at] & 0xff, kind = token & 0xf0, low = token & 0x0f;
            at++;
            if (token == 0x08 || token == 0x09) {
                return made[r] = token == 0x09;
            }
            if (kind == 0x10 && low <= 3) {
                return made[r] = num(at, 1 << low);
            }
            if (token == 0x23) {
                return made[r] = Double.longBitsToDouble(num(at, 8));
            }
            if (token == 0x33) {
                return made[r] = new Date(num(at, 8));
            }
            long n = low;
            if (low == 15) {
                int size = d[(int) Math.min(at, d.length - 1)] & 0xff;
                if ((size & 0xf0) != 0x10 || (size & 0x0f) > 3) {
                    throw broken();
                }
                n = num(at + 1, 1 << (size & 0x0f));
                at += 1 + (1 << (size & 0x0f));
            }
            long bytes = kind == 0x40 || kind == 0x50 ? n : kind == 0x60 ? 2 * n : kind == 0xa0 ? n * refSize : kind == 0xd0 ? 2 * n * refSize : -1;
            if (n < 0 || n > d.length || bytes < 0 || at + bytes > d.length) {
                throw broken();
            }
            switch (kind) {
                case 0x40:
                    return made[r] = Arrays.copyOfRange(d, (int) at, (int) (at + n));
                case 0x50:
                    return made[r] = new String(d, (int) at, (int) n, StandardCharsets.US_ASCII);
                case 0x60:
                    return made[r] = new String(d, (int) at, (int) (2 * n), StandardCharsets.UTF_16BE);
                case 0xa0: {
                    List<Object> l = new ArrayList<>();
                    made[r] = l;
                    for (int i = 0; i < n; i++) {
                        l.add(object(num(at + (long) i * refSize, refSize), depth + 1));
                    }
                    return l;
                }
                default: {
                    Map<Object, Object> m = new LinkedHashMap<>();
                    made[r] = m;
                    for (int i = 0; i < n; i++) {
                        Object k = object(num(at + (long) i * refSize, refSize), depth + 1);
                        if (!(k instanceof String)) {
                            throw broken();
                        }
                        m.put(k, object(num(at + (n + i) * refSize, refSize), depth + 1));
                    }
                    return m;
                }
            }
        }

        private static IOException broken() {
            return new IOException("launchd's job cache is not a binary property list this app reads");
        }
    }

    static Object read(byte[] plist) throws IOException {
        Reader r = new Reader(plist);
        return r.object(r.num(plist.length - 16, 8), 0);
    }

    private static final class Writer {
        final List<Object> objects = new ArrayList<>();
        final Map<Object, Integer> scalars = new HashMap<>();
        final IdentityHashMap<Object, Integer> containers = new IdentityHashMap<>();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        /** Equal scalars of one type are one object; the key says both. */
        private static Object key(Object o) {
            return o instanceof byte[] ? ByteBuffer.wrap((byte[]) o) : o instanceof Date ? "\0date" + ((Date) o).bits : o;
        }

        private static boolean container(Object o) {
            return o instanceof Map || o instanceof List;
        }

        Integer ref(Object o) {
            return container(o) ? containers.get(o) : scalars.get(key(o));
        }

        void flatten(Object o) {
            if (ref(o) != null) {
                return;
            }
            int n = objects.size();
            objects.add(o);
            if (container(o)) {
                containers.put(o, n);
            } else {
                scalars.put(key(o), n);
            }
            if (o instanceof Map) {
                for (Object k : ((Map<?, ?>) o).keySet()) {
                    flatten(k);
                }
                for (Object v : ((Map<?, ?>) o).values()) {
                    flatten(v);
                }
            } else if (o instanceof List) {
                for (Object v : (List<?>) o) {
                    flatten(v);
                }
            }
        }

        void num(long v, int size) {
            for (int i = size - 1; i >= 0; i--) {
                out.write((int) (v >>> 8 * i));
            }
        }

        static int width(long v) {
            return v < 1L << 8 ? 1 : v < 1L << 16 ? 2 : v < 1L << 32 ? 4 : 8;
        }

        void integer(long v) {
            int w = v < 0 ? 8 : width(v);
            out.write(0x10 | Integer.numberOfTrailingZeros(w));
            num(v, w);
        }

        void size(int token, int n) {
            if (n < 15) {
                out.write(token | n);
            } else {
                out.write(token | 15);
                integer(n);
            }
        }

        byte[] run(Object top) throws IOException {
            flatten(top);
            int n = objects.size(), refSize = width(n);
            long[] offsets = new long[n];
            byte[] head = "bplist00".getBytes(StandardCharsets.US_ASCII);
            out.write(head, 0, 8);
            for (int i = 0; i < n; i++) {
                offsets[i] = out.size();
                Object o = objects.get(i);
                if (o instanceof Boolean) {
                    out.write((Boolean) o ? 0x09 : 0x08);
                } else if (o instanceof Long) {
                    integer((Long) o);
                } else if (o instanceof Double) {
                    out.write(0x23);
                    num(Double.doubleToRawLongBits((Double) o), 8);
                } else if (o instanceof Date) {
                    out.write(0x33);
                    num(((Date) o).bits, 8);
                } else if (o instanceof byte[]) {
                    size(0x40, ((byte[]) o).length);
                    out.write((byte[]) o, 0, ((byte[]) o).length);
                } else if (o instanceof String) {
                    String s = (String) o;
                    boolean ascii = true;
                    for (int c = 0; c < s.length(); c++) {
                        ascii &= s.charAt(c) < 0x80;
                    }
                    byte[] b = s.getBytes(ascii ? StandardCharsets.US_ASCII : StandardCharsets.UTF_16BE);
                    size(ascii ? 0x50 : 0x60, s.length());
                    out.write(b, 0, b.length);
                } else if (o instanceof List) {
                    size(0xa0, ((List<?>) o).size());
                    for (Object v : (List<?>) o) {
                        num(ref(v), refSize);
                    }
                } else if (o instanceof Map) {
                    size(0xd0, ((Map<?, ?>) o).size());
                    for (Object k : ((Map<?, ?>) o).keySet()) {
                        num(ref(k), refSize);
                    }
                    for (Object v : ((Map<?, ?>) o).values()) {
                        num(ref(v), refSize);
                    }
                } else {
                    throw new IOException("a property list object of an unknown kind");
                }
            }
            long table = out.size();
            int offSize = width(table);
            for (long o : offsets) {
                num(o, offSize);
            }
            num(0, 6);
            out.write(offSize);
            out.write(refSize);
            num(n, 8);
            num(0, 8);
            num(table, 8);
            return out.toByteArray();
        }
    }

    static byte[] write(Object top) throws IOException {
        return new Writer().run(top);
    }
}
