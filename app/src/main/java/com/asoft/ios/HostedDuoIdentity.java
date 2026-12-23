package com.asoft.ios;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * cfg/identity.adt of the iPhone Duo from its device tree (the payload of the IPSW's DeviceTree.v68ap.im4p), made on the phone. It is
 * make-identity.py's reduction (setup/phone/guests) with the Duo's three additions: the root's target-sub-type, /product's display0
 * and display1 (the engine shows them with product-displays=), and /product's udid-version, which the name filter below would drop
 * although it is no device's value. No property that iBoot fills or that names one device is kept.
 *
 * The tree: u32 properties, u32 children; a property is a 32-byte name, u32 length with bit 31 as a flag (iBoot fills it), the value
 * padded to 4 bytes; then the children. Little endian.
 */
final class HostedDuoIdentity {
    private HostedDuoIdentity() {}

    private static final String[] SCRUB = {"serial-number", "mlb-serial-number", "unique-chip-id", "unique-device-id", "ecid", "imei", "meid", "udid",
            "mac-address", "wifi-address", "bluetooth-address", "ethernet-address", "boot-nonce", "random-seed", "die-id"};
    private static final int MAX_DEPTH = 64;

    static final class Prop {
        final String name;
        final byte[] value;
        final boolean filled;

        Prop(String name, byte[] value, boolean filled) {
            this.name = name;
            this.value = value;
            this.filled = filled;
        }
    }

    static final class Node {
        final List<Prop> props = new ArrayList<>();
        final List<Node> kids = new ArrayList<>();

        byte[] get(String key) {
            for (Prop p : props) {
                if (p.name.equals(key)) {
                    return p.value;
                }
            }
            return null;
        }

        Node child(String name) {
            for (Node k : kids) {
                byte[] n = k.get("name");
                if (n != null && text(n).equals(name)) {
                    return k;
                }
            }
            return null;
        }

        void add(String name, byte[] value) {
            props.add(new Prop(name, value, false));
        }
    }

    private static String text(byte[] b) {
        int n = b.length;
        while (n > 0 && b[n - 1] == 0) {
            n--;
        }
        return new String(b, 0, n, StandardCharsets.UTF_8);
    }

    static Node parse(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        Node n = parse(b, 0);
        if (b.hasRemaining()) {
            throw new IOException("the device tree has bytes after its end");
        }
        return n;
    }

    private static Node parse(ByteBuffer b, int depth) throws IOException {
        if (depth > MAX_DEPTH || b.remaining() < 8) {
            throw new IOException("the device tree is not whole");
        }
        int props = b.getInt(), kids = b.getInt();
        // (a property takes 36 bytes and a node 8: a count past that is not a tree)
        if (props < 0 || kids < 0 || props > b.remaining() / 36 || kids > b.remaining() / 8) {
            throw new IOException("the device tree is not whole");
        }
        Node n = new Node();
        for (int i = 0; i < props; i++) {
            if (b.remaining() < 36) {
                throw new IOException("a property runs past the device tree");
            }
            byte[] name = new byte[32];
            b.get(name);
            int raw = b.getInt(), len = raw & 0x7fffffff, end = 0;
            if ((long) len + (-len & 3) > b.remaining()) {
                throw new IOException("a property runs past the device tree");
            }
            while (end < 32 && name[end] != 0) {
                end++;
            }
            byte[] v = new byte[len];
            b.get(v);
            b.position(b.position() + (-len & 3));
            n.props.add(new Prop(new String(name, 0, end, StandardCharsets.UTF_8), v, raw < 0));
        }
        for (int i = 0; i < kids; i++) {
            n.kids.add(parse(b, depth + 1));
        }
        return n;
    }

    static byte[] flat(Node n) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        flat(n, out);
        return out.toByteArray();
    }

    private static void u32(ByteArrayOutputStream out, int v) {
        for (int i = 0; i < 4; i++) {
            out.write(v >>> 8 * i);
        }
    }

    private static void flat(Node n, ByteArrayOutputStream out) {
        u32(out, n.props.size());
        u32(out, n.kids.size());
        for (Prop p : n.props) {
            byte[] name = Arrays.copyOf(p.name.getBytes(StandardCharsets.UTF_8), 32);
            out.write(name, 0, 32);
            u32(out, p.value.length | (p.filled ? 0x80000000 : 0));
            out.write(p.value, 0, p.value.length);
            for (int i = 0; i < (-p.value.length & 3); i++) {
                out.write(0);
            }
        }
        for (Node k : n.kids) {
            flat(k, out);
        }
    }

    /** The properties of @from that name no device, without the flag; no children. */
    private static Node keep(Node from) {
        Node n = new Node();
        for (Prop p : from.props) {
            boolean drop = p.filled;
            for (String s : SCRUB) {
                drop |= p.name.toLowerCase(Locale.ROOT).startsWith(s);
            }
            if (!drop) {
                n.add(p.name, p.value);
            }
        }
        return n;
    }

    /** The identity of @deviceTree (the decoded payload); an IOException when it is not a tree of a Duo. */
    static byte[] make(byte[] deviceTree) throws IOException {
        Node src = parse(deviceTree), product = src.child("product");
        if (src.get("model") == null || src.get("target-type") == null || src.get("compatible") == null || src.get("target-sub-type") == null
                || product == null || product.child("display0") == null || product.child("display1") == null) {
            throw new IOException("the device tree has no model, target type or two displays: it is not the iPhone Duo's");
        }
        Node root = new Node();
        root.add("name", "device-tree\0".getBytes(StandardCharsets.US_ASCII));
        for (String k : new String[] {"model", "target-type", "compatible", "target-sub-type"}) {
            root.add(k, src.get(k));
        }
        root.add("#address-cells", new byte[] {2, 0, 0, 0});
        root.add("#size-cells", new byte[] {2, 0, 0, 0});
        Node p = keep(product);
        for (String k : new String[] {"audio", "display0", "display1"}) {
            if (product.child(k) != null) {
                p.kids.add(keep(product.child(k)));
            }
        }
        if (product.get("udid-version") != null) {
            p.add("udid-version", product.get("udid-version"));
        }
        root.kids.add(p);
        if (src.child("baseband") != null) {
            root.kids.add(keep(src.child("baseband")));
        }
        return flat(root);
    }
}
