package de.max.sessiondeck;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.PairingManager.PairState;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

// Boundary checks of the Deck page -> native bridge (org.json and Uri need Robolectric)
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class DeckStreamBridgeTest {

    static void bad(String raw) {
        try { DeckStreamBridge.parse(raw); fail("accepted: " + raw); } catch (DeckStreamBridge.BadArgs expected) { }
    }

    static void badAddr(String raw) {
        try { DeckStreamBridge.parseAddress(raw); fail("accepted: " + raw); } catch (DeckStreamBridge.BadArgs expected) { }
    }

    @Test
    public void parseAcceptsEnvelopeAndDefaultsArgs() throws Exception {
        DeckStreamBridge.Request r = DeckStreamBridge.parse("{\"reqId\":\"r-1\",\"method\":\"hosts.list\"}");
        assertEquals("r-1", r.reqId);
        assertEquals("hosts.list", r.method);
        assertEquals(0, r.args.length());
    }

    @Test
    public void parseRejectsBrokenEnvelopes() {
        bad(null);
        bad("not json");
        bad("{\"method\":\"hosts.list\"}");                       // no reqId
        bad("{\"reqId\":\"a b\",\"method\":\"hosts.list\"}");     // reqId with space
        bad("{\"reqId\":\"r1\"}");                                // no method
        StringBuilder big = new StringBuilder("{\"reqId\":\"r1\",\"method\":\"x\",\"args\":{\"a\":\"");
        while (big.length() < 17000) big.append('x');
        bad(big.append("\"}}").toString());
    }

    @Test
    public void addressFormsLikeArtemis() throws Exception {
        ComputerDetails.AddressTuple a = DeckStreamBridge.parseAddress(" 100.72.165.23 ");
        assertEquals("100.72.165.23", a.address);
        assertEquals(47989, a.port);
        a = DeckStreamBridge.parseAddress("192.168.2.38:48000");
        assertEquals(48000, a.port);
        assertEquals("desktop-arglf78", DeckStreamBridge.parseAddress("desktop-arglf78").address);
        assertTrue(DeckStreamBridge.parseAddress("[fd7a:115c::1]:47989").address.contains("fd7a"));
        assertTrue(DeckStreamBridge.parseAddress("fd7a:115c::1").address.contains("fd7a"));
    }

    @Test
    public void addressRejectsJunk() {
        badAddr(null);
        badAddr("");
        badAddr("http://evil/x");
        badAddr("a b");
        badAddr("host:99999");
    }

    @Test
    public void uuidArg() throws Exception {
        assertEquals("47E5AF13-E775-AD00-6B98-0B2D5713A041",
                DeckStreamBridge.uuidArg(new JSONObject().put("uuid", "47E5AF13-E775-AD00-6B98-0B2D5713A041")));
        try { DeckStreamBridge.uuidArg(new JSONObject().put("uuid", "../x")); fail(); } catch (DeckStreamBridge.BadArgs expected) { }
    }

    @Test
    public void modeOnlyFullForNow() throws Exception {
        assertEquals("FULL", DeckStreamBridge.modeArg(new JSONObject()));
        assertEquals("FULL", DeckStreamBridge.modeArg(new JSONObject().put("mode", "FULL")));
        try { DeckStreamBridge.modeArg(new JSONObject().put("mode", "PIP")); fail(); } catch (DeckStreamBridge.BadArgs expected) { }
    }

    @Test
    public void hostJsonMapsServerAndPairing() throws Exception {
        ComputerDetails d = new ComputerDetails();
        d.uuid = "47E5AF13-E775-AD00-6B98-0B2D5713A041";
        d.name = "desktop-arglf78";
        d.state = ComputerDetails.State.ONLINE;
        d.pairState = PairState.PAIRED;
        d.vDisplaySupported = true;
        JSONObject j = DeckStreamBridge.hostJson(d);
        assertEquals("APOLLO", j.getString("server"));
        assertTrue(j.getBoolean("isPaired"));
        d.vDisplaySupported = false;
        assertEquals("SUNSHINE", DeckStreamBridge.hostJson(d).getString("server"));
        d.state = ComputerDetails.State.OFFLINE;
        d.pairState = null;
        j = DeckStreamBridge.hostJson(d);
        assertEquals("UNKNOWN", j.getString("server"));
        assertFalse(j.getBoolean("isPaired"));
    }

    @Test
    public void errorShape() throws Exception {
        JSONObject e = new JSONObject(DeckStreamBridge.error(null, "BAD_ARGS", "x"));
        assertEquals("result", e.getString("type"));
        assertTrue(e.isNull("reqId"));
        assertFalse(e.getBoolean("ok"));
        assertEquals("BAD_ARGS", e.getJSONObject("error").getString("code"));
    }
}
