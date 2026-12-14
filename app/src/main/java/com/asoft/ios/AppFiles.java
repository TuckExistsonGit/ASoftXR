package com.asoft.ios;

import android.content.Context;

import java.io.File;

/** Where the app keeps what it writes for itself. */
final class AppFiles {
    private AppFiles() {}

    /** files/run: the app's log, the records of its runs (CrashReport), the last words of an engine. */
    static File runDir(Context c) {
        File d = new File(c.getFilesDir(), "run");
        d.mkdirs();
        return d;
    }
}
