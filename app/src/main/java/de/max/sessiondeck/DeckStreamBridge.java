package de.max.sessiondeck;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.IBinder;

import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import android.webkit.WebView;

import com.limelight.LimeLog;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.utils.ServerHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bridge between the Deck page and Artemis' native PC handling (contract: session-deck/tasks/plan.md).
 * The page sends {reqId, method, args} with DeckStream.postMessage(); answers and pushes come back via
 * DeckStream.onmessage as {type: "result" | "hosts" | "pair", ...}.
 * Only the Deck origin gets the DeckStream object at all (also not iframes from other origins).
 */
public final class DeckStreamBridge implements ComputerManagerListener {
    static final String OBJECT = "DeckStream";

    final Activity act;
    final Map<String, ComputerDetails> hosts = new ConcurrentHashMap<>();   // by uuid, filled by the polling service
    final Map<String, java.util.List<NvApp>> apps = new ConcurrentHashMap<>(); // by PC uuid, from the last apps.list
    final ExecutorService io = Executors.newCachedThreadPool();               // add and pair block on the network
    volatile ComputerManagerService.ComputerManagerBinder binder;
    volatile JavaScriptReplyProxy page;                                      // main frame of the Deck page, for pushes
    boolean resumed, wanted, polling;                                        // UI thread only

    final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            final ComputerManagerService.ComputerManagerBinder mb = (ComputerManagerService.ComputerManagerBinder) b;
            // waitForReady blocks until mDNS discovery is bound; Artemis does the same off the UI thread
            io.execute(() -> { mb.waitForReady(); act.runOnUiThread(() -> { binder = mb; updatePolling(); }); });
        }
        @Override public void onServiceDisconnected(ComponentName n) { binder = null; polling = false; }
    };

    DeckStreamBridge(Activity act) { this.act = act; }

    /** Returns false when this WebView cannot restrict the bridge to the Deck origin; then the bridge stays off. */
    boolean attach(WebView web, String origin) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false;
        WebViewCompat.addWebMessageListener(web, OBJECT, Collections.singleton(origin), (view, msg, src, isMainFrame, reply) -> {
            if (!isMainFrame) return;   // subframes on our own origin have no business here either
            page = reply;
            onMessage(msg.getData(), reply);
        });
        act.bindService(new Intent(act, ComputerManagerService.class), conn, Context.BIND_AUTO_CREATE);
        return true;
    }

    void resume() { resumed = true; updatePolling(); }
    void pause() { resumed = false; updatePolling(); }

    void destroy() {
        resumed = false;
        updatePolling();
        try { act.unbindService(conn); } catch (IllegalArgumentException e) { /* never bound */ }
        io.shutdownNow();
    }

    // Polling (and mDNS) only while the Deck is in front and the page has asked for hosts.
    void updatePolling() {
        boolean on = resumed && wanted && binder != null;
        if (on == polling) return;
        polling = on;
        if (on) binder.startPolling(this);
        else if (binder != null) binder.stopPolling();
    }

    @Override
    public void notifyComputerUpdated(ComputerDetails d) {
        if (d.uuid == null) return;   // a manually added PC before its first successful poll
        hosts.put(d.uuid, d);
        act.runOnUiThread(() -> push("hosts", hostsJson()));
    }

    // ---- requests ----

    static final class BadArgs extends Exception { BadArgs(String m) { super(m); } }

    static final class Request {
        final String reqId, method; final JSONObject args;
        Request(String reqId, String method, JSONObject args) { this.reqId = reqId; this.method = method; this.args = args; }
    }

    /** Boundary check of a page message. Throws BadArgs with a reqId-less message when the envelope is broken. */
    static Request parse(String raw) throws BadArgs {
        if (raw == null || raw.length() > 16384) throw new BadArgs("message missing or too long");
        try {
            JSONObject o = new JSONObject(raw);
            String reqId = o.optString("reqId", ""), method = o.optString("method", "");
            if (!reqId.matches("[\\w-]{1,64}")) throw new BadArgs("reqId must be 1-64 word characters");
            if (method.isEmpty()) throw new BadArgs("method missing");
            JSONObject args = o.optJSONObject("args");
            return new Request(reqId, method, args == null ? new JSONObject() : args);
        } catch (JSONException e) {
            throw new BadArgs("not JSON");
        }
    }

    /** Same input forms as Artemis' "Add PC": host, host:port, [v6], [v6]:port, bare v6. Default port 47989. */
    static ComputerDetails.AddressTuple parseAddress(String raw) throws BadArgs {
        if (raw == null) throw new BadArgs("address missing");
        raw = raw.trim();
        if (raw.isEmpty() || raw.length() > 255 || !raw.matches("[\\w.:\\[\\]%-]+")) throw new BadArgs("address invalid");
        Uri u = Uri.parse("art://" + raw);
        if (u.getHost() == null || u.getHost().isEmpty()) u = Uri.parse("art://[" + raw + "]");
        if (u.getHost() == null || u.getHost().isEmpty()) throw new BadArgs("address invalid");
        int port = u.getPort();
        if (port == -1) port = NvHTTP.DEFAULT_HTTP_PORT;
        if (port < 1 || port > 65535) throw new BadArgs("port invalid");
        return new ComputerDetails.AddressTuple(u.getHost(), port);
    }

    static String uuidArg(JSONObject args) throws BadArgs {
        String uuid = args.optString("uuid", "");
        if (!uuid.matches("[0-9A-Fa-f-]{8,64}")) throw new BadArgs("uuid invalid");
        return uuid;
    }

    static String modeArg(JSONObject args) throws BadArgs {
        String m = args.optString("mode", "FULL");
        if (!m.equals("FULL") && !m.equals("SPLIT") && !m.equals("SPLIT_TB")) throw new BadArgs("mode must be FULL, SPLIT or SPLIT_TB");
        return m;
    }

    void onMessage(String raw, JavaScriptReplyProxy reply) {
        Request r;
        try { r = parse(raw); }
        catch (BadArgs e) { send(reply, error(null, "BAD_ARGS", e.getMessage())); return; }
        try {
            switch (r.method) {
                case "hosts.list":
                    wanted = true;
                    updatePolling();
                    send(reply, ok(r.reqId, hostsJson()));
                    break;
                case "hosts.add":   addHost(r, reply, parseAddress(r.args.optString("address", null))); break;
                case "hosts.pair":  pair(r, reply, uuidArg(r.args)); break;
                case "apps.list":   listApps(r, reply, uuidArg(r.args)); break;
                case "menu.get":
                    // builtin: the factory defaults, for "Auf Standard zurück"
                    send(reply, ok(r.reqId, (r.args.optBoolean("builtin") ? DeckMenuConfig.defaults()
                            : DeckMenuConfig.load(act, DeckMenuConfig.keyArg(r.args))).toJson()));
                    break;
                case "menu.set": {
                    String key = DeckMenuConfig.keyArg(r.args);
                    DeckMenuConfig c = DeckMenuConfig.parse(r.args.optJSONObject("config"));
                    DeckMenuConfig.save(act, key, c);
                    send(reply, ok(r.reqId, c.toJson()));
                    break;
                }
                case "apps.quit":   quit(r, reply, uuidArg(r.args)); break;
                case "settings.open":
                    act.startActivity(new Intent(act, com.limelight.preferences.StreamSettings.class));
                    send(reply, ok(r.reqId, new JSONObject()));
                    break;
                case "stream.start": start(r, reply, uuidArg(r.args), r.args.optInt("appId", -1), modeArg(r.args)); break;
                default:            send(reply, error(r.reqId, "BAD_ARGS", "unknown method " + r.method));
            }
        } catch (BadArgs e) {
            send(reply, error(r.reqId, "BAD_ARGS", e.getMessage()));
        }
    }

    void addHost(Request r, JavaScriptReplyProxy reply, ComputerDetails.AddressTuple addr) {
        final ComputerManagerService.ComputerManagerBinder b = binder;
        if (b == null) { send(reply, error(r.reqId, "INTERNAL", "PC service not ready yet")); return; }
        io.execute(() -> {
            ComputerDetails d = new ComputerDetails();
            d.manualAddress = addr;
            String res;
            try {
                // blocks until the PC answered or not; fills in uuid and name on success
                res = b.addComputerBlocking(d) && d.uuid != null
                        ? ok(r.reqId, hostJson(d)) : error(r.reqId, "HOST_OFFLINE", "no Apollo/Sunshine answered at " + addr);
            } catch (InterruptedException e) {
                res = error(r.reqId, "INTERNAL", "interrupted");
            }
            final String out = res;
            if (d.uuid != null && d.state == ComputerDetails.State.ONLINE) hosts.put(d.uuid, d);
            act.runOnUiThread(() -> { send(reply, out); push("hosts", hostsJson()); });
        });
    }

    void pair(Request r, JavaScriptReplyProxy reply, String uuid) {
        final ComputerManagerService.ComputerManagerBinder b = binder;
        if (b == null) { send(reply, error(r.reqId, "INTERNAL", "PC service not ready yet")); return; }
        final ComputerDetails d = b.getComputer(uuid);
        if (d == null) { send(reply, error(r.reqId, "UNKNOWN_HOST", "no PC with this uuid")); return; }
        if (d.state != ComputerDetails.State.ONLINE || d.activeAddress == null) { send(reply, error(r.reqId, "HOST_OFFLINE", d.name + " is offline")); return; }
        final String pin = PairingManager.generatePinString();
        try { send(reply, ok(r.reqId, new JSONObject().put("pin", pin))); } catch (JSONException e) { throw new AssertionError(e); }

        // like PcView.doPair: no polling while pairing, the result comes as a "pair" push
        final boolean wasPolling = polling;
        if (wasPolling) { b.stopPolling(); polling = false; }
        io.execute(() -> {
            String state, message = null;
            try {
                b.waitForPollingStopped();
                NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, b.getUniqueId(),
                        d.serverCert, PlatformBinding.getCryptoProvider(act));
                PairState ps = http.getPairState() == PairState.PAIRED ? PairState.PAIRED
                        : http.getPairingManager().pair(http.getServerInfo(true), pin, null);
                if (ps == PairState.PAIRED) {
                    ComputerDetails live = b.getComputer(uuid);
                    if (live != null && http.getPairingManager().getPairedCert() != null) live.serverCert = http.getPairingManager().getPairedCert();
                    b.invalidateStateForComputer(uuid);
                } else if (ps == PairState.FAILED && d.runningGameId != 0) {
                    message = "a game is running on the PC";
                }
                state = ps.name();
            } catch (Exception e) {
                LimeLog.warning("deck pair: " + e);
                state = "FAILED";
                message = String.valueOf(e.getMessage());
            }
            final String st = state, msg = message;
            act.runOnUiThread(() -> {
                try { push("pair", new JSONObject().put("uuid", uuid).put("state", st).put("message", msg == null ? JSONObject.NULL : msg)); }
                catch (JSONException e) { throw new AssertionError(e); }
                updatePolling();
            });
        });
    }

    /** Paired and online PC, else null after sending the error. */
    ComputerDetails ready(Request r, JavaScriptReplyProxy reply, String uuid) {
        final ComputerManagerService.ComputerManagerBinder b = binder;
        if (b == null) { send(reply, error(r.reqId, "INTERNAL", "PC service not ready yet")); return null; }
        ComputerDetails d = b.getComputer(uuid);
        if (d == null) { send(reply, error(r.reqId, "UNKNOWN_HOST", "no PC with this uuid")); return null; }
        if (d.state != ComputerDetails.State.ONLINE || d.activeAddress == null) { send(reply, error(r.reqId, "HOST_OFFLINE", d.name + " is offline")); return null; }
        if (d.pairState != PairState.PAIRED) { send(reply, error(r.reqId, "NOT_PAIRED", d.name + " is not paired")); return null; }
        return d;
    }

    void listApps(Request r, JavaScriptReplyProxy reply, String uuid) {
        final ComputerDetails d = ready(r, reply, uuid);
        if (d == null) return;
        final ComputerManagerService.ComputerManagerBinder b = binder;
        io.execute(() -> {
            String out;
            try {
                NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, b.getUniqueId(),
                        d.serverCert, PlatformBinding.getCryptoProvider(act));
                java.util.List<NvApp> list = http.getAppList();
                apps.put(uuid, list);
                JSONArray a = new JSONArray();
                for (NvApp app : list) {
                    a.put(new JSONObject().put("id", app.getAppId()).put("name", app.getAppName())
                            .put("isHdrSupported", app.isHdrSupported()).put("isRunning", app.getAppId() == d.runningGameId));
                }
                out = ok(r.reqId, a);
            } catch (Exception e) {
                LimeLog.warning("deck apps: " + e);
                out = error(r.reqId, "INTERNAL", String.valueOf(e.getMessage()));
            }
            final String res = out;
            act.runOnUiThread(() -> send(reply, res));
        });
    }

    // ends the running app on the PC, like "Quit" in Artemis' app list
    void quit(Request r, JavaScriptReplyProxy reply, String uuid) {
        final ComputerDetails d = ready(r, reply, uuid);
        if (d == null) return;
        final ComputerManagerService.ComputerManagerBinder b = binder;
        io.execute(() -> {
            String out;
            try {
                NvHTTP http = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(d), d.httpsPort, b.getUniqueId(),
                        d.serverCert, PlatformBinding.getCryptoProvider(act));
                out = http.quitApp() ? ok(r.reqId, new JSONObject()) : error(r.reqId, "INTERNAL", "the PC refused to quit the app");
                b.invalidateStateForComputer(uuid);
            } catch (Exception e) {
                LimeLog.warning("deck quit: " + e);
                out = error(r.reqId, "INTERNAL", String.valueOf(e.getMessage()));
            }
            final String res = out;
            act.runOnUiThread(() -> send(reply, res));
        });
    }

    void start(Request r, JavaScriptReplyProxy reply, String uuid, int appId, String mode) {
        final ComputerDetails d = ready(r, reply, uuid);
        if (d == null) return;
        NvApp app = null;
        java.util.List<NvApp> list = apps.get(uuid);
        if (list != null) for (NvApp a : list) if (a.getAppId() == appId) app = a;
        if (app == null) { send(reply, error(r.reqId, "BAD_ARGS", "unknown appId, call apps.list first")); return; }
        // same choice as a tap in Artemis' app list: virtual display when set and the PC can do it
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(act);
        boolean vDisplay = prefs.useVirtualDisplay && d.vDisplaySupported && d.vDisplayDriverReady;
        final Intent i = ServerHelper.createStartIntent(act, app, d, binder, vDisplay);
        if (mode.equals("FULL")) { act.startActivity(i); send(reply, ok(r.reqId, new JSONObject())); return; }
        // the stream opens next to the Deck; Game has its own task, so it can share the screen with it
        i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (mode.equals("SPLIT")) { act.startActivity(i); send(reply, ok(r.reqId, new JSONObject())); return; }
        // SPLIT_TB: One UI splits top/bottom when the screen is portrait, and no API picks the direction,
        // so the Deck turns portrait first; MainActivity frees the orientation again when the split ends
        act.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> act.startActivity(i), 600);
        send(reply, ok(r.reqId, new JSONObject()));
    }

    // ---- JSON ----

    static JSONObject hostJson(ComputerDetails d) {
        try {
            boolean online = d.state == ComputerDetails.State.ONLINE;
            return new JSONObject()
                    .put("uuid", d.uuid)
                    .put("name", d.name == null ? "" : d.name)
                    .put("state", d.state == null ? "UNKNOWN" : d.state.name())
                    .put("isPaired", d.pairState == PairState.PAIRED)
                    .put("address", d.activeAddress != null ? d.activeAddress.address : d.manualAddress != null ? d.manualAddress.address : JSONObject.NULL)
                    // only Apollo reports virtual display support
                    .put("server", !online ? "UNKNOWN" : d.vDisplaySupported ? "APOLLO" : d.nvidiaServer ? "UNKNOWN" : "SUNSHINE");
        } catch (JSONException e) { throw new AssertionError(e); }
    }

    JSONArray hostsJson() {
        JSONArray a = new JSONArray();
        for (ComputerDetails d : hosts.values()) a.put(hostJson(d));
        return a;
    }

    static String ok(String reqId, Object data) {
        try { return new JSONObject().put("type", "result").put("reqId", reqId).put("ok", true).put("data", data).toString(); }
        catch (JSONException e) { throw new AssertionError(e); }
    }

    static String error(String reqId, String code, String message) {
        try {
            return new JSONObject().put("type", "result").put("reqId", reqId == null ? JSONObject.NULL : reqId).put("ok", false)
                    .put("error", new JSONObject().put("code", code).put("message", message)).toString();
        } catch (JSONException e) { throw new AssertionError(e); }
    }

    void push(String type, Object data) {
        JavaScriptReplyProxy p = page;
        if (p == null) return;
        try { send(p, new JSONObject().put("type", type).put("data", data).toString()); }
        catch (JSONException e) { throw new AssertionError(e); }
    }

    // UI thread only; a reply proxy of a page that navigated away just drops the message
    static void send(JavaScriptReplyProxy p, String json) {
        try { p.postMessage(json); } catch (IllegalStateException e) { /* page gone */ }
    }
}
