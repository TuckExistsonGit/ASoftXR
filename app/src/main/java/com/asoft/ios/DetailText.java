package com.asoft.ios;

/**
 * The words of a Details sheet (SystemPage.showDetails): the one sentence under the title, a row's label apart from its value,
 * and no trailing "..." on a label. Pure, so a JVM test can check it.
 */
final class DetailText {
    private DetailText() {}

    /** @s without a trailing ellipsis (the character or three dots) and the space before it. */
    static String noEllipsis(String s) {
        String t = s == null ? "" : s.trim();
        while (t.endsWith("…") || t.endsWith("...")) {
            t = t.substring(0, t.endsWith("...") ? t.length() - 3 : t.length() - 1).trim();
        }
        return t;
    }

    /**
     * A label that carries its value ("Display: automatic...", "Small window: On") as {label, value}: the text before the first
     * colon followed by a space, and what follows it with a capital first letter. A label without that shape is {label, ""}.
     * Never splits a long label (a sentence has its colon for another reason): only a short head and a short value.
     */
    static String[] split(String raw) {
        String t = noEllipsis(raw);
        int i = t.indexOf(": ");
        if (i > 0 && i <= 40 && t.length() - i - 2 > 0 && t.length() - i - 2 <= 24 && t.indexOf(": ", i + 1) < 0) {
            String v = t.substring(i + 2).trim();
            return new String[] {t.substring(0, i), Character.toUpperCase(v.charAt(0)) + v.substring(1)};
        }
        return new String[] {t, ""};
    }

    /** The first sentence of @text (up to the first full stop followed by a space or line end, or the first line end). */
    static String firstSentence(String text) {
        String t = text == null ? "" : text.trim();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\n') {
                return t.substring(0, i).trim();
            }
            if (c == '.' && (i + 1 == t.length() || t.charAt(i + 1) == ' ' || t.charAt(i + 1) == '\n')) {
                return t.substring(0, i + 1);
            }
        }
        return t;
    }

    /** True when @text says more than its first sentence (so an "About" row is worth its place). */
    static boolean hasMore(String text) {
        String t = text == null ? "" : text.trim();
        return t.length() > firstSentence(t).length();
    }
}
