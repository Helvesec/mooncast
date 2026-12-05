package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;

/**
 * The music held at a pause and what comes after it, sample by sample. The stream of a test is
 * music, silence, music: the place in the music of each sample says whether one is missing,
 * heard twice or out of its turn.
 */
public class HeldSoundTest {
    private static final int FRAME = SentFrames.FRAME;
    private static final int RATE = SimulatedOutput.RATE;
    private static final long DUE = 9_000_000_000_000L;
    private static final AudioFormat FORMAT =
            new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);

    private final HeldSound held = new HeldSound(FORMAT, new PcmDecoder());
    /** Music up to here, then silence of that length, then the music that follows. */
    private long cutAt;
    private long silence;
    private short dither;
    private long origin = 50_000L;
    private long sent;

    private byte[] payload(long at) {
        byte[] bytes = new byte[FRAME * 4];
        for (int i = 0; i < FRAME; i++) {
            long sample = at + i;
            if (sample < cutAt) {
                put(bytes, i, sample);
            } else if (sample >= cutAt + silence) {
                put(bytes, i, sample - silence);
            } else {
                SimulatedOutput.sample(bytes, i, (short) (i % 2 == 0 ? dither : -dither), dither);
            }
        }
        return bytes;
    }

    private static void put(byte[] bytes, int i, long place) {
        SimulatedOutput.sample(bytes, i, SimulatedOutput.left(place),
                SimulatedOutput.right(place));
    }

    private AudioFrame next() {
        AudioFrame frame = SentFrames.frame(payload(sent), origin + sent,
                DUE + SentFrames.nanos(sent));
        sent += FRAME;
        return frame;
    }

    /** What had come when the pause took effect. */
    private void beginWith(int frames) {
        List<SoundPiece> came = new ArrayList<>();
        for (int i = 0; i < frames; i++) came.add(held.piece(next(), 1));
        held.begin(came, Long.MIN_VALUE);
    }

    private void take(int frames, boolean resumed, boolean playing) {
        for (int i = 0; i < frames; i++) held.take(next(), 2, resumed, playing);
    }

    /** Takes frames until the new music came, and a little more of it. */
    private void takeUntilAhead(boolean resumed) {
        for (int i = 0; i < 2000 && !held.aheadCame(); i++) take(1, resumed, false);
        assertTrue("the new music came", held.aheadCame());
        take(5, resumed, false);
    }

    /** Every sample once, in order, and each at the instant it is due after the resume. */
    private void assertGoesOn(List<SoundPiece> played, long firstPlace) {
        long place = firstPlace;
        long position = played.get(0).position;
        for (SoundPiece piece : played) {
            assertEquals("no place left between two pieces", position, piece.position);
            assertTrue(piece.frames > 0 && piece.frames <= FRAME);
            long due = DUE + SentFrames.nanos(piece.position - origin);
            assertTrue("due " + (piece.senderTimeNs - due) + " ns off",
                    Math.abs(piece.senderTimeNs - due) < 50_000);
            if (!piece.lost()) {
                for (int i = 0; i < piece.frames; i++) {
                    assertEquals(SimulatedOutput.left(place + i), piece.samples[2 * i]);
                    assertEquals(SimulatedOutput.right(place + i), piece.samples[2 * i + 1]);
                }
            }
            place += piece.frames;
            position = piece.end();
            assertFalse("continuous music is not bent", piece.apart);
        }
    }

    @Test public void soundLeftOutOfAFrameBeforeThePauseLeavesItsPlaceAndNothingElse() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(844) / FRAME * FRAME;
        List<SoundPiece> came = new ArrayList<>();
        for (int i = 0; i < 195; i++) {
            SoundPiece piece = held.piece(next(), 1);
            // A realignment left out the first 100 samples of a frame shortly before.
            came.add(i == 150 ? piece.part(100, FRAME, RATE) : piece);
        }
        held.begin(came, Long.MIN_VALUE);
        takeUntilAhead(false);
        assertEquals("all of it is held", origin, held.heldFrom());
        assertEquals(cutAt * 1000 / RATE, held.heldMillis());
        List<SoundPiece> played = held.release();
        assertEquals(SimulatedOutput.left(0), played.get(0).samples[0]);
        long position = played.get(0).position;
        int lost = 0;
        for (SoundPiece piece : played) {
            assertEquals("no place left between two pieces", position, piece.position);
            position = piece.end();
            if (piece.lost()) {
                assertEquals("what was left out keeps its place", 100, piece.frames);
                lost++;
            }
        }
        assertEquals(1, lost);
    }

    @Test public void theHeldMusicEndsWhereTheNewOneBeginsWhereverThePauseCutsTheFrames() {
        for (int edge : new int[] {0, 1, 175, 351}) {
            for (int wake : new int[] {0, 1, 200, 351}) {
                for (int dithered : new int[] {0, 1}) {
                    HeldSoundTest one = new HeldSoundTest();
                    one.dither = (short) dithered;
                    one.cutAt = 200L * FRAME + edge;
                    one.silence = SentFrames.samples(844) / FRAME * FRAME + wake;
                    one.beginWith(195);
                    one.takeUntilAhead(false);
                    assertEquals(one.origin + one.cutAt, one.held.heldEnd());
                    assertEquals(one.origin + one.cutAt + one.silence, one.held.newFrom());
                    List<SoundPiece> played = one.held.release();
                    one.assertGoesOn(played, 0);
                    assertTrue(played.get(0).held);
                    assertFalse(played.get(played.size() - 1).held);
                }
            }
        }
    }

    @Test public void theSilenceMayBeginBeforeThePauseIsTold() {
        cutAt = 120L * FRAME + 7;
        silence = SentFrames.samples(1_400);
        // The sender stopped 0.57 s before it said so: what came last is silence already.
        beginWith(120 + 71);
        take(60, false, false);
        assertEquals(origin + cutAt, held.heldEnd());
        assertEquals((cutAt) * 1000 / RATE, held.heldMillis());
        takeUntilAhead(true);
        assertGoesOn(held.release(), 0);
    }

    @Test public void aPauseOfAThirdOfASecondIsOneOnceTheMusicIsResumed() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(330);
        beginWith(198);
        takeUntilAhead(false);
        assertGoesOn(held.release(), 0);
    }

    @Test public void aShorterSilenceIsAPauseOnlyOnceTheMusicIsKnownToBeResumed() {
        cutAt = 200L * FRAME + 11;
        silence = SentFrames.samples(180);
        beginWith(198);
        take(60, false, false);
        assertFalse("nothing says yet that this silence is not the music's",
                held.aheadCame());
        held.resumed();
        assertTrue(held.aheadCame());
        assertEquals(origin + cutAt, held.heldEnd());
        assertEquals(origin + cutAt + silence, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void aSilenceOfTheMusicInFlightStaysWithIt() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(200);
        beginWith(198);
        take(60, false, false);
        // The pause itself comes now, and is as long as any.
        long second = sent;
        for (int i = 0; i < 60; i++) {
            held.take(SentFrames.frame(new byte[FRAME * 4], origin + sent,
                    DUE + SentFrames.nanos(sent)), 2, false, false);
            sent += FRAME;
        }
        assertFalse(held.aheadCame());
        assertEquals(origin + second, held.heldEnd());
    }

    @Test public void musicThatGoesOnAfterPlayingSaysThatNothingWasPaused() {
        cutAt = Long.MAX_VALUE / 2;
        beginWith(200);
        take(30, false, false);
        assertFalse(held.neverPaused());
        take(39, true, true);
        assertTrue(held.neverPaused());
        List<SoundPiece> since = held.giveUp(1);
        assertEquals("nothing from before the pause", 69, since.size());
    }

    @Test public void framesLostAtTheEdgesAreNeitherSilenceNorSound() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(900);
        beginWith(150);
        for (int i = 150; i < 200; i++) {
            AudioFrame frame = next();
            // Forty frames, 0.32 s, lost on the way.
            held.take(i >= 160 && i < 199 ? SentFrames.frame(null, frame.samplePosition,
                    frame.senderTimeNs) : frame, 2, false, false);
        }
        assertFalse(held.aheadCame());
        assertEquals("a loss is no silence", origin + cutAt, held.heldEnd());
        takeUntilAhead(false);
        List<SoundPiece> played = held.release();
        assertGoesOn(played, 0);
        assertTrue(played.get(170).lost());
    }

    @Test public void aBriefNoiseDuringThePauseIsNotTheMusic() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(60_000);
        beginWith(200);
        take(100, false, false);
        for (int i = 0; i < 20; i++) {
            held.take(SentFrames.frame(SimulatedOutput.music(7_000_000 + i * FRAME, FRAME),
                    origin + sent, DUE + SentFrames.nanos(sent)), 2, false, false);
            sent += FRAME;
        }
        assertTrue(held.aheadCame());
        take(50, false, false);
        assertFalse("it stopped before anything was resumed", held.aheadCame());
        silence = sent - cutAt + 10 * FRAME;
        takeUntilAhead(true);
        assertGoesOn(held.release(), 0);
    }

    @Test public void aSenderThatStopsCountingWhileItPausesIsFollowedByItsInstants() {
        cutAt = Long.MAX_VALUE / 2;
        beginWith(200);
        long wait = 5_000_000_000L;
        for (int i = 0; i < 5; i++) {
            AudioFrame frame = next();
            held.take(SentFrames.frame(frame.payload, frame.samplePosition,
                    frame.senderTimeNs + wait), 2, false, false);
        }
        assertTrue(held.aheadCame());
        long end = origin + 200L * FRAME;
        assertEquals(end, held.heldEnd());
        assertEquals(end, held.newFrom());
        SoundPiece first = held.release().get(0);
        assertEquals(origin, first.position);
        assertTrue(Math.abs(first.senderTimeNs - DUE - wait) < 50_000);
    }

    @Test public void theCountOfSamplesMayGoPastThirtyTwoBits() {
        origin = 0xffffffffL - 100L * FRAME;
        cutAt = 200L * FRAME + 3;
        silence = SentFrames.samples(700);
        beginWith(195);
        takeUntilAhead(false);
        assertGoesOn(held.release(), 0);
    }

    @Test public void aNewStreamGoesOnFromWhatTheOneBeforeLeft() {
        cutAt = 200L * FRAME + 100;
        silence = SentFrames.samples(60_000);
        beginWith(198);
        take(4, false, false);
        held.streamClosed();
        assertEquals(cutAt * 1000 / RATE, held.heldMillis());
        held.streamOpened(new PcmDecoder());
        origin = 3_000_000_000L;
        sent = 0;
        // 0.85 s of silence at the beginning of the new stream, then the music goes on.
        long lead = SentFrames.samples(850);
        long end = held.heldEnd();
        for (int i = 0; i < 120; i++) {
            byte[] bytes = new byte[FRAME * 4];
            for (int j = 0; j < FRAME; j++) {
                long at = sent + j;
                if (at >= lead) put(bytes, j, cutAt + at - lead);
            }
            held.take(SentFrames.frame(bytes, origin + sent, DUE + SentFrames.nanos(sent)), 2,
                    true, true);
            sent += FRAME;
        }
        assertEquals(50_000L + cutAt, end);
        assertEquals(origin + lead, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void theFirstMusicOfANewStreamNeedsNoSilenceBeforeIt() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(60_000);
        beginWith(200);
        held.streamClosed();
        held.streamOpened(new PcmDecoder());
        origin = 70_000_000L;
        sent = cutAt;
        long jump = cutAt;
        cutAt = Long.MAX_VALUE / 2;
        take(3, true, true);
        assertTrue(held.aheadCame());
        assertEquals(origin + jump, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void nothingFromBeforeAPlaceIsHeld() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(60_000);
        List<SoundPiece> came = new ArrayList<>();
        for (int i = 0; i < 200; i++) came.add(held.piece(next(), 1));
        held.begin(came, origin + 100L * FRAME + 5);
        assertEquals((100L * FRAME - 5) * 1000 / RATE, held.heldMillis());
        take(60, false, false);
        silence = sent - cutAt;
        takeUntilAhead(true);
        assertGoesOn(held.release(), 100L * FRAME + 5);
    }

    @Test public void aSecondPauseKeepsWhatGoesTogether() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(500) / FRAME * FRAME;
        beginWith(195);
        takeUntilAhead(true);
        held.pausedAgain(true);
        assertFalse(held.aheadCame());
        long end = sent - silence;
        cutAt += silence;
        assertEquals(origin + sent, held.heldEnd());
        assertEquals(end * 1000 / RATE, held.heldMillis());
        // The second silence, then the music again.
        for (int i = 0; i < 100; i++) {
            held.take(SentFrames.frame(new byte[FRAME * 4], origin + sent,
                    DUE + SentFrames.nanos(sent)), 2, false, false);
            sent += FRAME;
        }
        long shift = sent;
        for (int i = 0; i < 5; i++) {
            held.take(SentFrames.frame(SimulatedOutput.music(end + i * FRAME, FRAME),
                    origin + sent, DUE + SentFrames.nanos(sent)), 2, true, true);
            sent += FRAME;
        }
        assertEquals(origin + shift, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void aSecondPauseKeepsWhatGoesTogetherWhereverItsEdgesFall() {
        cutAt = 200L * FRAME + 7;
        silence = SentFrames.samples(500) / FRAME * FRAME + 13;
        beginWith(195);
        takeUntilAhead(true);
        held.pausedAgain(true);
        assertFalse(held.aheadCame());
        long end = sent - silence;
        cutAt += silence;
        assertEquals(origin + sent, held.heldEnd());
        assertEquals(end * 1000 / RATE, held.heldMillis());
        // The second silence, then the music again.
        for (int i = 0; i < 100; i++) {
            held.take(SentFrames.frame(new byte[FRAME * 4], origin + sent,
                    DUE + SentFrames.nanos(sent)), 2, false, false);
            sent += FRAME;
        }
        long shift = sent;
        for (int i = 0; i < 5; i++) {
            held.take(SentFrames.frame(SimulatedOutput.music(end + i * FRAME, FRAME),
                    origin + sent, DUE + SentFrames.nanos(sent)), 2, true, true);
            sent += FRAME;
        }
        assertEquals(origin + shift, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void aSecondPauseAfterABriefMusicKeepsAllOfItTogether() {
        cutAt = 200L * FRAME + 7;
        silence = SentFrames.samples(1_500) + 13;
        beginWith(195);
        takeUntilAhead(true);
        // A little music, then silence again before the second pause is told.
        long stopsAt = sent + 7;
        while (sent < stopsAt + SentFrames.samples(500)) {
            byte[] bytes = new byte[FRAME * 4];
            for (int i = 0; i < FRAME; i++) {
                long at = sent + i;
                if (at < stopsAt) put(bytes, i, at - silence);
            }
            held.take(SentFrames.frame(bytes, origin + sent, DUE + SentFrames.nanos(sent)), 2,
                    true, true);
            sent += FRAME;
        }
        held.pausedAgain(true);
        assertEquals(origin + stopsAt, held.heldEnd());
        long end = stopsAt - silence;
        long second = sent + SentFrames.samples(400) + 5;
        while (sent < second + 4 * FRAME) {
            byte[] bytes = new byte[FRAME * 4];
            for (int i = 0; i < FRAME; i++) {
                long at = sent + i;
                if (at >= second) put(bytes, i, end + at - second);
            }
            held.take(SentFrames.frame(bytes, origin + sent, DUE + SentFrames.nanos(sent)), 2,
                    true, true);
            sent += FRAME;
        }
        assertEquals(origin + second, held.newFrom());
        assertGoesOn(held.release(), 0);
    }

    @Test public void aSecondPauseKeepsOnlyTheNewMusicWhenNothingSaysItFollows() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(500) / FRAME * FRAME;
        beginWith(195);
        takeUntilAhead(true);
        take(80, true, false);
        held.pausedAgain(false);
        assertEquals((sent - cutAt - silence) * 1000 / RATE, held.heldMillis());
    }

    @Test public void moreThanFourSecondsIsTooMuch() {
        cutAt = Long.MAX_VALUE / 2;
        beginWith(220);
        take(280, false, false);
        assertFalse(held.overflowed());
        take(20, false, false);
        assertTrue(held.overflowed());
    }

    @Test public void aJoinThatJumpsIsSetApart() {
        cutAt = 200L * FRAME;
        silence = SentFrames.samples(500) / FRAME * FRAME;
        beginWith(200);
        take(60, true, false);
        held.take(SentFrames.frame(SimulatedOutput.music(8_010_000, FRAME), origin + sent,
                DUE + SentFrames.nanos(sent)), 2, true, true);
        List<SoundPiece> played = held.release();
        assertTrue(played.get(played.size() - 1).apart);
    }

    @Test public void aSilentFrameIsDecodedOnceHoweverLongThePause() {
        int[] decodes = new int[1];
        AudioDecoder counting = new AudioDecoder() {
            private final PcmDecoder inner = new PcmDecoder();
            @Override public void decode(byte[] frame, long tag, Output output) {
                decodes[0]++;
                inner.decode(frame, tag, output);
            }
            @Override public void reset() {}
            @Override public void release() {}
        };
        HeldSound counted = new HeldSound(FORMAT, counting);
        cutAt = 10L * FRAME;
        silence = SentFrames.samples(600_000);
        List<SoundPiece> came = new ArrayList<>();
        for (int i = 0; i < 10; i++) came.add(counted.piece(next(), 1));
        counted.begin(came, Long.MIN_VALUE);
        for (int i = 0; i < 75_000; i++) counted.take(next(), 2, false, false);
        assertEquals(11, decodes[0]);
        assertFalse(counted.overflowed());
    }
}
