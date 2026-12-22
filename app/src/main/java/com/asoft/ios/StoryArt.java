package com.asoft.ios;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;

/** Pictures the paged screens share (what's new, the first run). */
final class StoryArt {
    private StoryArt() {}

    /**
     * The four systems side by side, standing on one line in the ring's colours: iOS 27, macOS, watchOS, iOS 16, each the home
     * screen's own drawing in its own colours. Widths are shares of @wideDp; every device keeps its shape. The devices are
     * added to @parts in order (they come in one after another); the line is returned (it is drawn from the left after them).
     */
    static View family(Context c, int wideDp, int artDp, FrameLayout slot, List<View> parts) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        float gap = wideDp * 0.035f, unit = (wideDp - 4 * gap) / (0.21f + 0.42f + 0.16f + 0.21f + 0.18f);
        float phoneW = unit * 0.21f, phoneH = phoneW / 0.488f;
        // a short screen: everything shrinks together so the phone fits the picture's height
        float k = Math.min(1f, (artDp - 14) / phoneH);
        phoneW *= k;
        phoneH *= k;
        float macW = unit * 0.42f * k, macH = macW / MacView.ASPECT, watchW = unit * 0.16f * k, watchH = watchW * 1.62f;
        DeviceView ios27 = new DeviceView(c, DeviceView.ISLAND, HostedPanel.TINT);
        MacView mac = new MacView(c);
        mac.setTint(MacHomeSystem.TINT);
        DeviceView watch = new DeviceView(c, DeviceView.WATCH, HostedGuestPanel.TINT_WATCH);
        DeviceView ios16 = new DeviceView(c, DeviceView.NOTCH, HostedGuestPanel.TINT_16);
        DeviceView ios7 = new DeviceView(c, DeviceView.HOME, HostedGuestPanel.TINT_7);
        ios7.setLabel("7");
        // the iPhone 5s is the smallest of the phones
        float homeW = phoneW * 0.86f, homeH = homeW / PhoneBox.ASPECT;
        View[] all = {ios27, mac, watch, ios16, ios7};
        float[] ws = {phoneW, macW, watchW, phoneW * 0.94f, homeW}, hs = {phoneH, macH, watchH, phoneH * 0.94f, homeH};
        for (int i = 0; i < all.length; i++) {
            ((ShotDevice) all[i]).show(null, true, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, ws[i]), Ui.dp(c, hs[i]));
            lp.leftMargin = i == 0 ? 0 : Ui.dp(c, gap * k);
            row.addView(all[i], lp);
            parts.add(all[i]);
        }
        box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        View rule = new View(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {Ui.RING_A, Ui.RING_B});
        g.setCornerRadius(Ui.dp(c, 1));
        rule.setBackground(g);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(Ui.dp(c, (phoneW + macW + watchW + phoneW * 0.94f + homeW) + 4 * gap * k + 16), Math.max(2, Ui.dp(c, 2)));
        rl.topMargin = Ui.dp(c, 9);
        rl.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(rule, rl);
        slot.addView(box, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        return rule;
    }
}
