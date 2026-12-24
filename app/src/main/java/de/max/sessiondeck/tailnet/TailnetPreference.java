package de.max.sessiondeck.tailnet;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.preference.Preference;

/** Entry "Tailscale" in the stream settings. */
public final class TailnetPreference extends Preference {
    public TailnetPreference(Context c, AttributeSet a) { super(c, a); }

    @Override public CharSequence getSummary() {
        return Tailnet.isEnabled() ? "An. Artemis+ erreicht den PC ohne VPN auf dem Handy"
                : TailnetStatus.describe(false, new TailnetStatus());
    }

    @Override protected void onClick() { getContext().startActivity(new Intent(getContext(), TailnetActivity.class)); }
}
