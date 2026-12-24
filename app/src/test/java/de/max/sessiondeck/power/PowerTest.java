package de.max.sessiondeck.power;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.nvstream.http.ComputerDetails;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

// Against a fake Home Assistant that follows developers.home-assistant.io/docs/api/rest
@Config(sdk = {33}, qualifiers = "w384dp-h1100dp-xhdpi", shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class PowerTest {
    static final String PLUG = "switch.pc", MAC = "00:00:5E:00:53:01";
    final MockWebServer server = new MockWebServer();
    final List<String> posts = Collections.synchronizedList(new ArrayList<>());
    String plug = "off";
    boolean hasWakeOnLan = true;

    static String entity(String id, String name, String state, String extra) {
        return "{\"entity_id\":\"" + id + "\",\"state\":\"" + state + "\",\"attributes\":{\"friendly_name\":\"" + name + "\"" + extra + "}}";
    }

    @Before public void start() throws IOException {
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest r) {
                if (!"Bearer secret".equals(r.getHeader("Authorization"))) return new MockResponse().setResponseCode(401);
                String p = r.getPath(), body = r.getBody().readUtf8();
                if (r.getMethod().equals("POST")) {
                    if (p.contains("wake_on_lan") && !hasWakeOnLan) return new MockResponse().setResponseCode(400);
                    posts.add(p + " " + body);
                    if (p.endsWith("/turn_on")) plug = "on";
                    return new MockResponse().setBody("[]");
                }
                switch (p) {
                    case "/api/": return new MockResponse().setBody("{\"message\":\"API running.\"}");
                    case "/api/states/" + PLUG: return new MockResponse().setBody(entity(PLUG, "PC", plug, ""));
                    case "/api/states/sensor.pc_power": return new MockResponse().setBody(entity("sensor.pc_power", "PC Leistung", "0.1426", ",\"unit_of_measurement\":\"kW\",\"device_class\":\"power\""));
                    case "/api/services": return new MockResponse().setBody("[{\"domain\":\"homeassistant\",\"services\":{}}" + (hasWakeOnLan ? ",{\"domain\":\"wake_on_lan\",\"services\":{}}" : "") + "]");
                    case "/api/states": return new MockResponse().setBody("[" + entity("sensor.pc_power", "PC Leistung", "142.6", ",\"unit_of_measurement\":\"W\",\"device_class\":\"power\"") + ","
                            + entity("sensor.pc_energy", "PC Energie", "12", ",\"unit_of_measurement\":\"kWh\",\"device_class\":\"energy\"") + "," + entity(PLUG, "PC", plug, "") + "]");
                    default: return new MockResponse().setResponseCode(404);
                }
            }
        });
        server.start();
    }

    @After public void stop() throws IOException { server.shutdown(); }

    HomeAssistant ha() { return new HomeAssistant(server.url("/").toString(), "secret"); }

    static final class Log implements PowerOn.Listener {
        final List<String> status = Collections.synchronizedList(new ArrayList<>());
        volatile String failed;
        @Override public void status(String s) { status.add(s); }
        @Override public void failed(String s) { failed = s; }
    }

    static PowerOn quick(PowerOn p) { p.pause = 10; p.wakeMs = 80; p.bootMs = 80; return p; }

    long turnedOn() { return posts.stream().filter(p -> p.contains("turn_on")).count(); }

    @Test public void plugThatIsOffIsSwitchedOnOnce() {
        Log log = new Log();
        AtomicInteger sent = new AtomicInteger();
        quick(new PowerOn(sent::incrementAndGet, MAC, ha(), PLUG, log)).run();
        assertEquals(1, turnedOn());
        assertTrue(posts.toString(), posts.contains("/api/services/homeassistant/turn_on {\"entity_id\":\"switch.pc\"}"));
        assertTrue(posts.toString(), posts.contains("/api/services/wake_on_lan/send_magic_packet {\"mac\":\"" + MAC + "\"}"));
        assertTrue(sent.get() > 1);
        assertTrue(log.status.contains("Steckdose ist an, PC startet …"));
        assertEquals("Die Steckdose ist an, aber der PC meldet sich nicht.", log.failed);
    }

    @Test public void plugThatIsOnOrGoneIsLeftAlone() {
        hasWakeOnLan = false;   // optional
        for (String s : new String[]{"on", "unavailable"}) {
            plug = s;
            Log log = new Log();
            quick(new PowerOn(() -> { }, MAC, ha(), PLUG, log)).run();
            assertTrue(log.failed, log.failed.contains(s.equals("on") ? "schon an" : "meldet sich nicht"));
        }
        assertTrue(posts.toString(), posts.isEmpty());
    }

    @Test public void wakesWithoutHomeAssistantAndStops() throws Exception {
        Log log = new Log();
        AtomicInteger sent = new AtomicInteger();
        PowerOn p = new PowerOn(sent::incrementAndGet, MAC, null, PLUG, log);
        p.pause = 10;
        Thread t = new Thread(p::run);
        t.start();
        while (sent.get() < 3) Thread.sleep(5);
        p.stop();
        t.join(2000);
        assertFalse(t.isAlive());
        assertNull(log.failed);
    }

    @Test public void saysWhatIsMissing() {
        Log log = new Log();
        new PowerOn(null, null, null, null, log).run();
        assertTrue(log.failed.contains("Netzwerkkarte"));
    }

    @Test public void readsPower() throws Exception {
        assertEquals("143 W", ha().state("sensor.pc_power").watts());
        assertEquals("3,2 W", new HomeAssistant.Entity("sensor.x", "", "3.21", "W", "power").watts());
        assertNull(new HomeAssistant.Entity("sensor.x", "", "unavailable", "W", "power").watts());
        List<HomeAssistant.Entity> all = ha().entities();
        HomeAssistant.Entity plug = all.stream().filter(HomeAssistant.Entity::isSwitch).findFirst().get();
        assertEquals("sensor.pc_power", HomeAssistant.sensorFor(plug, all).id);   // not the energy meter
        assertTrue(ha().canWake());
    }

    @Test public void wrongTokenAndMissingDevice() throws Exception {
        try { new HomeAssistant(server.url("/").toString(), "other").check(); fail(); } catch (IOException e) { assertTrue(e.getMessage().contains("Token")); }
        try { ha().state("switch.gone"); fail(); } catch (IOException e) { assertTrue(e.getMessage().contains("nicht mehr")); }
    }

    @Test public void completesAddresses() throws Exception {
        assertEquals("http://homeassistant.local:8123/", HomeAssistant.normalize(" homeassistant.local "));
        assertEquals("http://192.168.1.5:8123/", HomeAssistant.normalize("192.168.1.5"));
        assertEquals("http://100.64.0.7:8123/", HomeAssistant.normalize("100.64.0.7:8123/lovelace/0"));
        assertEquals("http://192.168.1.5/", HomeAssistant.normalize("192.168.1.5:80"));
        assertEquals("https://ha.example.org/", HomeAssistant.normalize("ha.example.org"));
        assertEquals("https://ha.example.org:8443/", HomeAssistant.normalize("https://ha.example.org:8443/lovelace?x=1"));
        try { HomeAssistant.normalize("http://"); fail(); } catch (IOException expected) { }
    }

    @Test public void setUpScreen() throws Exception {
        Context c = ApplicationProvider.getApplicationContext();
        PowerActivity a = Robolectric.buildActivity(PowerActivity.class).setup().get();
        View root = a.findViewById(android.R.id.content);
        de.max.sessiondeck.ui.Render.to(root, "strom-leer");
        ComputerDetails pc = new ComputerDetails();
        pc.uuid = "u"; pc.name = "DESKTOP-TEST";
        a.pcs = Collections.singletonList(pc);
        a.connect(server.url("/").toString(), "secret");
        for (int i = 0; i < 100 && a.entities == null; i++) de.max.sessiondeck.ui.Render.idle();
        a.choose("u", true, a.entities.stream().filter(HomeAssistant.Entity::isSwitch).findFirst().get());
        a.show();
        PowerConfig cfg = new PowerConfig(c);
        assertEquals(PLUG, cfg.plug("u"));
        assertEquals("sensor.pc_power", cfg.sensor("u"));   // found by its name
        assertEquals("143 W", PowerConfig.watts(c, "u"));
        assertNull(PowerConfig.watts(c, "other"));
        de.max.sessiondeck.ui.Render.to(root, "strom");
        assertTrue(PowerOn.plugOn(c, "u"));
        assertFalse(PowerOn.plugOn(c, "u"));   // on by now
        assertEquals(1, turnedOn());
    }
}
