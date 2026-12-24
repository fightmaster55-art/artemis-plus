package de.max.sessiondeck.power;

import androidx.annotation.Nullable;

import com.limelight.nvstream.http.ComputerDetails;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import de.max.sessiondeck.tailnet.Tailnet;
import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * The few calls we need of Home Assistant's REST API. Only ever switches things on.
 * All calls block; messages of the exceptions are German and ready to show, they never contain the token.
 */
final class HomeAssistant {
    static final class Entity {
        final String id, name, state, unit, kind;
        Entity(String id, String name, String state, String unit, String kind) { this.id = id; this.name = name; this.state = state; this.unit = unit; this.kind = kind; }

        static Entity of(JSONObject o) {
            JSONObject a = o.optJSONObject("attributes");
            if (a == null) a = new JSONObject();
            String id = o.optString("entity_id");
            return new Entity(id, a.optString("friendly_name", id), o.optString("state"), a.optString("unit_of_measurement"), a.optString("device_class"));
        }

        String domain() { return id.substring(0, Math.max(0, id.indexOf('.'))); }
        String object() { return id.substring(id.indexOf('.') + 1); }
        boolean isSwitch() { return domain().equals("switch") || domain().equals("input_boolean") || domain().equals("light"); }
        boolean isPower() { return domain().equals("sensor") && (kind.equals("power") || unit.equals("W") || unit.equals("kW")); }

        /** "143 W"; null while the sensor has no value. */
        @Nullable String watts() {
            double v;
            try { v = Double.parseDouble(state); } catch (NumberFormatException e) { return null; }   // "unavailable", "unknown"
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            if (unit.equals("kW")) v *= 1000;
            return Math.abs(v) < 9.95 ? String.format(Locale.GERMANY, "%.1f W", v) : Math.round(v) + " W";
        }
    }

    private static final MediaType JSON = MediaType.get("application/json");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
            // a redirect would turn a POST into a GET that looks successful, or take the token elsewhere
            .followRedirects(false).build();

    private final HttpUrl base;
    private final String token;

    HomeAssistant(String address, String token) { base = HttpUrl.get(address); this.token = token; }

    /** Completes what people type: "homeassistant.local" or "192.168.1.5" get http and port 8123, names in the internet https. */
    static String normalize(String typed) throws IOException {
        String s = typed.trim();
        if (!s.contains("://")) {
            HttpUrl u = HttpUrl.parse("http://" + s);
            if (u == null) throw new IOException("Diese Adresse verstehe ich nicht.");
            String h = u.host();
            boolean local = h.matches("[0-9.]+") || h.contains(":") || !h.contains(".") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home") || h.endsWith(".fritz.box") || h.endsWith(".ts.net");
            boolean port = u.port() != 80 || s.matches("[^/]*:80(/.*)?");
            s = !local ? "https://" + s : port ? "http://" + s : u.newBuilder().port(8123).build().toString();
        }
        HttpUrl u = HttpUrl.parse(s);
        if (u == null) throw new IOException("Diese Adresse verstehe ich nicht.");
        // people copy the address of a dashboard; the API is always at the root
        return u.newBuilder().encodedPath("/").query(null).fragment(null).username("").password("").build().toString();
    }

    /** Throws if address or token are wrong. */
    void check() throws IOException { call("api/", null); }

    List<Entity> entities() throws IOException {
        try {
            JSONArray a = new JSONArray(call("api/states", null));
            List<Entity> l = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) l.add(Entity.of(a.getJSONObject(i)));
            Collections.sort(l, (x, y) -> x.name.compareToIgnoreCase(y.name));
            return l;
        } catch (JSONException e) { throw notHomeAssistant(); }
    }

    Entity state(String id) throws IOException {
        try { return Entity.of(new JSONObject(call("api/states/" + id, null))); }
        catch (JSONException e) { throw notHomeAssistant(); }
    }

    void turnOn(String id) throws IOException { service("homeassistant", "turn_on", "entity_id", id); }

    /** Wake-on-LAN from inside the home network; needs the integration "Wake on LAN" there. */
    void wake(String mac) throws IOException { service("wake_on_lan", "send_magic_packet", "mac", mac); }

    boolean canWake() throws IOException {
        try {
            JSONArray a = new JSONArray(call("api/services", null));
            for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).optString("domain").equals("wake_on_lan")) return true;
            return false;
        } catch (JSONException e) { throw notHomeAssistant(); }
    }

    private void service(String domain, String name, String key, String value) throws IOException {
        try { call("api/services/" + domain + "/" + name, new JSONObject().put(key, value).toString()); }
        catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private String call(String path, @Nullable String body) throws IOException {
        HttpUrl url = base.newBuilder().addPathSegments(path).build();
        OkHttpClient client = CLIENT;
        if (Tailnet.handles(base.host())) {   // reachable through the built-in Tailscale only
            if (base.port() < 1030) throw new IOException("Über das Tailscale in Artemis+ geht nur der direkte Port, normalerweise http und :8123.");   // Android reserves the low ones
            String relay = Tailnet.route(new ComputerDetails.AddressTuple(base.host(), base.port())).address;
            // a name stays in the URL, its certificate depends on it
            if (base.host().endsWith(".ts.net")) client = CLIENT.newBuilder().dns(h -> h.equals(base.host()) ? Collections.singletonList(InetAddress.getByName(relay)) : Dns.SYSTEM.lookup(h)).build();
            else url = url.newBuilder().host(relay).build();
        }
        Request.Builder r = new Request.Builder().url(url).header("Authorization", "Bearer " + token);
        if (body != null) r.post(RequestBody.create(body, JSON));
        int code;
        String text;
        try (Response a = client.newCall(r.build()).execute()) {
            code = a.code();
            text = a.body() == null ? "" : a.body().string();
        } catch (IOException e) {
            throw new IOException("Home Assistant ist nicht erreichbar.", e);
        }
        if (code == 401 || code == 403) throw new IOException("Home Assistant lehnt das Token ab.");
        if (code >= 300 && code < 400) throw new IOException("Die Adresse leitet weiter. Bitte die endgültige Adresse eintragen, meist mit https.");
        if (code == 404 && path.startsWith("api/states/")) throw new IOException("Das Gerät gibt es in Home Assistant nicht mehr.");
        if (code >= 400) throw new IOException("Home Assistant meldet Fehler " + code + ".");
        return text;
    }

    private static IOException notHomeAssistant() { return new IOException("Unter dieser Adresse antwortet kein Home Assistant."); }

    /** The power sensor that belongs to a plug by its name, if exactly one does: switch.pc and sensor.pc_power. */
    @Nullable static Entity sensorFor(Entity plug, List<Entity> all) {
        Entity hit = null;
        for (Entity e : all) {
            if (!e.isPower() || !e.object().startsWith(plug.object() + "_")) continue;
            if (hit != null) return null;
            hit = e;
        }
        return hit;
    }
}
