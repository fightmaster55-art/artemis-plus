package de.max.sessiondeck.pad;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One thing a pad field, a rear paddle or a remapped controller button does, stored as a short string:
 * key:A, combo:CTRL_LEFT+C, mouse:left, wheel:up, pad:A, profile:next, none.
 */
public final class PadAction {
    public enum Type { NONE, KEY, COMBO, MOUSE, WHEEL, PAD, PROFILE }

    /** Gamepad button names to ControllerPacket flags (constants copied so tests need no Android). */
    public static final Map<String, Integer> PAD = new LinkedHashMap<>();
    /** Pseudo flags for the analog triggers; never sent as button bits. */
    public static final int LT = 1 << 28, RT = 1 << 29;
    static {
        PAD.put("A", 0x1000); PAD.put("B", 0x2000); PAD.put("X", 0x4000); PAD.put("Y", 0x8000);
        PAD.put("UP", 0x0001); PAD.put("DOWN", 0x0002); PAD.put("LEFT", 0x0004); PAD.put("RIGHT", 0x0008);
        PAD.put("LB", 0x0100); PAD.put("RB", 0x0200); PAD.put("LT", LT); PAD.put("RT", RT);
        PAD.put("START", 0x0010); PAD.put("BACK", 0x0020); PAD.put("LS", 0x0040); PAD.put("RS", 0x0080);
        PAD.put("HOME", 0x0400);
        PAD.put("P1", 0x010000); PAD.put("P2", 0x020000); PAD.put("P3", 0x040000); PAD.put("P4", 0x080000);
    }
    public static final String[] MOUSE = {"left", "right", "middle", "back", "forward"};

    public final Type type;
    public final String arg;        // key name, mouse button, wheel direction, pad button, profile name/next/prev
    public final String[] keys;     // COMBO only

    private PadAction(Type type, String arg, String[] keys) { this.type = type; this.arg = arg; this.keys = keys; }

    public static final PadAction NONE_ACTION = new PadAction(Type.NONE, "", null);

    /** Lenient: anything unknown becomes NONE, so a hand-edited profile never crashes the stream. */
    public static PadAction parse(String s) {
        if (s == null) return NONE_ACTION;
        int i = s.indexOf(':');
        if (i < 0) return NONE_ACTION;
        String kind = s.substring(0, i), arg = s.substring(i + 1);
        switch (kind) {
            case "key": return KeyNames.known(arg) ? new PadAction(Type.KEY, arg, null) : NONE_ACTION;
            case "combo": {
                String[] k = arg.split("\\+");
                for (String n : k) if (!KeyNames.known(n)) return NONE_ACTION;
                return k.length == 0 ? NONE_ACTION : new PadAction(Type.COMBO, arg, k);
            }
            case "mouse": return Arrays.asList(MOUSE).contains(arg) ? new PadAction(Type.MOUSE, arg, null) : NONE_ACTION;
            case "wheel": return arg.equals("up") || arg.equals("down") ? new PadAction(Type.WHEEL, arg, null) : NONE_ACTION;
            case "pad": return PAD.containsKey(arg) ? new PadAction(Type.PAD, arg, null) : NONE_ACTION;
            case "profile": return arg.isEmpty() ? NONE_ACTION : new PadAction(Type.PROFILE, arg, null);
            default: return NONE_ACTION;
        }
    }

    public String format() {
        switch (type) {
            case KEY: return "key:" + arg;
            case COMBO: return "combo:" + arg;
            case MOUSE: return "mouse:" + arg;
            case WHEEL: return "wheel:" + arg;
            case PAD: return "pad:" + arg;
            case PROFILE: return "profile:" + arg;
            default: return "none";
        }
    }

    /** Default label shown on a field when the user gave none. */
    public String label() {
        switch (type) {
            case KEY: return KeyNames.label(arg);
            case COMBO: {
                StringBuilder b = new StringBuilder();
                for (String k : keys) { if (b.length() > 0) b.append('+'); b.append(KeyNames.label(k)); }
                return b.toString();
            }
            case MOUSE: switch (arg) { case "left": return "LMB"; case "right": return "RMB"; case "middle": return "MMB"; default: return arg; }
            case WHEEL: return arg.equals("up") ? "Rad↑" : "Rad↓";
            case PAD: return arg;
            case PROFILE: return arg.equals("next") ? "Profil ›" : arg.equals("prev") ? "‹ Profil" : arg;
            default: return "";
        }
    }
}
