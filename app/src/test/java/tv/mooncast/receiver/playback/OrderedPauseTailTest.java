package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.SenderClock;

/** P + A is measured in the original stream, before output delay or resume retiming. */
public class OrderedPauseTailTest {
    private static final int RATE = 48000;
    private static final long MS = 1_000_000L;
    private static final long PAUSE = 10_000 * MS;
    private static final long LEAD = 1750 * MS;
    private static final long POSITION = 100000;

    @Test public void theBoundaryUsesMappedSenderTimeAndTheLeastDelayedPacketInABurst() {
        for (long offset : new long[] {-23000 * MS, 0, 71000 * MS}) {
            SoundPiece first = piece(POSITION, PAUSE + LEAD - 200 * MS, 100,
                    PAUSE - 200 * MS, offset);
            SoundPiece delayed = piece(first.end(), PAUSE + LEAD - 100 * MS, 100,
                    PAUSE - 60 * MS, offset);
            SoundPiece afterOrder = piece(delayed.end(), PAUSE + LEAD, 260,
                    PAUSE + MS, offset);
            SoundPiece retimed = first.heldAt(first.position, PAUSE + LEAD + 3000 * MS + offset);
            OrderedPauseTail boundary = new OrderedPauseTail(RATE);
            boundary.capture(PAUSE, clock(offset), List.of(first, delayed, afterOrder, retimed));
            assertTrue(boundary.accepted());
            assertEquals("offset=" + offset, frames(260), boundary.frames(
                    new ArrayDeque<>(List.of(first, delayed, afterOrder)), afterOrder.end()));
        }
    }

    @Test public void terminalSilenceDoesNotExtendTheTailPastTheLastSound() {
        SenderClock clock = clock(71000 * MS);
        SoundPiece first = before(71000 * MS);
        SoundPiece last = piece(first.end(), PAUSE + LEAD, 300, PAUSE + MS, 71000 * MS);
        Arrays.fill(last.samples, frames(260) * 2, last.samples.length, (short) 0);
        HeldSound held = held();
        held.orderedPause(PAUSE, clock, List.of(first, last));
        held.begin(List.of(first, last), Long.MIN_VALUE);
        assertTrue(held.acceptedPause());
        assertEquals(first.end() + frames(260), held.heldEnd());
        assertEquals(frames(260), held.orderedTailFrames());
    }

    @Test public void reopeningKeepsTheOriginalBoundaryAndOriginalHeldTimestamps() {
        long offset = 71000 * MS;
        SenderClock clock = clock(offset);
        SoundPiece first = before(offset);
        SoundPiece last = piece(first.end(), PAUSE + LEAD, 260, PAUSE + MS, offset);
        HeldSound held = held();
        held.orderedPause(PAUSE, clock, List.of(first, last));
        held.begin(List.of(first, last), Long.MIN_VALUE);
        held.streamClosed();
        clock.onExchange(PAUSE, PAUSE + offset + 9000 * MS,
                PAUSE + offset + 9000 * MS, PAUSE);
        held.streamOpened(new PcmDecoder());
        byte[] bytes = new byte[480 * 4];
        for (int i = 0; i < 480; i++) SimulatedOutput.sample(bytes, i, (short) 1000, (short) 1000);
        held.take(SentFrames.frame(bytes, 9000000, PAUSE + offset + 40000 * MS),
                PAUSE + 38250 * MS, true, true);
        assertTrue(held.overStreams());
        assertTrue(held.aheadCame());
        assertEquals(frames(260), held.orderedTailFrames());
        List<SoundPiece> released = held.release();
        assertTrue(released.get(0).senderTimeNs != first.senderTimeNs);
        assertEquals("release consumes the original evidence", -1, held.orderedTailFrames());
    }

    @Test public void missingOrderOrClockNeverInventsATemporalSignature() {
        SoundPiece first = before(0);
        SoundPiece last = piece(first.end(), PAUSE + LEAD, 260, PAUSE + MS, 0);
        ArrayDeque<SoundPiece> pieces = new ArrayDeque<>(List.of(first, last));
        OrderedPauseTail boundary = new OrderedPauseTail(RATE);
        boundary.capture(Long.MIN_VALUE, clock(0), List.of(first));
        assertFalse(boundary.accepted());
        assertEquals(-1, boundary.frames(pieces, last.end()));
        boundary.capture(PAUSE, new SenderClock(), List.of(first));
        assertTrue("an accepted order alone is insufficient", boundary.accepted());
        assertEquals(-1, boundary.frames(pieces, last.end()));
    }

    @Test public void invalidOrUnobservedLeadDoesNotReuseAnEarlierBoundary() {
        SoundPiece first = before(0);
        SoundPiece last = piece(first.end(), PAUSE + LEAD, 260, PAUSE + MS, 0);
        ArrayDeque<SoundPiece> pieces = new ArrayDeque<>(List.of(first, last));
        OrderedPauseTail boundary = new OrderedPauseTail(RATE);
        for (long lead : new long[] {0, -MS, AudioQueue.HELD_NS + 1}) {
            boundary.capture(PAUSE, clock(0), List.of(first));
            assertEquals(frames(260), boundary.frames(pieces, last.end()));
            SoundPiece invalid = piece(POSITION, PAUSE + lead, 100, PAUSE, 0);
            boundary.capture(PAUSE, clock(0), List.of(invalid));
            assertEquals("invalid sender lead=" + lead, -1, boundary.frames(pieces, last.end()));
        }
        boundary.capture(PAUSE, clock(0), List.of(first.heldAt(POSITION, first.senderTimeNs)));
        assertEquals("retimed held output cannot supply a fresh sender lead", -1,
                boundary.frames(pieces, last.end()));
    }

    @Test public void aFollowingPhonePauseLosesTheOldAcceptedOrderEvenInsideItsTimeWindow() {
        long[] now = {PAUSE};
        ResumeGate gate = new ResumeGate(() -> now[0]);
        gate.streamOpened(false, false);
        gate.ordered(MusicCommand.PAUSE);
        now[0] += 335 * MS;
        gate.state(true);
        HeldSound held = held();
        SoundPiece first = before(0);
        held.begin(List.of(first), Long.MIN_VALUE);
        held.orderedPause(gate.pauseOrderNs(), clock(0), List.of(first));
        assertTrue(held.acceptedPause());
        now[0] += 65 * MS;
        gate.ordered(MusicCommand.PLAY);
        now[0] += 50 * MS;
        gate.state(false);
        now[0] += 150 * MS;
        gate.state(true);
        held.orderedPause(gate.pauseOrderNs(), clock(0), List.of(first));
        assertFalse(held.acceptedPause());
        assertEquals(-1, held.orderedTailFrames());
    }

    @Test public void aStaleOrderCannotBecomeAValidPauseSignature() {
        long[] now = {PAUSE};
        ResumeGate gate = new ResumeGate(() -> now[0]);
        gate.streamOpened(false, false);
        gate.ordered(MusicCommand.PAUSE);
        now[0] += ResumeGate.PAUSE_ORDER_NS;
        gate.state(true);
        OrderedPauseTail boundary = new OrderedPauseTail(RATE);
        boundary.capture(gate.pauseOrderNs(), clock(0), List.of(before(0)));
        assertFalse(boundary.accepted());
    }

    @Test public void aDatedEndClearsAnEarlierMissingEndFailureEvenForANegativeTail() {
        SoundPiece first = before(0);
        OrderedPauseTail boundary = new OrderedPauseTail(RATE);
        boundary.capture(PAUSE, clock(0), List.of(first));
        long end = first.end() - frames(100);
        assertEquals(-1, boundary.frames(new ArrayDeque<>(), end));
        assertEquals("no packet end time", boundary.unavailable());
        assertEquals(-frames(100), boundary.frames(new ArrayDeque<>(List.of(first)), end));
        assertNull("a measured tail must not inherit an unavailable-advance reason", boundary.unavailable());
    }

    private static HeldSound held() {
        return new HeldSound(new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, 480), new PcmDecoder());
    }

    private static SoundPiece before(long offset) {
        return piece(POSITION, PAUSE + LEAD - 200 * MS, 200, PAUSE - 200 * MS, offset);
    }

    private static SoundPiece piece(long position, long localDue, int ms, long delivered,
            long offset) {
        short[] samples = new short[frames(ms) * 2];
        Arrays.fill(samples, (short) 1000);
        return new SoundPiece(position, frames(ms), samples, localDue + offset, delivered);
    }

    private static SenderClock clock(long offset) {
        SenderClock clock = new SenderClock();
        clock.onExchange(PAUSE, PAUSE + offset, PAUSE + offset, PAUSE);
        return clock;
    }

    private static int frames(int ms) { return ms * RATE / 1000; }
}
