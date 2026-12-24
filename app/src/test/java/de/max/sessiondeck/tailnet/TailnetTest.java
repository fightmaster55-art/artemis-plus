package de.max.sessiondeck.tailnet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.http.ComputerDetails;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TailnetTest {
    @Test public void recognizesTailnetHosts() {
        for (String h : new String[]{"100.64.0.1", "100.127.255.255", "fd7a:115c:a1e0::1", "[fd7a:115c:a1e0:ab12::1]", "pc.tail1234.ts.net", "PC.Tail1234.TS.net."})
            assertTrue(h, TailnetHosts.isTailnet(h));
        for (String h : new String[]{null, "", "100.63.0.1", "100.128.0.1", "192.168.1.5", "127.64.0.1", "pc", "ts.net.example.com", "100.64.0", "100.64.0.999", "fd00::1"})
            assertFalse(h, TailnetHosts.isTailnet(h));
        assertTrue(TailnetHosts.isRelay("127.101.102.103"));
        assertFalse(TailnetHosts.isRelay("127.0.0.1"));
        assertFalse(TailnetHosts.isRelay("100.101.102.103"));
    }

    @Test public void deviceNameIsAValidHostname() {
        assertEquals("artemis-sm-f976b", TailnetHosts.deviceName("SM-F976B"));
        assertEquals("artemis-galaxy-z-fold-8", TailnetHosts.deviceName(" Galaxy Z Fold (8) "));
        assertEquals("artemis", TailnetHosts.deviceName(null));
    }

    @Test public void switchedOffChangesNothing() throws Exception {
        Tailnet.init(ApplicationProvider.<Application>getApplicationContext());
        Tailnet.setEnabled(false);
        ComputerDetails.AddressTuple a = new ComputerDetails.AddressTuple("100.64.0.1", 47989);
        assertSame(a, Tailnet.route(a));
        Tailnet.setEnabled(true);
        ComputerDetails.AddressTuple lan = new ComputerDetails.AddressTuple("192.168.1.5", 47989);
        assertSame(lan, Tailnet.route(lan));

        // polled through the tailnet, the PC reports its Tailscale IP as "local": the LAN address stays
        ComputerDetails pc = new ComputerDetails(), polled = new ComputerDetails();
        pc.localAddress = lan;
        polled.localAddress = a;
        pc.update(polled);
        assertSame(lan, pc.localAddress);
        Tailnet.setEnabled(false);
        pc.update(polled);
        assertSame(a, pc.localAddress);
    }

    @Test public void parsesEngineAnswers() throws Exception {
        assertEquals("127.64.0.1", TailnetNative.value("{\"value\":\"127.64.0.1\"}".getBytes(StandardCharsets.UTF_8)));
        assertEquals("kaputt", assertThrows(IOException.class,
                () -> TailnetNative.value("{\"error\":\"kaputt\"}".getBytes(StandardCharsets.UTF_8))).getMessage());

        TailnetStatus s = TailnetStatus.parse("{\"state\":\"Running\",\"tailnet\":\"max@example.com\",\"ip\":\"100.64.0.2\","
                + "\"peers\":[{\"name\":\"gaming-pc\",\"dns\":\"x\",\"ip\":\"100.64.0.1\",\"os\":\"windows\",\"online\":true,\"direct\":false}]}");
        assertTrue(s.running());
        assertEquals("gaming-pc", s.peers.get(0).name);
        assertEquals("Verbunden mit max@example.com", TailnetStatus.describe(true, s));
        assertEquals("Anmeldung nötig", TailnetStatus.describe(true, TailnetStatus.parse("{\"state\":\"NeedsLogin\",\"peers\":[]}")));
        assertTrue(TailnetStatus.describe(true, TailnetStatus.failed("weg")).contains("weg"));
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = 34, qualifiers = "w412dp-h800dp-xhdpi")
    @Test public void screenOffersLogin() throws Exception {
        Tailnet.init(ApplicationProvider.<Application>getApplicationContext());
        Tailnet.setEnabled(false);
        TailnetActivity act = Robolectric.buildActivity(TailnetActivity.class).setup().get();
        boolean found = false;
        for (int i = 0; i < 100 && !found; i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            found = contains(act.getWindow().getDecorView(), "Mit Tailscale anmelden");
            try { Thread.sleep(20); } catch (InterruptedException e) { break; }
        }
        assertTrue(found);

        act.show(true, TailnetStatus.parse("{\"state\":\"Running\",\"tailnet\":\"max@example.com\",\"ip\":\"100.64.0.2\",\"peers\":["
                + "{\"name\":\"gaming-pc\",\"ip\":\"100.64.0.1\",\"os\":\"windows\",\"online\":true,\"direct\":true},"
                + "{\"name\":\"laptop\",\"ip\":\"100.64.0.3\",\"os\":\"linux\",\"online\":false}]}"));
        org.robolectric.shadows.ShadowLooper.idleMainLooper(16, java.util.concurrent.TimeUnit.MILLISECONDS);
        View v = act.getWindow().getDecorView();
        assertTrue(contains(v, "gaming-pc") && contains(v, "Abmelden"));
        v.measure(View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, 824, 1000);
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(824, 1000, android.graphics.Bitmap.Config.ARGB_8888);
        v.draw(new android.graphics.Canvas(b));
        java.io.File f = new java.io.File("/tmp/deck-pad-render/tailscale.png");
        f.getParentFile().mkdirs();
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
    }

    private static boolean contains(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return true;
        if (v instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (contains(((ViewGroup) v).getChildAt(i), text)) return true;
        return false;
    }
}
