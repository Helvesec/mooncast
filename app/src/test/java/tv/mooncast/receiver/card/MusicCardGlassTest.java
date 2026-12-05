package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import tv.mooncast.receiver.music.MusicGlassRecipe;
import tv.mooncast.receiver.music.MusicBubbleGlassRecipe;

/** The real window's glass commands, rasterised on the JVM, and the Android-only joints. */
public class MusicCardGlassTest {
    private static final MusicScreenDrawing.Box BOX =
            new MusicScreenDrawing.Box(20, 20, 480, 220);

    @Test public void lightAndDarkHostAppsRemainDistinctBehindReadableTextAndRoundedGlass() {
        for (boolean blurred : new boolean[] {false, true}) {
            int light;
            try (AwtMusicPen pen = painted(0xffffffff, blurred)) {
                light = pen.pixel(250, 60);
                assertEquals(0xffffffff, pen.pixel(20, 20));
                assertEquals(255, light >>> 24);
                for (int y : new int[] {25, 40, 60, 100, 180, 210}) {
                    int behind = pen.pixel(250, y);
                    assertTrue("secondary text at " + y,
                            contrast(MusicScreenDrawing.SECONDARY, behind) >= 4.5);
                    assertTrue("title at " + y,
                            contrast(MusicScreenDrawing.TEXT, behind) >= 4.5);
                }
                // The clear rim remains distinct from the dark translucent surface.
                assertTrue(luma(pen.pixel(250, 20)) > luma(pen.pixel(250, 25)) + .1);
            }
            try (AwtMusicPen pen = painted(0xff000000, blurred)) {
                int tint = blurred ? MusicBubbleGlassRecipe.BLURRED_TOP
                        : MusicBubbleGlassRecipe.TINT_TOP;
                assertTrue("even the smoke retains a measurable part of its host",
                        (light & 255) - (pen.pixel(250, 60) & 255)
                                >= Math.max(1, (255 - (tint >>> 24)) / 2));
                assertTrue(contrast(MusicScreenDrawing.SECONDARY, pen.pixel(250, 25)) > 10);
            }
        }
    }

    @Test public void theGlassStaysTranslucentWithoutAnArtworkFloor() {
        for (boolean blurred : new boolean[] {false, true}) {
            try (AwtMusicPen pen = new AwtMusicPen(500, 240)) {
                MusicCardGlassDrawable.drawGlass(pen, BOX, MusicBubbleGlassRecipe.CORNER_DP, 1, blurred);
                int alpha = pen.pixel(250, 120) >>> 24;
                assertTrue("Android must still compose the app behind the window", alpha < 255);
                int tint = blurred ? MusicBubbleGlassRecipe.BLURRED_TOP
                        : MusicBubbleGlassRecipe.TINT_TOP;
                assertTrue("the tint remains dark enough for text", alpha >= (tint >>> 24));
                assertEquals(0, pen.pixel(20, 20));
            }
        }
    }

    @Test public void onlyTheOverlayWindowsOptIntoTheTransparentGlass() throws Exception {
        for (String name : new String[] {"MusicCardWindow", "SoundCardWindow"}) {
            String source = source(name);
            assertTrue(name, source.contains(
                    "MusicCardGlassDrawable glass = card.dressForBubble();"));
            assertTrue(name, source.contains("CardWindow.overApps(drawn, card, new CardWindow.Look("
                    + " glass.corner(), 1, false, \"MoonCast card\"), glass);"));
        }
        assertFalse(source("MediaActivity").contains("dressForBubble"));
        assertFalse(source("MusicActivity").contains("dressForBubble"));
        String bubble = CardSource.body("MusicCard",
                "public MusicCardGlassDrawable dressForBubble(");
        assertTrue(bubble, bubble.contains("dressForWindow();"));
        assertTrue(bubble, bubble.contains("text.setTextColor(MusicScreenDrawing.SECONDARY)"));
        assertFalse(bubble, bubble.contains("setTextSize"));
        assertTrue("the overlay may enlarge its existing text, never shrink it",
                MusicBubbleLayout.TEXT_SCALE >= 1);
        for (String view : new String[] {"originView", "artistView", "positionView", "durationView"}) {
            assertTrue(bubble, bubble.contains("bubbleTextSize(" + view + ","));
        }
        assertTrue(CardSource.body("MusicCard", "private void bubbleTextSize(")
                .contains("getResources().getDimension(dimension) * MusicBubbleLayout.TEXT_SCALE"));
    }

    @Test public void theGlassNeverReplacesTheHostAppWithAnArtworkBitmap() throws Exception {
        String glass = new String(Files.readAllBytes(new File("src/main/java/"
                + "tv/mooncast/receiver/card/MusicCardGlassDrawable.java").toPath()),
                StandardCharsets.UTF_8);
        assertFalse(glass, glass.contains("ArtworkBackground"));
        assertFalse(glass, glass.contains("Bitmap"));
        assertFalse(glass, glass.contains("pen.image("));
        assertFalse(glass, glass.contains("pen.fill("));
        String draw = CardSource.body("MusicCardGlassDrawable",
                "float corner, float rim, boolean blurred)");
        assertTrue(draw, draw.contains("MusicBubbleGlassRecipe.TINT_TOP"));
        assertTrue(draw, draw.contains("MusicBubbleGlassRecipe.TINT_BOTTOM"));
        assertTrue(draw, draw.contains("pen.sheen(box, corner, MusicBubbleGlassRecipe.SHEEN_TOP)"));
        assertTrue(draw, draw.contains("MusicBubbleGlassRecipe.RIM_TOP"));
        assertTrue(draw, draw.contains("MusicBubbleGlassRecipe.RIM_BOTTOM"));
        String cover = CardSource.body("MusicCard", "private void showCover(");
        assertFalse(cover, cover.contains("bubbleGlass.artwork"));
    }

    @Test public void theWindowKeepsCustomGlassAtItsScaleAndFollowsItsOwnBlurLifetime()
            throws Exception {
        String built = CardSource.body("CardWindow", "private CardWindow(");
        assertTrue(built, built.contains("ownGlass == null ? R.style.CardWindowTheme "
                + ": R.style.CardWindowBase"));
        assertTrue(built, built.contains("surface = new CardWindowSurface(resources, windows, "
                + "window, look.corner, look.scale, ownGlass);"));
        assertTrue(CardSource.body("CardWindow", "public static CardWindow overApps("
                + "Context context, View content, Look look,").contains(
                "new CardShade(context), look, glass);"));
        assertTrue(CardSource.body("CardWindow", "public static CardWindow inActivity(")
                .contains("look, null);"));
        String draw = CardSource.body("CardWindowSurface", "private void draw(");
        assertTrue(draw, draw.contains("ownGlass.setLevel(Math.round(scale * 1000))"));
        assertTrue(draw, draw.contains("window.setBackgroundDrawable(ownGlass == null"
                + " ? glass : ownGlass);"));
        assertTrue(CardSource.body("CardWindow", "public void scaleTo(")
                .contains("surface.scale(scale);"));
        assertTrue(CardSource.body("CardWindow", "public boolean show(")
                .contains("surface.open();"));
        assertTrue(CardSource.body("CardWindow", "public void close(")
                .contains("surface.close();"));
        assertTrue(CardSource.body("CardWindowSurface", "void open(").contains(
                "if (musicBlur != null) musicBlur.open();"));
        assertTrue(CardSource.body("CardWindowSurface", "void close(").contains(
                "if (musicBlur != null) musicBlur.close();"));
    }

    @Test public void theAndroidAdapterDrawsTheSameRecipeAndRadiusAsTheRasterProbe()
            throws Exception {
        String draw = CardSource.body("MusicCardGlassDrawable", "@Override public void draw(");
        assertTrue(draw, draw.contains("pen.bind(canvas)"));
        assertTrue(draw, draw.contains("pen.unbind()"));
        assertTrue(draw, draw.contains("drawGlass(pen, box, corner() * scale, "
                + "MusicGlassRecipe.RIM_DP * resources.getDisplayMetrics().density * scale, "
                + "blurred);"));
        assertTrue(CardSource.body("MusicCardGlassDrawable", "public float corner(").contains(
                "return MusicBubbleGlassRecipe.CORNER_DP * resources.getDisplayMetrics().density;"));
        assertTrue(CardSource.body("MusicCard", "public void mark(").contains(
                "resources.getDimension(R.dimen.card_audio_corner) : bubbleGlass.corner()"));
    }

    private static AwtMusicPen painted(int color, boolean blurred) {
        AwtMusicPen pen = new AwtMusicPen(500, 240);
        pen.fill(new MusicScreenDrawing.Box(0, 0, 500, 240), color, 0);
        MusicCardGlassDrawable.drawGlass(pen, BOX,
                MusicBubbleGlassRecipe.CORNER_DP, MusicGlassRecipe.RIM_DP, blurred);
        return pen;
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8)
                .replaceAll("\\s+", " ");
    }

    private static double contrast(int text, int background) {
        return (luma(text) + .05) / (luma(background) + .05);
    }

    private static double luma(int color) {
        return channel(color >>> 16 & 255) * .2126 + channel(color >>> 8 & 255) * .7152
                + channel(color & 255) * .0722;
    }

    private static double channel(int value) {
        double srgb = value / 255.0;
        return srgb <= .04045 ? srgb / 12.92 : Math.pow((srgb + .055) / 1.055, 2.4);
    }
}
