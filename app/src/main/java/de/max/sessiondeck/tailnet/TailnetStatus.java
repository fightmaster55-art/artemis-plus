package de.max.sessiondeck.tailnet;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Snapshot of the connection for the UI. */
final class TailnetStatus {
    static final class Peer {
        String name, ip, os;
        boolean online, direct;
    }

    String state = "Stopped", authUrl = "", tailnet = "", ip = "", error = "";
    final List<Peer> peers = new ArrayList<>();

    boolean running() { return "Running".equals(state); }

    static TailnetStatus parse(String json) {
        TailnetStatus s = new TailnetStatus();
        try {
            JSONObject o = new JSONObject(json);
            s.state = o.optString("state", "Stopped");
            s.authUrl = o.optString("authUrl");
            s.tailnet = o.optString("tailnet");
            s.ip = o.optString("ip");
            s.error = o.optString("error");
            JSONArray a = o.optJSONArray("peers");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject p = a.getJSONObject(i);
                Peer peer = new Peer();
                peer.name = p.optString("name");
                peer.ip = p.optString("ip");
                peer.os = p.optString("os");
                peer.online = p.optBoolean("online");
                peer.direct = p.optBoolean("direct");
                s.peers.add(peer);
            }
        } catch (JSONException e) {
            s.error = String.valueOf(e.getMessage());
        }
        return s;
    }

    static TailnetStatus failed(String error) {
        TailnetStatus s = new TailnetStatus();
        s.error = error;
        return s;
    }

    /** One line for the settings entry and the top of the Tailscale screen. */
    static String describe(boolean enabled, TailnetStatus s) {
        if (!enabled) return "Aus. Einmal anmelden, dann erreicht Artemis+ den PC ohne VPN auf dem Handy";
        if (!s.error.isEmpty() && !s.running()) return "Fehler: " + s.error;
        switch (s.state) {
            case "Running": return "Verbunden" + (s.tailnet.isEmpty() ? "" : " mit " + s.tailnet);
            case "NeedsLogin": return "Anmeldung nötig";
            case "NeedsMachineAuth": return "Dieses Gerät muss in der Tailscale-Verwaltung noch freigegeben werden";
            case "Stopped": return "Bereit, verbindet sich bei Bedarf";
            default: return "Verbindet …";
        }
    }
}
