package com.asoft.ios;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Debug builds only: a system's screen page with nothing running, for its side bar. Start it with
 * adb -s emulator-5554 shell am start -n com.asoft.ios.dev/com.asoft.ios.BarPreviewActivity --es sys VISIONOS|MACOS|WATCHOS|IOS27...
 * [--ez pad true] (the buttons a controller adds) [--ez closed true].
 */
public class BarPreviewActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            String sys = getIntent().getStringExtra("sys");
            java.lang.reflect.Field f = HostedService.class.getDeclaredField("system");
            f.setAccessible(true);
            f.set(null, HostedSystem.class.getDeclaredField(sys == null ? "VISIONOS" : sys).get(null));
            getSharedPreferences("guest", MODE_PRIVATE).edit().putBoolean("bar-open", !getIntent().getBooleanExtra("closed", false)).remove("bar-y").commit();
            startActivity(new Intent(this, HostedScreenActivity.class).putExtra("preview", true)
                    .putExtra("pad", getIntent().getBooleanExtra("pad", false)));
        } catch (ReflectiveOperationException e) {
            Log.e("barpreview", "no such system", e);
        }
        finish();
    }
}
