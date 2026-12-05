package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.music.MusicGlassRecipe;

public final class MusicTextContrastTest {
    @Test public void translucentWordsAreCompositedBeforeTheirContrastIsMeasured() {
        int background = 0xff777777, words = 0xf2ffffff;
        int composed = MusicGlassRecipe.composite(words, background);
        assertEquals(MusicScreenRenderingTest.contrast(composed, background),
                MusicScreenRenderingTest.contrast(words, background), .000001);
        assertTrue(MusicScreenRenderingTest.contrast(words, background) < 4.5);
    }

    @Test public void aLightBandUnderTheInkIsSeenEvenWhenTheTopOfTheBoxIsDark() {
        int width = 400, height = 120;
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0xff000000);
        Arrays.fill(pixels, 30 * width, 100 * width, 0xffdddddd);
        assertTrue(MusicTextContrast.minimum(new AwtMusicPen.Picture(width, height, pixels),
                new Box(0, 0, width, height), 64, 0xf2ffffff, true) < 2);
    }
}
