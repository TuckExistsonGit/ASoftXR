package com.asoft.ios;
import android.content.Context;
/** Preview stand-in: only what MiniDevice reads (the values are the app's). */
final class Ui {
    static final int TEXT = 0xfff5f5f7, ROBOT = 0xff3ddc84;
    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
}
