package tv.mooncast.receiver.playback;

import java.lang.reflect.Constructor;
import tv.mooncast.receiver.airplay.AudioFrame;

/** Frames of 44.1 kHz stereo as the receiver core hands them over. */
final class SentFrames {
    static final int FRAME = 352;

    private SentFrames() {}

    static AudioFrame frame(byte[] payload, long position, long senderTimeNs) {
        try {
            Constructor<AudioFrame> made = AudioFrame.class.getDeclaredConstructor(byte[].class,
                    long.class, long.class, long.class);
            made.setAccessible(true);
            return made.newInstance(payload, position, senderTimeNs, 0L);
        } catch (ReflectiveOperationException changed) {
            throw new AssertionError(changed);
        }
    }

    static long nanos(long samples) { return samples * 1_000_000_000L / SimulatedOutput.RATE; }

    static long samples(long ms) { return ms * SimulatedOutput.RATE / 1000; }
}
