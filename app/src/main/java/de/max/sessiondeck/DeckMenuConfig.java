package de.max.sessiondeck;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Which entries the stream menu shows, in which order, and the user's key combos; per PC uuid, "*" = default.
 * Shape (contract in session-deck/tasks/plan.md):
 * {version: 1, items: [{id, isVisible}], combos: [{label, keys: ["CTRL", "SHIFT", "ESC"]}]}
 */
public final class DeckMenuConfig {
    static final String PREFS = "deck_menu", ALL = "*";
    public static final List<String> IDS = Arrays.asList("deck", "pip", "split", "keyboard", "pad", "legion", "files", "combos", "mouse", "stats", "auto", "settings", "more", "disconnect", "quit");
    static final int MAX_COMBOS = 30, MAX_KEYS = 5, MAX_LABEL = 24;

    static final Map<String, Integer> KEYS = new HashMap<>();
    static {
        String[][] named = {{"WIN", "91"}, {"SHIFT", "160"}, {"CTRL", "162"}, {"ALT", "164"}, {"TAB", "9"}, {"ESC", "27"}, {"ENTER", "13"},
                {"SPACE", "32"}, {"BACKSPACE", "8"}, {"DEL", "46"}, {"INS", "45"}, {"HOME", "36"}, {"END", "35"}, {"PGUP", "33"}, {"PGDN", "34"},
                {"LEFT", "37"}, {"UP", "38"}, {"RIGHT", "39"}, {"DOWN", "40"}, {"PRINT", "44"}};
        for (String[] k : named) KEYS.put(k[0], Integer.parseInt(k[1]));
        for (char c = 'A'; c <= 'Z'; c++) KEYS.put(String.valueOf(c), (int) c);
        for (char c = '0'; c <= '9'; c++) KEYS.put(String.valueOf(c), (int) c);
        for (int i = 1; i <= 12; i++) KEYS.put("F" + i, 0x6F + i);
    }

    public static final class Combo {
        public final String label; public final List<String> keys;
        Combo(String label, List<String> keys) { this.label = label; this.keys = keys; }
        public short[] codes() { short[] s = new short[keys.size()]; for (int i = 0; i < s.length; i++) s[i] = (short) (int) KEYS.get(keys.get(i)); return s; }
    }

    public final List<String> visible = new ArrayList<>();   // visible ids in menu order
    public final List<String> order = new ArrayList<>();     // all ids in menu order
    public final List<Combo> combos = new ArrayList<>();

    static DeckMenuConfig defaults() {
        DeckMenuConfig c = new DeckMenuConfig();
        c.order.addAll(IDS);
        c.visible.addAll(IDS);
        String[][] d = {{"Win", "WIN"}, {"Alt+Tab", "ALT TAB"}, {"Alt+F4", "ALT F4"}, {"Esc", "ESC"}, {"Win+D", "WIN D"},
                {"Task-Manager", "CTRL SHIFT ESC"}, {"Strg+C", "CTRL C"}, {"Strg+V", "CTRL V"}};
        for (String[] x : d) c.combos.add(new Combo(x[0], Arrays.asList(x[1].split(" "))));
        return c;
    }

    /** Boundary check of a config from the Deck page. Unknown ids are refused; ids it leaves out are appended visible. */
    static DeckMenuConfig parse(JSONObject o) throws DeckStreamBridge.BadArgs {
        if (o == null || o.optInt("version") != 1) throw new DeckStreamBridge.BadArgs("config.version must be 1");
        DeckMenuConfig c = new DeckMenuConfig();
        JSONArray items = o.optJSONArray("items");
        if (items == null) throw new DeckStreamBridge.BadArgs("config.items missing");
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            String id = it == null ? "" : it.optString("id");
            if (!IDS.contains(id)) throw new DeckStreamBridge.BadArgs("unknown menu item: " + id);
            if (!seen.add(id)) throw new DeckStreamBridge.BadArgs("menu item twice: " + id);
            c.order.add(id);
            if (it.optBoolean("isVisible", true)) c.visible.add(id);
        }
        for (String id : IDS) if (!seen.contains(id)) { c.order.add(id); c.visible.add(id); }
        JSONArray combos = o.optJSONArray("combos");
        if (combos == null) combos = new JSONArray();
        if (combos.length() > MAX_COMBOS) throw new DeckStreamBridge.BadArgs("at most " + MAX_COMBOS + " combos");
        for (int i = 0; i < combos.length(); i++) {
            JSONObject x = combos.optJSONObject(i);
            String label = x == null ? "" : x.optString("label").trim();
            if (label.isEmpty() || label.length() > MAX_LABEL) throw new DeckStreamBridge.BadArgs("combo label must be 1-" + MAX_LABEL + " characters");
            JSONArray k = x.optJSONArray("keys");
            if (k == null || k.length() == 0 || k.length() > MAX_KEYS) throw new DeckStreamBridge.BadArgs(label + ": 1-" + MAX_KEYS + " keys");
            List<String> keys = new ArrayList<>();
            for (int j = 0; j < k.length(); j++) {
                String name = k.optString(j).trim().toUpperCase(Locale.ROOT);
                if (!KEYS.containsKey(name)) throw new DeckStreamBridge.BadArgs(label + ": unknown key " + k.optString(j));
                keys.add(name);
            }
            c.combos.add(new Combo(label, keys));
        }
        return c;
    }

    JSONObject toJson() {
        try {
            JSONArray items = new JSONArray(), cs = new JSONArray();
            for (String id : order) items.put(new JSONObject().put("id", id).put("isVisible", visible.contains(id)));
            for (Combo x : combos) cs.put(new JSONObject().put("label", x.label).put("keys", new JSONArray(x.keys)));
            return new JSONObject().put("version", 1).put("items", items).put("combos", cs);
        } catch (JSONException e) { throw new AssertionError(e); }
    }

    /** Config of this PC, else the default "*", else built-in defaults. */
    public static DeckMenuConfig load(Context ctx, String uuid) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = uuid != null && p.contains(uuid) ? p.getString(uuid, null) : p.getString(ALL, null);
        if (raw == null) return defaults();
        try { return parse(new JSONObject(raw)); }
        catch (Exception e) { return defaults(); }   // stored by an older version that no longer parses
    }

    static void save(Context ctx, String uuid, DeckMenuConfig c) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(uuid, c.toJson().toString()).apply();
    }

    /** "*" or a PC uuid */
    static String keyArg(JSONObject args) throws DeckStreamBridge.BadArgs {
        String u = args.optString("uuid", "");
        return ALL.equals(u) ? ALL : DeckStreamBridge.uuidArg(args);
    }
}
