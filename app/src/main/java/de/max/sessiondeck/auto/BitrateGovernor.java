package de.max.sessiondeck.auto;

/**
 * Picks the encoder bitrate of a running stream from one sample per second. Pure logic, no Android types.
 *
 * Cuts fast, climbs slowly: lost frames cut hard; a growing network delay or a slow decoder cut gently, and only as long
 * as cutting helps. After trouble it returns to the last good rate first and probes above it with a growing pause.
 * The idea of dropping "soft" cuts that change nothing comes from Nightjar's controller (GPLv3).
 */
public final class BitrateGovernor {
    /** One second of the stream. Negative numbers mean "unknown". */
    public static final class Sample {
        public long nowMs;
        public int frames, lost;          // frames the host sent in this second, and those that never arrived whole
        public float rttMs = -1;          // control channel round trip
        public float decodeMs = -1;
        public float receivedKbps = -1;   // everything the app received
        public boolean poorWarning;       // Artemis' own "slow connection" state
        public int thermal;               // PowerManager.THERMAL_STATUS_*
    }

    static final int MIN_FRAMES = 24, MIN_LOST = 5;    // a still picture sends few frames; one lost there says nothing
    static final long CALM_MS = 10_000, RAISE_WAIT_MIN = 10_000, RAISE_WAIT_MAX = 120_000, SOFT_PAUSE_MS = 60_000;
    static final int RTT_WINDOW = 120;                 // seconds the lowest delay is remembered

    int ceiling, floor;            // the host may lower them, see applied()
    final float frameMs;
    int current;
    long lastChange, calmSince = -1, softPauseUntil, raiseWait = RAISE_WAIT_MIN;
    int hardRun, softRun, busyCalm;
    int confirmed;                 // last rate that ran CALM_MS under load without trouble, 0 = none yet
    int goal;                      // rate to return to after a cut
    int raisedFrom;                // rate before the last raise, 0 once that raise has proved itself
    float severityAtCut = -1;
    int uselessCuts, beforeSoftCuts;
    int stepPercent = 10;          // of the next raise above known ground; grows while raises work
    boolean everCut;
    String reason = "";
    final float[] rtts = new float[RTT_WINDOW];
    int rttCount;

    public BitrateGovernor(int ceilingKbps, int startKbps, int floorKbps, float fps, long nowMs) {
        ceiling = Math.max(500, ceilingKbps);
        floor = Math.min(ceiling, Math.max(500, floorKbps));
        current = clamp(startKbps);
        goal = current;
        frameMs = 1000f / Math.max(1f, fps);
        lastChange = nowMs;
    }

    public int current() { return current; }
    public int ceiling() { return ceiling; }
    public String reason() { return reason; }
    int clamp(int kbps) { return Math.max(floor, Math.min(ceiling, kbps)); }

    /** What the next stream on this network should start with, 0 if this one was too short or idle to tell. */
    public int learned() { return confirmed > 0 ? confirmed : everCut ? current : 0; }

    /** A delay measured before the video starts is the best estimate of the empty line. */
    public void baseRtt(float rttMs) { if (rttMs > 0) rtts[rttCount++ % RTT_WINDOW] = rttMs; }

    float queueMs(float rtt) {
        if (rtt <= 0) return -1;
        baseRtt(rtt);
        float min = Float.MAX_VALUE;
        for (int i = 0; i < Math.min(rttCount, RTT_WINDOW); i++) min = Math.min(min, rtts[i]);
        return rtt - min;
    }

    /** Returns the rate to request from the host, or 0 to leave it. Call {@link #applied} with the host's answer. */
    public int sample(Sample s) {
        float queue = queueMs(s.rttMs), base = s.rttMs - queue;
        boolean judged = s.frames >= MIN_FRAMES || s.lost >= MIN_LOST;
        float loss = judged && s.frames > 0 ? 100f * s.lost / s.frames : 0;
        boolean hard = s.poorWarning || loss >= 3;
        // how far the soft signals are above what is still fine; 1 = at the limit
        float severity = Math.max(queue / Math.max(30, base * 0.3f), judged ? s.decodeMs / (frameMs * 1.25f) : 0);
        boolean soft = severity >= 1 && s.nowMs >= softPauseUntil;
        long since = s.nowMs - lastChange;

        if (hard) {
            calmSince = -1; busyCalm = 0; softRun = 0;
            if (++hardRun < 2 && loss < 10 || since < 2000) return 0;
            uselessCuts = 0; severityAtCut = -1;
            int to = backFromRaise(s.nowMs);
            if (to == 0) to = current * (loss >= 10 ? 60 : 75) / 100;
            return cut(to, s.poorWarning && loss < 3 ? "Verbindung schwach" : Math.round(loss) + " % Bildverlust");
        }
        hardRun = 0;
        if (soft) {
            calmSince = -1; busyCalm = 0;
            if (++softRun < 3 || since < 4000) return 0;
            int to = backFromRaise(s.nowMs);
            if (to == 0) {
                if (severityAtCut < 0) beforeSoftCuts = current;
                else if (severity > severityAtCut * 0.85f && ++uselessCuts >= 2) {
                    // the delay does not follow the bitrate: give the picture back and look away for a while
                    softPauseUntil = s.nowMs + SOFT_PAUSE_MS;
                    severityAtCut = -1; uselessCuts = 0; softRun = 0;
                    reason = "Verzögerung unabhängig von der Bitrate";
                    return change(beforeSoftCuts);
                }
                to = current * 85 / 100;
            }
            severityAtCut = severity;
            return cut(to, queue >= Math.max(30, base * 0.3f) ? "Verzögerung +" + Math.round(queue) + " ms" : "Gerät dekodiert zu langsam");
        }
        softRun = 0;
        if (s.thermal >= 3) {          // SEVERE: less data to decode, but never below half
            calmSince = -1; busyCalm = 0;
            return since >= 30_000 ? cut(Math.max(ceiling / 2, current * 80 / 100), "Gerät heiß") : 0;
        }

        // An idle desktop needs a fraction of the rate and proves nothing about a higher one.
        boolean busy = judged && (s.receivedKbps < 0 || s.receivedKbps >= current * 0.5f);
        if (calmSince < 0) calmSince = s.nowMs;
        if (busy) busyCalm++;
        long calm = s.nowMs - calmSince;
        if (calm < CALM_MS || since < CALM_MS) return 0;
        if (busyCalm * 1000L >= CALM_MS) {
            confirmed = current;
            if (raisedFrom > 0) { raisedFrom = 0; raiseWait = RAISE_WAIT_MIN; stepPercent = Math.min(25, stepPercent + 5); }
            severityAtCut = -1; uselessCuts = 0;
        }
        if (s.thermal >= 2 || calm < raiseWait || since < raiseWait) return 0;
        if (current < goal) { reason = "erholt sich"; return raise(current + Math.max(500, (goal - current + 1) / 2), goal); }
        if (busyCalm * 1000L < CALM_MS) return 0;
        reason = "Leitung hat Reserve";
        return raise(current + Math.max(500, current * stepPercent / 100), ceiling);
    }

    // The last raise brought the trouble: go back to where it was fine, and wait longer before the next try.
    int backFromRaise(long now) {
        if (raisedFrom <= 0 || raisedFrom >= current || now - lastChange > 2 * CALM_MS) { raisedFrom = 0; return 0; }
        int to = raisedFrom;
        raisedFrom = 0;
        goal = to;
        raiseWait = Math.min(RAISE_WAIT_MAX, raiseWait * 2);
        return to;
    }

    int cut(int to, String why) {
        everCut = true;
        stepPercent = 10;
        // what ran fine is worth returning to; an unproven rate only half
        if (goal > to) goal = confirmed > to ? Math.min(goal, confirmed) : (to + Math.min(goal, current)) / 2;
        reason = why;
        return change(to);
    }

    int raise(int to, int max) {
        int from = current, r = change(Math.min(to, max));
        if (r > from) raisedFrom = from;
        return r;
    }

    int change(int to) { int r = clamp(to); return r == current ? 0 : r; }

    /** The host's answer. A host with its own cap answers with less than requested; do not ask beyond it again. */
    public void applied(int requested, int kbps, long nowMs) {
        if (kbps < requested) { ceiling = Math.max(1, kbps); floor = Math.min(floor, ceiling); goal = Math.min(goal, ceiling); }
        if (kbps <= current) raisedFrom = 0;
        else goal = Math.max(goal, kbps);
        current = Math.max(1, kbps);
        lastChange = nowMs;
        calmSince = -1; busyCalm = 0; hardRun = 0; softRun = 0;
    }
}
