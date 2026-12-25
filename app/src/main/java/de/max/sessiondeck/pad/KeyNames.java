package de.max.sessiondeck.pad;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Key names (Android KEYCODE_ without prefix) to Android key codes and short labels. Pure Java for JVM tests. */
public final class KeyNames {
    private KeyNames() {}

    static final class Key {
        final String name; final int code; final String label; final String group;
        Key(String name, int code, String label, String group) { this.name = name; this.code = code; this.label = label; this.group = group; }
    }

    /** Codes from here on are Windows VK codes sent as they are (code - RAW_VK), not Android key codes. */
    public static final int RAW_VK = 0x10000;

    private static final Map<String, Key> BY_NAME = new LinkedHashMap<>();

    private static void add(String group, String name, int code, String label) { BY_NAME.put(name, new Key(name, code, label, group)); }

    static {
        for (char c = 'A'; c <= 'Z'; c++) add("Buchstaben", String.valueOf(c), 29 + (c - 'A'), String.valueOf(c));
        for (int i = 0; i <= 9; i++) add("Zahlen", String.valueOf(i), 7 + i, String.valueOf(i));
        for (int i = 1; i <= 12; i++) add("F-Tasten", "F" + i, 130 + i, "F" + i);
        // Android has no key codes for these; no real keyboard has them, so games can bind them freely
        for (int i = 13; i <= 18; i++) add("F-Tasten", "F" + i, RAW_VK + 0x7C + (i - 13), "F" + i);
        add("Steuerung", "ESCAPE", 111, "Esc");
        add("Steuerung", "TAB", 61, "Tab");
        add("Steuerung", "CAPS_LOCK", 115, "Caps");
        add("Steuerung", "SHIFT_LEFT", 59, "Shift");
        add("Steuerung", "SHIFT_RIGHT", 60, "Shift");
        add("Steuerung", "CTRL_LEFT", 113, "Strg");
        add("Steuerung", "CTRL_RIGHT", 114, "Strg");
        add("Steuerung", "ALT_LEFT", 57, "Alt");
        add("Steuerung", "ALT_RIGHT", 58, "AltGr");
        add("Steuerung", "META_LEFT", 117, "Win");
        add("Steuerung", "SPACE", 62, "Space");
        add("Steuerung", "ENTER", 66, "Enter");
        add("Steuerung", "DEL", 67, "⌫");
        add("Steuerung", "FORWARD_DEL", 112, "Entf");
        add("Steuerung", "INSERT", 124, "Einfg");
        add("Steuerung", "SYSRQ", 120, "Druck");
        add("Navigation", "DPAD_UP", 19, "↑");
        add("Navigation", "DPAD_DOWN", 20, "↓");
        add("Navigation", "DPAD_LEFT", 21, "←");
        add("Navigation", "DPAD_RIGHT", 22, "→");
        add("Navigation", "MOVE_HOME", 122, "Pos1");
        add("Navigation", "MOVE_END", 123, "Ende");
        add("Navigation", "PAGE_UP", 92, "Bild↑");
        add("Navigation", "PAGE_DOWN", 93, "Bild↓");
        add("Zeichen", "GRAVE", 68, "`");
        add("Zeichen", "MINUS", 69, "-");
        add("Zeichen", "EQUALS", 70, "=");
        add("Zeichen", "LEFT_BRACKET", 71, "[");
        add("Zeichen", "RIGHT_BRACKET", 72, "]");
        add("Zeichen", "BACKSLASH", 73, "\\");
        add("Zeichen", "SEMICOLON", 74, ";");
        add("Zeichen", "APOSTROPHE", 75, "'");
        add("Zeichen", "COMMA", 55, ",");
        add("Zeichen", "PERIOD", 56, ".");
        add("Zeichen", "SLASH", 76, "/");
        // German QWERTZ: the host types by key position (Sunshine sends scan codes), so each German key
        // sends the US key at the same place; the labels are what a German Windows types there.
        add("Deutsch", "DE_Z", 53, "Z");                 // US Y
        add("Deutsch", "DE_Y", 54, "Y");                 // US Z
        add("Deutsch", "DE_UE", 71, "Ü");                // [
        add("Deutsch", "DE_PLUS", 72, "+ *");            // ]
        add("Deutsch", "DE_OE", 74, "Ö");                // ;
        add("Deutsch", "DE_AE", 75, "Ä");                // '
        add("Deutsch", "DE_HASH", 73, "# '");            // backslash (ISO key left of Enter)
        add("Deutsch", "DE_SS", 69, "ß ?");              // -
        add("Deutsch", "DE_ACUTE", 70, "´ `");           // =
        add("Deutsch", "DE_CIRC", 68, "^ °");            // `
        add("Deutsch", "DE_MINUS", 76, "- _");           // /
        add("Deutsch", "DE_COMMA", 55, ", ;");
        add("Deutsch", "DE_PERIOD", 56, ". :");
        add("Deutsch", "DE_LESS", RAW_VK + 0xE2, "< > |"); // ISO key next to left Shift (VK_OEM_102)
        for (int i = 0; i <= 9; i++) add("Ziffernblock", "NUMPAD_" + i, 144 + i, "Num" + i);
    }

    /** Android key code, or -1 for an unknown name. */
    public static int code(String name) { Key k = BY_NAME.get(name); return k == null ? -1 : k.code; }

    public static String label(String name) { Key k = BY_NAME.get(name); return k == null ? name : k.label; }

    public static boolean known(String name) { return BY_NAME.containsKey(name); }

    public static List<String> groups() {
        List<String> g = new ArrayList<>();
        for (Key k : BY_NAME.values()) if (!g.contains(k.group)) g.add(k.group);
        return g;
    }

    public static List<String> names(String group) {
        List<String> l = new ArrayList<>();
        for (Key k : BY_NAME.values()) if (k.group.equals(group)) l.add(k.name);
        return l;
    }

    public static boolean isModifier(String name) {
        return name.startsWith("SHIFT_") || name.startsWith("CTRL_") || name.startsWith("ALT_") || name.equals("META_LEFT");
    }
}
