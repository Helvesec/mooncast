package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.Locale;
import org.junit.Test;

public class MusicJoinEdgeTest {
    @Test public void truncatedFadesMeetTheEdgeBoundWheneverTheGainBoundsPermitIt() {
        Totals totals = new Totals();
        for (int kind = 0; kind < 4; kind++) {
            short[] carrier = MusicJoinEdgeFixtures.carrier(kind);
            for (int phase = 0; phase <= 30; phase += 2) {
                for (int cut : new int[] {5, 20, 45}) for (int entered : new int[] {0, 3, 10}) {
                    short[] pcm = MusicJoinEdgeFixtures.cut(carrier, phase, cut, entered);
                    verify(pcm, "cut=" + cut + " entered=" + entered
                            + " carrier=" + kind + " phase=" + phase, totals);
                }
            }
        }
        assertEquals(576, totals.cases);
        assertEquals(564, totals.applied);
        assertEquals(9, totals.infeasible);
        totals.print("cut fade");
    }

    @Test public void aMeasuredHeldTailJoinedToAFadeFromZeroDoesNotAmplifyItsEdge() {
        Totals totals = new Totals();
        for (int kind = 0; kind < 4; kind++) {
            short[] carrier = MusicJoinEdgeFixtures.carrier(kind);
            short[] measured = MusicJoinMeasuredFixtures.pcm(MusicJoinMeasuredFixtures.ORDERED[0], kind);
            for (int phase = 0; phase <= 30; phase += 2) {
                verify(MusicJoinEdgeFixtures.measuredHeld(carrier, measured, phase),
                        "measured held carrier=" + kind + " phase=" + phase, totals);
            }
        }
        assertEquals(64, totals.applied);
        assertEquals(3, totals.infeasible);
        totals.print("measured held + zero fresh");
    }

    @Test public void aFreshFadeAlreadyUnderWayIsMatchedInTheOppositeDirection() {
        Totals totals = new Totals();
        for (int kind = 0; kind < 4; kind++) {
            short[] carrier = MusicJoinEdgeFixtures.carrier(kind);
            for (int phase = 0; phase <= 30; phase += 2) for (int entered : new int[] {3, 10}) {
                verify(MusicJoinEdgeFixtures.cut(carrier, phase, 0, entered),
                        "reverse carrier=" + kind + " phase=" + phase + " entered=" + entered, totals);
            }
        }
        assertEquals(128, totals.applied);
        totals.print("zero held + entered fresh");
    }

    private static void verify(short[] pcm, String context, Totals totals) {
        short[] saved = pcm.clone();
        MusicJoinGain.Result result = MusicJoinMeasuredFixtures.estimate(pcm, 283);
        totals.cases++;
        assertArrayEquals(context, saved, pcm);
        if (!result.applied) {
            assertEquals(context, "held fall below 12 dB", result.reason);
            assertArrayEquals(context, saved, MusicJoinMeasuredFixtures.corrected(result, pcm));
            return;
        }
        totals.applied++;
        short[] corrected = MusicJoinMeasuredFixtures.corrected(result, pcm);
        double edge = MusicJoinEdgeFixtures.edge(corrected);
        double bound = MusicJoinEdgeFixtures.minimumPossibleEdge(pcm);
        totals.raw = Math.max(totals.raw, MusicJoinEdgeFixtures.edge(pcm));
        totals.edge = Math.max(totals.edge, edge);
        if (bound > 10) {
            // This is explicitly a failed acoustic target, not a ten-decibel success.
            totals.infeasible++;
            assertEquals(context + " must reach the physical gain limit", bound, edge, .02);
        } else {
            assertTrue(context + " corrected edge=" + edge, edge <= 10);
        }
        double reference = MusicJoinMeasuredFixtures.reference(pcm, 283);
        double[] bounds = MusicJoinMeasuredFixtures.bounds(corrected, 20);
        double minimum = bounds[0] - reference;
        totals.minimum = Math.min(totals.minimum, minimum);
        totals.maximum = Math.max(totals.maximum, bounds[1] - reference);
        assertTrue(context + " sliding maximum=" + (bounds[1] - reference), bounds[1] <= reference + 3);
        assertTrue(context + " residual 20 ms dip=" + minimum, minimum >= -10);
        assertEquals(pcm.length, corrected.length);
        for (int i = 0; i < pcm.length; i++) {
            assertTrue(context + " attenuated sample", Math.abs((int) corrected[i]) >= Math.abs((int) pcm[i]));
            if (pcm[i] == 0) assertEquals(context, 0, corrected[i]);
        }
        assertGains(result.heldGain, MusicJoinEdgeFixtures.JOIN, 0, context);
        assertGains(result.freshGain, MusicJoinEdgeFixtures.JOIN,
                MusicJoinEdgeFixtures.JOIN, context);
    }

    private static void assertGains(double[] gains, int join, int offset, String context) {
        for (int f = 0; f < gains.length; f++) {
            assertTrue(context + " cap", gains[f] >= 0 && gains[f] <= 30);
            if (f > 0) assertTrue(context + " within-stream slew at " + f,
                    Math.abs(gains[f] - gains[f - 1])
                            <= MusicJoinBoundary.step(offset + f, join, MusicJoinEdgeFixtures.RATE) + 1e-10);
        }
    }

    private static final class Totals {
        int cases, applied, infeasible;
        double raw, edge, minimum, maximum;
        void print(String name) {
            System.out.printf(Locale.ROOT,
                    "%s cases=%d applied=%d feasible=%d infeasible=%d rawEdge=%.3f edge=%.3f min20=%.3f max20=%.3f dB%n",
                    name, cases, applied, applied - infeasible, infeasible, raw, edge, minimum, maximum);
        }
    }
}
