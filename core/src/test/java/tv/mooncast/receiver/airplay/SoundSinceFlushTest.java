package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public final class SoundSinceFlushTest {
    private static final int SAMPLES = 352;
    private static final long FAR = 20L * 44_100;

    private final List<String> lines = new ArrayList<>();
    private final ReceiverLog log = new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { }
    };
    private final SoundSinceFlush sound = new SoundSinceFlush(FAR);

    @Test public void aFlushThatNamesTheFirstFrameTakenKeepsAllAndSaysSo() {
        sound.taken(6_037, 240_000_390L);
        sound.taken(6_038, 240_000_390L + SAMPLES);
        assertTrue(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
        assertEquals(1, lines.size());
        assertTrue(lines.get(0), lines.get(0).startsWith("FLUSH discards nothing"));
        // Kept, the sound is still told of by its first frame.
        assertTrue(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
    }

    @Test public void aFlushBeforeTheFirstFrameKeepsAllWithinWhatAStreamSpans() {
        sound.taken(46_265, 818_172);
        assertTrue(sound.keepsAll(FlushPoint.at(818_172 - 29_255, 46_182), log));
        assertTrue(sound.keepsAll(FlushPoint.at(818_172 - FAR, 46_182), log));
    }

    @Test public void aFlushFurtherBeforeTheFirstFrameThanAStreamSpansDiscards() {
        sound.taken(46_265, 818_172);
        assertFalse(sound.keepsAll(FlushPoint.at(818_172 - FAR - 1, 46_182), log));
        assertTrue(lines.isEmpty());
    }

    @Test public void aFlushPastTheFirstFrameDiscards() {
        sound.taken(6_037, 240_000_390L);
        assertFalse("by its timestamp", sound.keepsAll(FlushPoint.at(240_000_391L, 6_037), log));
        sound.taken(6_037, 240_000_390L);
        assertFalse("by its number", sound.keepsAll(FlushPoint.at(240_000_390L, 6_038), log));
    }

    @Test public void aFlushBackAtTheStartAfterMoreFramesThanSixteenBitsTellDiscards() {
        // 40 000 frames, 5 min 19 s: the first one's number reads as past the next one's.
        long first = 240_000_390L;
        for (int i = 0; i < 40_000; i++) sound.taken((1_000 + i) & 0xffff, first + i * SAMPLES);
        assertFalse(sound.keepsAll(FlushPoint.at(first - 100, (1_000 + 40_000) & 0xffff), log));
        assertTrue(lines.isEmpty());
    }

    @Test public void aFlushKeepsAllUpToALastFrameAsFarPastItAsAStreamSpans() {
        long first = 240_000_390L;
        int frames = (int) (19L * 44_100 / SAMPLES);
        for (int i = 0; i < frames; i++) sound.taken(6_037 + i, first + i * SAMPLES);
        assertTrue("19 s", sound.keepsAll(FlushPoint.at(first, 6_037), log));
        sound.taken(6_037 + frames, first + FAR + 1);
        assertFalse("past 20 s", sound.keepsAll(FlushPoint.at(first, 6_037), log));
    }

    @Test public void aFlushPastTheLastFrameDiscardsThoughItNamesTheFirst() {
        sound.taken(6_037, 240_000_390L);
        sound.taken(6_038, 240_000_390L - SAMPLES);
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
        assertTrue(lines.isEmpty());
    }

    @Test public void aFlushThatNamesNoNumberDiscards() {
        sound.taken(6_037, 240_000_390L);
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_000L), log));
    }

    @Test public void aFlushWithNoPointOrNoSoundTakenDiscards() {
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
        sound.taken(6_037, 240_000_390L);
        assertFalse(sound.keepsAll(null, log));
    }

    @Test public void theFirstFrameAndThePointMayLieOnEitherSideOfBothWraps() {
        sound.taken(3, 0x100);
        assertTrue(sound.keepsAll(FlushPoint.at(0xffff_ff00L, 65_530), log));
    }

    @Test public void afterAFlushThatDiscardsTheSoundCountsFromTheNextFrame() {
        sound.taken(6_037, 240_000_390L);
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_390L + 16L * SAMPLES, 6_053), log));
        sound.taken(6_053, 240_000_390L + 16L * SAMPLES);
        assertTrue(sound.keepsAll(FlushPoint.at(240_000_390L + 16L * SAMPLES, 6_053), log));
    }

    @Test public void aRunThatEndedOtherwiseLeavesTheFirstFrameNothingToSayUntilTheNextFlush() {
        sound.runEnded();
        sound.taken(6_037, 240_000_390L);
        sound.runEnded();
        sound.taken(9_000, 900_000_000L);
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
        // That FLUSH discarded: what follows counts anew.
        sound.taken(9_100, 900_100_000L);
        assertTrue(sound.keepsAll(FlushPoint.at(900_100_000L, 9_100), log));
    }

    @Test public void aRunEndedBeforeAnyFrameIsNoEnd() {
        sound.runEnded();
        sound.taken(6_037, 240_000_390L);
        assertTrue(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
    }

    @Test public void aListenerToldAtOnceMakesTheNextFlushOneThatDiscards() {
        sound.taken(6_037, 240_000_390L);
        sound.listenerToldAtOnce();
        assertFalse(sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
        sound.taken(6_037, 240_000_390L);
        assertTrue("only that FLUSH", sound.keepsAll(FlushPoint.at(240_000_390L, 6_037), log));
    }
}
