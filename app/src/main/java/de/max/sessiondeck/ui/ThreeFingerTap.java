package de.max.sessiondeck.ui;

/**
 * Recognises a short tap with exactly three fingers, free of Android types so it runs in JVM tests.
 * Fires when the first finger lifts; swiping, holding or a fourth finger do not count.
 */
public final class ThreeFingerTap {
    static final long LAND_MS = 250, TAP_MS = 450;   // all three down within / lifted within, from the first finger

    private final float slop;
    private final float[] x = new float[3], y = new float[3];
    private long firstAt;
    private boolean armed, swallow;

    /** slop: how far a finger may drift in px and still count as a tap. */
    public ThreeFingerTap(float slop) { this.slop = slop; }

    public void down(float px, float py, long t) {
        firstAt = t;
        armed = swallow = false;
    }

    /** Another finger landed; xs/ys: all fingers now down. */
    public void pointerDown(float[] xs, float[] ys, long t) {
        armed = xs.length == 3 && t - firstAt <= LAND_MS;
        if (armed) for (int i = 0; i < 3; i++) { x[i] = xs[i]; y[i] = ys[i]; }
    }

    public void move(float[] xs, float[] ys) {
        if (!armed || xs.length != 3) return;
        for (int i = 0; i < 3; i++) if (Math.hypot(xs[i] - x[i], ys[i] - y[i]) > slop) armed = false;
    }

    /** A finger lifted. True once per tap; from then on swallowing() until the next touch. */
    public boolean up(long t) {
        boolean tap = armed && t - firstAt <= TAP_MS;
        armed = false;
        if (tap) swallow = true;
        return tap;
    }

    /** The remaining fingers of a recognised tap belong to nobody. */
    public boolean swallowing() { return swallow; }

    public void cancel() { armed = false; }
}
