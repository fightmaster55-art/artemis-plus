package de.max.sessiondeck.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HomeLogicTest {
    static final float[] X = {100, 200, 300}, Y = {500, 480, 510};

    static ThreeFingerTap landed(long second, long third) {
        ThreeFingerTap t = new ThreeFingerTap(30);
        t.down(100, 500, 0);
        t.pointerDown(new float[]{100, 200}, new float[]{500, 480}, second);
        t.pointerDown(X, Y, third);
        return t;
    }

    @Test
    public void threeShortFingersAreATapExactlyOnce() {
        ThreeFingerTap t = landed(30, 60);
        t.move(new float[]{104, 198, 309}, Y);   // rolling fingers are fine
        assertTrue(t.up(180));
        assertTrue(t.swallowing());
        assertFalse(t.up(190));
        assertFalse(t.up(200));
        t.down(10, 10, 900);
        assertFalse(t.swallowing());
    }

    @Test
    public void swipesHoldsAndOtherCountsAreNot() {
        ThreeFingerTap swipe = landed(30, 60);
        swipe.move(new float[]{100, 260, 300}, Y);
        assertFalse(swipe.up(150));
        assertFalse(landed(30, 60).up(700));     // held
        assertFalse(landed(30, 400).up(440));    // third finger joined a running gesture

        ThreeFingerTap four = landed(30, 60);
        four.pointerDown(new float[4], new float[4], 90);
        assertFalse(four.up(150));

        ThreeFingerTap two = new ThreeFingerTap(30);
        two.down(0, 0, 0);
        two.pointerDown(new float[2], new float[2], 20);
        assertFalse(two.up(80));

        ThreeFingerTap gone = landed(30, 60);
        gone.cancel();
        assertFalse(gone.up(100));
    }

    @Test
    public void agoReadsNaturally() {
        long m = 60_000, h = 60 * m, d = 24 * h;
        assertEquals("gerade eben", Recents.ago(1000, 2000));
        assertEquals("gerade eben", Recents.ago(9000, 2000));   // clock was set back
        assertEquals("vor 12 Min.", Recents.ago(0, 12 * m));
        assertEquals("vor 3 Std.", Recents.ago(0, 3 * h + m));
        assertEquals("gestern", Recents.ago(0, d + h));
        assertEquals("vor 5 Tagen", Recents.ago(0, 5 * d));
    }

    @Test
    public void previewKeepsAspectAndNeverGrows() {
        assertArrayEquals(new int[]{1280, 720}, StreamPreview.fit(3840, 2160));
        assertArrayEquals(new int[]{1153, 1280}, StreamPreview.fit(2256, 2504));
        assertArrayEquals(new int[]{640, 480}, StreamPreview.fit(640, 480));
        assertEquals("ab-12_7.jpg", StreamPreview.name("../ab-12", 7));
    }
}
