package de.max.sessiondeck.pad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.RectF;
import android.view.MotionEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class LegionGo2Test {
    static PadModel.Element label(PadModel.Profile p, String l) {
        for (PadModel.Element e : p.elements) if (l.equals(e.shownLabel())) return e;
        throw new AssertionError(l);
    }

    @Test
    public void bothVariantsHaveEveryControlOnceWithoutOverlap() {
        for (PadModel.Profile p : new PadModel.Profile[]{LegionGo2.square(), LegionGo2.wide()}) {
            Set<String> actions = new HashSet<>();
            for (PadModel.Element e : p.elements) {
                if (e.kind.equals(PadModel.BUTTON) && !e.action.equals("none")) {
                    assertEquals(e.action, PadAction.parse(e.action).format());
                    assertTrue(p.name + " " + e.action, actions.add(e.action));
                }
                for (PadModel.Element o : p.elements)
                    assertFalse(p.name + ": " + e.shownLabel() + "/" + e.kind + " on " + o.shownLabel() + "/" + o.kind,
                            o != e && e.x < o.x + o.w && o.x < e.x + e.w && e.y < o.y + o.h && o.y < e.y + e.h);
            }
            for (String s : new String[]{"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "LS", "RS", "BACK", "START"}) assertTrue(s, actions.contains("pad:" + s));
            for (int i = 13; i <= 18; i++) assertTrue(actions.contains("key:F" + i));
        }
    }

    @Test
    public void backButtonsSendF13ToF18() {
        PadViewTest.Host h = new PadViewTest.Host();
        PadModel.Profile p = LegionGo2.wide();
        PadView v = PadViewTest.overlay(h, p, 2520, 1080);
        for (String l : new String[]{"Y1", "Y2", "Y3", "M1", "M2", "M3"}) PadViewTest.tap(v, label(p, l));
        StringBuilder want = new StringBuilder("[");
        for (int vk = 0x7C; vk <= 0x81; vk++) want.append(want.length() > 1 ? ", " : "").append("key ").append(KeyNames.RAW_VK + vk).append(" down, key ").append(KeyNames.RAW_VK + vk).append(" up");
        assertEquals(want + "]", h.rec.log.toString());
    }

    @Test
    public void touchBetweenTheFieldsGoesToThePicture() {
        PadViewTest.Host h = new PadViewTest.Host();
        PadModel.Profile p = LegionGo2.wide();
        PadView v = PadViewTest.overlay(h, p, 2520, 1080);
        assertFalse(v.onTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, 1260, 540)));
        RectF a = new RectF(v.rect(label(p, "A")));
        assertTrue(v.onTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, a.centerX(), a.centerY())));
        assertEquals("[pad 4096 0,0 0,0 0,0]", h.rec.log.toString());
        v.setEditing(true);
        assertTrue(v.onTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, 1260, 540)));
    }

    @Test
    public void screenShapePicksTheVariant() {
        assertEquals(LegionGo2.WIDE, LegionGo2.forScreen(2520, 1080).name);
        assertEquals(LegionGo2.SQUARE, LegionGo2.forScreen(2256, 2000).name);
        assertEquals(LegionGo2.SQUARE, LegionGo2.forScreen(1080, 2520).name);
    }

    @Test
    public void oldFilesGetTheProfilesAndKeepTheirChoice() {
        PadModel.Data d = PadDefaults.data();
        d.version = 3;
        d.profiles.removeIf(p -> LegionGo2.is(p.name));
        d.active = "Spiel";
        PadModel.Data back = PadStore.fromJson(PadStore.toJson(d));
        PadDefaults.upgrade(back);
        assertEquals(5, back.profiles.size());
        assertEquals("Spiel", back.active);
        assertTrue(PadStore.fromJson(PadStore.toJson(back)).byName(LegionGo2.WIDE).overlay);
        assertEquals(Arrays.asList("key:F13", "key:F14", "key:F18", "key:F15"), back.byName(LegionGo2.SQUARE).paddles);
    }
}
