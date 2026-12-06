package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

public final class MusicThumbnailGlassTest {
    @Test public void contentLeavesTheFrameForTheWindowGlass() throws Exception {
        String draw = CardSource.body("MusicThumbnail", "void draw(");
        assertFalse("A frame-wide paint in the content masks the background blur",
                draw.contains("pen.gradient(at.frame()") || draw.contains("pen.fill(at.frame()"));
        assertTrue("The inset music panel still supplies the content background",
                draw.contains("pen.gradient(at.panel()"));
    }

    @Test public void theCardSelectsShowcaseGlassInTheSameWindowAndRestoresTheBubble()
            throws Exception {
        String height = CardSource.body("MusicCard", "public void thumbnailHeight(");
        assertTrue("Both directions of the layout switch must update the existing window glass",
                height.contains("bubbleGlass.showcase(height > 0)"));
        String draw = CardSource.body("MusicCardGlassDrawable", "public void draw(");
        assertTrue("The showcase material must use the window's live blur state",
                draw.contains("ShowcaseGlass.draw(") && draw.contains("blurred"));
    }

    @Test public void showcaseFrostAndSmokedFallbackBothShowThroughTheFrame() {
        Box frame = new Box(10, 10, 390, 250);
        for (boolean blurred : new boolean[] {true, false}) {
            try (AwtMusicPen pen = new AwtMusicPen(400, 260)) {
                ShowcaseGlass.draw(pen, frame, 20, 4, blurred);
                int fill = pen.pixel(200, 30);
                int edge = pen.pixel(200, 11);
                assertEquals(blurred ? 0xB3 : 0xE0, fill >>> 24);
                // A premultiplied raster can round the unpremultiplied channels by one.
                for (int shift = 0; shift < 24; shift += 8) {
                    int actual = fill >>> shift & 255;
                    int expected = 0x112535 >>> shift & 255;
                    assertEquals(expected, actual, 1);
                }
                assertTrue("The thin rim catches white light", (edge & 255) > (fill & 255));
                assertTrue("The rim retains some background", edge >>> 24 < 255);
                assertEquals(0, pen.pixel(10, 10));
            }
        }
    }

    @Test public void theOverlayDelegatesGlassBlurAndShadowTogetherBeforeItPlacesTheCard()
            throws Exception {
        String place = CardSource.body("CardWindow", "public void placeOverlay(");
        int frameChoice = place.indexOf("launcherFrame = region != null && region.launcherFrame");
        int surface = place.indexOf("surface.drawFrame(!launcherFrame)");
        assertTrue(place, frameChoice >= 0 && surface > frameChoice
                && surface < place.indexOf("sizeChange.cancel(true)"));
        String drawFrame = CardSource.body("CardWindowSurface", "void drawFrame(");
        assertTrue(drawFrame, drawFrame.contains("music.setAlpha(draw ? 255 : 0)"));
        assertTrue(drawFrame, drawFrame.contains("musicBlur.drawFrame(draw)"));
        String frame = CardSource.body("CardWindow", "private void frame(");
        assertTrue(frame, frame.contains("alpha > 0 && !launcherFrame ? overlayTouch.shadeAlpha : 0"));
    }

    @Test public void theSenderUsesTheSameWhiteInkAsAirPlayOverTheGlass() throws Exception {
        String header = CardSource.body("MusicThumbnail", "private void drawHeader(");
        assertTrue("The sender needs white ink over the bright parts of the glass",
                header.contains("word(canvas, 5, sender, name, 21 * u, WHITE, false, rtl)"));
    }
}
