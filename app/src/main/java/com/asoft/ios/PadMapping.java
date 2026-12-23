package com.asoft.ios;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What one model of controller's buttons and sticks do in visionOS: the defaults by the axes it has, what the user assigned
 * instead (Settings > Controller > Buttons), and the text it is kept as. No Android in here (PadMappingTest).
 *
 * A button is one input: its Android key code, or {@link #SCAN} + its scan code for a key Android does not name. A trigger that
 * reports both a key and an axis is one input, L2 or R2 (HostedPad gives the axis the key's code). A stick is a pair of axes, or
 * the D-pad (its keys and HAT axes).
 */
final class PadMapping {
    /** What a button does. NONE is only what the settings offer to take a button's work away. */
    enum Action {
        PINCH("Pinch"), HOME("Home"), RECENTRE("Recentre view"), SCROLL("Scroll (hold)"), PRECISE("Precise pointer (hold)"),
        FAST("Walk faster (hold)"), AIM("Air pointer (hold)"), SIDE_BAR("Show or hide the bar"), GOGGLES("Goggles on or off"),
        NONE("Nothing");

        final String label;

        Action(String label) {
            this.label = label;
        }
    }

    /** What a stick does. */
    enum Work {
        POINTER("Pointer"), LOOK("Look"), WALK("Walk");

        final String label;

        Work(String label) {
            this.label = label;
        }
    }

    /** MotionEvent.AXIS_*. */
    static final int AXIS_X = 0, AXIS_Y = 1, AXIS_Z = 11, AXIS_RX = 12, AXIS_RY = 13, AXIS_RZ = 14, AXIS_HAT_X = 15, AXIS_HAT_Y = 16,
            AXIS_LTRIGGER = 17, AXIS_RTRIGGER = 18, AXIS_GAS = 22, AXIS_BRAKE = 23;
    /** The axes a stick may be on; {@link #AXES} values are enough to hold them. */
    static final int AXES = 48;
    static final int SCAN = 100000;
    static final double[] DEAD_ZONES = {0.12, 0.18, 0.25, 0.35};

    /** A stick: two axes ({@link #axes}), the D-pad ({@link #DPAD}) or nothing ({@link #NO_STICK}). */
    static final class Stick {
        static final Stick NO_STICK = new Stick(-1, -1), DPAD = new Stick(AXIS_HAT_X, AXIS_HAT_Y);

        final int x, y;

        private Stick(int x, int y) {
            this.x = x;
            this.y = y;
        }

        static Stick axes(int x, int y) {
            if (x == AXIS_HAT_X && y == AXIS_HAT_Y) {
                return DPAD;
            }
            return x < 0 || y < 0 || x >= AXES || y >= AXES || x == y ? NO_STICK : new Stick(x, y);
        }

        boolean dpad() {
            return x == AXIS_HAT_X && y == AXIS_HAT_Y;
        }

        boolean none() {
            return x < 0;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Stick && ((Stick) o).x == x && ((Stick) o).y == y;
        }

        @Override
        public int hashCode() {
            return x * 64 + y;
        }

        String label() {
            if (none()) {
                return "none";
            }
            if (dpad()) {
                return "D-pad";
            }
            if (x == AXIS_X && y == AXIS_Y) {
                return "left stick";
            }
            if (x == AXIS_Z && y == AXIS_RZ || x == AXIS_RX && y == AXIS_RY) {
                return "right stick";
            }
            return "axes " + x + " and " + y;
        }
    }

    private final Map<Integer, Action> buttons = new LinkedHashMap<>();
    private final Stick[] sticks = {Stick.NO_STICK, Stick.NO_STICK, Stick.NO_STICK};
    private final boolean[] invertX = new boolean[3], invertY = new boolean[3];
    double dead = PadPointer.DEAD;
    /** PadPointer.SPEEDS' index. */
    int speed = 1;

    // ---- defaults ------------------------------------------------------------------------------------------------------

    /** For a controller with a left stick (@leftStick: axes X and Y) and the right stick PadMap.rightStick found. */
    static PadMapping defaults(boolean leftStick, int rightStick) {
        PadMapping m = new PadMapping();
        for (int k : new int[] {PadMap.BUTTON_A, PadMap.CENTER, PadMap.ENTER, PadMap.NUMPAD_ENTER, PadMap.BUTTON_1}) {
            m.buttons.put(k, Action.PINCH);
        }
        for (int k : new int[] {PadMap.BUTTON_B, PadMap.BACK, PadMap.START, PadMap.MODE, PadMap.MENU, PadMap.BUTTON_2}) {
            m.buttons.put(k, Action.HOME);
        }
        for (int k : new int[] {PadMap.R1, PadMap.BUTTON_Y, PadMap.THUMBL, PadMap.THUMBR}) {
            m.buttons.put(k, Action.RECENTRE);
        }
        m.buttons.put(PadMap.R2, Action.SCROLL);
        m.buttons.put(PadMap.L2, Action.PRECISE);
        m.buttons.put(PadMap.L1, Action.FAST);
        m.buttons.put(PadMap.BUTTON_X, Action.AIM);
        Stick right = rightStick == PadMap.Z_RZ ? Stick.axes(AXIS_Z, AXIS_RZ)
                : rightStick == PadMap.RX_RY ? Stick.axes(AXIS_RX, AXIS_RY) : Stick.NO_STICK;
        if (leftStick) {
            m.sticks[Work.POINTER.ordinal()] = Stick.axes(AXIS_X, AXIS_Y);
            m.sticks[Work.LOOK.ordinal()] = right;
            m.sticks[Work.WALK.ordinal()] = Stick.DPAD;
        } else {
            // a remote: its D-pad (or its one stick) stays the pointer
            m.sticks[Work.POINTER.ordinal()] = right.none() ? Stick.DPAD : right;
        }
        return m;
    }

    // ---- what it says ---------------------------------------------------------------------------------------------------

    /** What the button @input does; null: nothing assigned. */
    Action action(int input) {
        return buttons.get(input);
    }

    Stick stick(Work w) {
        return sticks[w.ordinal()];
    }

    boolean inverted(Work w, boolean down) {
        return down ? invertY[w.ordinal()] : invertX[w.ordinal()];
    }

    void invert(Work w, boolean down, boolean on) {
        (down ? invertY : invertX)[w.ordinal()] = on;
    }

    List<Integer> inputs(Action a) {
        List<Integer> l = new ArrayList<>();
        for (Map.Entry<Integer, Action> e : buttons.entrySet()) {
            if (e.getValue() == a) {
                l.add(e.getKey());
            }
        }
        return l;
    }

    // ---- assigning ------------------------------------------------------------------------------------------------------

    /**
     * The user pressed @input for @a: it is @a's button from now on, alone. A button that did something else swaps with @a's
     * old ones. Pinch is never left without a button. What is to be said of it, or null.
     */
    String assign(Action a, int input) {
        Action was = buttons.get(input);
        if (a == Action.NONE) {
            if (was == null) {
                return null;
            }
            if (was == Action.PINCH && inputs(Action.PINCH).size() == 1) {
                return "Pinch needs a button";
            }
            buttons.remove(input);
            return name(input) + " does nothing now";
        }
        List<Integer> old = inputs(a);
        if (was == Action.PINCH && a != Action.PINCH && old.isEmpty() && inputs(Action.PINCH).size() == 1) {
            return "Pinch needs a button";
        }
        for (Integer i : old) {
            buttons.remove(i);
        }
        buttons.put(input, a);
        if (was == null || was == a) {
            return null;
        }
        // the old ones go over to what the new one did (a button that was in both places is the new one's)
        old.remove(Integer.valueOf(input));
        for (Integer i : old) {
            buttons.put(i, was);
        }
        return name(input) + " was " + was.label + (old.isEmpty() ? ": that has no button now" : ": swapped");
    }

    /** The user pushed @s for @w: a stick that did something else swaps with @w's old one. The pointer keeps one. */
    String assign(Work w, Stick s) {
        Stick old = sticks[w.ordinal()];
        Work was = null;
        for (Work o : Work.values()) {
            if (o != w && !s.none() && sticks[o.ordinal()].equals(s)) {
                was = o;
            }
        }
        if (w == Work.POINTER && s.none() || was == Work.POINTER && old.none()) {
            return "The pointer needs a stick";
        }
        sticks[w.ordinal()] = s;
        if (was == null) {
            return null;
        }
        sticks[was.ordinal()] = old;
        return "The " + s.label() + " was " + was.label + (old.none() ? ": that has no stick now" : ": swapped");
    }

    // ---- kept as text ---------------------------------------------------------------------------------------------------

    /** The preferences' key part of a model: vendor and product, and the name where both are 0. */
    static String model(int vendor, int product, String name) {
        return vendor == 0 && product == 0 ? "0:0:" + name : vendor + ":" + product;
    }

    String write() {
        StringBuilder b = new StringBuilder("v1;dead=").append(dead).append(";speed=").append(speed).append(";b=");
        for (Map.Entry<Integer, Action> e : buttons.entrySet()) {
            b.append(e.getKey()).append(':').append(e.getValue().name()).append(',');
        }
        for (Work w : Work.values()) {
            int i = w.ordinal();
            b.append(';').append(w.name()).append('=').append(sticks[i].x).append(',').append(sticks[i].y).append(',')
                    .append(invertX[i] ? 1 : 0).append(',').append(invertY[i] ? 1 : 0);
        }
        return b.toString();
    }

    /** What {@link #write} kept; null when @text is nothing, broken, or leaves no pinch or no pointer (the defaults then). */
    static PadMapping read(String text) {
        if (text == null || !text.startsWith("v1;")) {
            return null;
        }
        try {
            Map<String, String> parts = new LinkedHashMap<>();
            for (String p : text.substring(3).split(";")) {
                int at = p.indexOf('=');
                parts.put(p.substring(0, at), p.substring(at + 1));
            }
            PadMapping m = new PadMapping();
            m.dead = Double.parseDouble(parts.get("dead"));
            m.speed = Integer.parseInt(parts.get("speed"));
            if (!(m.dead >= 0.05 && m.dead <= 0.6) || m.speed < 0 || m.speed >= PadPointer.SPEEDS.length) {
                return null;
            }
            for (String p : parts.get("b").split(",")) {
                if (!p.isEmpty()) {
                    int at = p.indexOf(':');
                    Action a = Action.valueOf(p.substring(at + 1));
                    if (a != Action.NONE) {
                        m.buttons.put(Integer.parseInt(p.substring(0, at)), a);
                    }
                }
            }
            for (Work w : Work.values()) {
                String[] s = parts.get(w.name()).split(",");
                int i = w.ordinal();
                m.sticks[i] = Stick.axes(Integer.parseInt(s[0]), Integer.parseInt(s[1]));
                m.invertX[i] = "1".equals(s[2]);
                m.invertY[i] = "1".equals(s[3]);
            }
            return m.inputs(Action.PINCH).isEmpty() || m.stick(Work.POINTER).none() ? null : m;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- in words ---------------------------------------------------------------------------------------------------------

    static String name(int input) {
        if (input >= SCAN) {
            return "Key " + (input - SCAN);
        }
        switch (input) {
            case PadMap.BUTTON_A:
                return "A";
            case PadMap.BUTTON_B:
                return "B";
            case PadMap.BUTTON_C:
                return "C";
            case PadMap.BUTTON_X:
                return "X";
            case PadMap.BUTTON_Y:
                return "Y";
            case PadMap.BUTTON_Z:
                return "Z";
            case PadMap.L1:
                return "L1";
            case PadMap.R1:
                return "R1";
            case PadMap.L2:
                return "L2";
            case PadMap.R2:
                return "R2";
            case PadMap.THUMBL:
                return "left stick click";
            case PadMap.THUMBR:
                return "right stick click";
            case PadMap.START:
                return "Start";
            case PadMap.SELECT:
                return "Select";
            case PadMap.MODE:
                return "Mode";
            case PadMap.BACK:
                return "Back";
            case PadMap.MENU:
                return "Menu";
            case PadMap.CENTER:
                return "middle key";
            case PadMap.ENTER:
            case PadMap.NUMPAD_ENTER:
                return "Enter";
            case PadMap.UP:
                return "D-pad up";
            case PadMap.DOWN:
                return "D-pad down";
            case PadMap.LEFT:
                return "D-pad left";
            case PadMap.RIGHT:
                return "D-pad right";
            default:
                return input >= PadMap.BUTTON_1 && input <= PadMap.BUTTON_16 ? "Button " + (input - PadMap.BUTTON_1 + 1) : "Key code " + input;
        }
    }

    /** Which buttons a controller has: what is shown of an action's inputs. */
    interface Has {
        boolean input(int input);
    }

    /** @a's buttons as the controller has them ("Y, R1"), else "none". */
    String buttonsOf(Action a, Has has) {
        List<String> l = new ArrayList<>();
        for (int i : inputs(a)) {
            if ((i >= SCAN || has == null || has.input(i)) && !l.contains(name(i))) {
                l.add(name(i));
            }
        }
        if (l.isEmpty()) {
            return "none";
        }
        return String.join(", ", l);
    }

    private static String capital(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** The settings' button list, of the mapping in use. @walks: this set takes a walked place. */
    String list(Has has, boolean walks) {
        StringBuilder b = new StringBuilder();
        Stick look = stick(Work.LOOK), walk = stick(Work.WALK);
        b.append(capital(stick(Work.POINTER).label())).append(": the pointer");
        if (!look.none()) {
            b.append('\n').append(capital(look.label())).append(": look around (with Walking on: scroll, turning is your own)");
        }
        if (!walk.none() && walks) {
            b.append('\n').append(capital(walk.label())).append(": walk (not with Walking on)");
        }
        for (Action a : Action.values()) {
            String names = buttonsOf(a, has);
            if (a == Action.NONE || "none".equals(names)) {
                continue;
            }
            b.append('\n').append(capital(names)).append(": ");
            switch (a) {
                case PINCH:
                    b.append("pinch (hold to drag)");
                    break;
                case RECENTRE:
                    b.append("look straight ahead, back to where you stood");
                    break;
                case SCROLL:
                    b.append("hold, and the ").append(look.none() ? "stick" : look.label()).append(" scrolls");
                    break;
                case PRECISE:
                    b.append("hold for a slow, precise pointer");
                    break;
                case FAST:
                    b.append("hold to walk faster");
                    break;
                case AIM:
                    b.append("air pointer, on a controller with a gyroscope");
                    break;
                default:
                    b.append(a.label.toLowerCase(java.util.Locale.ROOT));
                    break;
            }
        }
        if (look.none()) {
            b.append("\nOne stick only: push the pointer past the side to turn");
        }
        return b.toString();
    }

    /** The one short hint, the first time a controller is used. */
    String hint(Has has, boolean walks) {
        StringBuilder b = new StringBuilder("Controller: ").append(stick(Work.POINTER).label()).append(" moves the pointer, ")
                .append(buttonsOf(Action.PINCH, has)).append(" pinches, ").append(buttonsOf(Action.HOME, has)).append(" is Home");
        if (!stick(Work.LOOK).none()) {
            b.append(", ").append(stick(Work.LOOK).label()).append(" looks");
        }
        if (!stick(Work.WALK).none() && walks) {
            b.append(", ").append(stick(Work.WALK).label()).append(" walks");
        }
        String scroll = buttonsOf(Action.SCROLL, has);
        if (!"none".equals(scroll)) {
            b.append(", hold ").append(scroll).append(" to scroll");
        }
        return b.append('.').toString();
    }
}
