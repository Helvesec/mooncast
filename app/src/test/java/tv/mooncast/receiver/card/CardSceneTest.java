package tv.mooncast.receiver.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The scene MoonCast draws under its cards when it cannot lay them over the other apps
 * (when it is not laid over another app): the landscape of the lake and its credit,
 * how it covers a screen,
 * the order of its layers and when its clock turns. The files are read as they are in the
 * sources: the test runs from the directory of the app module.
 */
public class CardSceneTest {
    private static final File LAKE = new File("src/main/assets/landscapes/lake.webp");
    private static final File CREDIT = new File("src/main/assets/licenses/LakeLandscape-CREDIT.txt");
    private static final float NEAR = 1e-3f;

    @Test public void theLakeIsAWebpOfTwentyFiveHundredAndSixtyByFourteenForty() throws Exception {
        ByteBuffer file = ByteBuffer.wrap(Files.readAllBytes(LAKE.toPath()))
                .order(ByteOrder.LITTLE_ENDIAN);
        assertEquals("RIFF", text(file, 0));
        assertEquals("WEBP", text(file, 8));
        assertEquals("VP8X", text(file, 12));
        int width = 1 + (file.getInt(24) & 0xFFFFFF);
        int height = 1 + (file.getInt(27) & 0xFFFFFF);
        assertEquals(2560, width);
        assertEquals(1440, height);
    }

    private static String text(ByteBuffer file, int at) {
        return new String(new byte[] {file.get(at), file.get(at + 1), file.get(at + 2),
                file.get(at + 3)}, StandardCharsets.US_ASCII);
    }

    /**
     * The photographer, the source page, CC0 and its proof travel with the image, and what was
     * done to the original: the file is not the 4513 by 3009 JPEG of the source but a crop of it.
     */
    @Test public void theLakeTravelsWithItsCredit() throws Exception {
        String credit = new String(Files.readAllBytes(CREDIT.toPath()), StandardCharsets.UTF_8);
        assertTrue(credit.contains("assets/landscapes/lake.webp"));
        assertTrue(credit.contains("Luca Bravo"));
        assertTrue(credit.contains("https://unsplash.com/photos/zAjdgNXsMeg"));
        assertTrue(credit.contains("CC0 1.0"));
        assertTrue(credit.contains(
                "https://commons.wikimedia.org/wiki/File:Boathouse_on_a_mountain_lake_(Unsplash).jpg"));
        assertTrue(credit.contains("4513 by 3009"));
        assertTrue(credit.contains("cropped"));
        assertFalse(credit.contains("unchanged"));
    }

    /** Not scaled for the density of the screen: the scene decodes it at the size it needs. */
    @Test public void theLakeIsTheOnlyImageOfItsName() {
        for (String directory : new File("src/main/res").list()) {
            File other = new File("src/main/res/" + directory);
            String[] files = other.list();
            if (files == null) continue;
            for (String file : files) assertTrue(directory + "/" + file, !file.startsWith("card_lake"));
        }
    }

    /** object-fit: cover. On a television the whole landscape, three quarters of its size. */
    @Test public void onATelevisionTheLandscapeIsSeenWhole() {
        assertArrayEquals(new float[] {0, 0, 1920, 1080},
                CardSceneGeometry.cover(2560, 1440, 1920, 1080), NEAR);
        assertArrayEquals(new int[] {1920, 1080},
                CardSceneGeometry.decodedSize(2560, 1440, 1920, 1080));
    }

    /** On a telephone held upright, its height fills the screen and its middle is seen. */
    @Test public void onATelephoneItsMiddleIsSeen() {
        float[] cover = CardSceneGeometry.cover(2560, 1440, 1080, 2400);
        assertEquals(0, cover[1], NEAR);
        assertEquals(2400, cover[3], NEAR);
        assertEquals(1080 / 2f, (cover[0] + cover[2]) / 2, NEAR);
        assertEquals(2560 * 2400 / 1440f, cover[2] - cover[0], 0.01);
        // Larger than the file: decoded as it is, stretched by the drawing.
        assertArrayEquals(new int[] {2560, 1440},
                CardSceneGeometry.decodedSize(2560, 1440, 1080, 2400));
    }

    /** A screen wider than the landscape is cut at the top and the bottom alike. */
    @Test public void onAWideScreenTheTopAndTheBottomAreCutAlike() {
        float[] cover = CardSceneGeometry.cover(2560, 1440, 2560, 1080);
        assertEquals(-180, cover[1], NEAR);
        assertEquals(1260, cover[3], NEAR);
        assertArrayEquals(new int[] {2560, 1440},
                CardSceneGeometry.decodedSize(2560, 1440, 2560, 1080));
    }

    /**
     * The clock says the time of the device (the full-screen card rule): it turns at each minute,
     * and as soon as the time or its zone is set, by hand or by the network.
     */
    @Test public void theClockTurnsWhenTheTimeOfTheDeviceChanges() {
        assertEquals(List.of("android.intent.action.TIME_TICK",
                        "android.intent.action.TIME_SET",
                        "android.intent.action.TIMEZONE_CHANGED"),
                List.of(CardSceneGeometry.CLOCK_TURNS));
    }

    /** Its format of 12 or 24 hours is a setting, which it watches too. */
    @Test public void theClockWatchesTheFormatOfTheTime() throws Exception {
        String source = source("CardScene");
        assertTrue(source.contains("Settings.System.getUriFor(Settings.System.TIME_12_24)"));
        assertTrue(source.contains("context.registerReceiver(clockTurns, turns);"));
    }

    /**
     * Seen again, after the device slept or the app came back, the scene reads the time
     * again: Android told no minute while it slept. Read from the source of CardScene.
     */
    @Test public void theClockIsReadAgainWhenTheSceneIsSeenAgain() throws Exception {
        assertTrue(CardSource.body("CardScene",
                "@Override public void onVisibilityAggregated(boolean visible)")
                .contains("if (visible) tick();"));
    }

    /** "right:4.5%": the right edge of the time, from the right. */
    @Test public void theTimeEndsWhereTheDesignEndsIt() throws Exception {
        // 1920 px across, 4.5 % of it is 86.4 px: a time 117 px wide starts at 1716.6.
        assertEquals(1716.6f, CardSceneGeometry.leftOfRightAligned(1920, 0.045f, 117), 0.01);
        assertEquals(1920, CardSceneGeometry.leftOfRightAligned(1920, 0, 0), NEAR);
        // The scene places the time so, by the share of card_clock_right.
        String draw = CardSource.body("CardScene", "private void drawClock(");
        assertTrue(draw.contains("float textWidth = clock.measureText(time);"));
        assertTrue(draw.contains(
                "CardSceneGeometry.leftOfRightAligned(width, clockRight, textWidth)"));
        assertTrue(source("CardScene").contains(
                "clockRight = resources.getFraction(R.fraction.card_clock_right, 1, 1);"));
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/card/" + name + ".java").toPath()),
                StandardCharsets.UTF_8);
    }

    /** align-items: center. */
    @Test public void aRowSetsWhatItHoldsInItsMiddle() {
        assertEquals(58.5f, CardSceneGeometry.centredTop(58.32f, 48.36f, 48), 0.01);
        assertEquals(58.32f, CardSceneGeometry.centredTop(58.32f, 48, 48), NEAR);
    }

    /**
     * The layers of the scene in the order the design stacks them: its ground, the landscape, the gradient, the veil, the corner and
     * the clock. Read from the source of CardScene.onDraw. The veil of a code over them all
     * is a view laid over the scene by the card of the code (PairingCodeLayoutTest):
     * the scene draws none, which would darken it twice.
     */
    @Test public void theLayersAreStackedAsInTheDesign() throws Exception {
        String source = source("CardScene");
        Matcher draw = Pattern.compile("protected void onDraw\\(Canvas canvas\\) \\{(.*?)\\n    \\}",
                Pattern.DOTALL).matcher(source);
        assertTrue(draw.find());
        String body = draw.group(1);
        String[] order = {"drawColor(ground)", "drawLandscapeLayer(",
                "artworkBackground.draw(", "drawLogo(", "drawClock(", "drawCredit("};
        int at = -1;
        for (String layer : order) {
            int next = body.indexOf(layer);
            assertTrue(layer + " is not where the design stacks it", next > at);
            at = next;
        }
        assertFalse("the scene draws no veil of a code", source.contains("codeVeil"));
    }
}
