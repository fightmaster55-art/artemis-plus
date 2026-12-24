package de.max.sessiondeck.power;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.limelight.LimeLog;
import com.limelight.binding.PlatformBinding;
import com.limelight.computers.IdentityManager;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvHTTP;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.max.sessiondeck.files.PcFiles;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Puts the PC to sleep through /power-actions/v1 of Rubylight and Vibepollo: an idle PC hands out a token that is
 * valid once and for 30 s, posting it back suspends the PC. Runs on the streaming HTTPS port with the pairing certificate.
 */
public final class PcSleep {
    static final String PATH = "power-actions/v1";

    /** Ends what runs on the PC. Called on the worker thread, and only once the PC said that it would sleep. */
    public interface Ender { void end(NvHTTP http) throws Exception; }

    /** The PC answered, but no. {@link #getMessage} is German and ready to show. */
    static final class Refused extends IOException { Refused(String s) { super(s); } }

    static final class Answer {
        final boolean known, supported, allowed, available; final String token;
        Answer(String xml) {
            known = !field(xml, "PowerActionVersion").isEmpty();
            supported = field(xml, "SleepSupported").equals("1");
            allowed = field(xml, "SleepAllowed").equals("1");
            available = field(xml, "SleepAvailable").equals("1");
            token = field(xml, "SleepToken");
        }
        private static String field(String xml, String name) {
            Matcher m = Pattern.compile("<" + name + ">([0-9A-Za-z]*)</" + name + ">").matcher(xml);
            return m.find() ? m.group(1) : "";
        }
    }

    private final NvHTTP http;
    long pause = 1_500, patience = 45_000;   // the tests shorten both

    PcSleep(NvHTTP http) { this.http = http; }

    /** In the background, with toasts. {@code ender} is null if nothing should be ended for it. */
    public static void start(Context activity, String uuid, @Nullable ComputerDetails.AddressTuple hint, @Nullable Ender ender) {
        Context c = activity.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String s;
            try { connect(c, uuid, hint).sleep(ender); s = "Der PC geht schlafen"; }
            catch (Exception e) { LimeLog.warning("deck sleep: " + e); s = e instanceof Refused ? e.getMessage() : "Der PC ist nicht erreichbar"; }
            final String text = s;
            main.post(() -> Toast.makeText(c, text, Toast.LENGTH_LONG).show());
        }, "deck-sleep").start();
    }

    private static PcSleep connect(Context c, String uuid, @Nullable ComputerDetails.AddressTuple hint) throws Exception {
        ComputerDetails pc = null;
        for (ComputerDetails d : PcFiles.pairedPcs(c)) if (d.uuid.equalsIgnoreCase(uuid)) pc = d;
        if (pc == null) throw new Refused("Dieser PC ist nicht mehr gekoppelt.");
        Set<ComputerDetails.AddressTuple> addresses = new LinkedHashSet<>();
        for (ComputerDetails.AddressTuple a : new ComputerDetails.AddressTuple[]{hint, pc.localAddress, pc.manualAddress, pc.remoteAddress, pc.ipv6Address}) if (a != null) addresses.add(a);
        String id = new IdentityManager(c).getUniqueId();
        IOException last = new IOException("no address");
        for (ComputerDetails.AddressTuple a : addresses) {
            try {
                PcSleep s = new PcSleep(new NvHTTP(a, 0, id, pc.serverCert, PlatformBinding.getCryptoProvider(c)));
                s.http.getHttpsUrl(false);   // short timeout
                s.ask();                     // the certificate check tells another device under an old address apart
                return s;
            } catch (Refused e) { throw e; }
            catch (IOException e) { last = e; }
        }
        throw last;
    }

    void sleep(@Nullable Ender ender) throws Exception {
        Answer a = ask();
        // before anything is ended for nothing
        if (!a.supported) throw new Refused("Windows bietet auf diesem PC keinen Energiesparmodus an.");
        if (!a.allowed) throw new Refused("Dieses Handy darf den PC nicht schlafen legen. Erlaube es in Rubylight auf dem PC: Geräte → dieses Handy → Eigene Berechtigungen → Sonstiges → Energiesparmodus.");
        if (!a.available && ender != null) {
            try { ender.end(http); }
            catch (Exception e) { LimeLog.warning("deck sleep: " + e); throw new Refused("Was auf dem PC läuft, ließ sich nicht beenden. Er bleibt an."); }
        }
        for (long end = System.nanoTime() + patience * 1_000_000; !a.available; a = ask()) {
            if (System.nanoTime() > end) throw new Refused("Auf dem PC läuft noch ein Stream oder eine App. Er bleibt an.");
            Thread.sleep(pause);
        }
        try (Response r = http.deckCall(PATH + "/sleep", "token", a.token, RequestBody.create(new byte[0])).execute()) {
            if (r.body() != null) r.body().string();   // the PC sleeps once its answer is read
            if (r.code() == 409) throw new Refused("Auf dem PC wurde gerade etwas gestartet. Er bleibt an.");
            if (r.code() != 202) throw new Refused("Der PC lehnt das Schlafen ab (" + r.code() + ").");
        }
    }

    private Answer ask() throws IOException {
        try (Response r = http.deckCall(PATH, null, null, null).execute()) {
            Answer a = new Answer(r.body() == null ? "" : r.body().string());
            if (r.code() == 401) throw new Refused("Der PC kennt dieses Handy nicht mehr. Bitte neu koppeln.");
            if (!a.known) throw new Refused("Der Server auf diesem PC kann ihn nicht schlafen legen. Das geht mit Rubylight und Vibepollo.");
            return a;
        }
    }
}
