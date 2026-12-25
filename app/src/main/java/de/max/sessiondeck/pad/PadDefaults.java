package de.max.sessiondeck.pad;

/** Starting profiles: Desktop (full keyboard + trackpad), Spiel (WASD stick + mouse), Controller (gamepad). */
public final class PadDefaults {
    private PadDefaults() {}

    /** Data format: 2 = German keyboard in the Desktop profile, panel height, 4 = Legion Go 2 profiles, 5 = their device mark. */
    public static final int VERSION = 5;

    public static PadModel.Data data() {
        PadModel.Data d = new PadModel.Data();
        d.profiles.add(desktop());
        d.profiles.add(game());
        d.profiles.add(controller());
        d.profiles.add(LegionGo2.square());
        d.profiles.add(LegionGo2.wide());
        d.active = d.profiles.get(0).name;
        return d;
    }

    static PadModel.Element button(int x, int y, int w, int h, String action) {
        PadModel.Element e = new PadModel.Element();
        e.x = x; e.y = y; e.w = w; e.h = h; e.action = action;
        return e;
    }

    static PadModel.Element el(String kind, int x, int y, int w, int h) {
        PadModel.Element e = button(x, y, w, h, "none");
        e.kind = kind;
        return e;
    }

    /** One keyboard row from "NAME:width" entries; modifiers latch (one-shot). */
    static void row(PadModel.Profile p, int x, int y, int h, String... spec) {
        for (String s : spec) {
            String[] a = s.split(":");
            int w = Integer.parseInt(a[1]);
            PadModel.Element e = button(x, y, w, h, "key:" + a[0]);
            e.toggle = KeyNames.isModifier(a[0]);
            p.elements.add(e);
            x += w;
        }
    }

    /** German QWERTZ keyboard with the trackpad on the left; the back of the Fold clicks. */
    public static PadModel.Profile desktop() { return desktop(true); }

    /** padRight false: the 2026-12-16 layout with the trackpad on the left (only to recognise it). */
    static PadModel.Profile desktop(boolean padRight) {
        PadModel.Profile p = new PadModel.Profile();
        p.name = "Desktop"; p.cols = 40; p.rows = 17;
        int px = padRight ? 30 : 0;
        PadModel.Element tp = el(PadModel.TRACKPAD, px, 0, 10, 14);
        p.elements.add(tp);
        p.elements.add(button(px, 14, 5, 3, "mouse:left"));
        p.elements.add(button(px + 5, 14, 5, 3, "mouse:right"));
        int x = padRight ? 0 : 10;
        row(p, x, 0, 2, "ESCAPE:2", "F1:2", "F2:2", "F3:2", "F4:2", "F5:2", "F6:2", "F7:2", "F8:2", "F9:2", "F10:2", "F11:2", "F12:2", "INSERT:2", "FORWARD_DEL:2");
        row(p, x, 2, 3, "DE_CIRC:2", "1:2", "2:2", "3:2", "4:2", "5:2", "6:2", "7:2", "8:2", "9:2", "0:2", "DE_SS:2", "DE_ACUTE:2", "DEL:4");
        row(p, x, 5, 3, "TAB:3", "Q:2", "W:2", "E:2", "R:2", "T:2", "DE_Z:2", "U:2", "I:2", "O:2", "P:2", "DE_UE:2", "DE_PLUS:2");
        row(p, x, 8, 3, "CAPS_LOCK:3", "A:2", "S:2", "D:2", "F:2", "G:2", "H:2", "J:2", "K:2", "L:2", "DE_OE:2", "DE_AE:2", "DE_HASH:2");
        p.elements.add(button(x + 27, 5, 3, 6, "key:ENTER"));   // ISO Enter over two rows
        row(p, x, 11, 3, "SHIFT_LEFT:2", "DE_LESS:2", "DE_Y:2", "X:2", "C:2", "V:2", "B:2", "N:2", "M:2", "DE_COMMA:2", "DE_PERIOD:2", "DE_MINUS:2", "DPAD_UP:2", "PAGE_UP:2", "PAGE_DOWN:2");
        row(p, x, 14, 3, "CTRL_LEFT:3", "META_LEFT:2", "ALT_LEFT:3", "SPACE:12", "ALT_RIGHT:2", "DPAD_LEFT:2", "DPAD_DOWN:2", "DPAD_RIGHT:2", "MOVE_END:2");
        p.paddles.add("mouse:left");
        p.paddles.add("mouse:right");
        return p;
    }

    /** Older files: the US Desktop stays as "Desktop US", the German one takes its place. */
    public static void upgrade(PadModel.Data d) {
        if (d.version < 2) {
            PadModel.Profile old = d.byName("Desktop");
            if (old != null) {
                boolean wasActive = "Desktop".equals(d.active);
                old.name = d.uniqueName("Desktop US");
                d.profiles.add(d.profiles.indexOf(old), desktop());
                if (wasActive) d.active = "Desktop";
            }
        }
        if (d.version < 3) {
            // untouched Desktop from version 2: trackpad moves to the right; edited ones stay as they are
            PadModel.Profile cur = d.byName("Desktop");
            if (cur != null) {
                PadModel.Profile old = desktop(false);
                old.height = cur.height; old.alpha = cur.alpha;
                if (PadStore.toJsonProfile(old).equals(PadStore.toJsonProfile(cur))) {
                    PadModel.Profile n = desktop(true);
                    n.height = cur.height; n.alpha = cur.alpha;
                    d.profiles.set(d.profiles.indexOf(cur), n);
                }
            }
        }
        if (d.version < 4)
            for (PadModel.Profile p : new PadModel.Profile[]{LegionGo2.square(), LegionGo2.wide()}) if (d.byName(p.name) == null) d.profiles.add(p);
        if (d.version < 5)
            for (PadModel.Profile p : d.profiles) if (p.device == null) p.device = LegionGo2.SQUARE.equals(p.name) ? LegionGo2.DEV_SQUARE : LegionGo2.WIDE.equals(p.name) ? LegionGo2.DEV_WIDE : null;
        d.version = VERSION;
    }

    public static PadModel.Profile game() {
        PadModel.Profile p = new PadModel.Profile();
        p.name = "Spiel"; p.cols = 40; p.rows = 20;
        String[][] top = {{"ESCAPE", "TAB", "Q", "E", "R", "F"}, {"1", "2", "3", "4", "M", "G"}};
        for (int r = 0; r < 2; r++)
            for (int c = 0; c < 6; c++) p.elements.add(button(c * 3, r * 3, 3, 3, "key:" + top[r][c]));
        PadModel.Element st = el(PadModel.STICK, 1, 7, 12, 12);
        st.target = "keys";
        st.dirs = new String[]{"key:W", "key:S", "key:A", "key:D"};
        p.elements.add(st);
        p.elements.add(button(14, 8, 4, 5, "key:SHIFT_LEFT"));
        p.elements.add(button(14, 14, 4, 5, "key:CTRL_LEFT"));
        p.elements.add(button(18, 8, 3, 5, "wheel:up"));
        p.elements.add(button(18, 14, 3, 5, "wheel:down"));
        PadModel.Element tp = el(PadModel.TRACKPAD, 22, 0, 18, 13);
        tp.sens = 1.5f;
        tp.gestures = false;   // camera pad: no accidental scroll or profile swipe while aiming
        p.elements.add(tp);
        p.elements.add(button(22, 14, 6, 6, "mouse:left"));
        p.elements.add(button(28, 14, 6, 6, "mouse:right"));
        p.elements.add(button(34, 14, 6, 6, "key:SPACE"));
        p.paddles.add("key:SPACE");
        p.paddles.add("key:SHIFT_LEFT");
        return p;
    }

    public static PadModel.Profile controller() {
        PadModel.Profile p = new PadModel.Profile();
        p.name = "Controller"; p.cols = 40; p.rows = 20;
        p.elements.add(button(0, 0, 6, 3, "pad:LT"));
        p.elements.add(button(6, 0, 6, 3, "pad:LB"));
        p.elements.add(button(28, 0, 6, 3, "pad:RB"));
        p.elements.add(button(34, 0, 6, 3, "pad:RT"));
        PadModel.Element ls = el(PadModel.STICK, 0, 3, 12, 12);
        ls.target = "ls";
        p.elements.add(ls);
        PadModel.Element dp = el(PadModel.DPAD, 12, 11, 8, 8);
        dp.dirs = new String[]{"pad:UP", "pad:DOWN", "pad:LEFT", "pad:RIGHT"};
        p.elements.add(dp);
        PadModel.Element rs = el(PadModel.STICK, 20, 11, 9, 9);
        rs.target = "rs";
        p.elements.add(rs);
        p.elements.add(button(14, 4, 4, 3, "pad:BACK"));
        p.elements.add(button(18, 4, 4, 3, "pad:HOME"));
        p.elements.add(button(22, 4, 4, 3, "pad:START"));
        p.elements.add(button(14, 7, 3, 3, "pad:LS"));
        p.elements.add(button(23, 7, 3, 3, "pad:RS"));
        p.elements.add(button(31, 3, 4, 4, "pad:Y"));
        p.elements.add(button(27, 7, 4, 4, "pad:X"));
        p.elements.add(button(35, 7, 4, 4, "pad:B"));
        p.elements.add(button(31, 11, 4, 4, "pad:A"));
        p.paddles.add("pad:A");
        p.paddles.add("pad:B");
        return p;
    }
}
