package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DeliveryLagTest {
    private static final long MS = 1_000_000L;
    private static final long FRAME_NS = 10 * MS;
    private static final long T0 = 40_000 * MS;

    private final DeliveryLag lag = new DeliveryLag(FRAME_NS);

    /** Frames handed over one every ten milliseconds from {@code fromNs}, all with one lag. */
    private long steady(long fromNs, int frames, long lagNs) {
        long at = fromNs;
        for (int i = 0; i < frames; i++, at += FRAME_NS) lag.add(at, lagNs);
        return at;
    }

    @Test public void nothingIsKnownBeforeTheFirstFrame() {
        assertFalse(lag.known());
        assertEquals(0, lag.slices());
    }

    @Test public void aSliceOfTimeCountsByItsWorstFrame() {
        lag.add(T0, -160 * MS);
        lag.add(T0 + 10 * MS, -120 * MS);
        lag.add(T0 + 20 * MS, -150 * MS);
        assertEquals(1, lag.slices());
        assertEquals(-120 * MS, lag.usualNs());
    }

    @Test public void aBurstOfLateFramesWeighsOneSliceHoweverManyTheyAre() {
        long at = steady(T0, 100, -160 * MS);
        // Two seconds of sound held up and handed over within a millisecond: 200 frames,
        // up to 1.84 s past their sender time, against 100 that came in time.
        at += 2_000 * MS;
        for (int i = 0; i < 200; i++) lag.add(at + i * 1_000L, (1_840 - 10 * i) * MS);
        assertEquals(-160 * MS, lag.usualNs());
        steady(at + 10 * MS, 100, -160 * MS);
        assertEquals(-160 * MS, lag.usualNs());
    }

    @Test public void aBurstAtTheVeryStartIsOutweighedWithinHalfASecond() {
        for (int i = 0; i < 100; i++) lag.add(T0 + i * 1_000L, (840 - 10 * i) * MS);
        assertEquals(840 * MS, lag.usualNs());
        steady(T0 + 100 * MS, 30, -160 * MS);
        assertEquals(-160 * MS, lag.usualNs());
    }

    @Test public void theUsualLagFollowsSoundThatKeepsComingLater() {
        long at = steady(T0, 300, -160 * MS);
        // Thirty slices are kept: once more than half of them are of the new kind, the
        // usual lag is theirs.
        at = steady(at, 140, -60 * MS);
        assertEquals(-160 * MS, lag.usualNs());
        steady(at, 20, -60 * MS);
        assertEquals(-60 * MS, lag.usualNs());
    }

    @Test public void moreSlicesThanThreeSecondsAreRememberedWhenAskedFor() {
        DeliveryLag long30s = new DeliveryLag(FRAME_NS, 300);
        long at = T0;
        // Ten slices 20 ms late, then 290 that are 160 ms ahead.
        for (int i = 0; i < 100; i++, at += FRAME_NS) long30s.add(at, 20 * MS);
        for (int i = 0; i < 2_900; i++, at += FRAME_NS) long30s.add(at, -160 * MS);
        // All but the nine latest stay within 20 ms; all but ten, within -160 ms.
        assertEquals(20 * MS, long30s.allButNs(9));
        assertEquals(-160 * MS, long30s.allButNs(10));
        // The last three seconds know nothing of the late slices.
        assertEquals(-160 * MS, long30s.usualNs());
        assertEquals(-160 * MS, long30s.highNs());
        // One more slice and the first of the late ones is forgotten.
        for (int i = 0; i < 10; i++, at += FRAME_NS) long30s.add(at, -160 * MS);
        assertEquals(-160 * MS, long30s.allButNs(9));
        assertEquals(20 * MS, long30s.allButNs(8));
        assertEquals(301, long30s.slices());
    }

    @Test public void withFewSlicesRememberedTheEarliestIsWhatAllButTheLatestStayWithin() {
        DeliveryLag long30s = new DeliveryLag(FRAME_NS, 300);
        long at = T0;
        for (int i = 0; i < 50; i++, at += FRAME_NS) long30s.add(at, (i / 10) * 10 * MS);
        // Five slices, 0 to 40 ms late: nine left aside would leave none.
        assertEquals(0, long30s.allButNs(9));
        assertEquals(20 * MS, long30s.allButNs(2));
        assertEquals(40 * MS, long30s.allButNs(0));
    }

    @Test public void theUsualAndTheHighLagAreThoseOfTheLastThreeSecondsHoweverManyAreRemembered() {
        DeliveryLag long30s = new DeliveryLag(FRAME_NS, 300);
        long at = T0;
        for (int i = 0; i < 1_000; i++, at += FRAME_NS) long30s.add(at, 20 * MS);
        for (int i = 0; i < 260; i++, at += FRAME_NS) long30s.add(at, -160 * MS);
        // Four of the last thirty slices are still late: more than one in ten.
        assertEquals(-160 * MS, long30s.usualNs());
        assertEquals(20 * MS, long30s.highNs());
        for (int i = 0; i < 10; i++, at += FRAME_NS) long30s.add(at, -160 * MS);
        assertEquals(-160 * MS, long30s.highNs());
        // Forgotten, nothing of the slices before is left.
        long30s.clear();
        long30s.add(at, -100 * MS);
        assertEquals(-100 * MS, long30s.allButNs(0));
        assertEquals(1, long30s.slices());
    }

    @Test public void aMemoryShorterThanTheThreeSecondsIsRefused() {
        try {
            new DeliveryLag(FRAME_NS, 29);
            org.junit.Assert.fail("Remembered less than the slices the usual lag is taken from");
        } catch (IllegalArgumentException expected) {
            // The usual lag needs its thirty slices.
        }
    }

    @Test public void theHighLagIsTheOneAllSlicesButOneInTenStayWithin() {
        // Thirty slices, three of them 20 ms late and the others 160 ms ahead.
        long at = steady(T0, 270, -160 * MS);
        at = steady(at, 30, 20 * MS);
        assertEquals(-160 * MS, lag.highNs());
        // A fourth late slice: the stream no longer stays ahead nearly all the time.
        at = steady(at, 10, 20 * MS);
        assertEquals(20 * MS, lag.highNs());
        assertEquals(-160 * MS, lag.usualNs());
    }

    @Test public void aStartIsSteadyOnceFourFramesCameEachOnItsOwn() {
        steady(T0, 3, 20 * MS);
        assertFalse(lag.steadyFromTheStart());
        lag.add(T0 + 30 * MS, 20 * MS);
        assertTrue(lag.steadyFromTheStart());
    }

    @Test public void aFrameOnTheHeelsOfAnotherEndsTheSteadyStartForGood() {
        steady(T0, 10, 20 * MS);
        lag.add(T0 + 91 * MS, 20 * MS);
        long at = steady(T0 + 100 * MS, 50, 20 * MS);
        assertFalse(lag.steadyFromTheStart());
        // Until the stream is told to be another one.
        lag.clear();
        assertFalse(lag.known());
        steady(at, 4, 20 * MS);
        assertTrue(lag.steadyFromTheStart());
        assertEquals(1, lag.slices());
    }
}
