package de.max.sessiondeck.power;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvHTTP;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

// Against a fake PC with the answers of Rubylight's rust/core/session/src/power_action.rs
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class PcSleepTest {
    final HeldCertificate pcCert = new HeldCertificate.Builder().commonName("Sunshine Gamestream Host").rsa2048().build();
    final HeldCertificate phoneCert = new HeldCertificate.Builder().commonName("NVIDIA GameStream Client").rsa2048().build();
    final MockWebServer http = new MockWebServer(), https = new MockWebServer();
    boolean supported = true, allowed = true, old;
    int busyFor;        // so many answers until the PC is idle
    int slept, ended;

    @Before public void startPc() throws Exception {
        https.useHttps(new HandshakeCertificates.Builder().heldCertificate(pcCert).addTrustedCertificate(phoneCert.certificate()).build().sslSocketFactory(), false);
        https.requireClientAuth();
        https.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (old) return new MockResponse().setBody("<?xml version=\"1.0\"?><root status_code=\"404\"/>");
                if (r.getPath().equals("/power-actions/v1") && r.getMethod().equals("GET")) {
                    boolean free = supported && allowed && busyFor-- <= 0;
                    return new MockResponse().setBody("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<root status_code=\"200\" status_message=\"\"><PowerActionVersion>1</PowerActionVersion><SleepSupported>" + (supported ? 1 : 0)
                            + "</SleepSupported><SleepAllowed>" + (allowed ? 1 : 0) + "</SleepAllowed><SleepAvailable>" + (free ? 1 : 0) + "</SleepAvailable>" + (free ? "<SleepToken>ab12</SleepToken>" : "<SleepToken/>") + "</root>");
                }
                // exactly one argument and an empty body, else the host answers 400
                if (r.getPath().equals("/power-actions/v1/sleep?token=ab12") && r.getMethod().equals("POST") && r.getBodySize() == 0) { slept++; return new MockResponse().setResponseCode(202).setBody("<root/>"); }
                return new MockResponse().setResponseCode(400);
            }
        });
        https.start();
        http.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) { return new MockResponse().setBody("<root status_code=\"200\"><HttpsPort>" + https.getPort() + "</HttpsPort></root>"); }
        });
        http.start();
    }

    @After public void stopPc() throws IOException { http.shutdown(); https.shutdown(); }

    PcSleep pc() throws Exception {
        PcSleep s = new PcSleep(new NvHTTP(new ComputerDetails.AddressTuple("127.0.0.1", http.getPort()), 0, "x", pcCert.certificate(), new LimelightCryptoProvider() {
            @Override public X509Certificate getClientCertificate() { return phoneCert.certificate(); }
            @Override public PrivateKey getClientPrivateKey() { return phoneCert.keyPair().getPrivate(); }
            @Override public byte[] getPemEncodedClientCertificate() { return phoneCert.certificatePem().getBytes(); }
            @Override public String encodeBase64String(byte[] d) { return java.util.Base64.getEncoder().encodeToString(d); }
        }));
        s.pause = 5; s.patience = 300;
        return s;
    }

    String refused() throws Exception {
        try { pc().sleep(h -> ended++); } catch (PcSleep.Refused e) { return e.getMessage(); }
        fail();
        return null;
    }

    @Test public void idlePcSleepsAndNothingIsEnded() throws Exception {
        pc().sleep(h -> ended++);
        assertEquals(1, slept);
        assertEquals(0, ended);
    }

    @Test public void busyPcSleepsOnceTheAppHasEnded() throws Exception {
        busyFor = 3;
        pc().sleep(h -> ended++);
        assertEquals(1, slept);
        assertEquals(1, ended);
    }

    @Test public void nothingIsEndedForAPcThatWillNotSleep() throws Exception {
        allowed = false;
        assertTrue(refused().contains("Geräte"));
        supported = false;
        assertTrue(refused().contains("Energiesparmodus"));
        old = true;
        assertTrue(refused().contains("Rubylight"));
        assertEquals(0, ended + slept);
    }

    @Test public void givesUpWhileSomethingKeepsRunning() throws Exception {
        busyFor = Integer.MAX_VALUE;
        assertTrue(refused().contains("läuft noch"));
        assertEquals(0, slept);
    }
}
