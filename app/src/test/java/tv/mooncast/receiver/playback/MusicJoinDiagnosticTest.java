package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** Observes samples accepted by the output, including ramps, without changing them. */
public class MusicJoinDiagnosticTest {
    private static final long MS = SimulatedOutput.MS;
    private static final int RATE = SimulatedOutput.RATE;
    private static final int FRAME = 352;

    @Test public void correlationUsesThePcmActuallyAcceptedInPartialOutputWrites()
            throws Exception {
        Fixture f = new Fixture();
        f.maxWrite = 74;
        short[] held = randomStereo(RATE, 91);
        short[] after = randomStereo(RATE * 3 / 5, 92);
        System.arraycopy(held, (RATE - 5437) * 2, after, 0, RATE * 40 / 1000 * 2);
        f.pcm(held, true);
        f.pcm(after, false);
        f.advance(300);
        String line = f.onlyJoin();
        assertTrue(line, line.contains("best lag -5437 frames"));
        assertTrue(line, line.contains("score 1.0000"));
        assertTrue(line, line.contains("gain correction none"));
        assertTrue(line, line.contains("silence written 0.000 ms"));
        assertEquals((held.length + after.length) / 2, f.out.heard.size());
        for (int i = JoinRamp.framesAt(RATE); i < f.out.heard.size(); i++) {
            short[] source = i < RATE ? held : after;
            int at = i < RATE ? i : i - RATE;
            assertEquals(source[at * 2], f.out.heard.get(i).left);
            assertEquals(source[at * 2 + 1], f.out.heard.get(i).right);
        }
    }

    private static short[] randomStereo(int frames, int seed) {
        java.util.Random random = new java.util.Random(seed);
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            pcm[2 * i] = (short) ((1000 + random.nextInt(3001)) * (random.nextBoolean() ? 1 : -1));
            pcm[2 * i + 1] = (short) -pcm[2 * i];
        }
        return pcm;
    }

    @Test public void reportsEightHundredHeldAndFourHundredNewMillisecondsWithoutChangingSamples()
            throws Exception {
        Fixture f = new Fixture();
        f.sound(1000, (short) 8192, true);
        f.sound(600, (short) 4096, false);
        f.advance(300);
        String line = f.onlyJoin();
        assertTrue(line, line.contains("held [" + repeated("-12.0", 40) + "]"));
        assertTrue(line, line.contains("new [" + repeated("-18.1", 20) + "]"));
        assertTrue(line, line.contains("silence written 0.000 ms"));
        assertTrue(line, line.endsWith("complete"));
        // Apart from the existing initial 5 ms ramp, the observer leaves every sample alone.
        List<SimulatedOutput.Heard> heard = f.out.heard;
        assertEquals(1600L * RATE / 1000, heard.size());
        for (int i = JoinRamp.framesAt(RATE); i < heard.size(); i++) {
            short expected = (short) (i < 1000L * RATE / 1000 ? 8192 : 4096);
            assertEquals("left " + i, expected, heard.get(i).left);
            assertEquals("right " + i, expected, heard.get(i).right);
        }
    }

    @Test public void partialWritesAreCountedOnceAndTheTwentyMillisecondBinsEndAtTheJoin()
            throws Exception {
        Fixture f = new Fixture();
        f.maxWrite = 74; // 37 stereo frames: neither a source frame nor a level bin.
        f.sound(607, (short) 3000, true);
        for (int i = 0; i < 20; i++) f.sound(20, (short) (1000 + i * 500), true);
        f.sound(600, (short) 8192, false);
        f.advance(300);
        String line = f.onlyJoin();
        List<String> expected = new ArrayList<>(java.util.Collections.nCopies(20,
                String.format(java.util.Locale.ROOT, "%.1f", 20 * Math.log10(3000 / 32768.0))));
        for (int i = 0; i < 20; i++) {
            expected.add(String.format(java.util.Locale.ROOT, "%.1f",
                    20 * Math.log10((1000 + i * 500) / 32768.0)));
        }
        assertTrue(line, line.contains("held [" + String.join(" ", expected) + "]"));
        assertTrue(line, line.contains("new [" + repeated("-12.0", 20) + "]"));
    }

    @Test public void includesActualRampedSilenceAndReadsCountersAtPresentation()
            throws Exception {
        Fixture f = new Fixture();
        f.counterJoinNs = f.firstDue + 1000 * MS;
        f.sound(1000, (short) 8192, true);
        f.silence(20);
        f.sound(580, (short) 4096, false);
        f.advance(300);
        String line = f.onlyJoin();
        assertTrue(line, line.contains("silence written 20.000 ms"));
        assertTrue(line, line.contains("underruns 3 at estimated join"));
        assertTrue(line, line.contains("7 after 400 ms"));
        // The 5 ms ramp into silence was written too: the first new bin is not -inf.
        assertFalse(line, line.contains("new [-inf"));
    }

    @Test public void aDiscardBeforeTheJoinReportsAnIncompleteWindowOnlyOnce()
            throws Exception {
        Fixture f = new Fixture();
        f.sound(600, (short) 8192, true);
        f.playback.discard();
        f.playback.discard();
        String line = f.onlyJoin();
        assertTrue(line, line.endsWith("discarded before join"));
        assertTrue(line, line.contains("new [" + repeated("na", 20) + "]"));
    }

    @Test public void closingBeforeTheObservationEndsStillReportsTheResume() throws Exception {
        for (boolean joined : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            f.sound(600, (short) 8192, true);
            if (joined) f.sound(100, (short) 4096, false);
            f.playback.closeDiagnostic();
            f.playback.closeDiagnostic();
            String line = f.onlyJoin();
            assertTrue(line, line.endsWith(joined ? "closed before +400 ms" : "closed before join"));
        }
    }

    @Test public void aJoinMergedByAnotherPauseIsObservedAlongsideTheFollowingJoin()
            throws Exception {
        Fixture f = new Fixture();
        f.maxWrite = 74;
        HeldSound held = new HeldSound(new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME),
                new PcmDecoder());
        List<SoundPiece> first = new ArrayList<>();
        long at = 0;
        int left = RATE;
        while (left > 0) {
            int count = Math.min(FRAME, left);
            short[] samples = new short[count * 2];
            Arrays.fill(samples, (short) 8192);
            first.add(new SoundPiece(at, count, samples,
                    f.firstDue + at * 1_000_000_000L / RATE, f.time.now));
            at += count;
            left -= count;
        }
        held.begin(first, Long.MIN_VALUE);
        at = take(held, f, at, 600, (short) 0);
        at = take(held, f, at, 200, (short) 8192);
        assertTrue(held.aheadCame());
        held.pausedAgain(true);
        at = take(held, f, at, 600, (short) 0);
        take(held, f, at, 600, (short) 8192);
        assertTrue(held.aheadCame());
        for (SoundPiece piece : held.release()) playInTwoParts(f, piece);
        f.advance(500);
        // The two joins are only 200 ms apart: their 400 ms observations overlap.
        List<String> lines = f.joinLines();
        assertEquals(lines.toString(), 2, lines.size());
        for (String line : lines) {
            assertTrue(line, line.contains("held [" + repeated("-12.0", 40) + "]"));
            assertTrue(line, line.contains("new [" + repeated("-12.0", 20) + "]"));
            assertTrue(line, line.contains("silence written 0.000 ms"));
            assertTrue(line, line.endsWith("complete"));
        }
        assertEquals(1800L * RATE / 1000, f.out.heard.size());
        for (int i = JoinRamp.framesAt(RATE); i < f.out.heard.size(); i++) {
            assertEquals("left " + i, 8192, f.out.heard.get(i).left);
            assertEquals("right " + i, 8192, f.out.heard.get(i).right);
        }
    }

    @Test public void anUnheardJoinSurvivesAnotherPauseOnlyWhileItsStartIsUnconsumed()
            throws Exception {
        for (boolean consumeJoin : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            f.maxWrite = 74;
            HeldSound held = holdingOneSecond(f);
            long at = take(held, f, RATE, 600, (short) 0);
            take(held, f, at, 8, (short) 8192);
            assertTrue(held.aheadCame());
            List<SoundPiece> released = held.release();
            long joinPosition = released.stream().filter(piece -> !piece.held)
                    .findFirst().get().position;
            for (SoundPiece piece : released) f.playback.play(piece);
            // Its first new frame is in the output, behind the end of the held music.
            if (consumeJoin) {
                for (int i = 0; i < 200
                        && f.playback.unheard().get(0).position <= joinPosition; i++) {
                    f.time.now += MS;
                    f.out.advance();
                }
            }
            List<SoundPiece> unheard = f.playback.unheard();
            assertFalse(unheard.isEmpty());
            assertEquals(consumeJoin, unheard.get(0).position > joinPosition);
            int frames = unheard.stream().mapToInt(piece -> piece.frames).sum();
            f.playback.discard();
            MusicJoinReport.awaitIdleForTest(f);
            f.lines.clear();
            f.out.heard.clear();
            f.firstDue = f.time.now + 100 * MS
                    - unheard.get(0).position * 1_000_000_000L / RATE;
            for (SoundPiece piece : unheard) {
                long due = f.firstDue + piece.position * 1_000_000_000L / RATE;
                playInTwoParts(f, piece.heldAt(piece.position, due));
            }
            f.position = unheard.get(unheard.size() - 1).end();
            f.sound(500, (short) 8192, true);
            f.sound(600, (short) 8192, false);
            f.advance(500);
            List<String> lines = f.joinLines();
            assertEquals(lines.toString(), consumeJoin ? 1 : 2, lines.size());
            for (String line : lines) {
                assertTrue(line, line.contains("new [" + repeated("-12.0", 20) + "]"));
                assertTrue(line, line.endsWith("complete"));
            }
            assertEquals(frames + 1100L * RATE / 1000, f.out.heard.size());
            for (int i = JoinRamp.framesAt(RATE); i < f.out.heard.size(); i++) {
                assertEquals("left " + i, 8192, f.out.heard.get(i).left);
                assertEquals("right " + i, 8192, f.out.heard.get(i).right);
            }
        }
    }

    private static HeldSound holdingOneSecond(Fixture f) {
        HeldSound held = new HeldSound(new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME),
                new PcmDecoder());
        List<SoundPiece> pieces = new ArrayList<>();
        for (int at = 0; at < RATE; at += FRAME) {
            int count = Math.min(FRAME, RATE - at);
            short[] samples = new short[count * 2];
            Arrays.fill(samples, (short) 8192);
            pieces.add(new SoundPiece(at, count, samples,
                    f.firstDue + at * 1_000_000_000L / RATE, f.time.now));
        }
        held.begin(pieces, Long.MIN_VALUE);
        return held;
    }

    private static void playInTwoParts(Fixture f, SoundPiece piece) throws Exception {
        if (piece.frames < 2) {
            f.playback.play(piece);
            return;
        }
        int half = piece.frames / 2;
        f.playback.play(piece.part(0, half, RATE));
        f.playback.play(piece.part(half, piece.frames, RATE));
    }

    private static long take(HeldSound held, Fixture f, long at, int ms, short amplitude) {
        int left = ms * RATE / 1000;
        while (left > 0) {
            int count = Math.min(FRAME, left);
            byte[] pcm = new byte[count * 4];
            for (int i = 0; i < count; i++) SimulatedOutput.sample(pcm, i, amplitude, amplitude);
            AudioFrame frame = SentFrames.frame(pcm, at,
                    f.firstDue + at * 1_000_000_000L / RATE);
            held.take(frame, f.time.now, true, false);
            at += count;
            left -= count;
        }
        return at;
    }

    @Test public void ordinaryAudioHasNoResumeDiagnostic() throws Exception {
        Fixture f = new Fixture();
        f.sound(1200, (short) 8192, false);
        f.advance(300);
        assertTrue(f.joinLines().isEmpty());
    }

    private static String repeated(String value, int count) {
        return String.join(" ", java.util.Collections.nCopies(count, value));
    }

    private static final class Fixture implements PcmOutput, ReceiverLog {
        final SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        final SimulatedOutput out = new SimulatedOutput(time);
        final List<String> lines = new ArrayList<>();
        final AudioPlayback playback;
        long firstDue;
        long position;
        long counterJoinNs = Long.MAX_VALUE;
        int maxWrite = Integer.MAX_VALUE;

        Fixture() throws Exception {
            SenderClock clock = new SenderClock();
            clock.onExchange(time.now, time.now, time.now, time.now);
            playback = new AudioPlayback(new AudioFormat(AudioFormat.Codec.PCM, RATE, 2,
                    FRAME), clock, new PlaybackDelay(), new PlaybackStats(false), this,
                    new PcmDecoder(), this, () -> time.now, () -> false);
            playback.reserveHeldDiagnostic(List.of());
            advance(200);
            playback.discard();
            out.heard.clear();
            firstDue = time.now + 100 * MS;
        }

        void sound(int ms, short amplitude, boolean held) throws Exception {
            pieces(ms, amplitude, held, false);
        }

        void silence(int ms) throws Exception { pieces(ms, (short) 0, false, true); }

        void pcm(short[] samples, boolean held) throws Exception {
            for (int at = 0; at < samples.length; at += FRAME * 2) {
                short[] part = Arrays.copyOfRange(samples, at, Math.min(samples.length, at + FRAME * 2));
                long due = firstDue + position * 1_000_000_000L / RATE;
                SoundPiece piece = new SoundPiece(position, part.length / 2, part, due, time.now);
                playback.play(held ? piece.heldAt(position, due) : piece);
                position += piece.frames;
            }
        }

        void pieces(int ms, short amplitude, boolean held, boolean lost) throws Exception {
            int left = ms * RATE / 1000;
            while (left > 0) {
                int count = Math.min(FRAME, left);
                short[] samples = lost ? null : new short[count * 2];
                if (samples != null) Arrays.fill(samples, amplitude);
                long due = firstDue + position * 1_000_000_000L / RATE;
                SoundPiece piece = new SoundPiece(position, count, samples, due, time.now);
                playback.play(held ? piece.heldAt(position, due) : piece);
                position += count;
                left -= count;
            }
        }

        void advance(int ms) throws Exception {
            for (int i = 0; i < ms; i += 2) {
                time.now += 2 * MS;
                out.advance();
                playback.idle();
            }
        }

        List<String> joinLines() {
            MusicJoinReport.awaitIdleForTest(this);
            return lines.stream().filter(s -> s.startsWith("Music join:")).toList();
        }

        String onlyJoin() {
            assertEquals(lines.toString(), 1, joinLines().size());
            return joinLines().get(0);
        }

        @Override public int write(short[] samples, int offset, int count) {
            return out.write(samples, offset, Math.min(count, maxWrite));
        }
        @Override public long writeWaitNs() { return out.writeWaitNs(); }
        @Override public long consumedFrames() { return out.consumedFrames(); }
        @Override public boolean presentation(Presentation into) { return out.presentation(into); }
        @Override public boolean setSpeed(double value) { return out.setSpeed(value); }
        @Override public void setGain(float value) { out.setGain(value); }
        @Override public void discard() { out.discard(); }
        @Override public void reopen() { out.reopen(); }
        @Override public void release() { out.release(); }
        @Override public int underruns() {
            if (counterJoinNs == Long.MAX_VALUE) return out.underruns();
            return time.now < counterJoinNs ? 2 : time.now < counterJoinNs + 400 * MS ? 3 : 7;
        }
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }
}
