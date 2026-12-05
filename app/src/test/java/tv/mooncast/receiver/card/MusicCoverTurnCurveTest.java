package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import org.junit.Test;

public final class MusicCoverTurnCurveTest {
    @Test public void matchesTheConstantMiddleAndBothThirtyDegreeRamps() {
        float[][] samples = {{0f, 0f}, {.05f, 4.565662747f}, {.1f, 10.111233684f},
                {.2f, 43.030117576f}, {.25f, 65.858431313f}, {.5f, 180f},
                {.75f, 294.141568687f}, {.8f, 316.969882424f},
                {.9f, 349.888766316f}, {.95f, 355.434337253f}, {1f, 360f}};
        for (float[] sample : samples)
            assertEquals(sample[1], 360f * MusicCoverTurnCurve.at(sample[0]), .0001f);
        assertEquals(0, MusicCoverTurnCurve.at(-1), 0);
        assertEquals(1, MusicCoverTurnCurve.at(2), 0);
        float speed = MusicCoverTurnCurve.at(.31f) - MusicCoverTurnCurve.at(.30f);
        assertEquals(speed, MusicCoverTurnCurve.at(.61f) - MusicCoverTurnCurve.at(.60f), 1e-6f);
    }

    @Test public void angleAndSpeedStayContinuousAtEachRampBoundary() {
        for (float boundary : new float[] {.0657078756f, .1714606218f,
                .8285393782f, .9342921244f}) {
            float before = MusicCoverTurnCurve.at(boundary - .0001f);
            float at = MusicCoverTurnCurve.at(boundary);
            float after = MusicCoverTurnCurve.at(boundary + .0001f);
            assertTrue(before < at && at < after);
            assertEquals(at - before, after - at, 1e-6f);
        }
        for (int step = 1; step <= 1000; step++)
            assertTrue(MusicCoverTurnCurve.at(step / 1000f)
                    > MusicCoverTurnCurve.at((step - 1) / 1000f));
    }

    @Test public void theFlatFallbackMirrorsItsBackWithoutVanishingAtEitherEdge() {
        assertEquals(1, MusicCoverTurnCurve.width(0), 0);
        assertEquals(-1, MusicCoverTurnCurve.width(180), 0);
        assertEquals(1, MusicCoverTurnCurve.width(360), 0);
        assertEquals(.8660254f, MusicCoverTurnCurve.width(30), 1e-6f);
        assertEquals(-.5f, MusicCoverTurnCurve.width(120), 1e-6f);
        for (float degrees = 0; degrees < 360; degrees += .1f)
            assertTrue(Math.abs(MusicCoverTurnCurve.width(degrees)) >= .01f);
    }

    @Test public void theLensMorphIsSmoothSymmetricAndPeriodic() {
        for (float degrees : new float[] {0, 360, 720, -360})
            assertEquals(0, MusicCoverTurnCurve.effect(degrees), 0);
        assertEquals(.5f, MusicCoverTurnCurve.effect(15), 0);
        assertEquals(.5f, MusicCoverTurnCurve.effect(345), 0);
        assertEquals(.5f, MusicCoverTurnCurve.effect(-15), 0);
        for (int degrees = 30; degrees <= 330; degrees++)
            assertEquals(1, MusicCoverTurnCurve.effect(degrees), 0);
        assertTrue(MusicCoverTurnCurve.effect(.01f) < .000001f);
        assertTrue(1 - MusicCoverTurnCurve.effect(29.99f) < .000001f);
    }
}
