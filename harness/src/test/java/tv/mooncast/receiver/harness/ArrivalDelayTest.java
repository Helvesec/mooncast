package tv.mooncast.receiver.harness;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ArrivalDelayTest {
    private static final long MS = 1_000_000L;
    /** One picture every 60th of a second. */
    private static final long PICTURE_NS = 1_000 * MS / 60;

    @Test public void nothingIsHeldBackUnlessAsked() {
        assertTrue(ArrivalDelay.NONE.none());
        for (int i = 0; i < 600; i++) assertEquals(0, ArrivalDelay.NONE.heldNs(i, i * PICTURE_NS));
    }

    @Test public void aJitterHoldsEachPictureBackByATimeOfItsOwnUpToTheMaximum() {
        ArrivalDelay delay = ArrivalDelay.NONE.jitter(60 * MS);
        assertFalse(delay.none());
        long least = Long.MAX_VALUE;
        long most = Long.MIN_VALUE;
        long sum = 0;
        for (int i = 0; i < 600; i++) {
            long held = delay.heldNs(i, i * PICTURE_NS);
            least = Math.min(least, held);
            most = Math.max(most, held);
            sum += held;
        }
        assertTrue("least " + least, least >= 0 && least < 3 * MS);
        assertTrue("most " + most, most <= 60 * MS && most > 57 * MS);
        // Spread evenly between the two: 30 ms on average.
        assertEquals(30 * MS, sum / 600, 3 * MS);
    }

    @Test public void theJitterOfAPictureIsTheSameFromOneRunToTheNext() {
        ArrivalDelay first = ArrivalDelay.NONE.jitter(60 * MS);
        ArrivalDelay second = ArrivalDelay.NONE.jitter(60 * MS);
        for (int i = 0; i < 100; i++) {
            assertEquals(first.heldNs(i, i * PICTURE_NS), second.heldNs(i, 0));
        }
    }

    @Test public void aLateSpellHoldsBackWhatHasItsTurnWithinItAndNothingElse() {
        ArrivalDelay delay = ArrivalDelay.NONE.late(150 * MS, 10_000 * MS, 30_000 * MS);
        assertFalse(delay.none());
        assertEquals(0, delay.heldNs(599, 9_999 * MS));
        assertEquals(150 * MS, delay.heldNs(600, 10_000 * MS));
        assertEquals(150 * MS, delay.heldNs(1_799, 29_999 * MS));
        assertEquals(0, delay.heldNs(1_800, 30_000 * MS));
    }

    @Test public void aLateSpellComesAgainAtTheIntervalAsked() {
        // Three seconds from the tenth on, and again every thirty seconds.
        ArrivalDelay delay = ArrivalDelay.NONE.late(150 * MS, 10_000 * MS, 13_000 * MS)
                .lateEvery(30_000 * MS);
        assertEquals(0, delay.heldNs(0, 9_999 * MS));
        assertEquals(150 * MS, delay.heldNs(1, 10_000 * MS));
        assertEquals(150 * MS, delay.heldNs(2, 12_999 * MS));
        assertEquals(0, delay.heldNs(3, 13_000 * MS));
        assertEquals(0, delay.heldNs(4, 39_999 * MS));
        assertEquals(150 * MS, delay.heldNs(5, 40_000 * MS));
        assertEquals(150 * MS, delay.heldNs(6, 42_999 * MS));
        assertEquals(0, delay.heldNs(7, 43_000 * MS));
        assertEquals(150 * MS, delay.heldNs(8, 611_500 * MS));
        assertEquals(0, delay.heldNs(9, 615_000 * MS));
        // The jitter and the stall are kept, in whatever order they are asked.
        ArrivalDelay all = delay.jitter(10 * MS).stall(50_000 * MS, 500 * MS);
        long held = all.heldNs(10, 41_000 * MS);
        assertTrue("held " + held, held >= 150 * MS && held <= 160 * MS);
        assertEquals(400 * MS, ArrivalDelay.NONE.late(150 * MS, 10_000 * MS, 13_000 * MS)
                .lateEvery(30_000 * MS).stall(50_000 * MS, 500 * MS).heldNs(11, 50_100 * MS));
    }

    @Test public void aSpellComesAgainOnlyIfItEndsBeforeTheNext() {
        ArrivalDelay spell = ArrivalDelay.NONE.late(150 * MS, 10_000 * MS, 13_000 * MS);
        ArrivalDelay[] wrong = {ArrivalDelay.NONE, ArrivalDelay.NONE.late(150 * MS, 0, Long.MAX_VALUE)};
        for (ArrivalDelay delay : wrong) {
            try {
                delay.lateEvery(30_000 * MS);
                org.junit.Assert.fail("A spell without an end, or none, came again");
            } catch (IllegalArgumentException expected) {
                // Nothing to repeat.
            }
        }
        try {
            spell.lateEvery(3_000 * MS);
            org.junit.Assert.fail("A spell came again before it ended");
        } catch (IllegalArgumentException expected) {
            // The next would start as this one ends.
        }
        assertEquals(150 * MS, spell.lateEvery(3_001 * MS).heldNs(0, 13_001 * MS));
        // A spell said anew comes once.
        assertEquals(0, spell.lateEvery(30_000 * MS).late(150 * MS, 10_000 * MS, 13_000 * MS)
                .heldNs(0, 40_000 * MS));
    }

    @Test public void aStallHoldsBackWhatWouldLeaveDuringItUntilItEnds() {
        ArrivalDelay delay = ArrivalDelay.NONE.stall(10_000 * MS, 2_000 * MS);
        assertFalse(delay.none());
        assertEquals(0, delay.heldNs(0, 9_999 * MS));
        assertEquals(2_000 * MS, delay.heldNs(1, 10_000 * MS));
        assertEquals(500 * MS, delay.heldNs(2, 11_500 * MS));
        assertEquals(MS, delay.heldNs(3, 11_999 * MS));
        assertEquals(0, delay.heldNs(4, 12_000 * MS));
    }

    @Test public void whatALateSpellMakesLeaveDuringAStallWaitsForItsEnd() {
        ArrivalDelay delay = ArrivalDelay.NONE.late(150 * MS, 0, Long.MAX_VALUE)
                .stall(10_000 * MS, 2_000 * MS);
        // Its turn is before the stall, and it would leave 50 ms into it.
        assertEquals(2_100 * MS, delay.heldNs(0, 9_900 * MS));
        assertEquals(150 * MS, delay.heldNs(1, 9_800 * MS));
        assertEquals(150 * MS, delay.heldNs(2, 11_900 * MS));
    }

    @Test public void theThreeAddUp() {
        ArrivalDelay delay = ArrivalDelay.NONE.jitter(60 * MS).late(150 * MS, 0, 5_000 * MS);
        for (int i = 0; i < 300; i++) {
            long held = delay.heldNs(i, i * PICTURE_NS);
            assertTrue("held " + held, held >= 150 * MS && held <= 210 * MS);
        }
    }

    @Test public void timesThatGoBackwardsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> ArrivalDelay.NONE.jitter(-1));
        assertThrows(IllegalArgumentException.class, () -> ArrivalDelay.NONE.late(-1, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> ArrivalDelay.NONE.late(5, 10, 9));
        assertThrows(IllegalArgumentException.class, () -> ArrivalDelay.NONE.stall(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> ArrivalDelay.NONE.stall(10, -1));
    }
}
