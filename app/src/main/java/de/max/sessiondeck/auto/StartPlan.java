package de.max.sessiondeck.auto;

/** Bitrate, size, frame rate and codec a stream starts with. Pure logic, no Android types. */
public final class StartPlan {
    public enum Codec { H264, HEVC, AV1 }

    /** Encoder bitrate = 80 % of the bitrate setting; the rest is the host's error correction. */
    public static final float ENCODER_SHARE = 0.8f;

    public int width, height, kbps;     // kbps as in Artemis' setting, error correction included
    public float fps;
    public boolean preferAv1;
    public boolean reduced;             // smaller or slower than the settings say

    /** Encoder bitrate below which a moving picture of this size falls apart. */
    public static int minimumKbps(int w, int h, float fps, Codec c) {
        float bitsPerPixel = c == Codec.AV1 ? 0.026f : c == Codec.HEVC ? 0.030f : 0.042f;
        return Math.max(1000, Math.round(w * (float) h * fps * bitsPerPixel / 1000));
    }

    /**
     * @param ceilingKbps the bitrate setting for this network, never exceeded
     * @param learnedKbps what an earlier stream to this PC on this kind of network could hold (same unit), 0 = nothing known
     * @param mayResize   also size, frame rate and codec, not only the bitrate
     */
    public static StartPlan of(int w, int h, float fps, int ceilingKbps, int learnedKbps, Codec codec, boolean mayUseAv1, boolean mayResize) {
        StartPlan p = new StartPlan();
        p.width = w; p.height = h; p.fps = fps;
        p.kbps = learnedKbps > 0 ? Math.min(ceilingKbps, learnedKbps) : ceilingKbps;
        if (!mayResize) return p;
        int budget = Math.round(p.kbps * ENCODER_SHARE);
        // AV1 pays off when bits are scarce; with plenty the default codec stays
        if (mayUseAv1 && budget < 4 * minimumKbps(w, h, fps, Codec.HEVC)) { p.preferAv1 = true; codec = Codec.AV1; }
        // Only a line known to be slow costs sharpness, a small setting alone does not.
        if (learnedKbps <= 0 || learnedKbps >= ceilingKbps) return p;
        if (budget < minimumKbps(p.width, p.height, p.fps, codec) && p.fps > 60) { p.fps = 60; p.reduced = true; }
        for (float scale : new float[]{0.75f, 0.5f}) {
            if (budget >= minimumKbps(p.width, p.height, p.fps, codec)) break;
            int nw = even(w * scale), nh = even(h * scale);
            if (Math.min(nw, nh) < 700) break;
            p.width = nw; p.height = nh; p.reduced = true;
        }
        return p;
    }

    static int even(float v) { return Math.round(v / 2) * 2; }

    /**
     * What to remember when the host cannot change a running stream: the start rate was too much, fine, or unknown.
     * @param poorSeconds seconds with trouble out of {@code seconds}
     */
    public static int learnFromFixed(int startKbps, int seconds, int poorSeconds) {
        if (poorSeconds >= 5 && poorSeconds * 10 >= seconds) return Math.max(1000, startKbps * 70 / 100);
        if (seconds >= 120 && poorSeconds * 100 < seconds) return startKbps * 115 / 100;
        return 0;
    }
}
