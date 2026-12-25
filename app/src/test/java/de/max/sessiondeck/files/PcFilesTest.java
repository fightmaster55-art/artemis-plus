package de.max.sessiondeck.files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.LimelightCryptoProvider;
import com.limelight.nvstream.http.NvHTTP;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import okio.Buffer;

// The real HTTPS path with pinned host and client certificate, against a fake PC that follows Rubylight's docs/native-api.md
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class PcFilesTest {
    final HeldCertificate pcCert = new HeldCertificate.Builder().commonName("Sunshine Gamestream Host").rsa2048().build();
    final HeldCertificate phoneCert = new HeldCertificate.Builder().commonName("NVIDIA GameStream Client").rsa2048().build();
    final MockWebServer http = new MockWebServer(), https = new MockWebServer();
    final Map<String, byte[]> onPc = new TreeMap<>();
    String features = "[\"library\",\"files.upload\",\"files.download\"]";
    boolean mayUpload = true, mayDownload = true, isCut, isPhoneKnown = true;
    /** Shared folder "spiele": path below it -> content, null = a folder. Seen only with a grant. */
    final Map<String, byte[]> shared = new TreeMap<>();
    String grant;          // null, "read" or "write"
    MockResponse always;   // an answer for everything, such as an old server's

    @Before
    public void startPc() throws Exception {
        https.useHttps(new HandshakeCertificates.Builder().heldCertificate(pcCert).addTrustedCertificate(phoneCert.certificate()).build().sslSocketFactory(), false);
        if (isPhoneKnown) https.requireClientAuth();
        https.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                try { return answer(r); } catch (Exception e) { return new MockResponse().setResponseCode(500); }
            }
        });
        https.start();
        http.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                return new MockResponse().setBody("<root status_code=\"200\"><HttpsPort>" + https.getPort() + "</HttpsPort></root>");
            }
        });
        http.start();
    }

    @After public void stopPc() throws IOException { http.shutdown(); https.shutdown(); }

    static MockResponse error(int status, String code) {
        return new MockResponse().setResponseCode(status).setBody("{\"error\":{\"code\":\"" + code + "\",\"message\":\"English text\"}}");
    }

    MockResponse answer(RecordedRequest r) throws Exception {
        if (always != null) return always;
        String path = r.getRequestUrl().encodedPath(), name = r.getRequestUrl().queryParameter("name");
        if (path.equals("/api/native/v1/capabilities"))
            return new MockResponse().setBody("{\"api_version\":1,\"features\":" + features + ",\"permissions\":{\"file_upload\":" + mayUpload + ",\"file_download\":" + mayDownload + "}}");
        if (path.equals("/api/native/v1/files") && r.getMethod().equals("GET")) {
            JSONArray files = new JSONArray();
            int t = 0;
            if (mayDownload) for (Map.Entry<String, byte[]> e : onPc.entrySet()) files.put(new JSONObject().put("name", e.getKey()).put("size", e.getValue().length).put("modified_unix_ms", ++t));
            return new MockResponse().setBody(new JSONObject().put("folder", "C:\\Users\\Max\\Downloads\\Rubylight").put("free_bytes", 1L << 40).put("max_file_bytes", 1L << 32).put("files", files).toString());
        }
        if (path.equals("/api/native/v1/files")) {
            if (!mayUpload) return error(403, "forbidden");
            byte[] body = r.getBody().readByteArray();
            if (!String.valueOf(body.length).equals(r.getHeader("Content-Length"))) return error(400, "incomplete_upload");
            if (onPc.containsKey(name)) name = name.replace(".", " (1).");
            onPc.put(name, body);
            return new MockResponse().setResponseCode(201).setBody(new JSONObject().put("name", name).put("size", body.length).toString());
        }
        if (path.equals("/api/native/v1/files/content")) {
            if (!onPc.containsKey(name)) return error(404, "not_found");
            MockResponse m = new MockResponse().setBody(new Buffer().write(onPc.get(name)));
            return isCut ? m.setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) : m;
        }
        if (path.equals("/api/native/v1/folders"))
            return grant == null ? error(403, "forbidden") : new MockResponse().setBody("{\"folders\":[{\"id\":\"spiele\",\"name\":\"Spiele\",\"access\":\"" + grant + "\"}]}");
        if (path.startsWith("/api/native/v1/folders/spiele/")) {
            String at = r.getRequestUrl().queryParameter("path");
            if (grant == null) return error(403, "forbidden");
            if (path.endsWith("/entries")) {
                if (!at.isEmpty() && !(shared.containsKey(at) && shared.get(at) == null)) return error(404, "not_found");
                JSONArray l = new JSONArray();
                for (Map.Entry<String, byte[]> e : shared.entrySet()) {
                    String k = e.getKey(), parent = k.contains("/") ? k.substring(0, k.lastIndexOf('/')) : "";
                    if (parent.equals(at)) l.put(new JSONObject().put("name", k.substring(k.lastIndexOf('/') + 1)).put("kind", e.getValue() == null ? "dir" : "file").put("size", e.getValue() == null ? 0 : e.getValue().length).put("modified_unix_ms", 1));
                }
                return new MockResponse().setBody(new JSONObject().put("path", at).put("entries", l).toString());
            }
            if (r.getMethod().equals("PUT")) {
                if (!grant.equals("write")) return error(403, "forbidden");
                byte[] body = r.getBody().readByteArray();
                shared.put(at, body);
                return new MockResponse().setResponseCode(201).setBody(new JSONObject().put("name", at.substring(at.lastIndexOf('/') + 1)).put("size", body.length).toString());
            }
            return shared.get(at) == null ? error(404, "not_found") : new MockResponse().setBody(new Buffer().write(shared.get(at)));
        }
        return new MockResponse().setResponseCode(404);
    }

    PcFiles pc(X509Certificate pinned) throws IOException {
        return new PcFiles(new NvHTTP(new ComputerDetails.AddressTuple("127.0.0.1", http.getPort()), 0, "0123456789ABCDEF", pinned, new LimelightCryptoProvider() {
            public X509Certificate getClientCertificate() { return phoneCert.certificate(); }
            public PrivateKey getClientPrivateKey() { return phoneCert.keyPair().getPrivate(); }
            public byte[] getPemEncodedClientCertificate() { return null; }
            public String encodeBase64String(byte[] data) { return null; }
        }));
    }

    PcFiles pc() throws IOException { return pc(pcCert.certificate()); }

    static byte[] bytes(int n) { byte[] b = new byte[n]; new Random(n).nextBytes(b); return b; }

    String refusedCode() throws IOException {
        try { pc().open(new PcFiles.Folder()); fail("not refused"); return null; }
        catch (PcFiles.Refused e) { return e.code; }
    }

    @Test
    public void sendsAndFetchesTheSameBytes() throws Exception {
        String name = "Größe 50% & 1+1.mp4";
        byte[] file = bytes(3_000_001);
        long[] last = new long[2];
        PcFiles pc = pc();
        assertEquals(name, pc.upload("", "", name, new ByteArrayInputStream(file), file.length, (d, t) -> { last[0] = d; last[1] = t; }, new PcFiles.Stop()));
        assertArrayEquals(file, onPc.get(name));
        assertEquals(file.length, last[0]);
        assertEquals("Größe 50% & 1+1 (1).mp4", pc.upload("", "", name, new ByteArrayInputStream(new byte[0]), 0, (d, t) -> { }, new PcFiles.Stop()));

        PcFiles.Folder f = new PcFiles.Folder();
        pc.open(f);
        assertTrue(f.mayUpload && f.mayDownload);
        assertEquals(2, f.files.size());
        assertTrue("newest first", f.files.get(0).modified > f.files.get(1).modified);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pc.download("", "", name, out, (d, t) -> { last[0] = d; last[1] = t; }, new PcFiles.Stop());
        assertArrayEquals(file, out.toByteArray());
        assertEquals(last[1], last[0]);
    }

    // Max' case: a shared folder is granted, "Dateiübertragung" itself is off
    @Test
    public void sharedFolderWorksWithoutFileTransfer() throws Exception {
        features = "[\"library\",\"folders\"]";
        mayUpload = mayDownload = false;
        assertEquals("folder_forbidden", refusedCode());
        grant = "write";
        shared.put("Mods & Co", null);
        shared.put("a.txt", bytes(10));
        PcFiles pc = pc();
        PcFiles.Folder f = new PcFiles.Folder();
        pc.open(f);
        assertEquals("spiele", f.place);
        assertTrue(f.mayUpload && f.mayDownload);
        assertTrue("folders first", f.files.get(0).isDir && !f.files.get(1).isDir);

        byte[] file = bytes(200_000);
        assertEquals("ä+1.zip", pc.upload("spiele", "Mods & Co", "ä+1.zip", new ByteArrayInputStream(file), file.length, (d, t) -> { }, new PcFiles.Stop()));
        assertArrayEquals(file, shared.get("Mods & Co/ä+1.zip"));
        f.dir = "Mods & Co";
        pc.open(f);
        assertEquals("ä+1.zip", f.files.get(0).name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        pc.download("spiele", "Mods & Co", "ä+1.zip", out, (d, t) -> { }, new PcFiles.Stop());
        assertArrayEquals(file, out.toByteArray());
    }

    @Test
    public void sendsToTheFirstFolderThatTakesFiles() throws Exception {
        features = "[\"files.upload\",\"files.download\",\"folders\"]";
        mayUpload = false;
        grant = "write";
        PcFiles.Folder f = new PcFiles.Folder();
        f.isForUpload = true;
        pc().open(f);
        assertEquals(2, f.places.size());
        assertEquals("spiele", f.place);
        f = new PcFiles.Folder();
        f.place = "weg";
        try { pc().open(f); fail(); } catch (PcFiles.Refused e) { assertEquals("folder_gone", e.code); }
    }

    @Test
    public void saysWhyItDoesNotWork() throws Exception {
        features = "[\"library\"]";
        assertEquals("file_transfer_disabled", refusedCode());
        features = "[\"files.upload\",\"files.download\"]";
        mayUpload = mayDownload = false;
        assertEquals("forbidden", refusedCode());
        always = new MockResponse().setResponseCode(404);
        assertEquals("unsupported", refusedCode());
        always = new MockResponse().setBody("<?xml version=\"1.0\"?><root status_code=\"404\"/>");   // Sunshine and Apollo
        assertEquals("unsupported", refusedCode());
        always = error(403, "not_paired");
        assertEquals("not_paired", refusedCode());
    }

    @Test
    public void refusedUploadGivesTheReason() throws Exception {
        mayUpload = false;
        try { pc().upload("", "", "a.bin", new ByteArrayInputStream(bytes(200_000)), 200_000, (d, t) -> { }, new PcFiles.Stop()); fail(); }
        catch (PcFiles.Refused e) { assertEquals("forbidden", e.code); }
    }

    @Test
    public void neverKeepsAChangedOrCutFile() throws Exception {
        PcFiles pc = pc();
        for (int real : new int[]{99_999, 100_001}) {   // shorter and longer than announced
            try { pc.upload("", "", "a.bin", new ByteArrayInputStream(bytes(real)), 100_000, (d, t) -> { }, new PcFiles.Stop()); fail(); }
            catch (IOException e) { assertTrue(String.valueOf(e), e instanceof PcFiles.Local); }
        }
        assertTrue(onPc.isEmpty());
        onPc.put("b.bin", bytes(2_000_000));
        isCut = true;
        try { pc.download("", "", "b.bin", new ByteArrayOutputStream(), (d, t) -> { }, new PcFiles.Stop()); fail(); }
        catch (IOException e) { assertFalse(e instanceof PcFiles.Refused); }
    }

    @Test
    public void stopEndsARunningTransfer() throws Exception {
        PcFiles.Stop stop = new PcFiles.Stop();
        byte[] file = bytes(5_000_000);
        try { pc().upload("", "", "a.bin", new ByteArrayInputStream(file), file.length, (d, t) -> { if (d > 1_000_000) stop.stop(); }, stop); fail(); }
        catch (IOException e) { assertTrue(stop.isStopped()); }
        assertTrue(onPc.isEmpty());
    }

    @Test
    public void anotherDeviceUnderTheAddressIsNotTrusted() throws Exception {
        HeldCertificate other = new HeldCertificate.Builder().rsa2048().build();
        try { pc(other.certificate()).open(new PcFiles.Folder()); fail(); }
        catch (IOException e) { assertNotNull(e.getMessage()); assertFalse(e instanceof PcFiles.Refused); }
    }
}
