package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SenderClockTest {
    private static final long MS = 1_000_000L;
    /** What the sender's clock reads when the local one reads zero. */
    private static final long OFFSET = 5_000_000_000_000L;

    @Test public void nothingIsKnownBeforeAnExchangeOrAnArrival() {
        SenderClock clock = new SenderClock();
        assertFalse(clock.known());
        assertFalse(clock.measured());
    }

    @Test public void aSymmetricExchangeGivesTheExactOffset() {
        SenderClock clock = new SenderClock();
        exchange(clock, 1_000 * MS, OFFSET, 2 * MS, 2 * MS, 1 * MS);
        assertTrue(clock.measured());
        assertTrue(clock.known());
        assertEquals(OFFSET, clock.offsetNs());
        assertEquals(42 * MS, clock.toLocalNanoTime(OFFSET + 42 * MS));
    }

    @Test public void theShortestExchangeOfTheWindowDecides() {
        SenderClock clock = new SenderClock();
        // A slow, lopsided first exchange: 20 ms out, 2 ms back puts the offset 9 ms off.
        exchange(clock, 1_000 * MS, OFFSET, 20 * MS, 2 * MS, 0);
        assertEquals(OFFSET + 9 * MS, clock.offsetNs());
        // One quick, symmetric exchange, then slow ones that are lopsided the other way.
        exchange(clock, 1_250 * MS, OFFSET, MS / 10, MS / 10, 0);
        long previousError = Math.abs(clock.offsetNs() - OFFSET);
        for (int i = 0; i < 6; i++) {
            exchange(clock, (1_500 + 250 * i) * MS, OFFSET, 3 * MS, 30 * MS, 0);
            long error = Math.abs(clock.offsetNs() - OFFSET);
            assertTrue("exchange " + i + " moved away from the quick one: " + error + " ns",
                    error < previousError);
            previousError = error;
        }
        assertTrue("still " + previousError + " ns off", previousError < 2 * MS);
    }

    @Test public void theQuickExchangeIsForgottenOnceItLeavesTheWindow() {
        SenderClock clock = new SenderClock();
        exchange(clock, 1_000 * MS, OFFSET, MS / 10, MS / 10, 0);
        // Eight later exchanges, all lopsided by 5 ms the same way, fill the window.
        for (int i = 0; i < 40; i++) {
            exchange(clock, (2_000 + 1_000 * i) * MS, OFFSET, 12 * MS, 2 * MS, 0);
        }
        assertEquals(OFFSET + 5 * MS, clock.offsetNs(), MS / 10);
    }

    @Test public void anExchangeShorterThanTheSenderSaysItTookIsIgnored() {
        SenderClock clock = new SenderClock();
        // One millisecond of round trip, of which the sender claims to have held two.
        clock.onExchange(1_000 * MS, OFFSET + 1_000 * MS, OFFSET + 1_002 * MS, 1_001 * MS);
        assertFalse(clock.measured());
        assertFalse(clock.known());
    }

    @Test public void aSlowLopsidedExchangeIsNotMistakenForAStep() {
        SenderClock clock = new SenderClock();
        exchange(clock, 1_000 * MS, OFFSET, MS / 10, MS / 10, 0);
        // 300 ms out and nothing back looks like an offset 150 ms away, but its own round
        // trip is long enough to explain all of it.
        exchange(clock, 2_000 * MS, OFFSET, 300 * MS, 0, 0);
        assertEquals(OFFSET, clock.offsetNs());
    }

    @Test public void arrivalsEstimateTheOffsetFromThePacketThatTravelledFastest() {
        SenderClock clock = new SenderClock();
        clock.onArrival(OFFSET + 100 * MS, 108 * MS);
        assertTrue(clock.known());
        assertFalse(clock.measured());
        assertEquals(OFFSET - 8 * MS, clock.offsetNs());
        clock.onArrival(OFFSET + 133 * MS, 134 * MS);
        assertEquals(OFFSET - 1 * MS, clock.offsetNs());
        clock.onArrival(OFFSET + 166 * MS, 190 * MS);
        assertEquals("a slower packet changes nothing", OFFSET - 1 * MS, clock.offsetNs());
        assertEquals(1_001 * MS, clock.toLocalNanoTime(OFFSET + 1_000 * MS));
    }

    @Test public void arrivalsFollowASenderClockThatRunsSlow() {
        SenderClock clock = new SenderClock();
        // A picture every 33 ms for ten minutes from a clock 100 ppm slow, no time on the way:
        // the offset shrinks by 60 ms, and every arrival shows a smaller one than the last.
        long local = 0;
        for (; local <= 600_000 * MS; local += 33 * MS) {
            clock.onArrival(OFFSET + local - local / 10_000, local);
        }
        local -= 33 * MS;
        assertEquals(OFFSET - local / 10_000, clock.offsetNs(), 2 * MS);
    }

    @Test public void arrivalsFollowASenderClockThatRunsFast() {
        SenderClock clock = new SenderClock();
        long local = 0;
        for (; local <= 600_000 * MS; local += 33 * MS) {
            clock.onArrival(OFFSET + local + local / 10_000, local);
        }
        local -= 33 * MS;
        assertEquals(OFFSET + local / 10_000, clock.offsetNs());
    }

    @Test public void theFastestArrivalDecidesForTenSecondsAndNoLonger() {
        SenderClock clock = new SenderClock();
        clock.onArrival(OFFSET, 1 * MS);
        // Every later packet spends 8 ms on the way.
        for (long sent = 100 * MS; sent <= 9_000 * MS; sent += 100 * MS) {
            clock.onArrival(OFFSET + sent, sent + 8 * MS);
        }
        assertEquals("the quick packet is nine seconds old", OFFSET - 1 * MS, clock.offsetNs());
        for (long sent = 9_100 * MS; sent <= 11_000 * MS; sent += 100 * MS) {
            clock.onArrival(OFFSET + sent, sent + 8 * MS);
        }
        assertEquals("and forgotten at eleven", OFFSET - 8 * MS, clock.offsetNs());
    }

    @Test public void aMeasurementReplacesTheEstimateAndArrivalsNoLongerCount() {
        SenderClock clock = new SenderClock();
        clock.onArrival(OFFSET + 100 * MS, 140 * MS);
        exchange(clock, 1_000 * MS, OFFSET, MS, MS, 0);
        assertTrue(clock.measured());
        assertEquals(OFFSET, clock.offsetNs());
        clock.onArrival(OFFSET + 2_000 * MS, 1_990 * MS);
        assertEquals(OFFSET, clock.offsetNs());
    }

    @Test public void theRoundTripIsUnknownUntilAnExchangeCompletes() {
        SenderClock clock = new SenderClock();
        assertEquals(-1, clock.roundTripNs());
        clock.onArrival(OFFSET + 100 * MS, 108 * MS);
        assertEquals("an arrival tells one way only", -1, clock.roundTripNs());
        exchange(clock, 1_000 * MS, OFFSET, 3 * MS, 2 * MS, 7 * MS);
        assertEquals("the time the sender held the request is not the network's", 5 * MS,
                clock.roundTripNs());
    }

    @Test public void theRoundTripIsTheUsualOneOfTheLastExchanges() {
        SenderClock clock = new SenderClock();
        for (int i = 0; i < 5; i++) {
            exchange(clock, (1_000 + 250 * i) * MS, OFFSET, 2 * MS, 2 * MS, 0);
        }
        // One exchange caught behind a burst of the network, and one quicker than the others.
        exchange(clock, 3_000 * MS, OFFSET, 150 * MS, 150 * MS, 0);
        exchange(clock, 5_000 * MS, OFFSET, MS / 2, MS / 2, 0);
        assertEquals(4 * MS, clock.roundTripNs());
        // The network turns slow for good: once most of the window says so, so does the clock.
        for (int i = 0; i < 5; i++) {
            exchange(clock, (7_000 + 2_000 * i) * MS, OFFSET, 20 * MS, 20 * MS, 0);
        }
        assertEquals(40 * MS, clock.roundTripNs());
    }

    /**
     * One exchange with a sender whose clock is {@code offset} ahead: the request leaves at
     * {@code sentAt}, takes {@code outNs} to arrive, is held {@code heldNs}, and the answer
     * takes {@code backNs}.
     */
    private static void exchange(SenderClock clock, long sentAt, long offset, long outNs,
            long backNs, long heldNs) {
        long senderReceive = sentAt + outNs + offset;
        long senderSend = senderReceive + heldNs;
        clock.onExchange(sentAt, senderReceive, senderSend, sentAt + outNs + heldNs + backNs);
    }
    @Test public void aStepOfTheSenderClockIsTakenAtOnce() {
        SenderClock clock = new SenderClock();
        for (int i = 0; i < 8; i++) {
            exchange(clock, (1_000 + 250 * i) * MS, OFFSET, MS / 10, MS / 10, 0);
        }
        assertEquals(OFFSET, clock.offsetNs());
        // The sender's clock jumps by one second; the exchange that shows it is slower than
        // every exchange of the window, which all predate the jump.
        long stepped = OFFSET + 1_000 * MS;
        exchange(clock, 4_000 * MS, stepped, 4 * MS, 4 * MS, 0);
        assertEquals(stepped, clock.offsetNs());
        // And the old exchanges no longer pull the offset back.
        exchange(clock, 6_000 * MS, stepped, 5 * MS, 5 * MS, 0);
        assertEquals(stepped, clock.offsetNs());
    }

}
