package de.max.sessiondeck.files;

import android.content.Context;

import com.limelight.LimeLog;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.ComputerDatabaseManager;
import com.limelight.computers.IdentityManager;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

/**
 * The transfer folder of one PC, over Rubylight's native API (/api/native/v1, docs/native-api.md there, "Files").
 * It runs on the streaming HTTPS port with the certificate from pairing, so there is no extra login.
 * All calls block; keep them off the UI thread.
 */
public final class PcFiles {
    static final String CAPABILITIES = "api/native/v1/capabilities", FILES = "api/native/v1/files", CONTENT = "api/native/v1/files/content";
    static final int CHUNK = 64 * 1024;
    static final MediaType BINARY = MediaType.get("application/octet-stream");

    public static final class Entry {
        public final String name; public final long size, modified;
        Entry(String name, long size, long modified) { this.name = name; this.size = size; this.modified = modified; }
    }

    public static final class Folder {
        public String path = "";
        public long free, max;
        public boolean mayUpload, mayDownload;
        public final List<Entry> files = new ArrayList<>();
    }

    /** The PC answered, but said no. {@link #getMessage} is German and ready to show. */
    public static final class Refused extends IOException {
        public final String code;
        Refused(String code, String message) { super(message); this.code = code; }
    }

    /** The phone's side of the transfer failed (file gone, storage full), not the network. */
    public static final class Local extends IOException {
        Local(String message, Throwable cause) { super(message, cause); }
    }

    public interface Progress { void at(long done, long total); }

    /** Cancels the running call from another thread. */
    public static final class Stop {
        private Call call;
        private boolean stopped;
        synchronized void running(Call c) { call = c; if (stopped && c != null) c.cancel(); }
        public synchronized void stop() { stopped = true; if (call != null) call.cancel(); }
        public synchronized boolean isStopped() { return stopped; }
    }

    // where each PC answered last, so that a batch does not wait for dead addresses again and again
    private static final Map<String, ComputerDetails.AddressTuple> reached = new ConcurrentHashMap<>();

    private final NvHTTP http;

    PcFiles(NvHTTP http) { this.http = http; }

    /** Paired PCs, for the PC choice. */
    public static List<ComputerDetails> pairedPcs(Context ctx) {
        ComputerDatabaseManager db = new ComputerDatabaseManager(ctx);
        try {
            List<ComputerDetails> l = new ArrayList<>();
            for (ComputerDetails d : db.getAllComputers()) if (d.serverCert != null) l.add(d);
            return l;
        } finally { db.close(); }
    }

    /**
     * Finds the PC under one of its known addresses, {@code hint} (the address in use right now, may be null) first.
     * Another device under an old address fails the certificate check and the next address is tried.
     */
    public static PcFiles connect(Context ctx, String uuid, ComputerDetails.AddressTuple hint, Folder out) throws IOException {
        ComputerDetails pc = null;
        for (ComputerDetails d : pairedPcs(ctx)) if (d.uuid.equalsIgnoreCase(uuid)) pc = d;
        if (pc == null) throw new Refused("not_paired", "Dieser PC ist nicht mehr gekoppelt.");
        Set<ComputerDetails.AddressTuple> addresses = new LinkedHashSet<>();
        for (ComputerDetails.AddressTuple a : new ComputerDetails.AddressTuple[]{reached.get(pc.uuid), hint, pc.localAddress, pc.manualAddress, pc.remoteAddress, pc.ipv6Address}) if (a != null) addresses.add(a);
        String id = new IdentityManager(ctx).getUniqueId();
        for (ComputerDetails.AddressTuple a : addresses) {
            try {
                PcFiles f = new PcFiles(new NvHTTP(a, 0, id, pc.serverCert, PlatformBinding.getCryptoProvider(ctx)));
                f.http.getHttpsUrl(false);   // short timeout: an address of another network must not hold up the rest
                f.open(out);
                reached.put(pc.uuid, a);
                return f;
            } catch (Refused e) {
                throw e;                     // the right PC, a clear answer
            } catch (IOException e) {
                LimeLog.warning("deck files: " + a + ": " + e);
            }
        }
        throw new IOException(pc.name + " ist nicht erreichbar.");
    }

    /** What this phone may do there, and the files in the folder. */
    void open(Folder out) throws IOException {
        JSONObject caps;
        try { caps = json(CAPABILITIES); }
        catch (Refused e) {
            if (e.code.equals("http_404")) throw unsupported();
            throw e;
        }
        JSONArray features = caps.optJSONArray("features");
        JSONObject perms = caps.optJSONObject("permissions");
        if (features == null || perms == null) throw unsupported();
        boolean on = false;
        for (int i = 0; i < features.length(); i++) if (features.optString(i).startsWith("files.")) on = true;
        if (!on) throw new Refused("file_transfer_disabled", text("file_transfer_disabled", 403, ""));
        out.mayUpload = perms.optBoolean("file_upload");
        out.mayDownload = perms.optBoolean("file_download");
        if (!out.mayUpload && !out.mayDownload) throw new Refused("forbidden", text("forbidden", 403, ""));
        list(out);
    }

    void list(Folder out) throws IOException {
        JSONObject o = json(FILES);
        out.path = o.optString("folder");
        out.free = o.optLong("free_bytes");
        out.max = o.optLong("max_file_bytes", Long.MAX_VALUE);
        out.files.clear();
        JSONArray files = o.optJSONArray("files");
        for (int i = 0; files != null && i < files.length(); i++) {
            JSONObject f = files.optJSONObject(i);
            if (f != null) out.files.add(new Entry(f.optString("name"), f.optLong("size"), f.optLong("modified_unix_ms")));
        }
        Collections.sort(out.files, (a, b) -> Long.compare(b.modified, a.modified));   // newest first
    }

    /** Sends exactly {@code length} bytes. Returns the name the file got: a taken name is numbered by the PC. */
    public String upload(String name, InputStream in, long length, Progress progress, Stop stop) throws IOException {
        RequestBody body = new RequestBody() {
            @Override public MediaType contentType() { return BINARY; }
            @Override public long contentLength() { return length; }
            @Override public boolean isOneShot() { return true; }
            @Override public void writeTo(BufferedSink sink) throws IOException {
                byte[] buf = new byte[CHUNK];
                long done = 0;
                progress.at(0, length);
                while (done < length) {
                    int n = read(in, buf, (int) Math.min(buf.length, length - done));
                    if (n < 0) throw new Local("Die Datei ist kürzer als angegeben.", null);
                    done += n;
                    // checked before the last bytes leave, else the PC would keep a cut-off file
                    if (done == length && read(in, new byte[1], 1) >= 0) throw new Local("Die Datei hat sich während des Sendens geändert.", null);
                    sink.write(buf, 0, n);
                    progress.at(done, length);
                }
            }
        };
        try (Response r = call(FILES, name, body, stop)) {
            JSONObject o = parse(r);
            if (o.optLong("size", -1) != length) throw new IOException("Der PC hat nicht alles bekommen.");
            return o.optString("name", name);
        } finally { stop.running(null); }
    }

    /** Fetches a file completely, or throws; the caller drops what {@code out} got then. */
    public void download(String name, OutputStream out, Progress progress, Stop stop) throws IOException {
        try (Response r = call(CONTENT, name, null, stop)) {
            if (r.code() != 200 || r.body() == null) throw refusal(r);
            long length = r.body().contentLength(), done = 0;
            if (length < 0) throw new IOException("Der PC nennt keine Dateigröße.");
            InputStream in = r.body().byteStream();
            byte[] buf = new byte[CHUNK];
            progress.at(0, length);
            int n;
            while ((n = in.read(buf)) >= 0) {
                try { out.write(buf, 0, n); }
                catch (IOException e) { throw new Local("Speichern auf dem Handy ging nicht. Ist der Speicher voll?", e); }
                done += n;
                progress.at(done, length);
            }
            if (done != length) throw new IOException("Die Verbindung ist abgebrochen.");
        } finally { stop.running(null); }
    }

    static int read(InputStream in, byte[] buf, int max) throws Local {
        try { return in.read(buf, 0, max); }
        catch (IOException e) { throw new Local("Die Datei lässt sich nicht lesen.", e); }
    }

    private Response call(String path, String name, RequestBody body, Stop stop) throws IOException {
        Call c = http.deckCall(path, name, body);
        if (stop != null) stop.running(c);
        return c.execute();
    }

    private JSONObject json(String path) throws IOException {
        try (Response r = call(path, null, null, null)) { return parse(r); }
    }

    private static JSONObject parse(Response r) throws IOException {
        if (!r.isSuccessful()) throw refusal(r);
        ResponseBody b = r.body();
        // Sunshine answers unknown paths with 200 and an XML page
        try { return new JSONObject(b == null ? "" : b.string()); } catch (JSONException e) { throw unsupported(); }
    }

    private static Refused refusal(Response r) {
        String code = "http_" + r.code(), message = "";
        try {
            JSONObject e = r.body() == null ? null : new JSONObject(r.body().string()).optJSONObject("error");
            if (e != null) { code = e.optString("code", code); message = e.optString("message"); }
        } catch (Exception ignored) { }   // no JSON body: the status has to do
        return new Refused(code, text(code, r.code(), message));
    }

    private static Refused unsupported() {
        return new Refused("unsupported", "Der Server auf diesem PC kann keine Dateien übertragen. Das geht mit Rubylight ab Version 3.");
    }

    /** German text for the host's error codes; anything else shows the host's own English message. */
    static String text(String code, int status, String message) {
        switch (code) {
            case "file_transfer_disabled":
                return "Dateiübertragung ist auf dem PC aus.\n\nIn der Rubylight-Konsole auf dem PC:\n1. Einstellungen: „Dateiübertragung“ einschalten.\n2. Geräte → dieses Handy: „Dateien hochladen“ und „Dateien herunterladen“ erlauben.";
            case "forbidden":
            case "permission_required":
                return "Dieses Handy darf hier keine Dateien übertragen.\n\nIn der Rubylight-Konsole auf dem PC unter Geräte → dieses Handy „Dateien hochladen“ und „Dateien herunterladen“ erlauben.";
            case "not_paired": return "Der PC kennt dieses Handy nicht mehr. Bitte neu koppeln.";
            case "no_console_user": return "Auf dem PC ist niemand bei Windows angemeldet.";
            case "insufficient_storage": return "Auf dem PC ist nicht genug Platz.";
            case "too_large": return "Die Datei ist größer, als der PC erlaubt.";
            case "transfer_busy": return "Der PC überträgt gerade schon eine Datei, oder sie ist dort in einem Programm offen.";
            case "not_found": return "Die Datei gibt es auf dem PC nicht mehr.";
            case "invalid_name": return "Der PC nimmt diesen Dateinamen nicht an.";
            case "incomplete_upload": return "Die Übertragung ist abgebrochen.";
            default: return message.isEmpty() ? "Der PC meldet einen Fehler (" + status + ")." : message;
        }
    }
}
