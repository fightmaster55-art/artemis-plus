package de.max.sessiondeck.power;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.preference.Preference;

/** Entry in the stream settings. */
public final class PowerPreference extends Preference {
    public PowerPreference(Context c, AttributeSet a) { super(c, a); }

    @Override public CharSequence getSummary() {
        return new PowerConfig(getContext()).homeAssistant() == null ? "Steckdose und Watt-Anzeige über Home Assistant" : "Home Assistant ist verbunden";
    }

    @Override protected void onClick() { getContext().startActivity(new Intent(getContext(), PowerActivity.class)); }
}
