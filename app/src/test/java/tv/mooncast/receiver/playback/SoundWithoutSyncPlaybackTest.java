package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ArrivalTimedSound;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.music.TrackBar;

/**
 * A stream of music without any synchronisation packet, from its frames to what is heard and to
 * the bar of the music, on simulated time.
 */
public final class SoundWithoutSyncPlaybackTest {
    private static final long MS = 1_000_000L;
    private static final int SAMPLES = ArrivalTimedSound.SAMPLES;
    private static final int RATE = ArrivalTimedSound.RATE;
    private static final long FRAME_NS = SAMPLES * 1_000_000_000L / RATE;
    private static final long LEAD = 1_750 * MS;

    private long now = 5_000_000 * MS;
    private final SenderClock clock = new SenderClock();
    private final PlaybackStats stats = new PlaybackStats(false);
    private final Output output = new Output();
    private final ArrayDeque<AudioFrame> queue = new ArrayDeque<>();
    private final AudioPlayback playback = new AudioPlayback(ArrivalTimedSound.format(), clock,
            new PlaybackDelay(), stats, ReceiverLog.NONE, new Silent(), output, () -> now,
            () -> false);
    private final TrackBar bar = new TrackBar(() -> playback.position().snapshot());
    private final long start = now;
    private ArrivalTimedSound sound;

    @Before public void open() throws Exception {
        // The sender's clock, measured, is an hour ahead.
        clock.onExchange(now, now + 3_600_000 * MS, now + 3_600_000 * MS, now);
        sound = new ArrivalTimedSound(clock, () -> now, queue::add, () -> {
            queue.clear();
            playback.discard();
        });
    }

    @After public void close() { sound.close(); }

    @Test public void theSoundIsHeardItsLeadAfterItArrivesAndMovesTheBar() throws Exception {
        // The track is at 10 s at the first sample of frame 50, says the sender.
        bar.told(new TrackProgress(10_000, 200_000, now, 50L * SAMPLES, RATE), now);
        stream(0, 210);
        assertNull("nothing is heard before its lead is over", playback.position().snapshot());
        assertEquals(10_000, bar.positionMs());
        stream(210, 2_000);
        assertHeard(start);
        assertEquals(10_000 + (playback.position().snapshot().samplePosition - 50L * SAMPLES)
                * 1_000 / RATE, bar.positionMs(), 20);
        assertTrue("moved by " + bar.positionMs(), bar.positionMs() > 23_000);
        assertCounted("untimed", 0);
        assertCounted("realigned", 0);
        assertCounted("cut_ms", 0);
    }

    @Test public void afterAPauseTheBarGoesOnWithTheSound() throws Exception {
        bar.told(new TrackProgress(10_000, 200_000, now, 0, RATE), now);
        stream(0, 800);
        bar.state(TrackPlaybackState.PAUSED, now);
        sound.flush(800);
        long paused = bar.positionMs();
        pass(5_000);
        assertEquals("the bar stands still", paused, bar.positionMs());
        bar.state(TrackPlaybackState.PLAYING, now);
        bar.told(new TrackProgress(16_386, 200_000, now, 800L * SAMPLES, RATE), now);
        long resumed = now;
        stream(800, 2_000);
        assertHeard(resumed - 800 * FRAME_NS);
        assertEquals(10_000 + playback.position().snapshot().samplePosition * 1_000 / RATE,
                bar.positionMs(), 20);
        assertCounted("untimed", 0);
        assertCounted("realigned", 0);
    }

    /** Frames from {@code from} on come at their pace and are played as they are handed over. */
    private void stream(int from, int to) throws Exception {
        for (int i = from; i < to; i++) {
            sound.frame(i);
            pass(FRAME_NS / (double) MS);
        }
    }

    private void pass(double ms) throws Exception {
        long untilNs = now + (long) (ms * MS);
        while (now < untilNs) {
            now = Math.min(untilNs, now + FRAME_NS);
            output.advance(now);
            AudioFrame next;
            if (queue.isEmpty()) playback.idle();
            while ((next = queue.poll()) != null) {
                playback.play(next.payload, next.samplePosition, next.senderTimeNs, now,
                        !queue.isEmpty());
            }
            playback.observePosition();
            bar.tick(now);
        }
    }

    /** What is heard now left the sender, whose first sample did at {@code firstNs}, so long ago. */
    private void assertHeard(long firstNs) {
        AudioPosition.Snapshot heard = playback.position().snapshot();
        long leftNs = firstNs + heard.samplePosition * 1_000_000_000L / RATE;
        assertEquals(LEAD, heard.atNanoTime - leftNs, 20 * MS);
    }

    private void assertCounted(String name, long count) {
        String line = stats.report(0);
        assertTrue(line, line.matches(".* " + name + "=" + count + "\\b.*"));
    }

    private static final class Silent implements AudioDecoder {
        @Override public void decode(byte[] frame, long tag, Output pcm) {
            pcm.onPcm(tag, new short[2 * SAMPLES]);
        }

        @Override public void reset() {}
        @Override public void release() {}
    }

    /** Plays from its first frame on, at the rate, and presents each one 80 ms later. */
    private static final class Output implements PcmOutput {
        private static final long LATENCY_FRAMES = 80L * RATE / 1_000;
        private long written;
        private double consumed;
        private long atNs;
        private double speed = 1;

        void advance(long toNs) {
            if (written > 0) {
                consumed = Math.min(written, consumed + (toNs - atNs) * RATE * speed / 1e9);
            }
            atNs = toNs;
        }

        @Override public int write(short[] samples, int offset, int count) {
            written += count / 2;
            return count;
        }

        @Override public void reopen() { discard(); }
        @Override public long consumedFrames() { return (long) consumed; }

        @Override public boolean presentation(Presentation into) {
            if (consumed <= LATENCY_FRAMES) return false;
            into.frame = (long) consumed - LATENCY_FRAMES;
            into.nanoTime = atNs;
            return true;
        }

        @Override public boolean setSpeed(double factor) {
            speed = factor;
            return true;
        }

        @Override public void setGain(float gain) {}
        @Override public void discard() { written = 0; consumed = 0; }
        @Override public int underruns() { return 0; }
        @Override public void release() {}
    }
}
