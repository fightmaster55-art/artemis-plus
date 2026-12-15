package de.max.sessiondeck.pad;

/**
 * Turns pad actions into output calls and keeps the virtual gamepad state, so several fields
 * (sticks, buttons, paddles, triggers) combine into one controller.
 */
public final class PadInput {
    private final PadOutput out;
    private int buttons;
    private short lx, ly, rx, ry;
    private byte lt, rt;
    private boolean gamepadUsed;

    public PadInput(PadOutput out) { this.out = out; }

    public PadOutput out() { return out; }

    public boolean gamepadUsed() { return gamepadUsed; }

    public void press(PadAction a, boolean down) {
        switch (a.type) {
            case KEY: out.key(KeyNames.code(a.arg), down); break;
            case COMBO:
                if (down) for (String k : a.keys) out.key(KeyNames.code(k), true);
                else for (int i = a.keys.length - 1; i >= 0; i--) out.key(KeyNames.code(a.keys[i]), false);
                break;
            case MOUSE: out.mouseButton(mouseButton(a.arg), down); break;
            case WHEEL: if (down) out.scroll(a.arg.equals("up") ? 1 : -1); break;
            case PAD: padButton(PadAction.PAD.get(a.arg), down); break;
            case PROFILE: if (down) out.profile(a.arg); break;
            default: break;
        }
    }

    static int mouseButton(String b) {
        switch (b) { case "middle": return 2; case "right": return 3; case "back": return 4; case "forward": return 5; default: return 1; }
    }

    private void padButton(int flag, boolean down) {
        if (flag == PadAction.LT) lt = down ? (byte) 0xFF : 0;
        else if (flag == PadAction.RT) rt = down ? (byte) 0xFF : 0;
        else buttons = down ? buttons | flag : buttons & ~flag;
        sendPad();
    }

    /** Analog stick in -1..1, y up positive (Xinput convention). */
    public void stick(boolean right, float x, float y) {
        short sx = axis(x), sy = axis(y);
        if (right) { rx = sx; ry = sy; } else { lx = sx; ly = sy; }
        sendPad();
    }

    static short axis(float v) {
        float c = Math.max(-1f, Math.min(1f, v));
        return (short) Math.round(c * 32767);
    }

    private void sendPad() {
        gamepadUsed = true;
        out.gamepad(buttons, lx, ly, rx, ry, lt, rt);
    }

    /** Lets go of everything the gamepad holds, e.g. when the pad hides mid-press. */
    public void releaseGamepad() {
        if (!gamepadUsed) return;
        buttons = 0; lx = ly = rx = ry = 0; lt = rt = 0;
        out.gamepad(0, (short) 0, (short) 0, (short) 0, (short) 0, (byte) 0, (byte) 0);
    }
}
