package com.asoft.ios;

import android.graphics.Bitmap;

/** A drawn device (DeviceView, MacView) that shows a system's last picture on its screen. */
interface ShotDevice {
    /** @shot the system's last picture or null; @present it is installed; @awake it runs now (a present device that does not is dimmed). */
    void show(Bitmap shot, boolean present, boolean awake);
}
