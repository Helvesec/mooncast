package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** The sender name is ellipsized before the button, even at large system font scales. */
public final class MusicScreenOriginTest {
    @Test public void theWholeOriginBoxEndsBeforeTheRoundAtEveryScreenAndTextSize() {
        for (int[] size : new int[][] {{720, 405}, {1672, 941}, {1920, 1080}, {3840, 2160}}) {
            for (float scale : new float[] {1, 2, 3, 4}) {
                Layout at = MusicScreenDrawing.layout(size[0], size[1], scale);
                assertTrue("the longest possible origin stays clear of the round",
                        at.origin().right() <= at.round().left() - 60 * at.unit());
                assertTrue("the origin still has a positive width", at.origin().width() > 0);
            }
        }
    }
}
