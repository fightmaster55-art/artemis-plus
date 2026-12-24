package de.max.sessiondeck.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoTuneLogicTest {
    /** A line with a fixed capacity: more than that first queues (delay), then drops frames. */
    static final class Line {
        final BitrateGovernor g;
        long now; float capacity, queueMs, baseRtt = 40, extraDelay, decode = 5, use = 1;
        int thermal, frames = 60, changes, lostTotal;

        Line(int ceiling, int start, float capacity) {
            g = new BitrateGovernor(ceiling, start, 2000, 60, 0);
            g.baseRtt(baseRtt);
            this.capacity = capacity;
        }

        void run(int seconds) {
            for (int i = 0; i < seconds; i++) {
                now += 1000;
                float sent = g.current() * use;
                queueMs = Math.max(0, Math.min(300, queueMs + (sent - capacity) / capacity * 1000));
                BitrateGovernor.Sample s = new BitrateGovernor.Sample();
                s.nowMs = now;
                s.frames = frames;
                if (queueMs >= 300) s.lost = Math.round(frames * (1 - capacity / sent));
                lostTotal += s.lost;
                s.rttMs = baseRtt + queueMs + extraDelay;
                s.decodeMs = decode;
                s.receivedKbps = Math.min(sent, capacity);
                s.thermal = thermal;
                int want = g.sample(s);
                if (want > 0) { changes++; g.applied(want, want, now); }
            }
        }
    }

    @Test public void goodLineStaysAtCeiling() {
        Line l = new Line(40_000, 40_000, 100_000);
        l.run(300);
        assertEquals(40_000, l.g.current());
        assertEquals(0, l.changes);
        assertEquals(40_000, l.g.learned());
    }

    @Test public void tooFastForTheLineSettlesBelowItsCapacity() {
        Line l = new Line(44_000, 44_000, 15_000);
        l.run(60);
        assertTrue("after 1 min " + l.g.current(), l.g.current() <= 15_000);
        l.run(540);
        l.lostTotal = 0; l.changes = 0;
        l.run(600);
        assertTrue("settled " + l.g.current(), l.g.current() > 9_000 && l.g.current() <= 17_000);
        assertTrue("learned " + l.g.learned(), l.g.learned() > 9_000 && l.g.learned() <= 15_000);
        assertTrue("does not hunt: " + l.changes, l.changes <= 20);
        assertTrue("lost " + l.lostTotal, l.lostTotal < 60 * 600 / 100);
    }

    @Test public void comesBackAfterAShortDrop() {
        Line l = new Line(40_000, 40_000, 60_000);
        l.run(60);
        l.capacity = 8_000; l.run(15);
        assertTrue("" + l.g.current(), l.g.current() <= 8_000);
        l.run(5);
        l.capacity = 60_000; l.run(150);
        assertTrue("" + l.g.current(), l.g.current() >= 36_000);
    }

    @Test public void climbsFromALearnedStart() {
        Line l = new Line(40_000, 10_000, 100_000);
        l.run(240);
        assertTrue("" + l.g.current(), l.g.current() >= 38_000);
        assertTrue(l.g.current() <= 40_000);
    }

    @Test public void idleDesktopProvesNothing() {
        Line l = new Line(40_000, 10_000, 100_000);
        l.use = 0.1f;
        l.run(300);
        assertEquals(10_000, l.g.current());
        assertEquals(0, l.g.learned());
    }

    @Test public void delayThatIgnoresTheBitrateGivesThePictureBack() {
        Line l = new Line(20_000, 20_000, 100_000);
        l.run(30);
        l.extraDelay = 120;
        l.run(40);
        assertEquals(20_000, l.g.current());
        l.run(30);
        assertEquals(20_000, l.g.current());
    }

    @Test public void oneLostFrameOfAStillPictureIsNoLoss() {
        BitrateGovernor g = new BitrateGovernor(20_000, 20_000, 2000, 60, 0);
        for (int i = 1; i < 30; i++) {
            BitrateGovernor.Sample s = new BitrateGovernor.Sample();
            s.nowMs = i * 1000; s.frames = 2; s.lost = 1; s.rttMs = 20;
            assertEquals(0, g.sample(s));
        }
    }

    @Test public void heatHalvesAtMost() {
        Line l = new Line(40_000, 40_000, 100_000);
        l.thermal = 3;
        l.run(600);
        assertEquals(20_000, l.g.current());
    }

    @Test public void hostCapIsNotAskedAgain() {
        BitrateGovernor g = new BitrateGovernor(40_000, 20_000, 2000, 60, 0);
        g.applied(20_000, 12_000, 0);
        for (int i = 1; i < 200; i++) {
            BitrateGovernor.Sample s = new BitrateGovernor.Sample();
            s.nowMs = i * 1000; s.frames = 60; s.rttMs = 20; s.decodeMs = 4;
            assertEquals(0, g.sample(s));
        }
        assertEquals(12_000, g.ceiling());
    }

    // Fold inner display, AV1/HEVC
    static StartPlan fold(float fps, int ceiling, int learned, boolean resize) {
        return StartPlan.of(2256, 2504, fps, ceiling, learned, StartPlan.Codec.HEVC, true, resize);
    }

    @Test public void unknownLineKeepsTheSettings() {
        StartPlan p = fold(60, 14_000, 0, true);
        assertEquals(2256, p.width); assertEquals(60f, p.fps, 0); assertEquals(14_000, p.kbps);
        assertFalse(p.reduced);
        assertTrue(p.preferAv1);
        assertFalse(fold(60, 80_000, 0, true).preferAv1);
    }

    @Test public void slowLineReducesFpsThenSize() {
        StartPlan p = fold(120, 60_000, 13_000, true);
        assertEquals(60f, p.fps, 0); assertEquals(2256, p.width); assertTrue(p.reduced);
        p = fold(120, 60_000, 6_500, true);
        assertEquals(1692, p.width); assertEquals(1878, p.height); assertEquals(6_500, p.kbps);
        p = fold(60, 60_000, 2_000, true);
        assertEquals(1128, p.width); assertEquals(1252, p.height);
    }

    @Test public void bitrateOnlyNeverResizes() {
        StartPlan p = fold(120, 60_000, 3_000, false);
        assertEquals(2256, p.width); assertEquals(120f, p.fps, 0); assertEquals(3_000, p.kbps);
        assertFalse(p.preferAv1);
    }

    @Test public void learningOnHostsThatCannotChange() {
        assertEquals(14_000, StartPlan.learnFromFixed(20_000, 100, 20));
        assertEquals(23_000, StartPlan.learnFromFixed(20_000, 300, 0));
        assertEquals(0, StartPlan.learnFromFixed(20_000, 30, 1));
    }
}
