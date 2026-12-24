package de.max.sessiondeck.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.preference.PreferenceManager;

import com.limelight.Game;

/** Three-finger tap on the picture: opens (or closes) the keyboard chosen in the settings, in every mouse mode. */
public final class KeyboardTap {
    public static final String PREF = "deck_three_finger";
    public static final String[] VALUES = {"pad", "android", "full", "off"};
    public static final String[] NAMES = {"Deck-Pad", "Android-Tastatur", "Artemis-Tastatur", "Aus"};

    private final Game game;
    private final ThreeFingerTap tap;

    public KeyboardTap(Game game) {
        this.game = game;
        // fingers roll while tapping, three at once more than one: well above the system's click slop
        this.tap = new ThreeFingerTap(ViewConfiguration.get(game).getScaledTouchSlop() * 3f);
    }

    public static String target(Context c) {
        String v = PreferenceManager.getDefaultSharedPreferences(c).getString(PREF, VALUES[0]);
        for (String k : VALUES) if (k.equals(v)) return v;
        return VALUES[0];
    }

    public static String targetName(Context c) {
        String v = target(c);
        for (int i = 0; i < VALUES.length; i++) if (VALUES[i].equals(v)) return NAMES[i];
        return NAMES[0];
    }

    /** True: the event belongs to the tap. cancelTouch takes back what the first two fingers already sent to the PC. */
    public boolean touch(MotionEvent e, Runnable cancelTouch) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: tap.down(e.getX(), e.getY(), e.getEventTime()); return false;
            case MotionEvent.ACTION_POINTER_DOWN: tap.pointerDown(xs(e), ys(e), e.getEventTime()); break;
            case MotionEvent.ACTION_MOVE: tap.move(xs(e), ys(e)); break;
            case MotionEvent.ACTION_CANCEL: tap.cancel(); return false;
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                boolean palm = (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0;
                if (palm) tap.cancel();
                else if (tap.up(e.getEventTime()) && !target(game).equals("off")) { cancelTouch.run(); open(); }
                break;
        }
        return tap.swallowing() && !target(game).equals("off");
    }

    private void open() {
        String t = target(game);
        if (t.equals("full")) game.toggleFullKeyboard();
        else if (t.equals("android") || game.isOnExternalDisplay()) game.toggleKeyboard();   // the pad lives on the device screen only
        else game.deckTogglePad();
    }

    private static float[] xs(MotionEvent e) { float[] a = new float[e.getPointerCount()]; for (int i = 0; i < a.length; i++) a[i] = e.getX(i); return a; }
    private static float[] ys(MotionEvent e) { float[] a = new float[e.getPointerCount()]; for (int i = 0; i < a.length; i++) a[i] = e.getY(i); return a; }
}
