package com.asoft.ios;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** What the setups read of the phone and of the app's bundled list: the list of files to fetch, the heat, the battery. */
final class SetupHost {
    private SetupHost() {}

    /** The bundled list of what to fetch (assets/setup/asoft-setup.json, the PC installers' list: the hosted setups read their keys from it). */
    static JSONObject manifest(Context c) throws IOException {
        try (InputStream in = c.getAssets().open("setup/asoft-setup.json")) {
            return new JSONObject(new String(Io.readAll(in), StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("bad asoft-setup.json: " + e.getMessage());
        }
    }

    /** Android's thermal status (0 none … 3 severe … 6 shutdown). */
    static int thermal(Context c) {
        android.os.PowerManager pm = c.getSystemService(android.os.PowerManager.class);
        return pm == null ? -1 : pm.getCurrentThermalStatus();
    }

    /**
     * The status the setups' hold rules decide on (HoldRule.seen): Android's, with severe and everything hotter
     * taken out while Settings > "Pause setup when hot" is off. The logs keep saying Android's own (thermal).
     */
    static int holdThermal(Context c) {
        return HoldRule.seen(thermal(c), SetupService.heatWait(c));
    }

    /** Below 15 % and not charging: the setup waits for the charger (an hour-long build would run it flat). */
    static boolean lowBattery(Context c) {
        android.content.Intent b = c.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (b == null) {
            return false;
        }
        int level = b.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, 100), scale = b.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        boolean plugged = b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
        return !plugged && level * 100 < 15 * scale;
    }
}
