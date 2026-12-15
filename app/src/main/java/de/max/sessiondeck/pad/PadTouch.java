package de.max.sessiondeck.pad;

import android.graphics.RectF;
import android.util.SparseArray;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Play mode: each finger binds to the element it went down on and drives it until it lifts. */
final class PadTouch {
    private final PadView v;
    private final SparseArray<PadModel.Element> bound = new SparseArray<>();
    private final Map<PadModel.Element, TrackpadGestures> pads = new HashMap<>();
    private final Map<PadModel.Element, Integer> dirState = new HashMap<>();

    PadTouch(PadView v) { this.v = v; }

    private PadInput in() { return v.host.input(); }

    void onTouch(MotionEvent ev) {
        int a = ev.getActionMasked();
        long t = ev.getEventTime();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = ev.getActionIndex();
                PadModel.Element e = v.profile.at(v.cx(ev.getX(i)), v.cy(ev.getY(i)));
                if (e == null) return;
                if ((e.kind.equals(PadModel.STICK) || e.kind.equals(PadModel.DPAD)) && owned(e)) return;   // one finger per stick
                bound.put(ev.getPointerId(i), e);
                down(e, ev, i, t);
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                List<PadModel.Element> pads = new ArrayList<>();
                for (int i = 0; i < ev.getPointerCount(); i++) {
                    PadModel.Element e = bound.get(ev.getPointerId(i));
                    if (e == null) continue;
                    if (e.kind.equals(PadModel.TRACKPAD)) { if (!pads.contains(e)) pads.add(e); }
                    else if (!e.kind.equals(PadModel.BUTTON)) aim(e, ev.getX(i), ev.getY(i));
                }
                for (PadModel.Element e : pads) { float[] c = centroid(e, ev, -1); this.pads.get(e).move(c[0], c[1], t); }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int i = ev.getActionIndex(), id = ev.getPointerId(i);
                PadModel.Element e = bound.get(id);
                if (e == null) return;
                bound.remove(id);
                up(e, ev, i, t);
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                releaseAll();
                break;
        }
        v.invalidate();
    }

    private boolean owned(PadModel.Element e) {
        for (int k = 0; k < bound.size(); k++) if (bound.valueAt(k) == e) return true;
        return false;
    }

    private int fingersOn(PadModel.Element e) {
        int n = 0;
        for (int k = 0; k < bound.size(); k++) if (bound.valueAt(k) == e) n++;
        return n;
    }

    /** Centroid of the fingers bound to e, relative to its rect, skipping pointer index `skip`. */
    private float[] centroid(PadModel.Element e, MotionEvent ev, int skip) {
        RectF b = v.rect(e);
        float sx = 0, sy = 0; int n = 0;
        for (int i = 0; i < ev.getPointerCount(); i++) {
            if (i == skip || bound.get(ev.getPointerId(i)) != e) continue;
            sx += ev.getX(i); sy += ev.getY(i); n++;
        }
        return n == 0 ? new float[]{0, 0} : new float[]{sx / n - b.left, sy / n - b.top};
    }

    private void down(PadModel.Element e, MotionEvent ev, int i, long t) {
        switch (e.kind) {
            case PadModel.TRACKPAD: {
                TrackpadGestures g = pads.get(e);
                if (g == null) { g = new TrackpadGestures(new PadSink(in().out()), v.cell * 0.5f, v.cell * 0.6f); pads.put(e, g); }
                g.configure(v.rect(e).width(), e.sens, e.gestures);
                v.pressed.add(e);
                float[] c = centroid(e, ev, -1);
                g.down(c[0], c[1], fingersOn(e), t);
                break;
            }
            case PadModel.STICK:
            case PadModel.DPAD:
                aim(e, ev.getX(i), ev.getY(i));
                break;
            default:
                pressButton(e, true);
        }
    }

    private void up(PadModel.Element e, MotionEvent ev, int i, long t) {
        switch (e.kind) {
            case PadModel.TRACKPAD: {
                int left = fingersOn(e);
                TrackpadGestures g = pads.get(e);
                if (left > 0) { float[] c = centroid(e, ev, i); g.down(c[0], c[1], left, t); }   // re-anchor so the jump is not a move
                g.up(left, t);
                if (left == 0) v.pressed.remove(e);
                break;
            }
            case PadModel.STICK:
            case PadModel.DPAD:
                center(e);
                break;
            default:
                pressButton(e, false);
        }
    }

    void pressButton(PadModel.Element e, boolean down) {
        PadAction a = PadAction.parse(e.action);
        if (e.toggle) {
            if (!down) return;
            if (v.latched.remove(e)) in().press(a, false);
            else { v.latched.add(e); in().press(a, true); }
            v.host.haptic();
            return;
        }
        if (down) { v.pressed.add(e); in().press(a, true); v.host.haptic(); }
        else { in().press(a, false); v.pressed.remove(e); releaseOneShots(); }
    }

    /** Latched modifier keys (Shift, Strg, Alt, Win) act once: they let go after the next key. */
    private void releaseOneShots() {
        List<PadModel.Element> done = new ArrayList<>();
        for (PadModel.Element l : v.latched) {
            PadAction a = PadAction.parse(l.action);
            if (a.type == PadAction.Type.KEY && KeyNames.isModifier(a.arg)) { in().press(a, false); done.add(l); }
        }
        v.latched.removeAll(done);
    }

    private void aim(PadModel.Element e, float px, float py) {
        RectF b = v.rect(e);
        float dx = px - b.centerX(), dy = py - b.centerY(), rad = Math.min(b.width(), b.height()) / 2;
        v.knobs.put(e, new float[]{dx, dy});
        if (e.kind.equals(PadModel.STICK) && !e.target.equals("keys")) {
            float[] vec = StickMath.vector(dx, dy, rad * 0.8f, 0.08f);
            in().stick(e.target.equals("rs"), vec[0], vec[1]);
        } else {
            setDirs(e, StickMath.dirs(dx, dy, rad, e.kind.equals(PadModel.DPAD) ? 0.2f : 0.3f));
        }
    }

    private void setDirs(PadModel.Element e, int now) {
        int was = dirState.containsKey(e) ? dirState.get(e) : 0;
        if (was == now || e.dirs == null || e.dirs.length != 4) { dirState.put(e, now); return; }
        for (int bit = 1; bit <= 8; bit <<= 1) {
            boolean w = (was & bit) != 0, n = (now & bit) != 0;
            if (w != n) in().press(PadAction.parse(e.dirs[StickMath.index(bit)]), n);
        }
        if (now != 0 && was == 0) v.host.haptic();
        dirState.put(e, now);
    }

    private void center(PadModel.Element e) {
        v.knobs.remove(e);
        if (e.kind.equals(PadModel.STICK) && !e.target.equals("keys")) in().stick(e.target.equals("rs"), 0, 0);
        else setDirs(e, 0);
    }

    /** Lets go of every held key, button, stick and drag. */
    void releaseAll() {
        if (v.profile != null) {
            for (PadModel.Element e : new ArrayList<>(v.pressed)) if (e.kind.equals(PadModel.BUTTON)) in().press(PadAction.parse(e.action), false);
            for (PadModel.Element e : v.latched) in().press(PadAction.parse(e.action), false);
            for (PadModel.Element e : new ArrayList<>(v.knobs.keySet())) center(e);
        }
        for (TrackpadGestures g : pads.values()) g.cancel();
        bound.clear();
        v.pressed.clear(); v.latched.clear(); v.knobs.clear(); dirState.clear();
        if (v.host.input() != null) v.host.input().releaseGamepad();
        v.invalidate();
    }

    /** Trackpad gestures to pad output. */
    static final class PadSink implements TrackpadGestures.Sink {
        final PadOutput o;
        PadSink(PadOutput o) { this.o = o; }
        public void move(int dx, int dy) { o.mouseMove(dx, dy); }
        public void button(int b, boolean d) { o.mouseButton(b, d); }
        public void scroll(int c) { o.scroll(c); }
        public void hScroll(int c) { o.hScroll(c); }
        public void profile(String w) { o.profile(w); }
    }
}
