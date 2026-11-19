package de.max.sessiondeck;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class DeckMenuConfigTest {

    static JSONObject cfg(String items, String combos) throws Exception {
        return new JSONObject().put("version", 1).put("items", new JSONArray(items)).put("combos", new JSONArray(combos));
    }

    static void bad(JSONObject o) {
        try { DeckMenuConfig.parse(o); fail("accepted: " + o); } catch (DeckStreamBridge.BadArgs expected) { }
    }

    @Test
    public void orderVisibilityAndMissingIdsAppended() throws Exception {
        DeckMenuConfig c = DeckMenuConfig.parse(cfg("[{\"id\":\"quit\",\"isVisible\":true},{\"id\":\"deck\",\"isVisible\":false}]", "[]"));
        assertEquals("quit", c.order.get(0));
        assertEquals("deck", c.order.get(1));
        assertFalse(c.visible.contains("deck"));
        assertEquals(DeckMenuConfig.IDS.size(), c.order.size());
        assertTrue(c.visible.contains("pip"));
    }

    @Test
    public void combosNormalisedToCodes() throws Exception {
        DeckMenuConfig c = DeckMenuConfig.parse(cfg("[]", "[{\"label\":\"TM\",\"keys\":[\"ctrl\",\"Shift\",\"ESC\"]},{\"label\":\"F5\",\"keys\":[\"F5\"]}]"));
        assertArrayEquals(new short[]{162, 160, 27}, c.combos.get(0).codes());
        assertArrayEquals(new short[]{0x74}, c.combos.get(1).codes());
    }

    @Test
    public void rejectsJunk() throws Exception {
        bad(null);
        bad(new JSONObject().put("version", 2).put("items", new JSONArray()));
        bad(cfg("[{\"id\":\"rm -rf\"}]", "[]"));
        bad(cfg("[{\"id\":\"deck\"},{\"id\":\"deck\"}]", "[]"));
        bad(cfg("[]", "[{\"label\":\"\",\"keys\":[\"A\"]}]"));
        bad(cfg("[]", "[{\"label\":\"x\",\"keys\":[\"NOPE\"]}]"));
        bad(cfg("[]", "[{\"label\":\"x\",\"keys\":[\"A\",\"B\",\"C\",\"D\",\"E\",\"F\"]}]"));
    }

    @Test
    public void saveLoadPerPcWithDefaultFallback() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        assertEquals(8, DeckMenuConfig.load(ctx, "AAAAAAAA").combos.size());   // built-in defaults
        DeckMenuConfig all = DeckMenuConfig.parse(cfg("[{\"id\":\"stats\",\"isVisible\":false}]", "[]"));
        DeckMenuConfig.save(ctx, DeckMenuConfig.ALL, all);
        assertFalse(DeckMenuConfig.load(ctx, "AAAAAAAA").visible.contains("stats"));
        DeckMenuConfig.save(ctx, "AAAAAAAA", DeckMenuConfig.defaults());
        assertTrue(DeckMenuConfig.load(ctx, "AAAAAAAA").visible.contains("stats"));
        // round trip through JSON keeps everything
        assertEquals(DeckMenuConfig.defaults().toJson().toString(), DeckMenuConfig.parse(DeckMenuConfig.defaults().toJson()).toJson().toString());
    }
}
