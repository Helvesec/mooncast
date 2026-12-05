package tv.mooncast.receiver.card;

import java.io.File;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Content;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** Coloured covers exercise the production backdrop and can produce external review images. */
public final class MusicBackdropColoursRenderingTest {
    private static final int WIDTH = 1920, HEIGHT = 1080;

    @Test public void colouredCoversKeepTheTitleAndGlassWordsReadable() throws Exception {
        String[] names = {"bleue", "violette", "rose", "grise", "jaune", "orange", "peau"};
        int[] colours = {0xff4260b5, 0xff9856b7, 0xffcf638f, 0xffaaaaaa, 0xffd0a843,
                0xffff8c00, 0xffc68642};
        for (int i = 0; i < names.length; i++) render(names[i], cover(colours[i]));
        String external = System.getenv("MOONCAST_COLOUR_FIXTURE");
        if (external != null && !external.isBlank()) {
            render("maquette", AwtMusicPen.read(new File(external)));
        }
    }

    private static void render(String name, AwtMusicPen.Picture cover) throws Exception {
        for (float density : new float[] {2, 3.4f, 3.6f, 4}) render(name, cover, density);
    }

    private static void render(String name, AwtMusicPen.Picture cover, float density)
            throws Exception {
        Layout layout = MusicScreenDrawing.layout(WIDTH, HEIGHT, density);
        AwtMusicPen.Picture blurred = MusicScreenRenderingTest.blurred(cover,
                layout.title().top() / HEIGHT);
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            MusicScreenDrawing.drawBackdrop(pen, layout.screen(), blurred, 1);
            pen.fill(layout.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
            AwtMusicPen.Picture ground = pen.snapshot();
            String description = name + " density=" + density;
            MusicTextContrast.check(description + " title", ground, layout.title(),
                    layout.titleSize(), MusicScreenDrawing.TEXT, true);
            MusicTextContrast.check(description + " artist", ground, layout.artist(),
                    layout.textSize(), MusicScreenDrawing.SECONDARY, false);
            MusicTextContrast.check(description + " album", ground, layout.album(),
                    layout.textSize(), MusicScreenDrawing.SECONDARY, false);
            MusicScreenDrawing.drawGlass(pen, layout.panel(), layout.corner(), 1);
            ground = pen.snapshot();
            MusicTextContrast.check(description + " origin", ground, layout.origin(),
                    layout.textSize(), MusicScreenDrawing.TEXT, false);
            MusicTextContrast.check(description + " times", ground, layout.played(),
                    layout.textSize(), MusicScreenDrawing.TEXT, false);
            // Reset the ground so the reviewed panel is composited exactly once.
            MusicScreenDrawing.drawBackdrop(pen, layout.screen(), blurred, 1);
            pen.fill(layout.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
            MusicScreenRenderingTest.header(pen);
            MusicScreenDrawing.drawContent(pen, layout,
                    new Content(cover, "Lumière du soir", "Ensemble", "Horizons", false), 1);
            MusicScreenDrawing.drawPanel(pen, layout, new Controls("AirPlay · Émetteur", "",
                    "1:23", "4:01", 83f / 241, true, "pause"));
            String output = System.getenv("MOONCAST_COLOURS_OUTPUT");
            if (density == 2 && output != null && !output.isBlank()) {
                pen.write(new File(output, name + ".png"));
            }
        }
    }

    static AwtMusicPen.Picture cover(int colour) {
        int size = 320;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double light = .62 + .38 * (1 + Math.sin((x + y) / 105.0)) / 2;
            double highlight = Math.max(0, 1 - Math.hypot(x - 230, y - 85) / 80) * .35;
            int red = channel(colour >>> 16 & 255, light, highlight);
            int green = channel(colour >>> 8 & 255, light, highlight);
            int blue = channel(colour & 255, light, highlight);
            pixels[y * size + x] = 0xff000000 | red << 16 | green << 8 | blue;
        }
        return new AwtMusicPen.Picture(size, size, pixels);
    }

    private static int channel(int value, double light, double highlight) {
        return (int) Math.round(value * light * (1 - highlight) + 255 * highlight);
    }
}
