package de.max.sessiondeck.ui;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The last streams, newest first; the home screen shows them with their preview picture. */
public final class Recents {
    static final String PREFS = "deck_recents", KEY = "list";
    static final int MAX = 12;

    public static final class Entry {
        public final String pc, app, appUuid;
        public final int appId;
        public final boolean hdr;
        public final long at;   // when the stream started or, once it is over, ended
        public Entry(String pc, int appId, String appUuid, String app, boolean hdr, long at) {
            this.pc = pc; this.appId = appId; this.appUuid = appUuid; this.app = app; this.hdr = hdr; this.at = at;
        }
        boolean same(Entry o) { return pc.equals(o.pc) && appId == o.appId; }
    }

    private Recents() { }

    /** e to the front, older entry of the same app out, at most MAX. */
    static List<Entry> with(List<Entry> old, Entry e) {
        List<Entry> l = new ArrayList<>();
        l.add(e);
        for (Entry o : old) if (!o.same(e) && l.size() < MAX) l.add(o);
        return l;
    }

    static List<Entry> parse(String raw) {
        List<Entry> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                l.add(new Entry(o.getString("pc"), o.getInt("id"), o.optString("uuid"), o.getString("app"), o.optBoolean("hdr"), o.getLong("at")));
            }
        } catch (JSONException e) { l.clear(); }   // damaged list: start over, it only feeds the home screen
        return l;
    }

    static String toJson(List<Entry> l) {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : l) a.put(new JSONObject().put("pc", e.pc).put("id", e.appId).put("uuid", e.appUuid).put("app", e.app).put("hdr", e.hdr).put("at", e.at));
            return a.toString();
        } catch (JSONException e) { throw new AssertionError(e); }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public static List<Entry> load(Context c) { return parse(prefs(c).getString(KEY, "[]")); }

    public static List<Entry> of(Context c, String pc) {
        List<Entry> l = new ArrayList<>();
        for (Entry e : load(c)) if (e.pc.equals(pc)) l.add(e);
        return l;
    }

    public static void add(Context c, Entry e) { prefs(c).edit().putString(KEY, toJson(with(load(c), e))).apply(); }

    public static void remove(Context c, String pc, int appId) {
        List<Entry> l = new ArrayList<>();
        for (Entry e : load(c)) if (!e.pc.equals(pc) || e.appId != appId) l.add(e);
        prefs(c).edit().putString(KEY, toJson(l)).apply();
    }

    /** "gerade eben", "vor 12 Min.", "vor 3 Std.", "gestern", "vor 5 Tagen" */
    public static String ago(long at, long now) {
        long min = Math.max(0, now - at) / 60_000;
        if (min < 1) return "gerade eben";
        if (min < 60) return "vor " + min + " Min.";
        if (min < 24 * 60) return "vor " + min / 60 + " Std.";
        long days = min / (24 * 60);
        return days == 1 ? "gestern" : "vor " + days + " Tagen";
    }
}
