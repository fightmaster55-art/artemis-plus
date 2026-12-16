package de.max.sessiondeck.pad;

import android.view.HapticFeedbackConstants;
import android.view.View;

import com.limelight.Game;
import com.limelight.binding.input.ControllerHandler;

/** Pad output into the running stream, through the same Game methods Artemis' own on-screen controls use. */
final class GamePadOutput implements PadOutput {
    private final Game g;
    private final View haptics;
    private final PadController ctl;

    GamePadOutput(Game g, View haptics, PadController ctl) { this.g = g; this.haptics = haptics; this.ctl = ctl; }

    @Override
    public void key(int code, boolean down) {
        if (!g.connected || code <= 0) return;
        if (code >= KeyNames.RAW_VK) g.deckRawKey(down, (short) (code - KeyNames.RAW_VK));
        else g.keyboardEvent(down, (short) code);
    }

    @Override public void mouseButton(int button, boolean down) { if (g.connected) g.mouseButtonEvent(button, down); }

    @Override public void mouseMove(int dx, int dy) { if (g.connected) g.mouseMove(dx, dy); }

    @Override public void scroll(int clicks) { if (g.connected) g.mouseVScroll((byte) clicks); }

    @Override public void hScroll(int clicks) { if (g.connected) g.mouseHScroll((byte) clicks); }

    @Override
    public void gamepad(int buttons, short lx, short ly, short rx, short ry, byte lt, byte rt) {
        ControllerHandler h = g.deckControllerHandler();
        if (!g.connected || h == null) return;
        ControllerHandler.deckPadGamepad = true;   // announce controller 1 to the host from now on
        h.reportOscState(buttons, lx, ly, rx, ry, lt, rt);
    }

    @Override public void profile(String which) { ctl.switchProfile(which); }

    @Override public void haptic() { haptics.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }
}
