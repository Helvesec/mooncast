package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;
import tv.mooncast.receiver.airplay.AudioFrame;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderClock;

public class AudioPlayerTest {
    private static final int FRAME = 480;

    private final PlaybackStats stats = new PlaybackStats(false);
    private final List<String> lines = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    };

    /** A frame as the network hands it over; made here as the stream receiver makes it. */
    private static AudioFrame frame(long position) throws Exception {
        Constructor<AudioFrame> made = AudioFrame.class.getDeclaredConstructor(byte[].class,
                long.class, long.class, long.class);
        made.setAccessible(true);
        return made.newInstance(new byte[] {1}, position, Long.MIN_VALUE, 0L);
    }

    @Test public void framesDroppedFromAFullQueueAreCountedEachOne() throws Exception {
        AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, 48000, 1, FRAME);
        // Never started: nothing takes the frames out, as with a player held up for good.
        AudioPlayer player = new AudioPlayer(format, new SenderClock(), new PlaybackDelay(),
                stats, log, 1f);
        int held = new AudioQueue<>(format).capacity();
        for (int i = 0; i < held + 10; i++) player.offer(frame((long) i * FRAME));
        String line = stats.report(0);
        assertTrue(line, line.contains(" dropped=10 "));
    }

    @Test public void aQueueThatStaysFullIsToldAgainAtEachPowerOfTwo() throws Exception {
        AudioFormat format = new AudioFormat(AudioFormat.Codec.PCM, 48000, 1, FRAME);
        AudioPlayer player = new AudioPlayer(format, new SenderClock(), new PlaybackDelay(),
                stats, log, 1f);
        int held = new AudioQueue<>(format).capacity();
        for (int i = 0; i < held + 20; i++) player.offer(frame((long) i * FRAME));
        // Twenty dropped: told at the first, second, fourth, eighth and sixteenth.
        assertEquals(lines.toString(), 5, lines.size());
        assertTrue(lines.get(4), lines.get(4).endsWith(" (16 so far)"));
    }
}
