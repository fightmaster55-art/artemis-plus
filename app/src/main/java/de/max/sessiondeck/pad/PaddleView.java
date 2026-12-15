package de.max.sessiondeck.pad;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.SparseIntArray;
import android.view.MotionEvent;
import android.view.View;

import java.util.List;

/** Cover display content: the paddle zones stacked along the long side; each finger presses the zone it lands in. */
@SuppressLint("ViewConstructor")
final class PaddleView extends View {
    interface Sink { void paddle(int zone, boolean down); }

    private final List<String> zones;
    private final Sink sink;
    private final SparseIntArray fingers = new SparseIntArray();   // pointer id -> zone
    private final int[] held;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);

    PaddleView(Context c, List<String> zones, Sink sink) {
        super(c);
        this.zones = zones;
        this.sink = sink;
        this.held = new int[zones.size()];
        text.setColor(PadView.SUB);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextAlign(Paint.Align.CENTER);
        setKeepScreenOn(true);
    }

    private boolean vertical() { return getHeight() >= getWidth(); }

    private int zoneAt(float x, float y) {
        int n = zones.size();
        float pos = vertical() ? y / Math.max(1, getHeight()) : x / Math.max(1, getWidth());
        return Math.max(0, Math.min(n - 1, (int) (pos * n)));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.drawColor(0xff000000);
        int n = zones.size();
        if (n == 0) return;
        float gap = 8;
        for (int i = 0; i < n; i++) {
            float l, t, r, b;
            if (vertical()) { l = gap; r = getWidth() - gap; t = getHeight() * i / (float) n + gap; b = getHeight() * (i + 1) / (float) n - gap; }
            else { t = gap; b = getHeight() - gap; l = getWidth() * i / (float) n + gap; r = getWidth() * (i + 1) / (float) n - gap; }
            fill.setColor(held[i] > 0 ? PadView.MAUVE : 0xff181825);
            c.drawRoundRect(l, t, r, b, 32, 32, fill);
            text.setTextSize(Math.min(r - l, b - t) * 0.25f);
            text.setColor(held[i] > 0 ? PadView.BASE : PadView.SUB);
            c.drawText(PadAction.parse(zones.get(i)).label(), (l + r) / 2, (t + b) / 2 - (text.descent() + text.ascent()) / 2, text);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int i = ev.getActionIndex();
                int z = zoneAt(ev.getX(i), ev.getY(i));
                fingers.put(ev.getPointerId(i), z);
                if (held[z]++ == 0) sink.paddle(z, true);
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = ev.getPointerId(ev.getActionIndex());
                int z = fingers.get(id, -1);
                fingers.delete(id);
                if (z >= 0 && --held[z] == 0) sink.paddle(z, false);
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                for (int z = 0; z < held.length; z++) if (held[z] > 0) { held[z] = 0; sink.paddle(z, false); }
                fingers.clear();
                break;
        }
        invalidate();
        return true;
    }
}
