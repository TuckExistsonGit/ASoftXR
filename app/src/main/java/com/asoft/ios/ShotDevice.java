package com.asoft.ios;

import android.graphics.Bitmap;

/** A drawn device (DeviceView, MacView) that shows a system's last picture on its screen. */
interface ShotDevice {
    /** @shot the system's last picture or null; @present it is installed; @awake it runs now (a present device that does not is dimmed). */
    void show(Bitmap shot, boolean present, boolean awake);

    /** The faint number of the device's own wallpaper ("27"), drawn while the picture is missing or flat; null for none. */
    void setLabel(String label);

    /** The device's three colours (HomeSystem.tint()) for the wallpaper it draws while the picture is missing or flat; null: the default. */
    void setTint(int[] tint);
}
