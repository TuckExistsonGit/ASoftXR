package com.asoft.ios;

/**
 * The keys of the rootless mode's on-screen keyboard (macOS): Android's own keyboard types the text (HostedKeyboard) and a
 * row of Mac keys gives what it lacks (HostedKeyRow). Everything goes to the guest's keyboard device (xnuhost's keyboard=1)
 * as Linux key codes of a US keyboard. Modifiers latch as the rooted keyboard's do (xnuhost's asoft_osk.c): a tap holds one
 * for the next key, a second tap within 400 ms locks it, a later tap releases it. A latched modifier is down in the guest,
 * so a touch on the picture is a click with it. No Android in here, so the JVM tests run it. UI thread only.
 */
final class HostedMacKeys {
    interface Sink {
        void key(int code, boolean down);
    }

    static final int ESC = 1, BACKSPACE = 14, TAB = 15, ENTER = 28, CONTROL = 29, SHIFT = 42, OPTION = 56, SPACE = 57;
    static final int UP = 103, LEFT = 105, RIGHT = 106, DOWN = 108, COMMAND = 125;
    static final int OFF = 0, LATCHED = 1, LOCKED = 2;
    static final long DOUBLE_TAP_MS = 400;

    private static final int[] MODIFIERS = {SHIFT, CONTROL, OPTION, COMMAND};
    /** A US keyboard's printable characters: for each of these strings the key codes from the first, plain and with Shift. */
    private static final int[] CODE = new int[128];
    private static final boolean[] SHIFTED = new boolean[128];

    static {
        run(2, "1234567890-=", "!@#$%^&*()_+");
        run(16, "qwertyuiop[]", "QWERTYUIOP{}");
        run(30, "asdfghjkl;'`", "ASDFGHJKL:\"~");
        run(43, "\\zxcvbnm,./", "|ZXCVBNM<>?");
        put(' ', SPACE, false);
        put('\n', ENTER, false);
        put('\t', TAB, false);
    }

    private static void run(int first, String plain, String shifted) {
        for (int i = 0; i < plain.length(); i++) {
            put(plain.charAt(i), first + i, false);
            put(shifted.charAt(i), first + i, true);
        }
    }

    private static void put(char c, int code, boolean shift) {
        CODE[c] = code;
        SHIFTED[c] = shift;
    }

    private final Sink sink;
    private final int[] state = new int[MODIFIERS.length];
    private final long[] tapped = new long[MODIFIERS.length];
    /** What the guest has of the word Android's keyboard is still composing. */
    private String composing = "";
    private Runnable changed;

    HostedMacKeys(Sink sink) {
        this.sink = sink;
    }

    /** Told when a modifier's state changed (the row redraws). */
    void onChange(Runnable r) {
        changed = r;
    }

    private static int index(int modifier) {
        for (int i = 0; i < MODIFIERS.length; i++) {
            if (MODIFIERS[i] == modifier) {
                return i;
            }
        }
        return -1;
    }

    static boolean isModifier(int code) {
        return index(code) >= 0;
    }

    /** OFF, LATCHED or LOCKED. */
    int state(int modifier) {
        return state[index(modifier)];
    }

    private void set(int i, int to) {
        boolean was = state[i] != OFF, is = to != OFF;
        state[i] = to;
        if (was != is) {
            sink.key(MODIFIERS[i], is);
        }
        if (changed != null) {
            changed.run();
        }
    }

    /** A tap on a modifier of the row at @now (ms). */
    void modifier(int code, long now) {
        int i = index(code);
        if (state[i] == OFF) {
            tapped[i] = now;
            set(i, LATCHED);
        } else if (state[i] == LATCHED && now - tapped[i] <= DOUBLE_TAP_MS) {
            set(i, LOCKED);
        } else {
            set(i, OFF);
        }
    }

    /** A key, or a touch on the picture, is over: the modifiers latched for it are released; locked ones stay. */
    void used() {
        for (int i = 0; i < MODIFIERS.length; i++) {
            if (state[i] == LATCHED) {
                set(i, OFF);
            }
        }
    }

    /** A key of the row went down (the guest repeats a held key itself). */
    void press(int code) {
        sink.key(code, true);
    }

    void release(int code) {
        sink.key(code, false);
        used();
    }

    void stroke(int code) {
        press(code);
        release(code);
    }

    /** Command + Space: macOS's Spotlight. */
    void spotlight() {
        boolean held = state(COMMAND) != OFF;
        if (!held) {
            sink.key(COMMAND, true);
        }
        sink.key(SPACE, true);
        sink.key(SPACE, false);
        if (!held) {
            sink.key(COMMAND, false);
        }
        used();
    }

    /** The character as the guest's layout can type it; 0: it cannot. Android's curly quotes count as the straight ones. */
    private static char plain(char c) {
        if (c == '\u2018' || c == '\u2019') {
            return '\'';
        }
        if (c == '\u201c' || c == '\u201d') {
            return '"';
        }
        return c < CODE.length && CODE[c] != 0 ? c : 0;
    }

    /** @text without what a US keyboard cannot type. */
    static String typeable(CharSequence text) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = plain(text.charAt(i));
            if (c != 0) {
                s.append(c);
            }
        }
        return s.toString();
    }

    private void type(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean shift = SHIFTED[c] && state(SHIFT) == OFF;
            if (shift) {
                sink.key(SHIFT, true);
            }
            sink.key(CODE[c], true);
            sink.key(CODE[c], false);
            if (shift) {
                sink.key(SHIFT, false);
            }
            used();
        }
    }

    /** Android's keyboard is composing @text: the guest gets the difference from what it has of the word. */
    void compose(CharSequence text) {
        String want = typeable(text);
        int same = 0;
        while (same < want.length() && same < composing.length() && want.charAt(same) == composing.charAt(same)) {
            same++;
        }
        delete(composing.length() - same);
        type(want.substring(same));
        composing = want;
    }

    /** The word is final as @text. */
    void commit(CharSequence text) {
        compose(text);
        composing = "";
    }

    /** The word stays as the guest has it. */
    void finish() {
        composing = "";
    }

    /** @n times delete (Backspace). */
    void delete(int n) {
        for (int i = 0; i < Math.min(n, 64); i++) {
            stroke(BACKSPACE);
        }
    }

    /** The keyboard goes: every modifier is released. */
    void releaseAll() {
        composing = "";
        for (int i = 0; i < MODIFIERS.length; i++) {
            if (state[i] != OFF) {
                set(i, OFF);
            }
        }
    }
}
