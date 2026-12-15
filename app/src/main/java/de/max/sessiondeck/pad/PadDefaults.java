package de.max.sessiondeck.pad;

/** Starting profiles: Desktop (full keyboard + trackpad), Spiel (WASD stick + mouse), Controller (gamepad). */
public final class PadDefaults {
    private PadDefaults() {}

    public static PadModel.Data data() {
        PadModel.Data d = new PadModel.Data();
        d.profiles.add(desktop());
        d.profiles.add(game());
        d.profiles.add(controller());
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

    public static PadModel.Profile desktop() {
        PadModel.Profile p = new PadModel.Profile();
        p.name = "Desktop"; p.cols = 40; p.rows = 17;
        PadModel.Element tp = el(PadModel.TRACKPAD, 0, 0, 10, 14);
        p.elements.add(tp);
        p.elements.add(button(0, 14, 5, 3, "mouse:left"));
        p.elements.add(button(5, 14, 5, 3, "mouse:right"));
        int x = 10;
        row(p, x, 0, 2, "ESCAPE:2", "F1:2", "F2:2", "F3:2", "F4:2", "F5:2", "F6:2", "F7:2", "F8:2", "F9:2", "F10:2", "F11:2", "F12:2", "INSERT:2", "FORWARD_DEL:2");
        row(p, x, 2, 3, "GRAVE:2", "1:2", "2:2", "3:2", "4:2", "5:2", "6:2", "7:2", "8:2", "9:2", "0:2", "MINUS:2", "EQUALS:2", "DEL:4");
        row(p, x, 5, 3, "TAB:3", "Q:2", "W:2", "E:2", "R:2", "T:2", "Y:2", "U:2", "I:2", "O:2", "P:2", "LEFT_BRACKET:2", "RIGHT_BRACKET:2", "BACKSLASH:3");
        row(p, x, 8, 3, "CAPS_LOCK:3", "A:2", "S:2", "D:2", "F:2", "G:2", "H:2", "J:2", "K:2", "L:2", "SEMICOLON:2", "APOSTROPHE:2", "ENTER:5");
        row(p, x, 11, 3, "SHIFT_LEFT:4", "Z:2", "X:2", "C:2", "V:2", "B:2", "N:2", "M:2", "COMMA:2", "PERIOD:2", "SLASH:2", "DPAD_UP:2", "PAGE_UP:2", "PAGE_DOWN:2");
        row(p, x, 14, 3, "CTRL_LEFT:3", "META_LEFT:2", "ALT_LEFT:3", "SPACE:12", "ALT_RIGHT:2", "DPAD_LEFT:2", "DPAD_DOWN:2", "DPAD_RIGHT:2", "MOVE_END:2");
        p.elements.get(p.elements.size() - 1).label = "Ende";
        return p;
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
