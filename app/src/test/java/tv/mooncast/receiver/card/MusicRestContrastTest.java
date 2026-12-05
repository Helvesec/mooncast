package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;

import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Resting words remain readable on the backdrop prepared for their original position. */
public final class MusicRestContrastTest {
    @Test public void brightAndDarkCoversKeepRestingWordsReadableAtBothFontSizes() {
        for (float font : new float[] {1, 2}) {
            var at = MusicScreenDrawing.layout(1920, 1080, 2 * font);
            for (AwtMusicPen.Picture cover : new AwtMusicPen.Picture[] {solid(0xffffffff),
                    solid(0xff000000), MusicScreenRenderingTest.painting(false),
                    MusicScreenRenderingTest.painting(true)}) {
                var blurred = MusicScreenRenderingTest.blurred(cover, at.title().top() / 1080);
                int[] prepared = blurred.pixels().clone();
                try (AwtMusicPen pen = new AwtMusicPen(1920, 1080)) {
                    MusicScreenDrawing.drawBackdrop(pen, at.screen(), blurred, 1);
                    pen.fill(at.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
                    AwtMusicPen.Picture ground = pen.snapshot();
                    for (float controls : new float[] {1, .5f, 0}) {
                        float offset = MusicScreenDrawing.contentOffset(at, controls);
                        String caseName = "font " + font + ", commands " + controls;
                        MusicTextContrast.check(caseName + " title", ground,
                                shifted(at.title(), offset), at.titleSize(),
                                MusicScreenDrawing.TEXT, true);
                        MusicTextContrast.check(caseName + " artist", ground,
                                shifted(at.artist(), offset), at.textSize(),
                                MusicScreenDrawing.SECONDARY, false);
                        MusicTextContrast.check(caseName + " album", ground,
                                shifted(at.album(), offset), at.textSize(),
                                MusicScreenDrawing.SECONDARY, false);
                    }
                    assertArrayEquals("no background recalculation for the resting group",
                            prepared, blurred.pixels());
                }
            }
        }
    }

    private static Box shifted(Box box, float offset) {
        return new Box(box.left(), box.top() + offset, box.right(), box.bottom() + offset);
    }

    private static AwtMusicPen.Picture solid(int colour) {
        int[] pixels = new int[320 * 320];
        Arrays.fill(pixels, colour);
        return new AwtMusicPen.Picture(320, 320, pixels);
    }
}
