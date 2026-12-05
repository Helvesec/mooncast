package tv.mooncast.receiver.card;

import static org.junit.Assert.*;

import java.io.File;
import java.util.Arrays;
import tv.mooncast.receiver.music.ArtworkBackdrop;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

public class CardArtworkHeaderTest {
    @Test public void localShadowsKeepBothMarksReadableWithoutAHorizonBand() throws Exception {
        for (int width : new int[] {1920, 3840}) {
            int height = width * 9 / 16;
            AwtMusicPen.Picture marks = HeaderShadowRender.marks(width, height);
            for (int colour : new int[] {0xffffffff, 0xffffdf00, 0xffe8f0ff, 0xff000000}) {
                try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
                    // The header is drawn over the prepared artwork, never the raw JPEG.
                    int[] prepared = new int[320 * 320];
                    Arrays.fill(prepared, colour);
                    ArtworkBackdrop.finish(prepared, 320, 320);
                    int ground = prepared[0];
                    pen.fill(new Box(0, 0, width, height), ground, 0);
                    HeaderShadowRender.shadows(pen, marks);
                    int samples = 0;
                    for (int y = 0; y < height / 4; y++) for (int x = 0; x < width; x++) {
                        int ink = marks.pixels()[y * width + x];
                        if (ink >>> 24 < 240) continue;
                        double minimum = x < width / 2 ? 3 : 4.5;
                        double ratio = HeaderShadowRender.contrast(ink,
                                pen.pixel(x, y));
                        assertTrue("mark contrast " + ratio + " at " + x + "," + y,
                                ratio >= minimum);
                        samples++;
                    }
                    assertTrue(samples > 200);
                    for (int y = 0; y < height; y++) {
                        assertEquals("no horizontal band", ground, pen.pixel(width / 2, y));
                    }
                    // A local halo may softly reach the nearby corner, never the middle of the screen.
                    String output = System.getenv("MOONCAST_HEADER_OUTPUT");
                    if (output != null && width == 1920
                            && (colour == 0xffffffff || colour == 0xffffdf00)) {
                        pen.image(marks, new Box(0, 0, width, height), 0, 1);
                        pen.write(new File(output, colour == 0xffffffff ? "white.png" : "yellow.png"));
                    }
                }
            }
        }
    }

    @Test public void theHaloIsBroadSmoothAndIndependentOfLetterContours() {
        for (float height : new float[] {52, 104, 208}) {
            var raster = CardArtworkHeader.raster(height * 4, height, CardArtworkHeader.LOGO_OPACITY);
            int[] mask = CardArtworkHeader.shadow(raster);
            int middle = raster.padding() + Math.round(raster.markWidth() / 2);
            int base = raster.padding() + (int) raster.markHeight();
            int centre = mask[(raster.padding() + (int) (raster.markHeight() / 2))
                    * raster.width() + middle] >>> 24;
            int top = mask[raster.padding() * raster.width() + middle] >>> 24;
            assertTrue("no uniformly dark rectangle under the line", top < centre - 5);
            int near = mask[(base + Math.round(height * .5f * raster.scale()))
                    * raster.width() + middle] >>> 24;
            assertTrue("wide halo still present half a mark height away", near >= 140);
            assertTrue("less opaque than the old outline", CardArtworkHeader.LOGO_OPACITY <= 196);
            for (int y = 1; y < raster.height(); y++) {
                int before = mask[(y - 1) * raster.width() + middle] >>> 24;
                int after = mask[y * raster.width() + middle] >>> 24;
                assertTrue("smooth edge", Math.abs(after - before) <= 5);
            }
            for (int x = 0; x < raster.width(); x++) {
                assertEquals(0, mask[x]);
                assertEquals(0, mask[(raster.height() - 1) * raster.width() + x]);
            }
            for (int y = 0; y < raster.height(); y++) {
                assertEquals(0, mask[y * raster.width()]);
                assertEquals(0, mask[y * raster.width() + raster.width() - 1]);
            }
            assertTrue(raster.width() <= CardArtworkHeader.MAX_WIDTH);
            assertTrue(raster.height() <= CardArtworkHeader.MAX_HEIGHT);
        }
        var wide = CardArtworkHeader.raster(3200, 52, CardArtworkHeader.LOGO_OPACITY);
        assertTrue(wide.width() <= CardArtworkHeader.MAX_WIDTH);
        assertTrue(wide.height() <= CardArtworkHeader.MAX_HEIGHT);
        assertThrows(IllegalArgumentException.class, () -> CardArtworkHeader.raster(0, 52, 226));
        // Two cached bitmaps and the one temporary pixel array, without a second scratch array.
        assertTrue(3L * CardArtworkHeader.MAX_WIDTH * CardArtworkHeader.MAX_HEIGHT * 4 < 2_400_000);
    }

    @Test public void landscapeMixStillControlsOnlyTheLocalShadows() throws Exception {
        assertEquals(255, CardArtworkHeader.alpha(0));
        assertEquals(128, CardArtworkHeader.alpha(.5f));
        assertEquals(0, CardArtworkHeader.alpha(1));
        String scene = CardSource.body("CardScene", "@Override protected void onDraw(");
        assertFalse(scene.contains("drawArtworkHeader(canvas"));
        assertTrue(CardSource.body("CardScene", "private void drawLogo(").contains("logoShadow.draw("));
        assertTrue(CardSource.body("CardScene", "private void drawClock(").contains("clockShadow.draw("));
        String draw = CardSource.body("CardMarkShadow", "void draw(");
        assertTrue(draw.contains("width != oldWidth || height != oldHeight"));
        assertFalse(draw.contains("new "));
        assertTrue(CardSource.body("CardScene", "@Override protected void onDetachedFromWindow(")
                .contains("logoShadow.clear();"));
    }
}
