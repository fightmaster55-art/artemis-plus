package de.max.sessiondeck.pad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class PadLogicTest {

    /** Records output calls as short strings. */
    static final class Rec implements PadOutput, TrackpadGestures.Sink {
        final List<String> log = new ArrayList<>();
        public void key(int c, boolean d) { log.add("key " + c + (d ? " down" : " up")); }
        public void mouseButton(int b, boolean d) { log.add("btn " + b + (d ? " down" : " up")); }
        public void mouseMove(int dx, int dy) { log.add("move " + dx + "," + dy); }
        public void move(int dx, int dy) { mouseMove(dx, dy); }
        public void button(int b, boolean d) { mouseButton(b, d); }
        public void scroll(int c) { log.add("scroll " + c); }
        public void hScroll(int c) { log.add("hscroll " + c); }
        public void gamepad(int b, short lx, short ly, short rx, short ry, byte lt, byte rt) { log.add("pad " + b + " " + lx + "," + ly + " " + rx + "," + ry + " " + (lt & 0xff) + "," + (rt & 0xff)); }
        public void profile(String w) { log.add("profile " + w); }
        public void haptic() { }
    }

    @Test
    public void actionsRoundTripAndUnknownBecomesNone() {
        for (String s : new String[]{"key:A", "combo:CTRL_LEFT+C", "mouse:right", "wheel:up", "pad:RT", "profile:next"})
            assertEquals(s, PadAction.parse(s).format());
        assertEquals("none", PadAction.parse("key:NOPE").format());
        assertEquals("none", PadAction.parse("combo:CTRL_LEFT+NOPE").format());
        assertEquals("none", PadAction.parse("garbage").format());
        assertEquals("none", PadAction.parse(null).format());
        assertEquals("Strg+C", PadAction.parse("combo:CTRL_LEFT+C").label());
    }

    @Test
    public void inputSendsKeysCombosAndGamepad() {
        Rec r = new Rec();
        PadInput in = new PadInput(r);
        in.press(PadAction.parse("key:A"), true);
        in.press(PadAction.parse("key:A"), false);
        in.press(PadAction.parse("combo:CTRL_LEFT+C"), true);
        in.press(PadAction.parse("combo:CTRL_LEFT+C"), false);
        assertEquals("[key 29 down, key 29 up, key 113 down, key 31 down, key 31 up, key 113 up]", r.log.toString());
        r.log.clear();
        in.press(PadAction.parse("pad:A"), true);
        in.press(PadAction.parse("pad:RT"), true);
        in.stick(false, 1f, -1f);
        in.press(PadAction.parse("pad:A"), false);
        assertEquals("pad 4096 0,0 0,0 0,0", r.log.get(0));
        assertEquals("pad 4096 0,0 0,0 0,255", r.log.get(1));
        assertEquals("pad 4096 32767,-32767 0,0 0,255", r.log.get(2));
        assertEquals("pad 0 32767,-32767 0,0 0,255", r.log.get(3));
        in.releaseGamepad();
        assertEquals("pad 0 0,0 0,0 0,0", r.log.get(4));
    }

    @Test
    public void storeRoundTripAndRepair() {
        PadModel.Data d = PadDefaults.data();
        PadModel.Data back = PadStore.fromJson(PadStore.toJson(d));
        assertNotNull(back);
        assertEquals(5, back.profiles.size());
        assertEquals("Desktop", back.current().name);
        assertEquals(d.profiles.get(1).elements.size(), back.profiles.get(1).elements.size());
        PadModel.Data broken = PadStore.fromJson("{\"profiles\":[{\"name\":\"X\",\"cols\":10,\"rows\":5,\"elements\":[{\"kind\":\"button\",\"x\":50,\"y\":50,\"w\":99,\"h\":2}]}]}");
        PadModel.Element e = broken.profiles.get(0).elements.get(0);
        assertEquals(10, e.w); assertEquals(0, e.x); assertEquals(3, e.y);
        assertEquals("none", e.action);
        assertNull(PadStore.fromJson("{\"profiles\":[]}"));
    }

    @Test
    public void defaultsStayInsideTheirGrid() {
        for (PadModel.Profile p : PadDefaults.data().profiles)
            for (PadModel.Element e : p.elements) {
                assertTrue(p.name + " " + e.action, e.x >= 0 && e.y >= 0 && e.x + e.w <= p.cols && e.y + e.h <= p.rows);
                if (e.kind.equals(PadModel.BUTTON) && !"Legion".equals(e.label)) assertTrue(p.name + " " + e.action, !PadAction.parse(e.action).format().equals("none"));
            }
    }

    @Test
    public void germanKeysSendTheKeyAtTheSamePlace() {
        Rec r = new Rec();
        PadInput in = new PadInput(r);
        in.press(PadAction.parse("key:DE_Z"), true);
        in.press(PadAction.parse("key:DE_UE"), true);
        in.press(PadAction.parse("key:DE_LESS"), true);
        assertEquals(java.util.Arrays.asList("key 53 down", "key 71 down", "key " + (KeyNames.RAW_VK + 0xE2) + " down"), r.log);
        assertEquals("Ü", KeyNames.label("DE_UE"));
        // the Desktop profile has no plain US-only key left on the letter rows
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (PadModel.Element e : PadDefaults.desktop().elements) keys.add(e.action);
        assertTrue(keys.contains("key:DE_Z") && keys.contains("key:DE_Y") && !keys.contains("key:Z") && !keys.contains("key:SEMICOLON"));
    }

    @Test
    public void oldFilesKeepTheirDesktopAsUs() {
        PadModel.Data d = PadDefaults.data();
        d.version = 1;
        d.profiles.set(0, d.profiles.get(0).copy("Desktop"));
        PadModel.Data back = PadStore.fromJson(PadStore.toJson(d));
        PadDefaults.upgrade(back);
        assertEquals(PadDefaults.VERSION, back.version);
        assertEquals("Desktop", back.profiles.get(0).name);
        assertEquals("Desktop US", back.profiles.get(1).name);
        assertEquals("Desktop", back.active);
        PadDefaults.upgrade(back);
        assertEquals(6, back.profiles.size());   // only once
    }

    @Test
    public void untouchedDesktopGetsTrackpadRightEditedStays() {
        PadModel.Data d = PadDefaults.data();
        d.version = 2;
        d.profiles.set(0, PadDefaults.desktop(false));
        d.profiles.get(0).height = 45;
        PadDefaults.upgrade(d);
        PadModel.Profile p = d.byName("Desktop");
        assertEquals(30, p.elements.get(0).x);
        assertEquals(45, p.height);

        PadModel.Data e = PadDefaults.data();
        e.version = 2;
        PadModel.Profile edited = PadDefaults.desktop(false);
        edited.elements.get(5).action = "key:F";
        e.profiles.set(0, edited);
        PadDefaults.upgrade(e);
        assertEquals(0, e.byName("Desktop").elements.get(0).x);
    }

    @Test
    public void heightIsClampedAndCopied() {
        PadModel.Profile p = new PadModel.Profile();
        p.height = 3; p.clamp(); assertEquals(15, p.height);
        p.height = 99; p.clamp(); assertEquals(85, p.height);
        p.height = 40; assertEquals(40, p.copy("x").height);
        p.height = -1; p.clamp(); assertEquals(0, p.height);
    }

    @Test
    public void profileSwitchWraps() {
        PadModel.Data d = PadDefaults.data();
        assertEquals("Spiel", d.switchTo("next").name);
        assertEquals("Controller", d.switchTo("next").name);
        assertEquals(LegionGo2.SQUARE, d.switchTo("next").name);
        assertEquals(LegionGo2.WIDE, d.switchTo("next").name);
        assertEquals("Desktop", d.switchTo("next").name);
        assertEquals(LegionGo2.WIDE, d.switchTo("prev").name);
        assertEquals("Spiel", d.switchTo("Spiel").name);
        assertEquals("Spiel 2", d.uniqueName("Spiel"));
    }

    TrackpadGestures pad(Rec r) {
        TrackpadGestures g = new TrackpadGestures(r, 10, 20);
        g.configure(400, 1f, true);
        return g;
    }

    @Test
    public void tapClicksAndTapHoldDrags() {
        Rec r = new Rec();
        TrackpadGestures g = pad(r);
        g.down(200, 100, 1, 0); g.up(0, 100);
        assertEquals("[btn 1 down, btn 1 up]", r.log.toString());
        r.log.clear();
        g.down(200, 100, 1, 200); g.move(260, 100, 300); g.up(0, 600);
        assertEquals("btn 1 down", r.log.get(0));
        assertTrue(r.log.get(1).startsWith("move "));
        assertEquals("btn 1 up", r.log.get(r.log.size() - 1));
    }

    @Test
    public void twoFingersScrollAndTapRightClicks() {
        Rec r = new Rec();
        TrackpadGestures g = pad(r);
        g.down(200, 100, 1, 0); g.down(200, 100, 2, 5);
        g.move(200, 145, 50);
        g.up(1, 300); g.up(0, 300);
        assertEquals("[scroll 1, scroll 1]", r.log.toString());
        r.log.clear();
        g.down(200, 100, 1, 1000); g.down(200, 100, 2, 1005); g.up(1, 1100); g.up(0, 1100);
        assertEquals("[btn 3 down, btn 3 up]", r.log.toString());
    }

    @Test
    public void edgeSwipeSwitchesProfile() {
        Rec r = new Rec();
        TrackpadGestures g = pad(r);
        g.down(390, 100, 1, 0); g.move(200, 105, 100); g.up(0, 200);
        assertEquals("profile next", r.log.get(r.log.size() - 1));
        r.log.clear();
        g.down(150, 100, 1, 1000); g.move(380, 105, 1100); g.up(0, 1200);
        assertTrue(r.log.toString(), !r.log.toString().contains("profile"));
    }

    @Test
    public void stickMath() {
        float[] v = StickMath.vector(100, 0, 100, 0.1f);
        assertEquals(1f, v[0], 0.001); assertEquals(0f, v[1], 0.001);
        v = StickMath.vector(0, -50, 100, 0.0f);
        assertEquals(0.5f, v[1], 0.001);
        assertEquals(0f, StickMath.vector(5, 0, 100, 0.1f)[0], 0.001);
        assertEquals(StickMath.UP | StickMath.RIGHT, StickMath.dirs(50, -50, 100, 0.2f));
        assertEquals(StickMath.LEFT, StickMath.dirs(-80, 5, 100, 0.2f));
        assertEquals(0, StickMath.dirs(5, 5, 100, 0.2f));
    }
}
