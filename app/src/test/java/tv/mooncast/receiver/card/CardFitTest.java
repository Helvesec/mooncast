package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * The card of the music at its scale, in its glass and in its window; then a card in a
 * window of its own on a television and on a telephone held upright or on its side. For
 * the latter the sizes are in pixels at a density of 3 (480 dpi), as on the bench: a wide
 * card is 451 dp, 1354 px, and its margin 16 dp, 48 px. Last, the width of every card is
 * the one sum of {@link CardFit#box}, whatever margin each keeps.
 */
public final class CardFitTest {
    private static final float WITHIN = 1e-4f;
    private static final int WIDE = 1354;
    private static final int MARGIN = 48;

    /** A television, 960 by 540 dp: the card of 595 by 305 dp with its shadow, 1.4 times. */
    @Test public void aCardIsAsLargeAsAskedWhereThereIsRoom() {
        assertEquals(1.4f, CardFit.scale(1.4f, 595, 305, 960, 540), WITHIN);
    }

    /** A room too small for the size asked: as large as its width, or its height, allows. */
    @Test public void aCardIsNoLargerThanTheRoomAllows() {
        assertEquals(600f / 451, CardFit.scale(1.5f, 451, 150, 600, 800), WITHIN);
        assertEquals(200f / 150, CardFit.scale(1.5f, 451, 150, 800, 200), WITHIN);
    }

    /**
     * A telephone upright, 1080 by 2400 px at 480 dpi: the glass of 1353 px narrowed to
     * the 972 px the sides leave, at its own size. It was drawn at 0.6, the shadow counted
     * in, its words at 7.2 sp.
     */
    @Test public void aCardIsNeverSmallerThanItsOwnSize() {
        float room = CardFit.within(1080, 0.05f);
        assertEquals(972f, room, WITHIN);
        int glass = CardFit.box(1353, 1080, CardFit.side(1080, 0.05f));

        assertEquals(1f, CardFit.scale(1.5f, glass, 420, room, CardFit.within(2400, 0.05f)),
                WITHIN);
        assertEquals(1f, CardFit.scale(1.5f, 1353, 420, room, 2160), WITHIN);
    }

    @Test public void aCardWithoutASizeYetIsDrawnAsItIs() {
        assertEquals(1f, CardFit.scale(1.4f, 0, 0, 960, 540), WITHIN);
    }

    /** The design's card, 451 dp, fits a television with 5 % free on each side. */
    @Test public void theGlassKeepsItsWidthWhereItFits() {
        assertEquals(902, CardFit.box(902, 1920, CardFit.side(1920, 0.05f)));
    }

    /** On a telephone upright, 1080 px wide, it is narrowed to keep the same sides free. */
    @Test public void theGlassIsNarrowedOnANarrowScreen() {
        assertEquals(972, CardFit.box(1353, 1080, CardFit.side(1080, 0.05f)));
    }

    /**
     * The card of the design on a television of 1920 by 1080: its glass 96 px from the
     * left and 130 px from the bottom (5 % and 12 %), its shadow of 144 px beside and 190 px
     * below reaching past the edges of the screen.
     */
    @Test public void theWindowOfACardStartsWhereItsShadowDoes() {
        assertEquals(-48, CardFit.windowOffset(1920, 0.05f, 144));
        assertEquals(-60, CardFit.windowOffset(1080, 0.12f, 190));
    }

    /**
     * A telephone upright, 1080 by 2400 px at 480 dpi: the window that takes the touches is
     * the glass alone, 972 px from 54 px, inside the screen; only the window of the shadow,
     * which lets every touch through, reaches past its edges, 1404 px from -162 px. One
     * window for both took the touches of the whole width.
     */
    @Test public void theWindowThatTakesTheTouchesOfACardIsItsGlass() {
        int glass = CardFit.box(1353, 1080, CardFit.side(1080, 0.05f));
        int glassLeft = CardFit.windowOffset(1080, 0.05f, 0);

        assertEquals(54, glassLeft);
        assertEquals(972, glass);
        assertEquals(1026, glassLeft + glass);
        assertEquals(288, CardFit.windowOffset(2400, 0.12f, 0));
        assertEquals(-162, CardFit.windowOffset(1080, 0.05f, 216));
    }

    /** A television of 960 dp: the card of the design. */
    @Test public void onATelevisionTheCardIsAsWideAsTheDesignDrawsIt() {
        assertEquals(WIDE, CardFit.box(WIDE, 2880, MARGIN));
    }

    /**
     * A telephone of 360 dp held upright: the card took 451 dp, and its sentence was cut at
     * the right edge. It keeps its margin from both edges now.
     */
    @Test public void onATelephoneHeldUprightTheCardKeepsAMarginFromBothEdges() {
        for (int screen : new int[] {1080, 1233}) {
            assertEquals(screen - 2 * MARGIN, CardFit.box(WIDE, screen, MARGIN));
        }
    }

    /** On its side, 640 dp: the whole card, as wide as the design draws it. */
    @Test public void onATelephoneOnItsSideTheCardIsWhole() {
        assertEquals(WIDE, CardFit.box(WIDE, 1920, MARGIN));
        assertEquals(WIDE, CardFit.box(WIDE, WIDE + 2 * MARGIN, MARGIN));
        assertEquals(WIDE - 1, CardFit.box(WIDE, WIDE + 2 * MARGIN - 1, MARGIN));
    }

    /**
     * A telephone on its side, 640 by 360 dp, 1920 by 1080 px: the card of a refusal is 262 dp
     * high, 786 px, and the window of the card keeps its margin of 48 px above and below it,
     * 984 px. The card is whole. With the room of its shadow, 95 dp above and below, 285 px,
     * it took 1356 px, and was cut: no "Close".
     */
    @Test public void onATelephoneOnItsSideTheCardIsWholeInHeight() {
        int tallest = CardFit.tallest(1080, MARGIN, MARGIN);
        assertEquals(984, tallest);
        int refusal = 786;
        assertTrue(refusal <= tallest);
        assertFalse(refusal + 2 * 285 <= tallest);
        // On the scene, the card of the home screen keeps the row of the name free above it.
        assertEquals(560, CardFit.tallest(720, 160, 0));
        assertEquals(0, CardFit.tallest(100, MARGIN, MARGIN * 2));
    }

    /**
     * The same telephone, 640 by 360 dp: the card in its window is measured no higher than
     * the 984 px CardFit.tallest leaves it, though Android gives the window the whole screen;
     * the refusal, 786 px, is whole. Measured at the height Android gives, 1080 px, the card
     * of a refusal with the room of its shadow was cut.
     */
    @Test public void onATelephoneOnItsSideTheCardIsMeasuredWithinTheTallest() {
        int tallest = CardFit.tallest(1080, MARGIN, MARGIN);
        assertEquals(984, CardFit.heightAtMost(tallest, 1080, 1));
        assertTrue(786 <= CardFit.heightAtMost(tallest, 1080, 1));
        assertFalse(786 + 2 * 285 <= CardFit.heightAtMost(tallest, 1080, 1));
        // Android may give less than the tallest; the less of the two holds.
        assertEquals(900, CardFit.heightAtMost(tallest, 900, 1));
        // Either may set no limit.
        assertEquals(984, CardFit.heightAtMost(tallest, 0, 1));
        assertEquals(1080, CardFit.heightAtMost(0, 1080, 1));
        assertEquals(0, CardFit.heightAtMost(0, 0, 1));
        // A card drawn 1.5 times larger is measured at its own size.
        assertEquals(720, CardFit.heightAtMost(1080, 1080, 1.5f));
        assertEquals(656, CardFit.heightAtMost(984, 1080, 1.5f));
        assertEquals(400, CardFit.ownWidth(600, 1.5f));
        assertEquals(WIDE, CardFit.ownWidth(WIDE, 1));
    }

    @Test public void aScreenNarrowerThanItsMarginsLeavesNoCard() {
        assertEquals(0, CardFit.box(WIDE, 80, MARGIN));
    }

    /** The home card keeps a gutter of each side on a narrow screen. */
    @Test public void theHomeCardKeepsItsGutter() {
        assertEquals(768, CardFit.box(768, 1920, 32));
        assertEquals(1016, CardFit.box(1200, 1080, 32));
        assertEquals(0, CardFit.box(768, 40, 32));
    }

    /** The card of a code keeps its room of each side, and narrows only where it must. */
    @Test public void theCardOfACodeKeepsItsRoom() {
        assertEquals(384, CardFit.box(384, 960, 77));
        assertEquals(328, CardFit.box(384, 360, 16));
        assertEquals(0, CardFit.box(384, 20, 16));
    }

    /**
     * The card of the music keeps a share of the screen free on each side, which is a
     * margin of a share of a pixel: the box is rounded once, as its glass was.
     */
    @Test public void theCardOfTheMusicKeepsAShareOfTheScreen() {
        assertEquals(54f, CardFit.side(1080, 0.05f), WITHIN);
        for (int screen = 300; screen <= 3840; screen++) {
            int was = Math.max(0, Math.min(1353, Math.round(screen * (1 - 2 * 0.05f))));
            assertEquals(String.valueOf(screen), was,
                    CardFit.box(1353, screen, CardFit.side(screen, 0.05f)));
        }
    }

    /**
     * The card of the music over the other apps on a telephone at 2.4 px a dp, 451.2 dp wide
     * (1083 px), 5 % of the screen free on each side: 1083 px on its side, 1920 px wide; 778 px
     * upright, 864 px wide. Each width is the one of the screen as it is when the card is laid
     * again (CornerPlace): the card laid on its side kept 1083 px when the telephone was turned
     * upright, and passed its right edge.
     */
    @Test public void theCardOfTheMusicTakesTheWidthOfTheScreenAsItTurns() {
        assertEquals(1083, CardFit.box(1083, 1920, CardFit.side(1920, 0.05f)));
        assertEquals(778, CardFit.box(1083, 864, CardFit.side(864, 0.05f)));
        assertEquals(96, CardFit.windowOffset(1920, 0.05f, 0));
        assertEquals(43, CardFit.windowOffset(864, 0.05f, 0));
        assertEquals(104, CardFit.windowOffset(864, 0.12f, 0));
        assertEquals(230, CardFit.windowOffset(1920, 0.12f, 0));
    }

    /**
     * Every ordinary card asks this one sum for its width, with the margin it keeps from the edges of
     * the screen: a card that asked it with no margin would touch the edges of a narrow
     * screen, a telephone held upright.
     */
    @Test public void everyOrdinaryCardHasItsWidthOfThisSum() throws Exception {
        String audio = "CardFit.box(resources.getDimensionPixelSize(R.dimen.card_audio_width), ";
        String[][] calls = {
                {"HomeCardViews", "box = CardFit.box(resources.getDimensionPixelSize( painted.wide ? "
                        + "R.dimen.card_width_wide : R.dimen.card_width), available, "
                        + "resources.getDimensionPixelSize(R.dimen.home_gutter));"},
                {"PairingCodeActivity", "int width = CardFit.box(desired, screen, "
                        + "resources.getDimensionPixelSize(R.dimen.pairing_code_side_room));"},
                {"FailureCardActivity", "int margin = Math.round(CardFit.MARGIN_DP * "
                        + "resources.getDisplayMetrics().density); "
                        + "int box = CardFit.box(wide, screen, margin);"},
                {"card/CentredCard", "glassWidth = " + audio
                        + "screen, CardFit.side(screen, side()));"},
                {"card/CentredCard", "private float side() { return "
                        + "root.getResources().getFraction(R.fraction.card_audio_left, 1, 1);"},
                {"CornerPlace", "float left = "
                        + "resources.getFraction(R.fraction.card_audio_left, 1, 1);"},
                {"CornerPlace", "private int cornerWidth()"},
                {"CornerPlace", "return " + audio
                        + "screen, CardFit.side(screen, left));"}};
        for (String[] call : calls) {
            String code = new String(Files.readAllBytes(new File(
                    "src/main/java/tv/mooncast/receiver/" + call[0] + ".java").toPath()),
                    StandardCharsets.UTF_8).replaceAll("\\s+", " ");
            assertTrue(call[0] + " lacks " + call[1], code.contains(call[1]));
        }
    }
}
