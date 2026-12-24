package de.max.sessiondeck.tailnet;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatButton;

/** Opens the Tailscale screen; complete in itself, so a layout only has to contain it. */
public final class TailnetButton extends AppCompatButton {
    public TailnetButton(Context c, AttributeSet a) {
        super(c, a);
        setOnClickListener(v -> c.startActivity(new Intent(c, TailnetActivity.class)));
    }
}
