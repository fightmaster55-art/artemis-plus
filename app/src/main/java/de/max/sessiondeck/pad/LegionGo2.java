package de.max.sessiondeck.pad;

import static de.max.sessiondeck.pad.PadDefaults.button;
import static de.max.sessiondeck.pad.PadDefaults.el;

/**
 * The controls of a Lenovo Legion Go 2 over the stream, close to where the device has them (order from Lenovo's user guide):
 * left LT/LB, Legion L, View, stick, d-pad, Desktop, Page, behind it Y1 and Y2; right RT/RB, Legion R, Menu, ABXY,
 * stick, touchpad, M1 and M2 on the side, behind it the wheel, M3 and Y3.
 * The six extra buttons send F13 to F18, the keys planned for the real device.
 * Legion L and Legion R only open Lenovo's own menus there, so they send nothing here.
 */
public final class LegionGo2 {
    private LegionGo2() {}

    public static final String SQUARE = "Legion Go 2", WIDE = "Legion Go 2 breit";
    static final String[][] EXTRA = {{"Y1", "F13"}, {"Y2", "F14"}, {"Y3", "F15"}, {"M1", "F16"}, {"M2", "F17"}, {"M3", "F18"}};

    static final String DEV_SQUARE = "legion-go-2", DEV_WIDE = "legion-go-2-wide";

    static boolean isWide(int w, int h) { return h > 0 && w >= h * 1.5f; }

    static String forScreen(int w, int h) { return isWide(w, h) ? DEV_WIDE : DEV_SQUARE; }

    static PadModel.Profile original(String device) { return DEV_WIDE.equals(device) ? wide() : square(); }

    /** Back to the delivered layout; the name stays. */
    static void reset(PadModel.Profile p) {
        PadModel.Profile o = original(p.device);
        p.cols = o.cols; p.rows = o.rows; p.alpha = o.alpha; p.height = o.height; p.overlay = o.overlay; p.silent = o.silent;
        p.elements = o.elements; p.paddles = o.paddles; p.remap = o.remap;
    }

    /** Phone in landscape, closed Fold: everything at the two edges, the middle stays free. */
    static PadModel.Profile wide() {
        PadModel.Profile p = profile(WIDE, DEV_WIDE, 56, 24);
        add(p, "LT", "pad:LT", 0, 0, 5, 3);
        add(p, "LB", "pad:LB", 5, 0, 5, 3);
        stick(p, "ls", 0, 4, 8, 8);
        add(p, "Legion", "none", 8, 3, 3, 2);
        add(p, "View", "pad:BACK", 8, 5, 3, 2);
        add(p, "L3", "pad:LS", 8, 8, 3, 3);
        dpad(p, 0, 13, 8, 8);
        extra(p, "Y1", 8, 13, 3, 3);
        extra(p, "Y2", 8, 17, 3, 3);
        add(p, "Desktop", "combo:META_LEFT+D", 0, 22, 4, 2);
        add(p, "Page", "combo:ALT_LEFT+TAB", 4, 22, 4, 2);

        add(p, "RB", "pad:RB", 46, 0, 5, 3);
        add(p, "RT", "pad:RT", 51, 0, 5, 3);
        add(p, "Legion", "none", 44, 3, 3, 2);
        add(p, "Menu", "pad:START", 44, 5, 3, 2);
        face(p, 47, 3, 3);
        extra(p, "M1", 44, 9, 3, 2);
        extra(p, "M2", 44, 11, 3, 2);
        stick(p, "rs", 49, 12, 7, 7);
        add(p, "R3", "pad:RS", 46, 14, 3, 3);
        touchpad(p, 49, 19, 7, 5);
        wheel(p, 42, 14, 3, 2);
        extra(p, "M3", 42, 21, 3, 3);
        extra(p, "Y3", 45, 21, 3, 3);
        return p;
    }

    /** Open Fold: a 16:10 picture sits at the top, everything fits in the free space under it. */
    static PadModel.Profile square() {
        PadModel.Profile p = profile(SQUARE, DEV_SQUARE, 56, 50);
        add(p, "LT", "pad:LT", 0, 35, 5, 3);
        add(p, "LB", "pad:LB", 5, 35, 5, 3);
        add(p, "Legion", "none", 11, 35, 4, 2);
        add(p, "View", "pad:BACK", 15, 35, 4, 2);
        stick(p, "ls", 0, 38, 9, 9);
        add(p, "L3", "pad:LS", 9, 38, 3, 3);
        dpad(p, 10, 41, 9, 9);
        add(p, "Desktop", "combo:META_LEFT+D", 0, 48, 5, 2);
        add(p, "Page", "combo:ALT_LEFT+TAB", 5, 48, 4, 2);
        extra(p, "Y1", 20, 40, 4, 5);
        extra(p, "Y2", 20, 45, 4, 5);

        extra(p, "M1", 25, 35, 5, 3);
        extra(p, "M2", 31, 35, 5, 3);
        extra(p, "M3", 25, 38, 5, 3);
        extra(p, "Y3", 31, 38, 5, 3);
        add(p, "Rad \u2191", "wheel:up", 25, 41, 4, 3);
        add(p, "Rad", "mouse:middle", 29, 41, 3, 3);
        add(p, "Rad \u2193", "wheel:down", 32, 41, 4, 3);
        touchpad(p, 25, 44, 11, 6);

        add(p, "Menu", "pad:START", 37, 35, 4, 2);
        add(p, "Legion", "none", 41, 35, 4, 2);
        add(p, "RB", "pad:RB", 46, 35, 5, 3);
        add(p, "RT", "pad:RT", 51, 35, 5, 3);
        face(p, 47, 38, 3);
        add(p, "R3", "pad:RS", 43, 38, 3, 3);
        stick(p, "rs", 37, 41, 9, 9);
        return p;
    }

    private static PadModel.Profile profile(String name, String device, int cols, int rows) {
        PadModel.Profile p = new PadModel.Profile();
        p.name = name; p.device = device; p.cols = cols; p.rows = rows;
        p.overlay = true;
        p.alpha = 70;
        for (String z : new String[]{"Y1", "Y2", "M3", "Y3"}) p.paddles.add("key:" + key(z));   // the four that sit on the back
        return p;
    }

    private static String key(String name) {
        for (String[] x : EXTRA) if (x[0].equals(name)) return x[1];
        throw new IllegalArgumentException(name);
    }

    private static void add(PadModel.Profile p, String label, String action, int x, int y, int w, int h) {
        PadModel.Element e = button(x, y, w, h, action);
        e.label = label;
        p.elements.add(e);
    }

    private static void extra(PadModel.Profile p, String name, int x, int y, int w, int h) { add(p, name, "key:" + key(name), x, y, w, h); }

    private static void stick(PadModel.Profile p, String target, int x, int y, int w, int h) {
        PadModel.Element e = el(PadModel.STICK, x, y, w, h);
        e.target = target;
        p.elements.add(e);
    }

    private static void dpad(PadModel.Profile p, int x, int y, int w, int h) {
        PadModel.Element e = el(PadModel.DPAD, x, y, w, h);
        e.dirs = new String[]{"pad:UP", "pad:DOWN", "pad:LEFT", "pad:RIGHT"};
        p.elements.add(e);
    }

    /** Xbox order, s cells per button. */
    private static void face(PadModel.Profile p, int x, int y, int s) {
        p.elements.add(button(x + s, y, s, s, "pad:Y"));
        p.elements.add(button(x, y + s, s, s, "pad:X"));
        p.elements.add(button(x + 2 * s, y + s, s, s, "pad:B"));
        p.elements.add(button(x + s, y + 2 * s, s, s, "pad:A"));
    }

    private static void touchpad(PadModel.Profile p, int x, int y, int w, int h) {
        PadModel.Element e = el(PadModel.TRACKPAD, x, y, w, h);
        e.label = "Touchpad";
        e.gestures = false;   // a swipe from the edge must not switch the profile in a game
        p.elements.add(e);
    }

    private static void wheel(PadModel.Profile p, int x, int y, int w, int h) {
        add(p, "Rad \u2191", "wheel:up", x, y, w, h);
        add(p, "Rad", "mouse:middle", x, y + h, w, h);
        add(p, "Rad \u2193", "wheel:down", x, y + 2 * h, w, h);
    }
}
