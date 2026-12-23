package com.asoft.ios;

import android.graphics.Bitmap;

import java.util.List;

/**
 * One system on the home screen or on a system's own page: the small interface a front system plugs in through (DESIGN.md:
 * home B has two, iOS 27 and macOS). A page asks it for its name, its device, the last picture of its screen, its state as a
 * SystemLine, and tells it what was tapped; its Details sheet is built from rows that call the same handlers the old card's
 * menu called. The system tells the page when something changed (a poll, a refresh, a start), from any thread.
 */
interface HomeSystem {
    /** What its device looks like. */
    /** IPHONE_HOME is the iPhone 5s: a Home button and wide top and bottom bezels. */
    enum Device { IPHONE, IPHONE_NOTCH, IPHONE_HOME, WATCH, MAC, DUO, VISION }

    /** One row of the Details sheet: a label, a value at the right, and what a tap does (null: a plain fact). */
    final class Row {
        final String label, value;
        final Runnable action;
        final boolean danger;

        /** A label never carries its value ("Display: automatic..." is "Display", "Automatic") nor a trailing "...". */
        Row(String label, String value, Runnable action, boolean danger) {
            String v = value == null ? "" : value;
            String[] parts = v.isEmpty() ? DetailText.split(label) : new String[] {DetailText.noEllipsis(label), v};
            this.label = parts[0];
            this.value = parts[1];
            this.action = action;
            this.danger = danger;
        }

        static Row of(String label, String value, Runnable action) {
            return new Row(label, value, action, false);
        }

        static Row danger(String label, Runnable action) {
            return new Row(label, "", action, true);
        }
    }

    String name();

    /** The device's three colours for a screen without a picture yet (DeviceView); null: its own. */
    default int[] tint() {
        return null;
    }

    Device device();

    /** What its screen last showed, or null. Read on the UI thread: a decoded bitmap, not a file read. */
    Bitmap thumbnail();

    /** Its files are on the phone: the device is drawn whole; else faint, with a plus. */
    boolean present();

    /** The state now. Cheap: it only reads what the system's own checks left. */
    SystemLine line();

    /** The primary button was tapped. */
    void onButton();

    /**
     * The device's picture was tapped. A system that starts from its button asks first here (StartConfirm); the others do what the
     * button does (open its screen, its setup).
     */
    default void onPicture() {
        onButton();
    }

    /** The link under the button was tapped (SystemLine.link). */
    void onLink(SystemLine.Link link);

    /** Whether Details has anything to show (cheap: the page asks on every refresh). */
    boolean hasDetails();

    /** The Details sheet's title sentence (what the old card spelled out beside its state); "" for none. */
    String detailText();

    /** The Details sheet's rows: today's menu entries, links and extra lines, calling the same handlers. */
    List<Row> detailRows();

    /**
     * At most two of the Details rows that are used often enough to stand under the button as quiet links (the .ipa install, the
     * display): the same rows, the same handlers, also still in Details. None by default.
     */
    default List<Row> quickRows() {
        return java.util.Collections.emptyList();
    }

    /** @l runs on the UI thread whenever line(), thumbnail() or the rows may have changed. One listener. */
    void setListener(Runnable l);
}
