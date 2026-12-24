package de.max.sessiondeck.pairing;

import androidx.annotation.Nullable;

import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.HostHttpResponseException;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.security.cert.X509Certificate;

/** Pairs with the PC of a {@link PairLink} and saves it. The PC is only added once the pairing has worked. */
final class QrPairing {
    static final class Failed extends Exception { Failed(String m) { super(m); } }

    private QrPairing() { }

    /** Blocks. Returns the PC's name. */
    static String run(PairLink link, ComputerManagerService.ComputerManagerBinder pcs, LimelightCryptoProvider crypto) throws Failed, InterruptedException {
        ComputerDetails.AddressTuple address = new ComputerDetails.AddressTuple(link.host, link.port);
        ComputerDetails found;
        try { found = new NvHTTP(address, 0, pcs.getUniqueId(), null, crypto).getComputerDetails(true); }
        catch (IOException | XmlPullParserException e) { throw unreachable(link); }
        if (!link.id.isEmpty() && !link.id.equalsIgnoreCase(found.uuid)) throw otherPc();

        ComputerDetails saved = pcs.getComputer(found.uuid);
        X509Certificate known = saved == null ? null : saved.serverCert;
        // a code must not replace the pairing with another PC that only claims the same id
        if (known != null && !link.matches(known)) throw new Failed("„" + saved.name + "“ ist schon gekoppelt, hat aber jetzt ein anderes Zertifikat. "
                + "Wenn du Rubylight neu installiert hast: Lösche den PC in der PC-Liste und scanne dann nochmal.");

        X509Certificate cert;
        try { cert = pair(link, new NvHTTP(address, found.httpsPort, pcs.getUniqueId(), known, crypto), known); }
        catch (HostHttpResponseException e) { throw refused(e.getErrorMessage()); }
        catch (IOException | XmlPullParserException e) {
            com.limelight.LimeLog.warning("deck qr: " + android.util.Log.getStackTraceString(e));
            throw new Failed("Die Verbindung ist beim Koppeln abgebrochen. Zeig auf dem PC einen neuen Code an und scanne nochmal.");
        }

        ComputerDetails pc = new ComputerDetails();
        pc.manualAddress = address;
        pc.serverCert = cert;
        if (saved != null) saved.serverCert = cert;   // addComputerBlocking takes the certificate from the saved PC
        if (!pcs.addComputerBlocking(pc)) throw unreachable(link);
        pcs.invalidateStateForComputer(pc.uuid);
        return pc.name;
    }

    /** The pairing itself; returns the PC's certificate. Already paired is fine too. */
    static X509Certificate pair(PairLink link, NvHTTP http, @Nullable X509Certificate known) throws Failed, IOException, XmlPullParserException {
        String info = http.getServerInfo(true);
        PairingManager pm = http.getPairingManager();
        if (known != null && http.getPairState(info) == PairState.PAIRED) return known;
        pm.deckCertCheck = link::matches;
        PairState state = pm.pair(info, link.otp, link.passphrase);
        if (state == PairState.PAIRED) return pm.getPairedCert();
        if (state == PairState.ALREADY_IN_PROGRESS) throw new Failed("Der PC koppelt gerade ein anderes Gerät. Versuch es gleich nochmal.");
        if (pm.getPairedCert() != null && !link.matches(pm.getPairedCert())) throw otherPc();
        throw expired();
    }

    private static Failed unreachable(PairLink link) {
        return new Failed("Der PC antwortet unter " + link.address() + " nicht. Ist das Handy im selben Netzwerk wie der PC? Koppeln geht bei Rubylight nur dort.");
    }

    private static Failed otherPc() { return new Failed("Unter dieser Adresse antwortet ein anderer PC als der im QR-Code. Es wurde nichts gekoppelt."); }

    private static Failed expired() { return new Failed("Der Code ist abgelaufen oder wurde schon benutzt. Er gilt drei Minuten und nur einmal. Zeig auf dem PC einen neuen an."); }

    /** Rubylight's own reasons, see rust/host/stream/src/nvhttp/pairing.rs */
    private static Failed refused(String why) {
        if (why == null) why = "";
        if (why.contains("expired")) return expired();
        if (why.contains("own network")) return new Failed("Rubylight koppelt neue Geräte nur im eigenen Netzwerk. Verbinde das Handy mit dem WLAN des PCs und scanne nochmal.");
        if (why.contains("turned off")) return new Failed("Koppeln ist auf dem PC ausgeschaltet. Öffne in Rubylight „Geräte“ und erlaube es.");
        return new Failed("Der PC hat das Koppeln abgelehnt" + (why.isEmpty() ? "." : ": " + why));
    }
}
