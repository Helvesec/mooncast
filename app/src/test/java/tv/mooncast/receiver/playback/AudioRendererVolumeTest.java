package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

/** The gain the sound of a session is played at, for the volume its sender sets. */
public class AudioRendererVolumeTest {
    private static final AudioFormat FORMAT = new AudioFormat(AudioFormat.Codec.ALAC,
            44_100, 2, 352);
    @Rule public final Timeout limit = Timeout.seconds(20);

    private final LinkedBlockingQueue<Float> gains = new LinkedBlockingQueue<>();
    private final SenderClock clock = readyClock();
    private final AudioRenderer renderer = new AudioRenderer(new PlaybackDelay(),
            new PlaybackStats(false), ReceiverLog.NONE, new AudioPlayer.Devices() {
                @Override public AudioDecoder decoder(AudioFormat format) { return new Decoder(); }
                @Override public PcmOutput output(AudioFormat format, ReceiverLog log) {
                    return new Output();
                }
            });

    @Before public void openASession() {
        renderer.onSessionOpened(clock);
    }

    private static SenderClock readyClock() {
        SenderClock clock = new SenderClock();
        clock.onExchange(0, 0, 0, 0);
        return clock;
    }

    @After public void close() { renderer.onClosed(); }

    @Test public void aStreamOpeningBeforeTheFocusDecisionStartsSilent() throws Exception {
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
        renderer.setFocusAudible(clock, true);
        assertEquals(1f, next(), 0f);
        renderer.setFocusAudible(clock, false);
        assertEquals(0f, next(), 0f);
        renderer.onVolume(-10);
        renderer.setSilenced(false);
        renderer.setFocusAudible(clock, true);
        assertEquals(0.31623f, next(), 1e-5f);
    }

    @Test public void aLateGrantFromTheLastSessionCannotUnmuteItsReplacement() throws Exception {
        renderer.setFocusAudible(clock, true);
        renderer.onSessionOpened(readyClock());
        renderer.setFocusAudible(clock, true);
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
    }

    @Test public void aReopenedStreamWithinTheSessionWaitsForItsFocusDecision() throws Exception {
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
        renderer.setFocusAudible(clock, true);
        assertEquals(1f, next(), 0f);
        renderer.onClosed();
        assertEquals(0f, next(), 0f);
        renderer.setFocusAudible(clock, true);
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
    }

    @Test public void theLowestStepOfTheVolumeKeysIsNotHeard() throws Exception {
        renderer.onVolume(-28.125);
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
        renderer.setFocusAudible(clock, true);
        assertEquals(0.03924f, next(), 1e-5f);
        renderer.onVolume(-30);
        assertEquals(0f, next(), 0f);
        renderer.onVolume(-29.999999);
        assertEquals(0.03162f, next(), 1e-5f);
        renderer.onVolume(-144);
        assertEquals(0f, next(), 0f);
    }

    @Test public void aStreamThatOpensAtTheLowestStepIsNotHeard() throws Exception {
        renderer.onVolume(-30);
        renderer.onFormat(FORMAT);
        assertEquals(0f, next(), 0f);
        renderer.setFocusAudible(clock, true);
        renderer.onVolume(-10);
        assertEquals(0.31623f, next(), 1e-5f);
    }

    /** The gain the output is given next, other than the one it has. */
    private float next() throws InterruptedException {
        Float gain = gains.poll(5, TimeUnit.SECONDS);
        assertNotNull("the output was given a gain", gain);
        return gain;
    }

    private static final class Decoder implements AudioDecoder {
        @Override public void decode(byte[] frame, long tag, Output output) {}
        @Override public void reset() {}
        @Override public void release() {}
    }

    private final class Output implements PcmOutput {
        @Override public int write(short[] samples, int offset, int count) { return count; }
        @Override public void discard() {}
        @Override public long consumedFrames() { return 0; }
        @Override public boolean presentation(Presentation into) { return false; }
        @Override public boolean setSpeed(double factor) { return true; }
        @Override public void setGain(float value) { gains.add(value); }
        @Override public int underruns() { return 0; }
        @Override public void reopen() {}
        @Override public void release() {}
    }
}
