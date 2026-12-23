package com.asoft.ios;

import java.util.ArrayList;
import java.util.List;

/** The words of the Duo's two screen settings, and the menu a long press on the fold bar opens. Pure (DuoBreakTest). */
final class DuoMenu {
    private DuoMenu() {}

    static final String CREASE = "Crease on the inner screen", CRACK = "Cracked screen", PRICE = "Folding it too much has a price.",
            REPAIR = "Repair screen", NEVER = "Don't break again", HINT = "Hold for options",
            REAL = "Fold bar only: on a real screen a drawn crack would look like damage.";

    enum Item { CREASE, CRACK, REPAIR }

    static List<Item> items(boolean broken) {
        List<Item> all = new ArrayList<>();
        all.add(Item.CREASE);
        all.add(Item.CRACK);
        if (broken) {
            all.add(Item.REPAIR);
        }
        return all;
    }

    static String label(Item i, boolean crease, boolean cracks) {
        switch (i) {
            case CREASE:
                return "Crease: " + onOff(crease);
            case CRACK:
                return CRACK + ": " + onOff(cracks);
            default:
                return REPAIR;
        }
    }

    static String onOff(boolean on) {
        return on ? "on" : "off";
    }
}
