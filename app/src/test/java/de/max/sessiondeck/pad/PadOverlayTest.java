package de.max.sessiondeck.pad;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.limelight.Game;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicInteger;

/** The overlay on a laid-out screen: picture position, touches, menu button, unfolding. */
@Config(sdk = {33}, shadows = {com.limelight.shadows.ShadowMoonBridge.class, com.limelight.shadows.ShadowGameManager.class})
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner.class)
public class PadOverlayTest {
    final Game game = Robolectric.buildActivity(Game.class).get();
    final FrameLayout root = new FrameLayout(game);
    final View stream = new View(game);
    final AtomicInteger streamTouches = new AtomicInteger();

    void layout(int w, int h) {
        for (int i = 0; i < 2; i++) {
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, w, h);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    PadController start(int w, int h) {
        root.addView(stream, new FrameLayout.LayoutParams(Math.min(w, h * 16 / 10), Math.min(h, w * 10 / 16), Gravity.CENTER));
        stream.setBackgroundColor(0xff305030);
        stream.setOnTouchListener((v, e) -> { streamTouches.incrementAndGet(); return true; });
        PadController c = new PadController(game, root, stream);
        layout(w, h);
        c.toggleLegion();
        layout(w, h);
        return c;
    }

    PadView pad() { return (PadView) ((android.view.ViewGroup) root.getChildAt(1)).getChildAt(1); }

    void png(String name) throws Exception {
        Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(b));
        File dir = new File(System.getProperty("java.io.tmpdir"), "deck-pad-render");
        dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test
    public void wideScreenKeepsPictureCenteredAndTouchable() throws Exception {
        PadController c = start(2520, 1080);
        assertTrue(c.legionShown());
        assertEquals(LegionGo2.WIDE, c.profile().name);
        PadView v = pad();
        assertEquals(1080, v.getHeight());
        assertEquals(0, v.getTop());
        assertEquals((2520 - 1728) / 2, stream.getLeft());
        png("overlay-breit.png");

        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, 1260, 540));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_UP, 1260, 540));
        assertEquals(2, streamTouches.get());
        PadModel.Element a = LegionGo2Test.label(c.profile(), "A");
        RectF r = new RectF(v.rect(a));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()));
        assertTrue(v.pressed.contains(a));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_UP, r.centerX(), r.centerY()));
        assertFalse(v.pressed.contains(a));
        assertEquals(2, streamTouches.get());

        // the menu button under the see-through view still gets its touch
        View bar = ((android.view.ViewGroup) root.getChildAt(1)).getChildAt(0);
        assertTrue(bar.getWidth() < 400);
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, 1260, bar.getHeight() / 2f));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_UP, 1260, bar.getHeight() / 2f));
        assertEquals(2, streamTouches.get());

        c.toggleLegion();
        assertFalse(c.isShown());
    }

    @Test
    public void overlayCanBeAdjusted() throws Exception {
        PadController c = start(2520, 1080);
        PadView v = pad();
        c.profile().alpha = 40;
        c.profile().height = 70;
        c.changed();
        layout(2520, 1080);
        assertEquals(0.4f, v.getAlpha(), 0.001f);
        assertEquals(756, v.getHeight());
        assertEquals(1080, root.getChildAt(1).getBottom());
        // above the lowered overlay the picture still gets the touch
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, 1260, 100));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_UP, 1260, 100));
        assertEquals(2, streamTouches.get());

        // own copy: the menu entry opens it again
        PadModel.Profile own = c.profile().copy("Meins");
        c.data().profiles.add(own);
        c.switchProfile("Meins");
        c.toggleLegion();
        c.toggleLegion();
        assertEquals("Meins", c.profile().name);

        // as a panel, and reset
        own.overlay = false; own.clamp();
        c.switchProfile("Meins");
        layout(2520, 1080);
        assertEquals(1f, v.getAlpha(), 0f);
        assertTrue(v.getTop() > 0);
        LegionGo2.reset(own);
        c.switchProfile("Meins");
        layout(2520, 1080);
        assertEquals(1080, v.getHeight());
        assertEquals(0.7f, v.getAlpha(), 0.001f);
    }

    @Test
    @Config(qualifiers = "+land-420dpi")
    public void editingAtPhoneDensity() throws Exception {
        PadController c = start(2520, 1080);
        png("dicht-breit.png");
        View bar = ((android.view.ViewGroup) root.getChildAt(1)).getChildAt(0);
        PadModel.Element lb = LegionGo2Test.label(c.profile(), "LB"), rb = LegionGo2Test.label(c.profile(), "RB");
        PadView v = pad();
        assertTrue(bar.getLeft() > v.rect(lb).right && bar.getRight() < v.rect(rb).left);

        c.setEditing(true);
        layout(2520, 1080);
        assertEquals(2520, bar.getWidth());
        assertEquals(bar.getBottom(), v.getTop());
        assertEquals(1080, v.getBottom());
        PadModel.Element y1 = LegionGo2Test.label(c.profile(), "Y1");
        int x0 = y1.x;
        RectF r = new RectF(v.rect(y1));
        float x = r.centerX(), y = r.centerY() + v.getTop();
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_DOWN, x, y));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_MOVE, x + v.cw * 4, y));
        root.dispatchTouchEvent(PadViewTest.ev(MotionEvent.ACTION_UP, x + v.cw * 4, y));
        assertEquals(x0 + 4, y1.x);
        png("dicht-bearbeiten.png");
    }

    @Test
    public void deckPadComesBackAfterLegion() {
        PadController c = start(2256, 2000);
        // straight from Legion Go 2, even while editing it
        c.setEditing(true);
        c.toggle();
        assertTrue(c.padShown());
        assertFalse(c.legionShown());
        assertFalse(pad().editing);
        assertEquals("Desktop", c.profile().name);
        c.toggle();
        assertFalse(c.isShown());

        // the ordinary profile used last, also after Legion was hidden
        c.toggle();
        c.switchProfile("Spiel");
        c.toggleLegion();
        assertTrue(c.legionShown());
        c.toggleLegion();
        assertFalse(c.isShown());
        c.toggle();
        assertEquals("Spiel", c.profile().name);

        // saved by plus14 with Legion active: nothing remembered yet
        c.toggleLegion();
        c.hide();
        c.data().padProfile = null;
        c.toggle();
        assertEquals("Desktop", c.profile().name);

        // every ordinary profile deleted
        c.toggleLegion();
        c.data().profiles.removeIf(p -> p.device == null);
        c.toggle();
        assertTrue(c.padShown());
        assertEquals("Desktop", c.profile().name);
    }

    @Test
    public void openFoldPutsPictureOnTopAndControlsBelow() throws Exception {
        PadController c = start(2256, 2000);
        assertEquals(LegionGo2.SQUARE, c.profile().name);
        assertEquals(0, stream.getTop());
        PadView v = pad();
        for (PadModel.Element e : c.profile().elements) assertTrue(e.shownLabel(), v.rect(e).top >= stream.getBottom() - v.cell);
        png("overlay-fold.png");
        c.switchProfile("Desktop");
        layout(2256, 2000);
        assertEquals(1f, v.getAlpha(), 0f);
        assertTrue(v.getHeight() < 1700 && v.getTop() > 0);
        assertEquals(2000, root.getChildAt(1).getBottom());
        c.toggleLegion();
        layout(2256, 2000);
        assertEquals(2000, v.getHeight());
        assertTrue(c.legionShown());
    }
}
