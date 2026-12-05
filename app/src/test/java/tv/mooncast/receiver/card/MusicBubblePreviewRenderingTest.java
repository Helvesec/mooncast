package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import tv.mooncast.receiver.card.MusicScreenDrawing.Box;

/** Optional visual choices; the simulated blur is never presented as native evidence. */
public final class MusicBubblePreviewRenderingTest {
    private static final int WIDTH = 1672;
    private static final int HEIGHT = 941;
    private static final Box SCREEN = new Box(0, 0, WIDTH, HEIGHT);
    private static final Box CARD = new Box(72, 579, 882, 811);

    @Test public void theBlurAndTintChoicesKeepTheRealDrawingAndExternalHost() throws Exception {
        String hostFile = System.getenv("MOONCAST_REFERENCE_HOST");
        String output = System.getenv("MOONCAST_REFERENCE_OUTPUT");
        if (hostFile == null || hostFile.isBlank() || output == null || output.isBlank()) return;
        File folder = new File(output);
        folder.mkdirs();
        AwtMusicPen.Picture cover = AwtMusicPen.read(new File(
                System.getenv("MOONCAST_REFERENCE_BUBBLE_COVER")));
        AwtMusicPen.Picture coast;
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.image(AwtMusicPen.read(new File(hostFile)), SCREEN, 0, 1);
            coast = WallpaperHostScene.shade(pen.snapshot());
        }
        // The visual target is sigma45 at FullHD; Android's radius is not claimed equivalent.
        AwtMusicPen.Picture blurred = WindowBlurPreview.soften(coast, 45f * WIDTH / 1920);
        render(folder, "bubble-blur", coast, cover, blurred, null);
        render(folder, "bubble-blur-70-preview", coast, cover, blurred, 0xB310302E);
        String[] hosts = {"coast", "white", "black", "video"};
        String[] tints = {"neutral", "cover", "teal"};
        int[] colours = {0xF0232323, 0xF0222A2B, 0xF0102D2A};
        for (String host : hosts) {
            AwtMusicPen.Picture scene = host.equals("coast") ? coast : host(host);
            for (int i = 0; i < tints.length; i++) {
                render(folder, "bubble-smoke-" + host + "-" + tints[i] + "-preview",
                        scene, cover, null, colours[i]);
            }
        }
        String policy = "{\n  \"native_capture\": false,\n"
                + "  \"blur\": \"indicative three-box Gaussian approximation only\",\n"
                + "  \"preview_sigma_at_1920\": 45,\n"
                + "  \"android_radius_sigma_equivalence\": \"not established\",\n"
                + "  \"coast_host\": \"packaged coast plus local neutral wallpaper shading\",\n"
                + "  \"native_recipe\": \"production, plus labelled alpha70 override\",\n"
                + "  \"smoke_overrides\": [\"F0232323\", \"F0222A2B\", \"F0102D2A\"]\n}\n";
        Files.write(new File(folder, "preview-policy.json").toPath(),
                policy.getBytes(StandardCharsets.UTF_8));
    }

    private static void render(File folder, String name, AwtMusicPen.Picture host,
            AwtMusicPen.Picture cover, AwtMusicPen.Picture blurred, Integer tint) throws Exception {
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            pen.image(host, SCREEN, 0, 1);
            Box card = tint == null
                    ? MusicBubbleRenderingTest.renderReference(pen, cover, CARD, blurred)
                    : MusicBubbleRenderingTest.renderTintPreview(pen, cover, CARD, blurred, tint);
            assertEquals(810, card.width(), .01f);
            assertEquals("blur is confined to the window, not the whole host",
                    host.pixels()[10 * WIDTH + 10], pen.pixel(10, 10));
            pen.write(new File(folder, name + ".png"));
        }
    }

    private static AwtMusicPen.Picture host(String kind) {
        try (AwtMusicPen pen = new AwtMusicPen(WIDTH, HEIGHT)) {
            if (kind.equals("white") || kind.equals("black")) {
                pen.fill(SCREEN, kind.equals("white") ? 0xffffffff : 0xff000000, 0);
            } else {
                // A synthetic video frame, without an app, a person or private metadata.
                pen.gradient(SCREEN, 0xffd0b483, 0xff423c35, 0);
                pen.fill(new Box(0, 580, WIDTH, HEIGHT), 0xff75947b, 0);
                pen.fill(new Box(180, 120, 470, 760), 0xff323f40, 90);
                pen.fill(new Box(900, 470, 1530, 900), 0xffb08768, 35);
            }
            return pen.snapshot();
        }
    }
}
