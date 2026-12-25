package de.max.sessiondeck.pad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class PadViewTest {

    static final class Host implements PadView.Host {
        final PadLogicTest.Rec rec = new PadLogicTest.Rec();
        final PadInput in = new PadInput(rec);
        public PadInput input() { return in; }
        public void haptic() { }
        public void editTap(PadModel.Element e, boolean again) { }
        public void editChanged() { }
    }

    static PadView view(Host h, PadModel.Profile p, int w) {
        Context c = ApplicationProvider.getApplicationContext();
        PadView v = new PadView(c, h);
        v.setProfile(p);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        return v;
    }

    static PadView overlay(Host h, PadModel.Profile p, int w, int height) {
        PadView v = new PadView(ApplicationProvider.getApplicationContext(), h);
        v.fixedHeight = height;
        v.setProfile(p);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        return v;
    }

    static PadModel.Element find(PadModel.Profile p, String action) {
        for (PadModel.Element e : p.elements) if (action.equals(e.action)) return e;
        throw new AssertionError(action);
    }

    static MotionEvent ev(int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        return MotionEvent.obtain(t, t, action, x, y, 0);
    }

    static void tap(PadView v, PadModel.Element e) {
        RectF r = new RectF(v.rect(e));
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()));
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, r.centerX(), r.centerY()));
    }

    @Test
    public void rendersEveryDefaultProfile() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "deck-pad-render");
        dir.mkdirs();
        for (PadModel.Profile p : PadDefaults.data().profiles) {
            for (boolean edit : new boolean[]{false, true}) {
                PadView v = view(new Host(), p, 2256);
                if (p.overlay) v = overlay(new Host(), p, p.name.equals(LegionGo2.WIDE) ? 2520 : 2256, p.name.equals(LegionGo2.WIDE) ? 1080 : 2000);
                v.setEditing(edit);
                if (edit) v.selected = p.elements.get(0);
                Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
                v.draw(new Canvas(b));
                try (FileOutputStream o = new FileOutputStream(new File(dir, p.name + (edit ? "-edit" : "") + ".png"))) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, o);
                }
                assertTrue(v.getHeight() > 0);
            }
        }
    }

    @Test
    public void keyTapAndOneShotShift() {
        Host h = new Host();
        PadModel.Profile p = PadDefaults.desktop();
        PadView v = view(h, p, 2256);
        tap(v, find(p, "key:SHIFT_LEFT"));
        tap(v, find(p, "key:A"));
        assertEquals("[key 59 down, key 29 down, key 29 up, key 59 up]", h.rec.log.toString());
    }

    @Test
    public void fixedHeightStretchesCellsAndStillHits() throws Exception {
        Host h = new Host();
        PadModel.Profile p = PadDefaults.desktop();
        Context c = ApplicationProvider.getApplicationContext();
        PadView v = new PadView(c, h);
        v.fixedHeight = 1400;
        v.setProfile(p);
        v.measure(View.MeasureSpec.makeMeasureSpec(2256, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        assertEquals(1400, v.getMeasuredHeight());
        tap(v, find(p, "key:DE_Z"));
        assertEquals("[key 53 down, key 53 up]", h.rec.log.toString());
        Bitmap b = Bitmap.createBitmap(2256, 1400, Bitmap.Config.ARGB_8888);
        v.draw(new android.graphics.Canvas(b));
        File dir = new File(System.getProperty("java.io.tmpdir"), "deck-pad-render");
        dir.mkdirs();
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new File(dir, "Desktop-hoch.png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test
    public void wasdStickPressesKeys() {
        Host h = new Host();
        PadModel.Profile p = PadDefaults.game();
        PadView v = view(h, p, 2256);
        PadModel.Element st = null;
        for (PadModel.Element e : p.elements) if (e.kind.equals(PadModel.STICK)) st = e;
        RectF r = new RectF(v.rect(st));
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, r.centerX(), r.top + 2));
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, r.centerX(), r.top + 2));
        assertEquals("[key 51 down, key 51 up]", h.rec.log.toString());
    }

    @Test
    public void controllerStickAndButton() {
        Host h = new Host();
        PadModel.Profile p = PadDefaults.controller();
        PadView v = view(h, p, 2256);
        tap(v, find(p, "pad:A"));
        assertEquals("pad 4096 0,0 0,0 0,0", h.rec.log.get(0));
        assertEquals("pad 0 0,0 0,0 0,0", h.rec.log.get(1));
    }

    @Test
    public void editDragMovesBySnappedCells() {
        Host h = new Host();
        PadModel.Profile p = PadDefaults.game();
        PadView v = view(h, p, 2256);
        v.setEditing(true);
        PadModel.Element e = find(p, "key:SPACE");
        int x0 = e.x, y0 = e.y;
        RectF r = new RectF(v.rect(e));
        v.onTouchEvent(ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()));
        v.onTouchEvent(ev(MotionEvent.ACTION_MOVE, r.centerX() - v.cell * 3, r.centerY() - v.cell * 2));
        v.onTouchEvent(ev(MotionEvent.ACTION_UP, r.centerX() - v.cell * 3, r.centerY() - v.cell * 2));
        assertEquals(x0 - 3, e.x);
        assertEquals(y0 - 2, e.y);
        assertTrue(h.rec.log.isEmpty());
    }
}
