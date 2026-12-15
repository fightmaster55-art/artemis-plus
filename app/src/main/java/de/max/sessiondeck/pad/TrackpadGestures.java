package de.max.sessiondeck.pad;

/**
 * Trackpad gesture logic, free of Android types so it runs in JVM tests.
 * 1 finger: move with acceleration; tap = left click; tap then hold = drag.
 * 2 fingers: scroll; tap = right click. 3 fingers: tap = right click.
 * A fast horizontal swipe that starts at the left/right edge switches the profile.
 */
public final class TrackpadGestures {
    public interface Sink {
        void move(int dx, int dy);
        void button(int button, boolean down);   // 1 left, 3 right
        void scroll(int clicks);
        void hScroll(int clicks);
        void profile(String which);             // next / prev
    }

    static final long TAP_MS = 220, DRAG_GAP_MS = 260, SWIPE_MS = 450;

    private final Sink sink;
    private final float slop, scrollStep;
    private float width;
    private float sens = 1f;
    private boolean gestures = true;

    private int maxFingers, fingers;
    private long downAt, lastTapAt = -10_000;
    private float startX, startY, lastX, lastY, travel;
    private float scrollAccY, scrollAccX, restX, restY;
    private boolean dragging, scrolled, edgeStart;
    private long lastMoveAt;

    /** slop: max finger travel of a tap in px; scrollStep: px per wheel click. */
    public TrackpadGestures(Sink sink, float slop, float scrollStep) {
        this.sink = sink; this.slop = slop; this.scrollStep = scrollStep;
    }

    public void configure(float width, float sens, boolean gestures) { this.width = width; this.sens = sens; this.gestures = gestures; }

    /** x, y: centroid of all fingers in px relative to the pad; count: fingers now down. */
    public void down(float x, float y, int count, long t) {
        if (fingers == 0) {
            maxFingers = 0; downAt = t; travel = 0; scrolled = false;
            startX = x; startY = y;
            edgeStart = gestures && width > 0 && (x < width * 0.08f || x > width * 0.92f);
            if (t - lastTapAt < DRAG_GAP_MS) { dragging = true; sink.button(1, true); }
        }
        fingers = count;
        maxFingers = Math.max(maxFingers, count);
        lastX = x; lastY = y; lastMoveAt = t;
        scrollAccX = scrollAccY = 0;
    }

    public void move(float x, float y, long t) {
        float dx = x - lastX, dy = y - lastY;
        lastX = x; lastY = y;
        travel += Math.abs(dx) + Math.abs(dy);
        long dt = Math.max(1, t - lastMoveAt);
        lastMoveAt = t;
        if (fingers >= 2 && gestures && !dragging) {
            scrollAccY += dy; scrollAccX += dx;
            while (Math.abs(scrollAccY) >= scrollStep) {
                int dir = scrollAccY > 0 ? 1 : -1;   // fingers down pulls the page down: wheel up
                sink.scroll(dir);
                scrollAccY -= dir * scrollStep;
                scrolled = true;
            }
            while (Math.abs(scrollAccX) >= scrollStep * 1.5f) {
                int dir = scrollAccX > 0 ? -1 : 1;
                sink.hScroll(dir);
                scrollAccX += dir * scrollStep * 1.5f;
                scrolled = true;
            }
            return;
        }
        if (fingers >= 2) return;
        float speed = (Math.abs(dx) + Math.abs(dy)) / dt;           // px per ms
        float accel = Math.max(0.6f, Math.min(3f, 0.6f + speed * 0.8f));
        float fx = dx * sens * accel + restX, fy = dy * sens * accel + restY;
        int ix = (int) fx, iy = (int) fy;
        restX = fx - ix; restY = fy - iy;                           // keep sub-pixel rest for slow, precise moves
        if (ix != 0 || iy != 0) sink.move(ix, iy);
    }

    /** count: fingers still down after this one lifted. */
    public void up(int count, long t) {
        fingers = count;
        if (count > 0) return;
        long held = t - downAt;
        if (dragging) { dragging = false; sink.button(1, false); lastTapAt = -10_000; return; }
        float dx = lastX - startX, dy = lastY - startY;
        if (edgeStart && maxFingers == 1 && held < SWIPE_MS && Math.abs(dx) > width * 0.35f && Math.abs(dy) < Math.abs(dx) / 2) {
            sink.profile(dx < 0 ? "next" : "prev");
            return;
        }
        if (held < TAP_MS && travel < slop * maxFingers && !scrolled) {
            if (maxFingers == 1) { sink.button(1, true); sink.button(1, false); lastTapAt = t; }
            else if (gestures) { sink.button(3, true); sink.button(3, false); }
        }
    }

    public boolean dragging() { return dragging; }

    /** Ends a running drag, e.g. when the pad hides. */
    public void cancel() {
        if (dragging) sink.button(1, false);
        dragging = false; fingers = 0;
    }
}
