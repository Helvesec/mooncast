package tv.mooncast.receiver.card;

import static org.junit.Assert.*;
import java.io.File;
import java.util.Arrays;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Content;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;

/** Host raster evidence for production geometry; device texture filtering remains a native check. */
public final class MusicCoverTurnRenderingTest {
    private static final int WIDTH = 1920, HEIGHT = 1080;

    @Test public void theBackMirrorsTheCoverAndBothEdgesKeepASolidLens() {
        int side = 240;
        int[] pixels = new int[side * side];
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++)
            pixels[y * side + x] = x < side / 2 ? 0xffdc281e : 0xff1e3cdc;
        var source = new AwtMusicPen.Picture(side, side, pixels);
        var back = MusicCoverRaster.cover(source, side, side, 12, 180);
        int left = back.pixels()[side / 2 * side + side / 4];
        int right = back.pixels()[side / 2 * side + side * 3 / 4];
        assertTrue("blue moved to the left", (left & 255) > (left >>> 16 & 255) + 100);
        assertTrue("red moved to the right", (right >>> 16 & 255) > (right & 255) + 100);
        for (float angle : new float[] {90, 270}) {
            var edge = MusicCoverRaster.cover(source, side, side, 12, angle);
            assertEquals(0, edge.pixels()[side / 2 * side] >>> 24);
            assertEquals(255, edge.pixels()[side / 2 * side + side / 2] >>> 24);
            int filled = 0;
            for (int x = 0; x < side; x++)
                if ((edge.pixels()[side / 2 * side + x] >>> 24) > 0) filled++;
            assertEquals("six tenths at the middle of the lens", side * .6, filled, 2);
        }
    }

    @Test public void restUsesTheOrdinaryCropAndCornersWhileTheSheenOnlyAddsLight() {
        var cover = MusicScreenRenderingTest.painting(false);
        Box box = new Box(0, 0, 240, 240);
        try (AwtMusicPen normal = new AwtMusicPen(240, 240);
                AwtMusicPen turned = new AwtMusicPen(240, 240)) {
            normal.image(cover, box, 12, 1);
            turned.coverImage(cover, box, 12, 0);
            assertArrayEquals(normal.snapshot().pixels(), turned.snapshot().pixels());
            assertEquals("rounded corner stays transparent", 0, turned.pixel(0, 0) >>> 24);
        }
        int[] grey = new int[240 * 240];
        Arrays.fill(grey, 0xff606060);
        var texture = new AwtMusicPen.Picture(240, 240, grey);
        MusicCoverMesh mesh = new MusicCoverMesh(240, 240);
        mesh.project(30);
        var plain = MusicCoverRaster.draw(mesh, texture, false);
        var sheen = MusicCoverRaster.draw(mesh, texture, true);
        int brighter = 0;
        for (int i = 0; i < grey.length; i++) {
            if ((plain.pixels()[i] >>> 24) != 255) continue;
            assertTrue((sheen.pixels()[i] & 255) >= (plain.pixels()[i] & 255));
            if ((sheen.pixels()[i] & 255) > (plain.pixels()[i] & 255)) brighter++;
        }
        assertTrue("the additive reflection is visible", brighter > 500);
    }

    @Test public void sixProductionMeshFramesKeepTheScreenAndRemoveTheFixedCoverShadow()
            throws Exception {
        var at = MusicScreenDrawing.layout(WIDTH, HEIGHT, 2);
        var cover = MusicScreenRenderingTest.painting(false);
        var ground = MusicScreenRenderingTest.blurred(cover, at.title().top() / HEIGHT);
        int[] degrees = {0, 30, 90, 180, 270, 330};
        AwtMusicPen.Picture[] frames = new AwtMusicPen.Picture[degrees.length];
        AwtMusicPen.Picture background = frame(at, ground, null, 0);
        String output = System.getenv("MOONCAST_TURN_OUTPUT");
        for (int i = 0; i < degrees.length; i++) {
            frames[i] = frame(at, ground, cover, degrees[i]);
            if (degrees[i] != 0) {
                int x = (int) at.cover().left() - 8;
                int y = (int) ((at.cover().top() + at.cover().bottom()) / 2);
                assertEquals("no fixed shadow beside a turned cover",
                        background.pixels()[y * WIDTH + x], frames[i].pixels()[y * WIDTH + x]);
                x = (int) at.cover().left() + 2;
                y = (int) at.cover().top() + 2;
                assertEquals("no rectangular frame around the lens",
                        background.pixels()[y * WIDTH + x], frames[i].pixels()[y * WIDTH + x]);
            }
            if (output != null) save(frames[i], new File(output,
                    String.format(java.util.Locale.ROOT, "tour-%03d.png", degrees[i])));
        }
        if (output != null) {
            try (AwtMusicPen sheet = new AwtMusicPen(WIDTH * 3, HEIGHT * 2)) {
                for (int i = 0; i < frames.length; i++) {
                    int x = (i % 3) * WIDTH, y = (i / 3) * HEIGHT;
                    sheet.image(frames[i], new Box(x, y, x + WIDTH, y + HEIGHT), 0, 1);
                }
                sheet.write(new File(output, "planche-tour.png"));
            }
        }
    }

    @Test public void aTurningArrivalFadesThePreviousFaceBeneathItsLens()
            throws Exception {
        var at = MusicScreenDrawing.layout(WIDTH, HEIGHT, 2);
        var cover = MusicScreenRenderingTest.painting(false);
        var ground = MusicScreenRenderingTest.blurred(cover, at.title().top() / HEIGHT);
        var background = frame(at, ground, null, 0);
        var fromGlass = frame(at, ground, cover, 90,
                new Content(null, "", "", "", false, true), .5f);
        var fromCover = frame(at, ground, cover, 90,
                new Content(MusicScreenRenderingTest.painting(true), "", "", "", false), .5f);
        assertFalse("the outgoing glass and old cover still contribute their own pixels",
                Arrays.equals(fromGlass.pixels(), fromCover.pixels()));
        int x = (int) (at.cover().left() + at.cover().width() * .1f);
        int y = (int) ((at.cover().top() + at.cover().bottom()) / 2);
        assertNotEquals("the outgoing glass is still visible beside the lens",
                background.pixels()[y * WIDTH + x],
                fromGlass.pixels()[y * WIDTH + x]);
        x = (int) ((at.cover().left() + at.cover().right()) / 2);
        assertNotEquals("the incoming lens is already visible", background.pixels()[y * WIDTH + x],
                fromGlass.pixels()[y * WIDTH + x]);
        var finishedGlass = frame(at, ground, cover, 90,
                new Content(null, "", "", "", false, true), 1);
        var finishedCover = frame(at, ground, cover, 90,
                new Content(MusicScreenRenderingTest.painting(true), "", "", "", false), 1);
        assertArrayEquals("neither predecessor remains after the reveal",
                finishedGlass.pixels(), finishedCover.pixels());
        String output = System.getenv("MOONCAST_TURN_OUTPUT");
        if (output != null) {
            save(fromGlass, new File(output, "diagnostic-half-glass.png"));
            save(fromCover, new File(output, "diagnostic-half-cover.png"));
        }
    }

    private static AwtMusicPen.Picture frame(MusicScreenDrawing.Layout at,
            AwtMusicPen.Picture ground, AwtMusicPen.Picture cover, float degrees) throws Exception {
        return frame(at, ground, cover, degrees, null, 1);
    }

    private static AwtMusicPen.Picture frame(MusicScreenDrawing.Layout at,
            AwtMusicPen.Picture ground, AwtMusicPen.Picture cover, float degrees,
            Content previous, float reveal) throws Exception {
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.fill(at.screen(), MusicScreenRenderingTest.colour("card_scene"), 0);
            MusicScreenDrawing.drawBackdrop(pen, at.screen(), ground, 1);
            pen.fill(at.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
            HeaderShadowRender.draw(pen, WIDTH, HEIGHT, true);
            Content content = new Content(cover, "Lumière du soir", "Ensemble", "Horizons", false);
            if (cover != null) {
                MusicScreenDrawing.drawCoverTransition(pen, at, previous, content, reveal,
                        1 - reveal, degrees, degrees == 0 ? 1 : 0,
                        previous != null && degrees != 0, reveal);
            }
            MusicScreenDrawing.drawWords(pen, at, content);
            var controls = new Controls(MusicScreenRenderingTest.word("music_card_origin")
                    .replace("%1$s", "Émetteur"), "", "1:23", "4:01", 83f / 241, true, "pause");
            MusicScreenDrawing.drawPanel(pen, at, controls);
            return pen.snapshot();
        }
    }

    private static void save(AwtMusicPen.Picture picture, File file) {
        try (AwtMusicPen pen = new AwtMusicPen(picture.width(), picture.height())) {
            pen.image(picture, new Box(0, 0, picture.width(), picture.height()), 0, 1);
            pen.write(file);
        }
    }
}
