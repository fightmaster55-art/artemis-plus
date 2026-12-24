package de.max.sessiondeck.power;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

/**
 * Home Assistant access (one for the app) and the plug and power sensor of each PC.
 * An own file, not the default preferences: those are copied into Artemis' setting profiles, the token must not be.
 */
public final class PowerConfig {
    private final SharedPreferences prefs;

    public PowerConfig(Context c) { prefs = c.getSharedPreferences("deck_power", Context.MODE_PRIVATE); }

    String address() { return prefs.getString("address", ""); }
    String token() { return prefs.getString("token", ""); }

    void connect(String address, String token) { prefs.edit().putString("address", address).putString("token", token).apply(); }

    /** Forgets the access and every choice made with it. */
    void clear() { prefs.edit().clear().apply(); }

    /** Null until an address and a token are stored. */
    @Nullable HomeAssistant homeAssistant() { return address().isEmpty() || token().isEmpty() ? null : new HomeAssistant(address(), token()); }

    @Nullable public String plug(String pc) { return prefs.getString("plug:" + pc, null); }
    @Nullable public String sensor(String pc) { return prefs.getString("sensor:" + pc, null); }
    void setPlug(String pc, @Nullable String entity) { prefs.edit().putString("plug:" + pc, entity).apply(); }
    void setSensor(String pc, @Nullable String entity) { prefs.edit().putString("sensor:" + pc, entity).apply(); }

    /** The PC's power draw such as "143 W", null if none is set up or known right now. Blocks. */
    @Nullable public static String watts(Context c, String pc) {
        PowerConfig cfg = new PowerConfig(c);
        HomeAssistant ha = cfg.homeAssistant();
        String sensor = pc == null ? null : cfg.sensor(pc);
        if (ha == null || sensor == null) return null;
        try { return ha.state(sensor).watts(); }
        catch (java.io.IOException e) { return null; }   // only a display, asked again in a few seconds
    }
}
