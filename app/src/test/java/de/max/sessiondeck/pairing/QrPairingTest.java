package de.max.sessiondeck.pairing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.limelight.computers.ComputerManagerService;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.preferences.AddComputerManually;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import de.max.sessiondeck.ui.Render;
import okhttp3.HttpUrl;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;

// Against a fake PC with the host's half of the handshake and the answers of Rubylight's rust/host/stream/src/nvhttp/pairing.rs
@Config(sdk = {33}, qualifiers = "w420dp-h900dp-xhdpi", shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class QrPairingTest {
    static final String ID = "0123ABCD-0000-0000-0000-000000000001";
    final HeldCertificate pcCert = cert("Sunshine Gamestream Host"), phoneCert = cert("NVIDIA GameStream Client"), otherCert = cert("Someone else");
    final MockWebServer http = new MockWebServer(), https = new MockWebServer();
    final List<String> steps = new ArrayList<>();
    final byte[] secret = new byte[16], challenge = new byte[16];
    byte[] key, clientHash;
    X509Certificate client;
    boolean paired, spent;
    ComputerManagerService.ComputerManagerBinder pcs;

    static HeldCertificate cert(String name) { return new HeldCertificate.Builder().commonName(name).rsa2048().build(); }

    static byte[] sha(byte[]... parts) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        for (byte[] p : parts) d.update(p);
        return d.digest();
    }

    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }

    static byte[] unhex(String s) { byte[] b = new byte[s.length() / 2]; for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16); return b; }

    byte[] aes(int mode, byte[] in) throws Exception {
        Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"));
        return c.doFinal(in);
    }

    static MockResponse root(int code, String message, String body) {
        return new MockResponse().setBody("<?xml version=\"1.0\" encoding=\"utf-8\"?><root status_code=\"" + code + "\" status_message=\"" + message + "\">" + body + "</root>");
    }

    static MockResponse ok(String body) { return root(200, "", "<paired>1</paired>" + body); }

    MockResponse answer(HttpUrl u) throws Exception {
        if (u.encodedPath().equals("/serverinfo")) return root(200, "", "<hostname>Gaming-PC</hostname><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion><uniqueid>" + ID
                + "</uniqueid><HttpsPort>" + https.getPort() + "</HttpsPort><ExternalPort>" + http.getPort() + "</ExternalPort><PairStatus>" + (u.isHttps() && paired ? 1 : 0)
                + "</PairStatus><currentgame>0</currentgame><state>SUNSHINE_SERVER_FREE</state>");
        String[] q = {"phrase", "clientchallenge", "serverchallengeresp", "clientpairingsecret"};
        for (String k : q) if (u.queryParameter(k) != null) steps.add(k.equals("phrase") ? u.queryParameter(k) : k);
        if (u.encodedPath().equals("/unpair")) { steps.add("unpair"); return ok(""); }
        if ("getservercert".equals(u.queryParameter("phrase"))) {
            if (spent) return root(400, "no one-time pairing code is live: it was used or has expired; show a new one on the PC", "<paired>0</paired>");
            String salt = u.queryParameter("salt");
            boolean right = hex(sha(("4821" + salt + "a&b=c d").getBytes())).equalsIgnoreCase(u.queryParameter("otpauth"));
            key = Arrays.copyOf(sha(unhex(salt), (right ? "4821" : "0000").getBytes()), 16);
            client = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(unhex(u.queryParameter("clientcert"))));
            spent = true;
            return ok("<plaincert>" + hex(pcCert.certificatePem().getBytes()) + "</plaincert>");
        }
        if (u.queryParameter("clientchallenge") != null) {
            byte[] hash = sha(aes(Cipher.DECRYPT_MODE, unhex(u.queryParameter("clientchallenge"))), pcCert.certificate().getSignature(), secret);
            byte[] both = Arrays.copyOf(hash, 48);
            System.arraycopy(challenge, 0, both, 32, 16);
            return ok("<challengeresponse>" + hex(aes(Cipher.ENCRYPT_MODE, both)) + "</challengeresponse>");
        }
        if (u.queryParameter("serverchallengeresp") != null) {
            clientHash = aes(Cipher.DECRYPT_MODE, unhex(u.queryParameter("serverchallengeresp")));
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initSign(pcCert.keyPair().getPrivate());
            s.update(secret);
            return ok("<pairingsecret>" + hex(secret) + hex(s.sign()) + "</pairingsecret>");
        }
        if (u.queryParameter("clientpairingsecret") != null) {
            byte[] all = unhex(u.queryParameter("clientpairingsecret")), theirs = Arrays.copyOf(all, 16);
            Signature s = Signature.getInstance("SHA256withRSA");
            s.initVerify(client.getPublicKey());
            s.update(theirs);
            paired = s.verify(Arrays.copyOfRange(all, 16, all.length)) && Arrays.equals(clientHash, sha(challenge, client.getSignature(), theirs));
        }
        return root(200, "", "<paired>" + (paired ? 1 : 0) + "</paired>");
    }

    @Before public void startPc() throws Exception {
        Arrays.fill(secret, (byte) 7);
        Arrays.fill(challenge, (byte) 9);
        Dispatcher d = new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try { return answer(r.getRequestUrl()); } catch (Exception e) { return new MockResponse().setResponseCode(500).setBody(e.toString()); }
            }
        };
        https.useHttps(new HandshakeCertificates.Builder().heldCertificate(pcCert).addTrustedCertificate(phoneCert.certificate()).build().sslSocketFactory(), false);
        https.requestClientAuth();
        https.setProtocols(java.util.Collections.singletonList(okhttp3.Protocol.HTTP_1_1));   // as the PC does
        https.setDispatcher(d);
        https.start();
        http.setDispatcher(d);
        http.start();
        pcs = mock(ComputerManagerService.ComputerManagerBinder.class);
        when(pcs.getUniqueId()).thenReturn("0123456789ABCDEF");
        when(pcs.addComputerBlocking(any())).thenAnswer(i -> { ComputerDetails c = i.getArgument(0); c.uuid = ID; c.name = "Gaming-PC"; return true; });
    }

    @After public void stopPc() throws IOException { http.shutdown(); https.shutdown(); }

    String link(HeldCertificate named, String id) throws Exception {
        return "rubylight://pair?v=1&host=127.0.0.1&port=" + http.getPort() + "&otp=4821&pass=a%26b%3Dc%20d&id=" + id + "&fp="
                + hex(sha(named.certificate().getEncoded())) + "&name=Gaming-PC";
    }

    String run(String link) throws Exception {
        return QrPairing.run(PairLink.parse(link), pcs, new LimelightCryptoProvider() {
            @Override public X509Certificate getClientCertificate() { return phoneCert.certificate(); }
            @Override public PrivateKey getClientPrivateKey() { return phoneCert.keyPair().getPrivate(); }
            @Override public byte[] getPemEncodedClientCertificate() { return phoneCert.certificatePem().getBytes(); }
            @Override public String encodeBase64String(byte[] d) { return java.util.Base64.getEncoder().encodeToString(d); }
        });
    }

    String refused(String link) throws Exception {
        try { run(link); } catch (QrPairing.Failed e) { verify(pcs, never()).addComputerBlocking(any()); return e.getMessage(); }
        fail();
        return null;
    }

    @Test public void pairsAndAddsThePc() throws Exception {
        assertEquals("Gaming-PC", run(link(pcCert, ID)));
        assertTrue(paired);
        assertEquals(Arrays.asList("getservercert", "clientchallenge", "serverchallengeresp", "clientpairingsecret", "pairchallenge"), steps);
        ArgumentCaptor<ComputerDetails> added = ArgumentCaptor.forClass(ComputerDetails.class);
        verify(pcs).addComputerBlocking(added.capture());
        assertArrayEquals(pcCert.certificate().getEncoded(), added.getValue().serverCert.getEncoded());
        assertEquals("127.0.0.1:" + http.getPort(), added.getValue().manualAddress.toString());
    }

    @Test public void aPcInTheListGetsItsCertificate() throws Exception {
        ComputerDetails saved = new ComputerDetails();
        when(pcs.getComputer(ID)).thenReturn(saved);
        run(link(pcCert, ID));
        assertArrayEquals(pcCert.certificate().getEncoded(), saved.serverCert.getEncoded());
    }

    @Test public void alreadyPairedNeedsNoNewCode() throws Exception {
        ComputerDetails saved = new ComputerDetails();
        saved.serverCert = pcCert.certificate();
        when(pcs.getComputer(ID)).thenReturn(saved);
        paired = spent = true;
        assertEquals("Gaming-PC", run(link(pcCert, ID)));
        assertTrue(steps.isEmpty());
    }

    @Test public void usedCodeSaysSo() throws Exception {
        spent = true;
        assertTrue(refused(link(pcCert, ID)).contains("abgelaufen"));
    }

    @Test public void wrongPinSaysSo() throws Exception { assertTrue(refused(link(pcCert, ID).replace("otp=4821", "otp=1111")).contains("abgelaufen")); }

    @Test public void anotherCertificateStopsBeforeTheHandshake() throws Exception {
        assertTrue(refused(link(otherCert, ID)).contains("anderer PC"));
        assertEquals(Arrays.asList("getservercert", "unpair"), steps);
    }

    @Test public void anotherIdSendsNothing() throws Exception {
        assertTrue(refused(link(pcCert, "FFFF")).contains("anderer PC"));
        assertTrue(steps.isEmpty());
    }

    @Test public void aSavedPairingIsNotReplaced() throws Exception {
        ComputerDetails saved = new ComputerDetails();
        saved.name = "Gaming-PC";
        saved.serverCert = otherCert.certificate();
        when(pcs.getComputer(ID)).thenReturn(saved);
        assertTrue(refused(link(pcCert, ID)).contains("anderes Zertifikat"));
        assertEquals(otherCert.certificate(), saved.serverCert);
        assertTrue(steps.isEmpty());
    }

    @Test public void unreachablePcSaysSo() throws Exception {
        String l = link(pcCert, ID);
        http.shutdown();
        assertTrue(refused(l).contains("antwortet"));
    }

    // --- screens ---

    static String texts(View v) {
        if (v instanceof TextView) return ((TextView) v).getText() + "\n";
        StringBuilder s = new StringBuilder();
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) s.append(texts(((ViewGroup) v).getChildAt(i)));
        return s.toString();
    }

    QrPairActivity open(Intent i) { return Robolectric.buildActivity(QrPairActivity.class, i).setup().get(); }

    @Test public void aLinkFromOutsideOnlyAsks() throws Exception {
        QrPairActivity a = open(new Intent(Intent.ACTION_VIEW, Uri.parse(link(pcCert, ID))));
        View page = a.findViewById(android.R.id.content);
        assertTrue(texts(page).contains("Mit diesem PC koppeln?"));
        Render.to(page, "qr-frage");
        a.read(link(pcCert, ID));   // no camera runs here, so nothing may pair
        assertTrue(texts(page).contains("Mit diesem PC koppeln?"));
        assertEquals(0, http.getRequestCount());
    }

    @Test public void aBrokenLinkIsRefused() {
        QrPairActivity a = open(new Intent(Intent.ACTION_VIEW, Uri.parse("rubylight://pair?v=2")));
        assertTrue(texts(a.findViewById(android.R.id.content)).contains("ungültig"));
    }

    @Test public void asksForTheCamera() throws Exception {
        QrPairActivity a = open(new Intent());
        assertTrue(texts(a.findViewById(android.R.id.content)).contains("Kamera erlauben"));
        Render.to(a.findViewById(android.R.id.content), "qr-kamera");
    }

    @Test public void addPcOffersTheScanner() throws Exception {
        AddComputerManually a = Robolectric.buildActivity(AddComputerManually.class).setup().get();
        Render.to(a.findViewById(android.R.id.content), "qr-hinzufuegen");
        a.findViewById(com.limelight.R.id.deckQrButton).performClick();
        assertEquals(QrPairActivity.class.getName(), Shadows.shadowOf(a).getNextStartedActivity().getComponent().getClassName());
    }
}
