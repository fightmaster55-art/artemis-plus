package de.max.sessiondeck.pairing;

import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatButton;

/** Opens the scanner; complete in itself, so a layout only has to contain it. */
public final class QrButton extends AppCompatButton {
    public QrButton(Context c, AttributeSet a) {
        super(c, a);
        setOnClickListener(v -> c.startActivity(new Intent(c, QrPairActivity.class)));
    }
}
