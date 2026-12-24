package de.max.sessiondeck.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class AutoTuneTest {
    final Context ctx = ApplicationProvider.getApplicationContext();

    // Game attached to its intent, onCreate not run
    Game game() { return Robolectric.buildActivity(Game.class, new Intent(ctx, Game.class).putExtra(Game.EXTRA_PC_UUID, "PC1")).get(); }

    PreferenceConfiguration prefs() {
        PreferenceConfiguration p = PreferenceConfiguration.readPreferences(ctx);
        p.width = 2256; p.height = 2504; p.fps = 120; p.bitrate = p.meteredBitrate = 60_000;
        p.videoFormat = PreferenceConfiguration.FormatOption.AUTO;
        return p;
    }

    void learned(int kbps) {
        ctx.getSharedPreferences(AutoTune.STORE, 0).edit().putInt("PC1|" + AutoTune.network(ctx), kbps).commit();
    }

    @Test public void firstStreamKeepsTheSettings() {
        PreferenceConfiguration p = prefs();
        AutoTune a = new AutoTune(game(), p);
        assertEquals(60_000, p.bitrate); assertEquals(2256, p.width); assertEquals(120f, p.fps, 0);
        assertEquals(ctx.getString(R.string.deck_auto_waiting), a.label());
    }

    @Test public void learnedSlowLineShapesTheStart() {
        learned(6_500);
        PreferenceConfiguration p = prefs();
        new AutoTune(game(), p);
        assertEquals(6_500, p.bitrate); assertEquals(6_500, p.meteredBitrate);
        assertEquals(1692, p.width); assertEquals(1878, p.height); assertEquals(60f, p.fps, 0);
    }

    @Test public void offChangesNothing() {
        learned(6_500);
        PreferenceManager.getDefaultSharedPreferences(ctx).edit().putString(AutoTune.PREF, "off").commit();
        PreferenceConfiguration p = prefs();
        AutoTune a = new AutoTune(game(), p);
        assertEquals(60_000, p.bitrate); assertEquals(2256, p.width);
        assertNull(a.label());
    }

    @Test public void settingListsMatch() {
        assertEquals(ctx.getResources().getStringArray(R.array.deck_auto_tune_names).length,
                ctx.getResources().getStringArray(R.array.deck_auto_tune_values).length);
        assertTrue(ctx.getString(R.string.deck_auto_reduced, 1692, 1878, 60, 6.5f).contains("1692"));
    }
}
