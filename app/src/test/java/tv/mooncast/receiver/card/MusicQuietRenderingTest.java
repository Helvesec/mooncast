package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Content;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;

/** The quiet music screen uses the production commands, positions and missing-cover drawing. */
public final class MusicQuietRenderingTest {
    private static final int WIDTH = 1920, HEIGHT = 1080;

    @Test public void arrivalQuietAndWaitingArtworkRenderAtFullHd() throws Exception {
        var at = MusicScreenDrawing.layout(WIDTH, HEIGHT, 2);
        var cover = MusicScreenRenderingTest.painting(false);
        // The same prepared pixels serve every command position and the following waiting sheet.
        var ground = MusicScreenRenderingTest.blurred(cover, at.title().top() / HEIGHT);
        var visibility = new MusicControlsVisibility(0);
        float showing = visibility.alpha(1100, true);
        float quiet = visibility.alpha(11100, true);
        assertEquals(1, showing, 0);
        assertEquals(0, quiet, 0);
        render("arrivee", at, ground, cover, false, showing);
        render("apres-repos", at, ground, cover, false, quiet);
        render("case-vide", at, ground, null, true, showing);
        render("pochette-entree", at, ground, cover, false, showing);
        assertTrue("the quiet group is lower", MusicScreenDrawing.contentOffset(at, quiet) > 0);
    }

    private static void render(String name, MusicScreenDrawing.Layout at,
            AwtMusicPen.Picture ground, AwtMusicPen.Picture cover, boolean waiting,
            float commands) throws Exception {
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.fill(at.screen(), MusicScreenRenderingTest.colour("card_scene"), 0);
            MusicScreenDrawing.drawBackdrop(pen, at.screen(), ground, 1);
            pen.fill(at.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
            pen.pushAlpha(commands);
            HeaderShadowRender.draw(pen, WIDTH, HEIGHT, true);
            pen.popAlpha();
            pen.pushTranslation(MusicScreenDrawing.contentOffset(at, commands));
            MusicScreenDrawing.drawContent(pen, at, new Content(cover,
                    "Lumière du soir", "Ensemble", "Horizons", false, waiting), 1);
            pen.popTranslation();
            if (waiting) {
                int bright = 0;
                for (int y = (int) at.cover().top(); y < at.cover().bottom(); y++) {
                    for (int x = (int) at.cover().left(); x < at.cover().right(); x++) {
                        int pixel = pen.pixel(x, y);
                        if ((pixel >>> 16 & 255) > 220 && (pixel >>> 8 & 255) > 220
                                && (pixel & 255) > 220) bright++;
                    }
                }
                assertEquals("the waiting glass has no note or question mark", 0, bright);
            }
            var controls = new Controls(MusicScreenRenderingTest.word("music_card_origin")
                    .replace("%1$s", "Émetteur"), "", "1:23", "4:01", 83f / 241, true, "pause");
            pen.pushAlpha(commands);
            MusicScreenDrawing.drawPanel(pen, at, controls);
            pen.popAlpha();
            assertEquals("an opaque frame", 255, pen.pixel(0, 0) >>> 24);
            String output = System.getenv("MOONCAST_QUIET_OUTPUT");
            if (output != null) pen.write(new File(output, name + ".png"));
        }
    }
}
