package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Align;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;
import tv.mooncast.receiver.card.MusicScreenDrawing.Content;
import tv.mooncast.receiver.card.MusicScreenDrawing.Controls;
import tv.mooncast.receiver.card.MusicScreenDrawing.Layout;

/** Optional external covers never enter source control; the drawing is the production one. */
public final class MusicReferenceRenderingTest {
    @Test public void textShadowIsLocalAndItsWorstCaseContrastIsMeasured() throws Exception {
        StringBuilder measure = new StringBuilder("[\n");
        for (float size : new float[] {44, 32, 24}) {
            try (AwtMusicPen pen = new AwtMusicPen(400, 120);
                    AwtMusicPen mask = new AwtMusicPen(400, 120)) {
                pen.fill(new Box(0, 0, 400, 120), 0xffffffff, 0);
                pen.text("MMMM", new Box(30, 30, 370, 90), size, 0xffffffff, false, Align.CENTER);
                mask.fill(new Box(0, 0, 400, 120), 0xff000000, 0);
                mask.textWithoutShadow("MMMM", new Box(30, 30, 370, 90), size,
                        0xffffffff, false, Align.CENTER);
                int darkest = 255;
                for (int y = 20; y < 100; y++) for (int x = 20; x < 380; x++) {
                    boolean nearInk = false;
                    for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) {
                        if ((mask.pixel(x + dx, y + dy) & 255) > 10) nearInk = true;
                    }
                    if (!nearInk) darkest = Math.min(darkest, pen.pixel(x, y) & 255);
                }
                assertEquals("the cover outside the letters remains bright", 0xffffffff,
                        pen.pixel(1, 1));
                assertTrue("two pixels outside the letters the shadow darkens by at most ten percent",
                        darkest >= 230);
                if (measure.length() > 2) measure.append(",\n");
                double contrast = MusicScreenRenderingTest.contrast(0xffffffff,
                        0xff000000 | darkest << 16 | darkest << 8 | darkest);
                measure.append("{\"size\":").append(size).append(",\"darkest\":")
                        .append(darkest).append(",\"local_contrast\":").append(contrast).append('}');
            }
        }
        measure.append("\n]\n");
        String output = System.getenv("MOONCAST_REFERENCE_OUTPUT");
        if (output != null && !output.isBlank()) {
            new File(output).mkdirs();
            java.nio.file.Files.write(new File(output, "shadow-contrast.json").toPath(),
                    measure.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Test public void theBubbleKeepsTheExternalHostBehindItsSmokedGlass()
            throws Exception {
        String host = System.getenv("MOONCAST_REFERENCE_HOST");
        if (host == null || host.isBlank()) return;
        String fixture = System.getenv("MOONCAST_REFERENCE_BUBBLE_COVER");
        AwtMusicPen.Picture cover = AwtMusicPen.read(new File(fixture));
        try (AwtMusicPen pen = new AwtMusicPen(1672, 941)) {
            pen.image(AwtMusicPen.read(new File(host)), new Box(0, 0, 1672, 941), 0, 1);
            pen.image(WallpaperHostScene.shade(pen.snapshot()),
                    new Box(0, 0, 1672, 941), 0, 1);
            String output = System.getenv("MOONCAST_REFERENCE_OUTPUT");
            if (output != null && !output.isBlank()) {
                pen.write(new File(output, "bubble-host.png"));
            }
            Box card = MusicBubbleRenderingTest.renderReference(pen, cover,
                    new Box(72, 579, 882, 811));
            assertEquals(810, card.width(), .01f);
            if (output != null && !output.isBlank()) {
                pen.write(new File(output, "bubble.png"));
                java.nio.file.Files.write(new File(output, "bubble-geometry.txt").toPath(),
                        ("left=" + card.left() + " top=" + card.top() + " width="
                                + card.width() + " height=" + card.height() + "\n")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }
    }

    @Test public void theScreenUsesTheSameProductionDrawingWithAnExternalCover() throws Exception {
        int width = 1672, height = 941;
        String fixture = System.getenv("MOONCAST_REFERENCE_SCREEN_COVER");
        AwtMusicPen.Picture cover = fixture == null || fixture.isBlank()
                ? MusicScreenRenderingTest.painting(false) : AwtMusicPen.read(new File(fixture));
        Layout at = MusicScreenDrawing.layout(width, height, width / 960f);
        String output = System.getenv("MOONCAST_REFERENCE_OUTPUT");
        AwtMusicPen.Picture blur = MusicScreenRenderingTest.blurred(cover);
        try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
            MusicScreenDrawing.drawBackdrop(pen, at.screen(), blur, 1);
            pen.fill(at.screen(), MusicScreenDrawing.BACKDROP_VEIL, 0);
            if (output != null && !output.isBlank()) pen.write(new File(output, "background.png"));
            header(pen, width, height);
            MusicScreenDrawing.drawContent(pen, at,
                    new Content(cover, "Lumière du soir", "Ensemble", "", false), 1);
            MusicScreenDrawing.drawPanel(pen, at, new Controls("AirPlay · Émetteur", "",
                    "0:20", "4:35", 20f / 275, true, "pause"));
            assertEquals(255, pen.pixel(0, 0) >>> 24);
            if (output != null && !output.isBlank()) pen.write(new File(output, "screen.png"));
        }
        if (output != null && !output.isBlank()) {
            try (AwtMusicPen pen = new AwtMusicPen(blur.width(), blur.height())) {
                pen.image(blur, new Box(0, 0, blur.width(), blur.height()), 0, 1);
                pen.write(new File(output, "prepared-blur.png"));
            }
            try (AwtMusicPen pen = new AwtMusicPen(width, height)) {
                header(pen, width, height);
                MusicScreenDrawing.drawContent(pen, at,
                        new Content(cover, "Lumière du soir", "Ensemble", "", false), 1);
                MusicScreenDrawing.drawPanel(pen, at, new Controls("AirPlay · Émetteur", "",
                        "0:20", "4:35", 20f / 275, true, "pause"));
                pen.write(new File(output, "foreground.png"));
            }
        }
    }

    private static void header(AwtMusicPen pen, int width, int height) throws Exception {
        float density = width / 960f;
        MusicScreenRenderingTest.drawLogo(pen, width, height);
        float right = width * (1 - MusicScreenRenderingTest.fraction("card_clock_right"));
        float clockTop = height * MusicScreenRenderingTest.fraction("card_clock_top");
        float clockSize = MusicScreenRenderingTest.dimension("card_clock_size") * density;
        pen.textWithoutShadow("20:41", new Box(right - 220, clockTop, right, clockTop + clockSize * 1.3f),
                clockSize, MusicScreenRenderingTest.colour("card_text"), false, Align.RIGHT);
    }
}
