package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.AudioFormat;

public class AudioQueueTest {
    private static final AudioFormat ALAC = new AudioFormat(AudioFormat.Codec.ALAC, 44100, 2, 352);

    @Test public void threeSecondsOfTheSoundOfAMacFitWithNothingDropped() {
        AudioQueue<Integer> queue = new AudioQueue<>(ALAC);
        // 1.7 s ahead, a second more at the start, and a burst on top: 3 s is 376 frames.
        int frames = 3 * 44100 / 352 + 1;
        for (int i = 0; i < frames; i++) assertTrue(queue.add(i));
        assertEquals(0, queue.dropped());
        assertEquals(frames, queue.size());
        assertEquals(Integer.valueOf(0), queue.poll());
    }

    @Test public void theRoomIsCountedInSoundWhateverTheLengthOfAFrame() {
        for (int samplesPerFrame : new int[] {64, 352, 480, 1024, 4096}) {
            AudioQueue<Integer> queue = new AudioQueue<>(
                    new AudioFormat(AudioFormat.Codec.PCM, 48000, 2, samplesPerFrame));
            long heldSamples = (long) queue.capacity() * samplesPerFrame;
            assertTrue(samplesPerFrame + " samples per frame: " + heldSamples,
                    heldSamples >= 4 * 48000 && heldSamples < 4 * 48000 + samplesPerFrame);
        }
    }

    @Test public void aFullQueueLetsGoOfItsOldestFrameAndCountsIt() {
        AudioQueue<Integer> queue = new AudioQueue<>(ALAC);
        for (int i = 0; i < queue.capacity(); i++) queue.add(i);
        assertFalse(queue.add(-1));
        assertFalse(queue.add(-2));
        assertEquals(2, queue.dropped());
        assertEquals(queue.capacity(), queue.size());
        assertEquals(Integer.valueOf(2), queue.poll());
    }
}
