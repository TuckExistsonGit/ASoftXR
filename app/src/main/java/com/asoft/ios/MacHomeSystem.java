package com.asoft.ios;

import android.graphics.Bitmap;

import java.util.Collections;
import java.util.List;

/**
 * macOS on the home stage, in the state this build has it: not available. This branch has no macOS guest (another branch brings
 * it), so the entry only holds its place: a drawn MacBook, "Not on this phone yet", no button. When a macOS guest arrives it
 * implements HomeSystem itself (its thumbnail, its state, its start) and replaces this one in MainActivity.frontSystems; the
 * page, the stage and the tabs need no change. Shown only while Brand.MACOS_ON_HOME is on.
 */
final class MacHomeSystem implements HomeSystem {
    @Override
    public String name() {
        return "macOS";
    }

    @Override
    public Device device() {
        return Device.MAC;
    }

    @Override
    public Bitmap thumbnail() {
        return null;
    }

    @Override
    public boolean present() {
        return false;
    }

    @Override
    public SystemLine line() {
        return SystemLine.of(SystemLine.Kind.UNAVAILABLE, name(), "", "", 0, false, false);
    }

    @Override
    public void onButton() {
        // nothing to start
    }

    @Override
    public void onLink(SystemLine.Link link) {
        // no link in this state
    }

    @Override
    public boolean hasDetails() {
        return false;
    }

    @Override
    public String detailText() {
        return "";
    }

    @Override
    public List<Row> detailRows() {
        return Collections.emptyList();
    }

    @Override
    public void setListener(Runnable l) {
        // its state never changes
    }
}
