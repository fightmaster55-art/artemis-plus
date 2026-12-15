package de.max.sessiondeck.pad;

/** Where pad input goes: the stream connection in the app, a recorder in tests. */
public interface PadOutput {
    void key(int androidKeyCode, boolean down);
    /** button: 1 left, 2 middle, 3 right, 4 back, 5 forward (EvdevListener numbering). */
    void mouseButton(int button, boolean down);
    void mouseMove(int dx, int dy);
    /** Positive scrolls up, in wheel clicks. */
    void scroll(int clicks);
    void hScroll(int clicks);
    void gamepad(int buttons, short lx, short ly, short rx, short ry, byte lt, byte rt);
    void profile(String which);
    void haptic();
}
