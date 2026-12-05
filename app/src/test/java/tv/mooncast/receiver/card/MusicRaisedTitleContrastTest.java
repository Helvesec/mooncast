package tv.mooncast.receiver.card;

import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.music.ArtworkBackdrop;
import tv.mooncast.receiver.music.ArtworkBlur;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** A bright upper cover catches text raised by the Android large-font setting. */
public final class MusicRaisedTitleContrastTest {
    @Test public void raisedTitlesStayReadableAtEveryLargeFontScale() {
        for (float density : new float[] {2, 3.4f, 3.6f, 3.8f, 4}) {
            Layout layout = MusicScreenDrawing.layout(1920, 1080, density);
            for (int edge : new int[] {164, 168, 172, 180}) {
                int[] pixels = new int[320 * 320];
                Arrays.fill(pixels, 0xff000000);
                Arrays.fill(pixels, 0, edge * 320, 0xffffffff);
                ArtworkBlur.blur(pixels, 320, 320);
                ArtworkBackdrop.finish(pixels, 320, 320, layout.title().top() / 1080);
                try (AwtMusicPen pen = new AwtMusicPen(1920, 1080)) {
                    MusicScreenDrawing.drawBackdrop(pen, layout.screen(),
                            new AwtMusicPen.Picture(320, 320, pixels), 1);
                    pen.fill(layout.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
                    for (int y = (int) layout.title().top(); y < layout.title().bottom(); y++) {
                        for (int x = 240; x < 1680; x += 20) {
                            double contrast = MusicScreenRenderingTest.contrast(
                                    MusicScreenDrawing.TEXT, pen.pixel(x, y));
                            assertTrue("title contrast " + contrast + " density=" + density
                                    + " edge=" + edge + " row=" + y, contrast >= 4.5);
                        }
                    }
                }
            }
        }
    }
}
