package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertNotNull;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.ReceiverLog;

/** Records the gain delivered to the actual player's PCM boundary. */
public final class FocusOutputProbe {
    private final LinkedBlockingQueue<Float> gains = new LinkedBlockingQueue<>();
    public volatile float gain = Float.NaN;

    public final AudioRenderer renderer = new AudioRenderer(new PlaybackDelay(),
            new PlaybackStats(false), ReceiverLog.NONE, new AudioPlayer.Devices() {
                @Override public AudioDecoder decoder(AudioFormat format) {
                    return new AudioDecoder() {
                        @Override public void decode(byte[] frame, long tag, Output output) {}
                        @Override public void reset() {}
                        @Override public void release() {}
                    };
                }

                @Override public PcmOutput output(AudioFormat format, ReceiverLog log) {
                    return new PcmOutput() {
                        @Override public int write(short[] samples, int offset, int count) {
                            return count;
                        }
                        @Override public void discard() {}
                        @Override public long consumedFrames() { return 0; }
                        @Override public boolean presentation(Presentation into) { return false; }
                        @Override public boolean setSpeed(double factor) { return true; }
                        @Override public void setGain(float value) {
                            gain = value;
                            gains.add(value);
                        }
                        @Override public int underruns() { return 0; }
                        @Override public void reopen() {}
                        @Override public void release() {}
                    };
                }
            });

    public float nextGain() throws InterruptedException {
        Float gain = gains.poll(5, TimeUnit.SECONDS);
        assertNotNull("the PCM output received a gain", gain);
        return gain;
    }
}
