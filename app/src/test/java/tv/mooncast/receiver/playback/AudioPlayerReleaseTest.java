package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A closing diagnostic cannot keep the output or either decoder alive. */
public class AudioPlayerReleaseTest {
    @Test public void aFailedDiagnosticStillReleasesEveryDevice() throws Exception {
        closesEveryDevice("diagnostic");
    }

    @Test public void aFailedOutputReleaseStillReleasesBothDecoders() throws Exception {
        closesEveryDevice("output");
    }

    @Test public void aFailedDecoderReleaseStillReleasesThePauseDecoder() throws Exception {
        closesEveryDevice("decoder");
    }

    private static void closesEveryDevice(String fails) throws Exception {
        Fixture f = new Fixture(fails);
        f.prepareHeldReplay();
        assertEquals("both the stream and pause decoder were opened", 2, f.opened);
        assertTrue("held samples reached the output", f.musicWritten);
        assertEquals("the diagnostic still awaits the join", 0, f.joins);
        f.thread.setUncaughtExceptionHandler((thread, failure) -> f.uncaught.set(failure));
        // The device scheduler has not started the thread yet. Close first so its run()
        // enters finally directly, without advancing or completing the pending diagnostic.
        f.player.close();
        f.thread.start();
        f.thread.join(1000);
        assertFalse("shutdown has completed", f.thread.isAlive());
        assertTrue("final diagnostic delivered asynchronously", f.reported.await(1, TimeUnit.SECONDS));
        assertEquals("one final diagnostic", 1, f.joins);
        assertTrue("output released", f.output.released);
        assertEquals("both decoders released, once each", List.of(0, 1), f.released);
        assertSame("device failures survive cleanup; diagnostic failures stay on its worker",
                fails.equals("diagnostic") ? null : f.failure, f.uncaught.get());
    }

    private static final class Fixture implements AudioPlayer.Devices, ReceiverLog, PcmOutput {
        private static final long MS = 1_000_000L;
        private static final int RATE = SimulatedOutput.RATE;
        private static final int FRAME = SentFrames.FRAME;
        final SimulatedOutput.Clock time = new SimulatedOutput.Clock();
        final SimulatedOutput output = new SimulatedOutput(time);
        final AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, RATE, 2, FRAME);
        final SenderClock clock = new SenderClock();
        final ResumeGate gate = new ResumeGate(() -> time.now);
        final List<Integer> released = new ArrayList<>();
        final AtomicReference<Throwable> uncaught = new AtomicReference<>();
        final CountDownLatch reported = new CountDownLatch(1);
        final RuntimeException failure = new IllegalStateException("device failed at close");
        final String fails;
        final AudioPlayer player;
        Thread thread;
        int opened;
        int joins;
        boolean musicWritten;

        Fixture(String fails) {
            this.fails = fails;
            clock.onExchange(time.now, time.now, time.now, time.now);
            gate.streamOpened(false, false);
            gate.title("A");
            gate.progress(new TrackProgress(60_000, 400_000, time.now, 0, RATE));
            player = new AudioPlayer(format, clock, new PlaybackDelay(),
                    new PlaybackStats(false), this, 1f, this, gate);
            player.start();
        }

        void prepareHeldReplay() throws Exception {
            long firstDue = time.now + 1750 * MS;
            for (int i = 0; i < 80; i++) {
                long position = (long) i * FRAME;
                player.offer(SentFrames.frame(SimulatedOutput.music(position, FRAME),
                        position, firstDue + SentFrames.nanos(position)));
            }
            gate.state(true);
            player.setPaused(true);
            player.turn(false);
            time.pass(1000 * MS);
            gate.ordered(MusicCommand.PLAY);
            gate.state(false);
            player.setPaused(false);
            // A sender-clock break ends the pause even when no silent packet arrived.
            long next = 80L * FRAME + RATE;
            player.offer(SentFrames.frame(SimulatedOutput.music(80L * FRAME, FRAME),
                    next, time.now + 750 * MS));
            for (int i = 0; i < 100 && !musicWritten; i++) {
                player.turn(false);
                time.pass(10 * MS);
            }
        }

        @Override public AudioDecoder decoder(AudioFormat wanted) {
            int id = opened++;
            PcmDecoder pcm = new PcmDecoder();
            return new AudioDecoder() {
                @Override public void decode(byte[] frame, long tag, Output into) {
                    pcm.decode(frame, tag, into);
                }
                @Override public void reset() { pcm.reset(); }
                @Override public void release() {
                    released.add(id);
                    if (id == 0 && fails.equals("decoder")) throw failure;
                }
            };
        }
        @Override public PcmOutput output(AudioFormat wanted, ReceiverLog log) { return this; }
        @Override public LongSupplier nanoTime() { return () -> time.now; }
        @Override public long elapsedNs() { return time.now; }
        @Override public void start(AudioPlayer player, Thread started) { thread = started; }
        @Override public void info(String message) {
            if (message.startsWith("Music join:")) {
                try {
                    joins++;
                    if (fails.equals("diagnostic")) throw failure;
                } finally {
                    reported.countDown();
                }
            }
        }
        @Override public void warn(String message, Throwable cause) {
            throw new AssertionError(message, cause);
        }
        @Override public int write(short[] samples, int offset, int count) {
            int written = output.write(samples, offset, count);
            for (int i = offset; i < offset + written; i++) {
                if (samples[i] != 0) musicWritten = true;
            }
            return written;
        }
        @Override public long writeWaitNs() { return output.writeWaitNs(); }
        @Override public void reopen() { output.reopen(); }
        @Override public long consumedFrames() { return output.consumedFrames(); }
        @Override public boolean presentation(Presentation into) { return output.presentation(into); }
        @Override public boolean setSpeed(double factor) { return output.setSpeed(factor); }
        @Override public void setGain(float gain) { output.setGain(gain); }
        @Override public void discard() { output.discard(); }
        @Override public int underruns() { return output.underruns(); }
        @Override public void release() {
            output.release();
            if (fails.equals("output")) throw failure;
        }
    }
}
