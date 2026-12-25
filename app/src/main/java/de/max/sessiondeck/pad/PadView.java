package de.max.sessiondeck.pad;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Draws the active profile on its grid and hands touches to the play or the edit logic. */
@SuppressLint("ViewConstructor")
public final class PadView extends View {
    // Deck palette (Catppuccin Mocha), same as DeckMenu
    static final int BASE = 0xff1e1e2e, MANTLE = 0xff181825, S0 = 0xff313244, S1 = 0xff45475a, S2 = 0xff585b70,
            TEXT = 0xffcdd6f4, SUB = 0xffa6adc8, MAUVE = 0xffcba6f7, BLUE = 0xff89b4fa;

    public interface Host {
        PadInput input();
        void haptic();
        void editTap(PadModel.Element e, boolean again);   // again: tapped the already selected element
        void editChanged();
    }

    final Host host;
    PadModel.Profile profile;
    boolean editing;
    PadModel.Element selected;
    int maxHeight = Integer.MAX_VALUE;
    float cell = 1, ox;
    float cw = 1, ch = 1;          // cell width and height; equal unless the profile sets a panel height
    int fixedHeight;               // px from the profile's height setting, 0 = from the grid

    final Set<PadModel.Element> pressed = new HashSet<>();
    final Set<PadModel.Element> latched = new HashSet<>();
    final Map<PadModel.Element, float[]> knobs = new HashMap<>();   // stick/dpad finger offset in px for drawing
    private final PadTouch play;
    private final PadEditTouch edit;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), stroke = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public PadView(Context c, Host host) {
        super(c);
        this.host = host;
        this.play = new PadTouch(this);
        this.edit = new PadEditTouch(this);
        stroke.setStyle(Paint.Style.STROKE);
        text.setColor(TEXT);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        setHapticFeedbackEnabled(true);
    }

    public void setProfile(PadModel.Profile p) {
        play.releaseAll();
        profile = p;
        selected = null;
        requestLayout();
        invalidate();
    }

    public void setEditing(boolean on) {
        play.releaseAll();
        editing = on;
        selected = null;
        invalidate();
    }

    public void releaseAll() { play.releaseAll(); }

    public PadModel.Element selected() { return selected; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        if (profile == null) { setMeasuredDimension(w, 0); return; }
        if (fixedHeight > 0) {
            int h = Math.min(fixedHeight, maxHeight);
            cw = w / (float) profile.cols; ch = h / (float) profile.rows;
            cell = Math.min(cw, ch); ox = 0;
            setMeasuredDimension(w, h);
            return;
        }
        cell = Math.min(w / (float) profile.cols, maxHeight / (float) profile.rows);
        cw = ch = cell;
        ox = (w - cell * profile.cols) / 2f;
        setMeasuredDimension(w, Math.round(cell * profile.rows));
    }

    float cx(float px) { return (px - ox) / cw; }
    float cy(float py) { return py / ch; }

    RectF rect(PadModel.Element e) {
        float in = cell * 0.08f;
        r.set(ox + e.x * cw + in, e.y * ch + in, ox + (e.x + e.w) * cw - in, (e.y + e.h) * ch - in);
        return r;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (profile == null) return;
        if (!profile.overlay) c.drawColor(Color.argb(Math.round(profile.alpha * 2.55f), 0x11, 0x11, 0x1b));
        if (editing) drawGrid(c);
        for (PadModel.Element e : profile.elements) {
            switch (e.kind) {
                case PadModel.TRACKPAD: drawTrackpad(c, e); break;
                case PadModel.STICK: drawStick(c, e); break;
                case PadModel.DPAD: drawDpad(c, e); break;
                default: drawButton(c, e); break;
            }
        }
        if (editing && selected != null) {
            RectF s = rect(selected);
            stroke.setColor(BLUE); stroke.setStrokeWidth(cell * 0.12f);
            c.drawRoundRect(s, cell * 0.3f, cell * 0.3f, stroke);
            fill.setColor(BLUE);
            c.drawCircle(s.right, s.bottom, cell * 0.45f, fill);   // resize handle
        }
    }

    private void drawGrid(Canvas c) {
        fill.setColor(S1);
        float dot = Math.max(1.5f, cell * 0.05f);
        for (int x = 0; x <= profile.cols; x++)
            for (int y = 0; y <= profile.rows; y++) c.drawCircle(ox + x * cw, y * ch, dot, fill);
    }

    private void label(Canvas c, RectF b, String s, int color) {
        if (s == null || s.isEmpty()) return;
        float size = Math.min(b.height() * 0.42f, cell * 1.1f);
        text.setTextSize(size);
        float w = text.measureText(s);
        if (w > b.width() * 0.86f) text.setTextSize(size * b.width() * 0.86f / w);
        text.setColor(color);
        c.drawText(s, b.centerX(), b.centerY() - (text.descent() + text.ascent()) / 2, text);
    }

    private void drawButton(Canvas c, PadModel.Element e) {
        RectF b = rect(e);
        boolean on = pressed.contains(e) || latched.contains(e);
        int face = faceColor(e.action);
        if (face != 0) {   // gamepad face buttons: round, letter in its classic colour
            fill.setColor(on ? face : S0);
            c.drawCircle(b.centerX(), b.centerY(), Math.min(b.width(), b.height()) / 2, fill);
            label(c, b, e.shownLabel(), on ? BASE : face);
            return;
        }
        fill.setColor(on ? MAUVE : S0);
        c.drawRoundRect(b, cell * 0.3f, cell * 0.3f, fill);
        if (latched.contains(e)) { stroke.setColor(TEXT); stroke.setStrokeWidth(cell * 0.06f); c.drawRoundRect(b, cell * 0.3f, cell * 0.3f, stroke); }
        label(c, b, e.shownLabel(), on ? BASE : e.action.equals("none") ? SUB : TEXT);
    }

    static int faceColor(String action) {
        switch (action) {
            case "pad:A": return 0xffa6e3a1;
            case "pad:B": return 0xfff38ba8;
            case "pad:X": return 0xff89b4fa;
            case "pad:Y": return 0xfff9e2af;
            default: return 0;
        }
    }

    private void drawTrackpad(Canvas c, PadModel.Element e) {
        RectF b = rect(e);
        fill.setColor(MANTLE);
        c.drawRoundRect(b, cell * 0.4f, cell * 0.4f, fill);
        stroke.setColor(pressed.contains(e) ? MAUVE : S1); stroke.setStrokeWidth(cell * 0.06f);
        c.drawRoundRect(b, cell * 0.4f, cell * 0.4f, stroke);
        if (editing || e.label != null) label(c, b, e.label != null ? e.label : "Trackpad", SUB);
    }

    private void drawStick(Canvas c, PadModel.Element e) {
        RectF b = rect(e);
        float rad = Math.min(b.width(), b.height()) / 2;
        fill.setColor(S0);
        c.drawCircle(b.centerX(), b.centerY(), rad, fill);
        float[] k = knobs.get(e);
        float kx = b.centerX(), ky = b.centerY();
        if (k != null) {
            float len = (float) Math.hypot(k[0], k[1]), max = rad * 0.55f;
            float f = len > max ? max / len : 1;
            kx += k[0] * f; ky += k[1] * f;
        }
        fill.setColor(k != null ? MAUVE : S2);
        c.drawCircle(kx, ky, rad * 0.42f, fill);
        String l = e.shownLabel();
        if (e.target.equals("keys") && e.dirs != null && (e.label == null || e.label.isEmpty())) l = dirsLabel(e.dirs);
        label(c, new RectF(kx - rad * 0.4f, ky - rad * 0.3f, kx + rad * 0.4f, ky + rad * 0.3f), l, k != null ? BASE : TEXT);
    }

    static String dirsLabel(String[] dirs) {
        StringBuilder b = new StringBuilder();
        for (int i : new int[]{0, 2, 1, 3}) b.append(PadAction.parse(dirs[i]).label());   // reads W A S D
        return b.length() > 6 ? "" : b.toString();
    }

    private void drawDpad(Canvas c, PadModel.Element e) {
        RectF b = rect(e);
        float t = Math.min(b.width(), b.height()) / 3;
        float[] k = knobs.get(e);
        int on = k == null ? 0 : StickMath.dirs(k[0], k[1], Math.min(b.width(), b.height()) / 2, 0.25f);
        RectF arm = new RectF();
        int[] bits = {StickMath.UP, StickMath.DOWN, StickMath.LEFT, StickMath.RIGHT};
        for (int i = 0; i < 4; i++) {
            switch (i) {
                case 0: arm.set(b.centerX() - t / 2, b.top, b.centerX() + t / 2, b.centerY() - t / 2); break;
                case 1: arm.set(b.centerX() - t / 2, b.centerY() + t / 2, b.centerX() + t / 2, b.bottom); break;
                case 2: arm.set(b.left, b.centerY() - t / 2, b.centerX() - t / 2, b.centerY() + t / 2); break;
                default: arm.set(b.centerX() + t / 2, b.centerY() - t / 2, b.right, b.centerY() + t / 2); break;
            }
            boolean lit = (on & bits[i]) != 0;
            fill.setColor(lit ? MAUVE : S0);
            c.drawRoundRect(arm, t * 0.2f, t * 0.2f, fill);
            if (e.dirs != null && e.dirs.length == 4 && !e.dirs[i].startsWith("pad:")) label(c, arm, PadAction.parse(e.dirs[i]).label(), lit ? BASE : TEXT);
        }
        fill.setColor(S0);
        c.drawRect(b.centerX() - t / 2, b.centerY() - t / 2, b.centerX() + t / 2, b.centerY() + t / 2, fill);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (profile == null) return false;
        // overlay: a touch between the fields belongs to the picture below
        if (profile.overlay && !editing && ev.getActionMasked() == MotionEvent.ACTION_DOWN && profile.at(cx(ev.getX()), cy(ev.getY())) == null) return false;
        if (editing) edit.onTouch(ev); else play.onTouch(ev);
        return true;
    }
}
