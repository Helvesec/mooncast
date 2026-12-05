package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Sound held through a pause and played again, on the real playback with simulated time. */
public class HeldPiecesPlaybackTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;
    private static final AudioFormat FORMAT =
            new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    private final SimulatedOutput.Clock time = new SimulatedOutput.Clock();
    private final SimulatedOutput output = new SimulatedOutput(time);
    private final SenderClock clock = new SenderClock();
    private final PlaybackStats stats = new PlaybackStats(false);
    private final PlaybackDelay delay = new PlaybackDelay();
    private boolean interrupted;
    private final AudioPlayback playback = new AudioPlayback(FORMAT, clock, delay, stats,
            ReceiverLog.NONE, new PcmDecoder(), output, () -> time.now, () -> interrupted);
    private final long start = time.now;

    public HeldPiecesPlaybackTest() {
        clock.onExchange(start, start, start, start);
    }

    private static SoundPiece piece(long place, long dueNs) {
        short[] samples = new short[FRAME * 2];
        for (int i = 0; i < FRAME; i++) {
            samples[2 * i] = SimulatedOutput.left(place + i);
            samples[2 * i + 1] = SimulatedOutput.right(place + i);
        }
        return new SoundPiece(place, FRAME, samples, Long.MIN_VALUE, Long.MIN_VALUE)
                .heldAt(place, dueNs);
    }

    /** Half a second of held sound, then half a second of frames that go on from it. */
    private void playHeldThenNew(long firstDueNs) throws Exception {
        int half = RATE / 2 / FRAME;
        for (int i = 0; i < half; i++) playback.play(piece((long) i * FRAME, due(firstDueNs, i)));
        for (int i = half; i < 2 * half; i++) {
            playback.play(SimulatedOutput.music((long) i * FRAME, FRAME), (long) i * FRAME,
                    due(firstDueNs, i), due(firstDueNs, i) - 1_750 * MS, true);
        }
        time.now += 500 * MS;
        output.advance();
    }

    private static long due(long firstDueNs, int frame) {
        return firstDueNs + (long) frame * FRAME * 1_000_000_000L / RATE;
    }

    /** Every sample after the bend of the start goes on from the one before it. */
    private void assertGoesOn(int from) {
        List<SimulatedOutput.Heard> heard = output.heard;
        for (int i = from + 1; i < heard.size(); i++) {
            assertEquals("sample " + i, heard.get(i - 1).place() + 1, heard.get(i).place());
        }
    }

    @Test public void heldSoundRunsIntoTheFramesAfterItWithoutASampleMoreOrLess()
            throws Exception {
        prime();
        long first = time.now + 300 * MS;
        playHeldThenNew(first);
        assertGoesOn(JoinRamp.framesAt(RATE));
        int half = RATE / 2 / FRAME * FRAME;
        assertEquals(2 * half, output.heard.size());
        assertNear("the first sound is heard when it is due", first, output.heard.get(0).atNs);
        assertNear("the new sound too", due(first, half / FRAME), output.heard.get(half).atNs);
        assertTrue(stats.report(0).contains(" jumps=0 "));
        assertTrue(stats.report(0).contains(" realigned=0 "));
    }

    @Test public void heldSoundTakenUpLateLosesItsBeginningAndNothingElse() throws Exception {
        prime();
        long first = time.now - 120 * MS;
        playHeldThenNew(first);
        assertGoesOn(JoinRamp.framesAt(RATE));
        long missing = 2L * (RATE / 2 / FRAME * FRAME) - output.heard.size();
        assertTrue("only what was due before it could be heard: " + missing,
                missing > 120 * RATE / 1000 && missing < 360 * RATE / 1000);
        int last = output.heard.size() - 1;
        SimulatedOutput.Heard end = output.heard.get(last);
        assertNear("the end is on time", first + end.place() * 1_000_000_000L / RATE, end.atNs);
    }

    /** An output that tells nothing yet is placed on a guess, and is 60 ms slower than it. */
    @Test public void theFirstReportOfTheOutputDoesNotCutHeldSound() throws Exception {
        output.latencyNs = 120 * MS;
        output.reportsFromNs = time.now + 300 * MS;
        long first = time.now + 100 * MS;
        playHeldThenNew(first);
        assertGoesOn(JoinRamp.framesAt(RATE));
        assertTrue(stats.report(0).contains(" realigned=0 "));
    }

    /**
     * The output plays sooner after the pause than it did before, 30 ms and not 80, and the
     * held sound is due at once: it is placed on the latency remembered.
     */
    @Test public void heldSoundIsNotHeardBeforeItIsDueOnceTheOutputReports() throws Exception {
        prime();
        playback.discard();
        output.latencyNs = 30 * MS;
        long first = time.now + 20 * MS;
        int half = RATE / 2 / FRAME;
        for (int i = 0; i < half; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        for (int i = half; i < 6 * half; i++) {
            playback.play(SimulatedOutput.music((long) i * FRAME, FRAME), (long) i * FRAME,
                    due(first, i), due(first, i) - 1_750 * MS, true);
        }
        time.now += 500 * MS;
        output.advance();
        int looked = 0;
        for (SimulatedOutput.Heard heard : output.heard) {
            if (heard.atNs < first + 1_500 * MS) continue;
            long dueNs = first + heard.place() * 1_000_000_000L / RATE;
            assertTrue("heard " + (dueNs - heard.atNs) / 1000 + " us before it is due",
                    heard.atNs >= dueNs - MS);
            looked++;
        }
        assertTrue(looked > RATE);
    }

    @Test public void aSmallOutputAdvanceAfterResumeDoesNotInterruptTheMusic() throws Exception {
        long first = playAfterResumeWithSmallAdvance();
        assertEquals(stats.report(0), 0, reportCount("added_ms"));
        assertGoesOn(JoinRamp.framesAt(RATE));
        int allFrames = RATE * 6 / FRAME;
        assertEquals((long) allFrames * FRAME, output.heard.size());
        long largestGapNs = 0;
        for (int i = JoinRamp.framesAt(RATE) + 1; i < output.heard.size(); i++) {
            largestGapNs = Math.max(largestGapNs,
                    output.heard.get(i).atNs - output.heard.get(i - 1).atNs);
        }
        assertTrue("gap of " + largestGapNs + " ns", largestGapNs < MS);
        assertFinalErrorBelow(first, 8 * MS);
    }

    @Test public void aSmallOutputAdvanceIsPlacedAgainIfTheOutputRefusesSpeed() throws Exception {
        output.refusesSpeed = true;
        long first = playAfterResumeWithSmallAdvance();
        assertEquals("the output refused the requested slower speed", 1, output.refusedSpeeds);
        assertEquals(stats.report(0), 14, reportCount("added_ms"));
        assertEquals(stats.report(0), 1, reportCount("realigned"));
        assertFinalErrorBelow(first, MS);
    }

    private long playAfterResumeWithSmallAdvance() throws Exception {
        prime();
        playback.discard();
        // The remembered latency is 80 ms. The resumed output takes 14 ms less, as in
        // the first report after the resume; its report is measured about a second later.
        output.latencyNs = 66 * MS;
        long first = time.now + 100 * MS;
        int heldFrames = RATE * 16 / 10 / FRAME;
        int allFrames = RATE * 6 / FRAME;
        for (int i = 0; i < heldFrames; i++) {
            playback.play(piece((long) i * FRAME, due(first, i)));
        }
        for (int i = heldFrames; i < allFrames; i++) {
            playback.play(SimulatedOutput.music((long) i * FRAME, FRAME), (long) i * FRAME,
                    due(first, i), due(first, i) - 1_750 * MS, true);
        }
        time.now += 500 * MS;
        output.advance();
        return first;
    }

    private void assertFinalErrorBelow(long first, long limitNs) {
        SimulatedOutput.Heard last = output.heard.get(output.heard.size() - 1);
        long lastDue = first + last.place() * 1_000_000_000L / RATE;
        assertTrue("final error " + (last.atNs - lastDue) / 1000 + " us",
                Math.abs(last.atNs - lastDue) < limitNs);
    }

    private long reportCount(String name) {
        String report = stats.report(0);
        int from = report.indexOf(name + "=") + name.length() + 1;
        return Long.parseLong(report.substring(from, report.indexOf(' ', from)));
    }

    @Test public void aPartOfAFrameLostTakesItsLengthAndNoMore() throws Exception {
        prime();
        long first = time.now + 300 * MS;
        for (int i = 0; i < 20; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        long gap = 20L * FRAME;
        playback.play(new SoundPiece(gap, 100, null, Long.MIN_VALUE, Long.MIN_VALUE)
                .heldAt(gap, first + gap * 1_000_000_000L / RATE));
        for (int i = 0; i < 20; i++) {
            long place = gap + 100 + (long) i * FRAME;
            playback.play(piece(place, first + place * 1_000_000_000L / RATE));
        }
        time.now += 800 * MS;
        output.advance();
        SimulatedOutput.Heard before = null;
        SimulatedOutput.Heard after = null;
        for (SimulatedOutput.Heard heard : output.heard) {
            if (heard.place() == gap - 1) before = heard;
            if (heard.place() == gap + 400) after = heard;
        }
        assertNear("the sound before it is on time", first + (gap - 1) * 1_000_000_000L / RATE,
                before.atNs);
        assertNear("the sound after it too, once bent",
                first + (gap + 400) * 1_000_000_000L / RATE, after.atNs);
    }

    @Test public void soundThatDoesNotGoOnAtItsPlaceIsBentWhenSaid() throws Exception {
        prime();
        long first = time.now + 300 * MS;
        for (int i = 0; i < 20; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        SoundPiece other = piece(10_000_000, 0).heldAt(20L * FRAME, due(first, 20));
        playback.play(other.setApart());
        time.now += 800 * MS;
        output.advance();
        int step = output.heard.get(20 * FRAME).left - output.heard.get(20 * FRAME - 1).left;
        assertTrue("the join is bent: " + step, Math.abs(step) < 100);
    }

    @Test public void whatTheOutputDidNotTakeIsToldToTheSampleAWriteStoppedOnTheWayIncluded()
            throws Exception {
        prime();
        long first = time.now + 200 * MS;
        for (int i = 0; i < 30; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        interrupted = true;
        playback.play(piece(30L * FRAME, due(first, 30)));
        List<SoundPiece> left = playback.unheard();
        assertFalse(left.isEmpty());
        long next = left.get(0).position;
        for (SoundPiece piece : left) {
            assertEquals(next, piece.position);
            assertEquals(SimulatedOutput.left(next), piece.samples[0]);
            next = piece.end();
        }
        assertEquals("the frame that was being written is whole", 31L * FRAME, next);
        playback.discard();
        time.now += 500 * MS;
        output.advance();
        assertEquals("what was taken is heard, and no more", left.get(0).position,
                output.heard.size());
        assertTrue(playback.unheard().isEmpty());
    }

    @Test public void whatAnOutputLongerThanAskedDidNotTakeIsToldAllOfIt() throws Exception {
        // The platform may give the output much more than the tenth of a second asked for.
        output.capacityFrames = RATE * 8 / 10;
        prime();
        long first = time.now + 100 * MS;
        for (int i = 0; i < 200; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        List<SoundPiece> left = playback.unheard();
        long next = left.get(0).position;
        for (SoundPiece piece : left) {
            assertEquals(next, piece.position);
            next = piece.end();
        }
        assertEquals(200L * FRAME, next);
        assertTrue("more than half a second", next - left.get(0).position > RATE / 2);
        playback.discard();
        time.now += 1_000 * MS;
        output.advance();
        assertEquals("what was taken is heard, and the rest was told", left.get(0).position,
                output.heard.size());
    }

    @Test public void soundPlacedWhileAWriteIsStoppedIsPlacedAgainOnceItGoesOn()
            throws Exception {
        prime();
        playback.discard();
        // The silence that places the first sound is longer than the output holds: the write
        // waits for room, and is stopped meanwhile.
        long first = time.now + 250 * MS;
        time.meanwhile = () -> interrupted = true;
        playback.play(piece(0, first));
        time.meanwhile = () -> {};
        interrupted = false;
        for (int i = 1; i < 60; i++) playback.play(piece((long) i * FRAME, due(first, i)));
        time.now += 800 * MS;
        output.advance();
        int looked = 0;
        for (SimulatedOutput.Heard heard : output.heard) {
            // The first frame was stopped before any of it was written.
            if (heard.place() < FRAME) continue;
            long dueNs = first + heard.place() * 1_000_000_000L / RATE;
            assertTrue("heard " + (dueNs - heard.atNs) / MS + " ms before it is due",
                    heard.atNs >= dueNs - MS);
            looked++;
        }
        assertTrue(looked > 30 * FRAME);
    }

    /** Five tenths of a second of silence give the output time to tell its latency. */
    private void prime() throws Exception {
        for (int i = 0; i < 20; i++) {
            playback.idle();
            time.now += 10 * MS;
            output.advance();
        }
    }

    private static void assertNear(String what, long wantedNs, long foundNs) {
        assertTrue(what + ": off by " + (foundNs - wantedNs) / 1000 + " us",
                Math.abs(foundNs - wantedNs) <= MS);
    }
}
