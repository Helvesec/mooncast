package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ArtworkScaleTest {
    @Test public void aCoverOfTheSizeItIsDrawnAtIsReadWhole() {
        assertEquals(1, ArtworkScale.sampleSize(600, 600, 640));
        assertEquals(1, ArtworkScale.sampleSize(1_000, 1_000, 640));
    }

    @Test public void aLargerCoverIsReducedWithoutGoingBelowWhatIsDrawn() {
        assertEquals(2, ArtworkScale.sampleSize(1_400, 1_400, 640));
        assertEquals(4, ArtworkScale.sampleSize(3_000, 3_000, 640));
        assertEquals(8, ArtworkScale.sampleSize(8_192, 100, 640));
    }

    @Test public void anUnknownDrawingSizeReducesNothing() {
        assertEquals(1, ArtworkScale.sampleSize(3_000, 3_000, 0));
    }

    @Test public void aFileThatClaimsASizeNoCoverHasIsNotDecoded() {
        assertTrue(ArtworkScale.accepts(1, 1));
        assertTrue(ArtworkScale.accepts(ArtworkScale.MAX_SIDE, ArtworkScale.MAX_SIDE));
        assertFalse(ArtworkScale.accepts(ArtworkScale.MAX_SIDE + 1, 10));
        assertFalse(ArtworkScale.accepts(10, 65_535));
        assertFalse(ArtworkScale.accepts(0, 10));
        assertFalse(ArtworkScale.accepts(-1, -1));
    }
}
