package de.max.sessiondeck;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@RunWith(RobolectricTestRunner.class)
public class DeckSettingsSearchTest {

    static Preference pref(Context c, String key, String title, PreferenceCategory into) {
        Preference p = new CheckBoxPreference(c);
        p.setKey(key);
        p.setTitle(title);
        into.addPreference(p);
        return p;
    }

    @Test
    public void filtersExpandsAndRestores() {
        Context c = ApplicationProvider.getApplicationContext();
        PreferenceScreen screen = new PreferenceManager(c).createPreferenceScreen(c);
        PreferenceCategory video = new PreferenceCategory(c), audio = new PreferenceCategory(c);
        video.setTitle("Video"); audio.setTitle("Audio");
        screen.addPreference(video); screen.addPreference(audio);
        video.setInitialExpandedChildrenCount(1);
        Preference res = pref(c, "res", "Auflösung", video), bitrate = pref(c, "bitrate", "Video-Bitrate", video),
                hidden = pref(c, "hdr", "HDR Bitrate", video), mute = pref(c, "mute", "Stumm", audio);
        hidden.setVisible(false);   // hidden by Artemis because the device cannot do it

        DeckSettingsSearch s = new DeckSettingsSearch(null);
        s.snapshot(screen);
        s.apply(screen, "bitrate", false);
        assertTrue(bitrate.isVisible());
        assertFalse(res.isVisible());
        assertFalse(hidden.isVisible());            // stays hidden even though it matches
        assertFalse(audio.isVisible());             // nothing matched in the section
        assertEquals(Integer.MAX_VALUE, video.getInitialExpandedChildrenCount());

        s.apply(screen, "audio", false);            // a matching section title shows all of it
        assertTrue(audio.isVisible());
        assertTrue(mute.isVisible());

        s.restore();
        assertTrue(res.isVisible());
        assertTrue(audio.isVisible());
        assertFalse(hidden.isVisible());
        assertEquals(1, video.getInitialExpandedChildrenCount());
    }
}
