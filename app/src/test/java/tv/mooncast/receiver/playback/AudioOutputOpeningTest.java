package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AudioOutputOpeningTest {
    @Test public void theLineGivesTheBufferAskedForAndTheOneGiven() {
        // 80 ms at 44.1 kHz in stereo, as AudioBufferSize asks on a platform whose minimum
        // is 20 ms.
        assertEquals("Audio output opened: buffer of 80 ms asked (14112 bytes), 80 ms given,"
                + " platform minimum 20 ms, performance mode none",
                AudioOutputOpening.describe(14112, 3528, 3528, "none", 44100, 2));
    }

    @Test public void aBufferOf100MsOrMoreIsSaidToBeEnoughForTheDeepBuffer() {
        // A platform whose minimum is 96 ms: AudioBufferSize asks 5 % more, past 100 ms.
        assertEquals("Audio output opened: buffer of 101 ms asked (17784 bytes), 101 ms given,"
                + " platform minimum 96 ms, performance mode power saving;"
                + " enough for the deep buffer",
                AudioOutputOpening.describe(17784, 16936, 4446, "power saving", 44100, 2));
    }

    @Test public void aBufferJustShortOf100MsIsNotEnoughForTheDeepBufferThoughWrittenAs100() {
        // 4 409 frames at 44.1 kHz last 99.98 ms: written as 100, and short of it.
        assertEquals("Audio output opened: buffer of 100 ms asked (17636 bytes), 100 ms given,"
                + " platform minimum 96 ms, performance mode none",
                AudioOutputOpening.describe(17636, 16936, 4409, "none", 44100, 2));
        // 4 410 frames last 100 ms to the frame.
        assertEquals("Audio output opened: buffer of 100 ms asked (17640 bytes), 100 ms given,"
                + " platform minimum 96 ms, performance mode none; enough for the deep buffer",
                AudioOutputOpening.describe(17640, 16936, 4410, "none", 44100, 2));
    }
}
