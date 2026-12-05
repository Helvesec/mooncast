package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

/** The line that times a run by its arrivals, on simulated time. */
public final class ArrivalLineTest {
    private static final int RATE = 44_100;
    private static final int SAMPLES = 352;
    private static final long MS = 1_000_000L;
    private static final long SECOND = 1_000 * MS;
    private static final long LEAD = 1_750 * MS;
    private static final long WAIT = 1_250 * MS;
    private static final long START = 77 * SECOND;

    private final ArrivalLine line = new ArrivalLine(RATE, LEAD, WAIT);
    /** The run starts near the wrap of the timestamps: its positions are counted past it. */
    private final long origin = (1L << 32) - 1_000;
    private final Random random = new Random(7);

    private long position(long frame) { return origin + frame * SAMPLES; }

    /** When frame {@code frame} leaves a sender whose clock runs {@code ppm} fast. */
    private static long sent(long frame, double ppm) {
        return START + (long) (frame * SAMPLES * 1e9 / RATE / (1 + ppm * 1e-6));
    }

    /** What the network adds: a few milliseconds, and now and then much more. */
    private long jitter() {
        long ms = -Math.round(4 * Math.log(1 - random.nextDouble()) * 1e6);
        return random.nextInt(50) == 0 ? ms + random.nextInt(120) * MS : ms;
    }

    @Test public void theRunIsTimedOnceItHasComeForTheWaitAndNotBefore() {
        assertFalse("no frame came", line.holds(START + 10 * SECOND));
        for (int i = 0; i < 100; i++) line.arrived(position(i), sent(i, 0));
        assertFalse(line.holds(START + WAIT - 1));
        assertFalse(line.drawn());
        assertTrue(line.holds(START + WAIT));
        assertTrue(line.drawn());
        for (int i = 0; i < 200; i++) {
            assertEquals(sent(i, 0) + LEAD, line.dueNs(position(i)), 2);
        }
    }

    /** The earliest arrivals tell: an average would lie with the jitter, behind them. */
    @Test public void jitterNeitherMovesNorBendsTheLine() {
        long before = Long.MIN_VALUE;
        long latest = 0;
        for (int i = 0; i < 60 * 125; i++) {
            long arrival = Math.max(latest, sent(i, 0) + 5 * MS + jitter());
            latest = arrival;
            line.arrived(position(i), arrival);
            if (!line.holds(arrival)) continue;
            long due = line.dueNs(position(i));
            assertEquals("frame " + i, sent(i, 0) + 5 * MS + LEAD, due, 2 * MS);
            if (before != Long.MIN_VALUE) {
                long step = due - before;
                long even = SAMPLES * SECOND / RATE;
                assertEquals("from frame " + (i - 1), even, step,
                        (arrival - sent(i - 1, 0)) * ArrivalLine.MOST_PPM / 1e6 + 2);
            }
            before = due;
        }
    }

    @Test public void aClockThatRunsFastIsFollowedForAnHour() { drifts(100); }

    @Test public void aClockThatRunsSlowIsFollowedForAnHour() { drifts(-100); }

    private void drifts(double ppm) {
        long latest = 0;
        long worst = 0;
        long frames = 3_600L * RATE / SAMPLES;
        for (long i = 0; i < frames; i++) {
            long arrival = Math.max(latest, sent(i, ppm) + 5 * MS + jitter());
            latest = arrival;
            line.arrived(position(i), arrival);
            if (!line.holds(arrival)) continue;
            worst = Math.max(worst, Math.abs(line.dueNs(position(i))
                    - (sent(i, ppm) + 5 * MS + LEAD)));
        }
        // Not followed, the line would be 360 ms off by the end of the hour.
        assertTrue("off by " + worst / 1e6 + " ms at worst", worst < 5 * MS);
    }

    /** A network that stood still gives back what it kept at once: the line held. */
    @Test public void aBurstAfterAStallLeavesTheLineWhereItWas() {
        runSteadily(0, 500);
        long due = line.dueNs(position(500));
        long now = sent(650, 0);
        // Frames 500 to 650 come together: the first 1.2 s late, the last on time.
        boolean held = false;
        for (int i = 500; i <= 650; i++) {
            line.arrived(position(i), now);
            held |= !line.holds(now);
            assertEquals("frame " + i, due + (i - 500) * 8 * MS, line.dueNs(position(i)), 3 * MS);
        }
        assertTrue("the first of them waited for the next to tell", held);
        assertTrue("the last of them told", line.holds(now));
        runSteadily(651, 900);
        assertEquals(sent(900, 0) + LEAD, line.dueNs(position(900)), MS);
    }

    /** Late by less than what still lets a frame go out on time, nothing even waits. */
    @Test public void aShortStallHoldsNothingBack() {
        runSteadily(0, 500);
        long now = sent(600, 0);
        for (int i = 500; i <= 600; i++) {
            line.arrived(position(i), now);
            assertTrue(line.holds(now));
            assertEquals(sent(i, 0) + LEAD, line.dueNs(position(i)), MS);
        }
    }

    /** A sender that stopped without a word goes on from where it was, later. */
    @Test public void aPauseWithoutAWordDrawsTheLineAnewWhereTheSenderGoesOn() {
        runSteadily(0, 500);
        long pause = 4 * SECOND;
        for (int i = 500; i < 800; i++) {
            long arrival = sent(i, 0) + pause;
            line.arrived(position(i), arrival);
            boolean waits = arrival - (sent(500, 0) + pause) < ArrivalLine.DOUBT_NS;
            assertEquals("frame " + i, !waits, line.holds(arrival));
            if (!waits) assertEquals(arrival + LEAD, line.dueNs(position(i)), MS);
        }
        // The frames that waited are due by the new line as well, none of them late.
        assertEquals(sent(500, 0) + pause + LEAD, line.dueNs(position(500)), MS);
    }

    /** The run ends with no frame after those in doubt: time alone lets them go. */
    @Test public void framesInDoubtGoOutThoughNoneFollows() {
        runSteadily(0, 500);
        long late = sent(500, 0) + 3 * SECOND;
        line.arrived(position(500), late);
        assertFalse(line.holds(late + ArrivalLine.DOUBT_NS - 1));
        assertTrue(line.holds(late + ArrivalLine.DOUBT_NS));
        assertEquals(late + LEAD, line.dueNs(position(500)), MS);
    }

    /** A sender that leaps ahead in its samples would be due further than a player holds. */
    @Test public void aLeapAheadInTheSamplesDrawsTheLineAnew() {
        runSteadily(0, 500);
        long leap = 12L * RATE;
        for (int i = 500; i < 600; i++) {
            line.arrived(position(i) + leap, sent(i, 0));
            if (line.holds(sent(i, 0))) {
                assertEquals(sent(i, 0) + LEAD, line.dueNs(position(i) + leap), MS);
            }
        }
        assertTrue(line.holds(sent(600, 0)));
    }

    /** Frames sent ahead of their pace, as a Mac does at the start of a song, are no leap. */
    @Test public void aSecondSentAheadOfItsPaceMovesNothing() {
        runSteadily(0, 500);
        for (int i = 500; i < 625; i++) {
            line.arrived(position(i), sent(500, 0));
            assertTrue(line.holds(sent(500, 0)));
            assertEquals(sent(i, 0) + LEAD, line.dueNs(position(i)), MS);
        }
    }

    /** Two days of one run: the samples since its first do not overflow. */
    @Test public void aRunOfDaysIsStillTimed() {
        runSteadily(0, 500);
        long days = 100L * 3_600 * 125;
        long shift = sent(days, 0);
        line.arrived(position(days), shift);
        line.holds(shift + ArrivalLine.DOUBT_NS);
        assertEquals(shift + LEAD, line.dueNs(position(days)), 50 * MS);
    }

    private void runSteadily(int from, int to) {
        for (int i = from; i < to; i++) {
            line.arrived(position(i), sent(i, 0));
            line.holds(sent(i, 0));
        }
        assertTrue(line.drawn());
    }
}
