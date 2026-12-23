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
    /** One setting of Settings > Controller > Sensitivity: from @min to @max in steps of @step. */
    static final class Scale {
        final double min, max, step, normal;

        Scale(double min, double max, double step, double normal) {
            this.min = min;
            this.max = max;
            this.step = step;
            this.normal = normal;
        }

        /** The last position of its slider; 0 is {@link #min}. */
        int steps() {
            return (int) Math.round((max - min) / step);
        }

        double at(int position) {
            return clamp(min + Math.max(0, Math.min(steps(), position)) * step);
        }

        int position(double value) {
            return (int) Math.round((clamp(value) - min) / step);
        }

        /** Within the bounds; the normal value for what is no number. */
        double clamp(double value) {
            return Double.isNaN(value) ? normal : Math.max(min, Math.min(max, value));
        }
    }

    /** Picture widths a second at full deflection; turns of look and scroll times the normal; the dead zone; the curve. */
    static final Scale SPEED = new Scale(0.2, 1.6, 0.05, PadPointer.SPEEDS[1]), LOOK_SPEED = new Scale(0.25, 2.5, 0.05, 1),
            SCROLL_SPEED = new Scale(0.25, 3, 0.05, 1), DEAD_ZONE = new Scale(0.05, 0.45, 0.01, PadPointer.DEAD),
            CURVE = new Scale(0, 1, 0.05, 0.7);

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
    /** The dead zone of the left stick (and the D-pad's own), and of any other stick. */
    double dead = PadPointer.DEAD, deadRight = PadPointer.DEAD;
    /** {@link #SPEED}, {@link #LOOK_SPEED}, {@link #SCROLL_SPEED}. */
    double speed = SPEED.normal, look = 1, scroll = 1;
    /** How gently a stick starts: 0 even, 1 slow near the middle ({@link #CURVE}). */
    double curve = CURVE.normal;

    /** The dead zone of @s: the left stick's, or the right one's. */
    double dead(Stick s) {
        return s.x == AXIS_X || s.dpad() ? dead : deadRight;
    }

    /** The share of full speed at a deflection of @m (0 to 1) with a dead zone of @dead: nothing in it, all of it at the rim. */
    double share(double m, double dead) {
        double t = Math.max(0, Math.min(1, (m - dead) / (1 - dead)));
        return (1 - curve) * t + curve * t * t * t;
    }

    /** The sensitivity back to the defaults; the buttons and the sticks stay. */
    void resetSensitivity() {
        dead = deadRight = PadPointer.DEAD;
        speed = SPEED.normal;
        look = scroll = 1;
        curve = CURVE.normal;
        invert(Work.LOOK, true, false);
    }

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
        StringBuilder b = new StringBuilder("v2;dead=").append(dead).append(";deadr=").append(deadRight).append(";speed=").append(speed)
                .append(";look=").append(look).append(";scroll=").append(scroll).append(";curve=").append(curve).append(";b=");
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
        // v1: before the sensitivity page: one dead zone, and the speed as one of PadPointer.SPEEDS
        boolean old = text != null && text.startsWith("v1;");
        if (text == null || !old && !text.startsWith("v2;")) {
            return null;
        }
        try {
            Map<String, String> parts = new LinkedHashMap<>();
            for (String p : text.substring(3).split(";")) {
                int at = p.indexOf('=');
                parts.put(p.substring(0, at), p.substring(at + 1));
            }
            PadMapping m = new PadMapping();
            if (old) {
                double dead = Double.parseDouble(parts.get("dead"));
                int speed = Integer.parseInt(parts.get("speed"));
                if (!(dead >= 0.05 && dead <= 0.6) || speed < 0 || speed >= PadPointer.SPEEDS.length) {
                    return null;
                }
                m.dead = m.deadRight = DEAD_ZONE.clamp(dead);
                m.speed = PadPointer.SPEEDS[speed];
            } else {
                // a number out of its bounds is brought inside them; what is no number is broken data
                double[] n = new double[6];
                String[] keys = {"dead", "deadr", "speed", "look", "scroll", "curve"};
                for (int i = 0; i < n.length; i++) {
                    n[i] = Double.parseDouble(parts.get(keys[i]));
                    if (Double.isNaN(n[i]) || Double.isInfinite(n[i])) {
                        return null;
                    }
                }
                m.dead = DEAD_ZONE.clamp(n[0]);
                m.deadRight = DEAD_ZONE.clamp(n[1]);
                m.speed = SPEED.clamp(n[2]);
                m.look = LOOK_SPEED.clamp(n[3]);
                m.scroll = SCROLL_SPEED.clamp(n[4]);
                m.curve = CURVE.clamp(n[5]);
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
