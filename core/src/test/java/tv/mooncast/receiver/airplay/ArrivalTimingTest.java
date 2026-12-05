package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** When a stream is timed by its arrivals, and with which lead, on simulated time. */
public final class ArrivalTimingTest {
    private static final int SAMPLES = 352;
    private static final long MS = 1_000_000L;
    private static final long NONE = Long.MIN_VALUE;

    private final SenderClock clock = new SenderClock();
    private final SoundLead lead = new SoundLead();
    private final List<String> lines = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    };
    private boolean pictures;
    private long now = 40_000 * MS;
    private long position = 5_000;

    /** The sender's clock is 100 s ahead of this device's. */
    private void clockKnown() {
        clock.onExchange(now, now + 100_000 * MS + MS, now + 100_000 * MS + MS, now + 2 * MS);
    }

    private ArrivalTiming stream(AudioFormat.Codec codec, long offeredMs) {
        return new ArrivalTiming(new AudioFormat(codec, 44_100, 2, SAMPLES), clock, lead,
                offeredMs * MS, () -> pictures, log);
    }

    private ArrivalTiming music() { return stream(AudioFormat.Codec.ALAC, 1_750); }

    /** A frame, and 8 ms until the next. */
    private void frame(ArrivalTiming timing) {
        timing.arrived(position, now);
        position += SAMPLES;
        now += 8 * MS;
    }

    private long waitedMs(ArrivalTiming timing) {
        long from = now;
        while (!timing.times(now)) {
            assertTrue("never timed", now - from < 5_000 * MS);
            frame(timing);
        }
        return (now - from) / MS;
    }

    @Test public void aRunWithoutAPacketIsTimedOneAndAQuarterSecondsAfterItsFirstFrame() {
        clockKnown();
        ArrivalTiming timing = music();
        long first = now;
        long sample = position;
        assertFalse(timing.times(now));
        assertEquals(1_250, waitedMs(timing), 8);
        assertEquals(first + 1_750 * MS, timing.dueNs(sample), MS);
        assertEquals("on the sender's clock", first + 101_750 * MS, timing.senderNs(sample), MS);
        waitedMs(timing);
        timing.runEnded();
        assertEquals(NONE, timing.senderNs(sample));
        assertEquals(1_250, waitedMs(timing), 8);
        assertEquals("said once for the stream", List.of("Audio stream: no synchronisation came"
                + " in 1250 ms; the sound is timed by its arrival, 1750 ms after it"), lines);
    }

    /** Packets may still come: a sender that synchronises sends one two seconds later at most. */
    @Test public void aStreamThatHadAPacketWaitsAsLongAsItsFramesAreKept() {
        clockKnown();
        ArrivalTiming timing = music();
        timing.synced();
        assertEquals(2_000, waitedMs(timing), 8);
    }

    @Test public void aPacketTakesTheRunBack() {
        clockKnown();
        ArrivalTiming timing = music();
        waitedMs(timing);
        timing.synced();
        assertEquals(NONE, timing.senderNs(position));
        assertFalse(timing.times(now));
    }

    @Test public void theLeadIsTheOneTheLastTimedStreamShowed() {
        clockKnown();
        ArrivalTiming timed = music();
        // Due 1.8 s after they arrive, some of them up to 100 ms less.
        for (int i = 0; i < 400; i++) {
            timed.arrivedTimed(now + 1_800 * MS, now + i * 37 % 100 * MS);
            now += 8 * MS;
        }
        ArrivalTiming timing = music();
        long first = now;
        long sample = position;
        assertEquals(1_250, waitedMs(timing), 8);
        assertEquals(first + 1_800 * MS, timing.dueNs(sample), MS);
    }

    @Test public void lessThanASecondOfTimedSoundShowsNoLead() {
        clockKnown();
        ArrivalTiming timed = music();
        for (int i = 0; i < 125; i++) timed.arrivedTimed(now + 2_500 * MS, now);
        assertEquals(1_750 * MS, lead.ns(1_750 * MS));
        timed.arrivedTimed(now + 2_500 * MS, now);
        assertEquals(2_500 * MS, lead.ns(1_750 * MS));
    }

    @Test public void aShorterLeadIsWaitedForLess() {
        clockKnown();
        assertEquals(500, waitedMs(stream(AudioFormat.Codec.ALAC, 1_000)), 8);
        assertEquals(250, waitedMs(stream(AudioFormat.Codec.ALAC, 500)), 8);
        assertEquals(1_250, waitedMs(stream(AudioFormat.Codec.ALAC, 3_000)), 8);
    }

    @Test public void nothingIsTimedBeforeTheClockOfTheSenderIsKnown() {
        ArrivalTiming timing = music();
        for (int i = 0; i < 500; i++) {
            frame(timing);
            assertFalse(timing.times(now));
            assertEquals(NONE, timing.senderNs(position));
            assertEquals(ResendSchedule.DUE_UNKNOWN, timing.dueNs(position));
        }
        clockKnown();
        assertTrue(timing.times(now));
    }

    @Test public void noSoundIsTimedByItsArrivalWhilePicturesAreOpen() {
        clockKnown();
        ArrivalTiming timing = music();
        waitedMs(timing);
        pictures = true;
        assertFalse(timing.times(now));
        assertEquals(NONE, timing.senderNs(position));
        for (int i = 0; i < 500; i++) {
            frame(timing);
            timing.arrivedTimed(now + 900 * MS, now);
            assertFalse(timing.times(now));
        }
        assertEquals("nor does it show a lead", 1_750 * MS, lead.ns(1_750 * MS));
        pictures = false;
        assertEquals("and after them the run begins anew", 1_250, waitedMs(timing), 8);
    }

    @Test public void theSoundOfAScreenIsNeverTimedByItsArrival() {
        clockKnown();
        ArrivalTiming timing = stream(AudioFormat.Codec.AAC_ELD, 1_750);
        for (int i = 0; i < 500; i++) {
            frame(timing);
            timing.arrivedTimed(now + 900 * MS, now);
            assertFalse(timing.times(now));
        }
        assertEquals(1_750 * MS, lead.ns(1_750 * MS));
        assertEquals(List.of(), lines);
    }

    @Test public void theLatenciesOfAnOfferGiveTheLead() {
        assertEquals(1_750 * MS, SoundLead.offered(11_025, 88_200, 44_100));
        assertEquals(1_000 * MS, SoundLead.offered(0, 48_000, 48_000));
        // None, the wrong way round, a screen's, and more than a player holds.
        assertEquals(SoundLead.ASSUMED_NS, SoundLead.offered(-1, -1, 44_100));
        assertEquals(SoundLead.ASSUMED_NS, SoundLead.offered(88_200, 11_025, 44_100));
        assertEquals(SoundLead.ASSUMED_NS, SoundLead.offered(0, 6_615, 44_100));
        assertEquals(SoundLead.ASSUMED_NS, SoundLead.offered(0, 1_000_000, 44_100));
        assertEquals(SoundLead.ASSUMED_NS, SoundLead.offered(0, Long.MAX_VALUE, 44_100));
        lead.shown(150 * MS);
        lead.shown(4_000 * MS);
        assertEquals("a lead that is not the music's is not kept", 1_750 * MS,
                lead.ns(1_750 * MS));
    }
}
