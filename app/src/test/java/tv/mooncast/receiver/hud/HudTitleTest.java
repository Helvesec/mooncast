package tv.mooncast.receiver.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.Caption;
import tv.mooncast.receiver.media.CaptionLayout;
import tv.mooncast.receiver.media.CueLines;

/** The title of the HUD: its words, its size and how high it stands. */
public class HudTitleTest {
    @Test public void theTitleIsWrittenInCapitals() {
        assertEquals("SAMPLE FILM 1", HudTitle.words("Sample film 1"));
        assertEquals("MIRE D’ESSAI DU BANC", HudTitle.words("Mire d’essai du banc"));
        assertEquals("ÉTÉ À L’ŒIL", HudTitle.words("été à l’œil"));
    }

    /** Without a title of its own the video leaves the place empty: never its address. */
    @Test public void aVideoWithoutATitleHasNone() {
        assertNull(HudTitle.words(null));
        assertNull(HudTitle.words(""));
        assertNull(HudTitle.words("  "));
    }

    /** A short title takes the largest size, 58, and is tried at it first. */
    @Test public void aTitleThatFitsAtTheLargestSizeTakesIt() {
        List<Integer> tried = new ArrayList<>();
        assertEquals(58, HudTitle.size(size -> tried.add(size), 28, 58));
        assertEquals(List.of(58), tried);
    }

    /** the reference layout: the largest size between the two that fits, by halves. */
    @Test public void aLongerTitleTakesTheLargestSizeThatFits() {
        assertEquals(44, HudTitle.size(size -> size <= 44, 28, 58));
        assertEquals(57, HudTitle.size(size -> size <= 57, 28, 58));
        assertEquals(29, HudTitle.size(size -> size <= 29, 28, 58));
        List<Integer> tried = new ArrayList<>();
        HudTitle.size(size -> tried.add(size) && size <= 40, 28, 58);
        assertEquals("58, then the halves of what is left", List.of(58, 43, 35, 39, 41, 40),
                tried);
    }

    /** One that fits at no size takes the least, and is cut at the end of its two lines. */
    @Test public void aTitleThatFitsAtNoSizeTakesTheLeast() {
        assertEquals(28, HudTitle.size(size -> false, 28, 58));
    }

    /**
     * the reference layout: the title stands 165 dp above the bottom, and
     * above captions that would reach it, 12 dp clear of them. Captions 40 dp high laid
     * 135 dp above the bottom put the title 135 + 40 + 12 = 187 dp above the bottom.
     */
    @Test public void theTitleStandsAboveTheCaptions() {
        assertEquals(165, HudTitle.bottom(165, new float[0], 12), 0);
        assertEquals(187, HudTitle.bottom(165, new float[] {135, 175}, 12), 0);
        // Captions of one short line stay under the title without moving it.
        assertEquals(165, HudTitle.bottom(165, new float[] {135, 153}, 12), 0);
        assertEquals(166, HudTitle.bottom(165, new float[] {135, 154}, 12), 0);
        assertEquals(165, HudTitle.bottom(165, new float[] {Float.NaN, Float.NaN}, 12), 0);
    }

    /**
     * Only captions that would reach the title move it: a caption whose foot is above the
     * bottom of its column, as one at the top of the screen, moves it not; captions stood
     * on those at the bottom count in turn, and the title stands above the highest.
     */
    @Test public void theTitleStandsAboveTheCaptionsThatWouldReachIt() {
        assertEquals("one at the top", 165, HudTitle.bottom(165, new float[] {391, 458}, 12),
                0);
        assertEquals(187, HudTitle.bottom(165, new float[] {391, 458, 135, 175}, 12), 0);
        // On the first, another 40 dp high: the title rises above both.
        assertEquals(227, HudTitle.bottom(165, new float[] {175, 215, 135, 175}, 12), 0);
        // One whose foot is just under where the title stood once it rose counts too.
        assertEquals(240, HudTitle.bottom(165, new float[] {135, 175, 186, 228}, 12), 0);
        // One higher than that, clear of the risen title, does not.
        assertEquals(187, HudTitle.bottom(165, new float[] {135, 175, 187, 228}, 12), 0);
    }

    /**
     * On a television, 1 dp being 2 px, with the HUD up: a caption of two lines that its
     * stream puts at the top of the screen stands under the band of the top, 794 px above
     * the bottom, and leaves the title where it is; before, it was counted as if it were at
     * the bottom and the title rose 49 dp. One at the foot of the band still raises it.
     */
    @Test public void aCaptionAtTheTopLeavesTheTitleWhereItIs() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 1080);
        Caption top = new Caption("Une replique\nen haut", 0, true, Caption.Anchor.START, 0,
                Caption.Anchor.START, Caption.Anchor.START);
        List<CaptionLayout.Block> laid = frame.lay(Arrays.asList(top), 270, 152, 67, 14,
                text -> 30 * text.length());
        assertEquals(152, laid.get(0).top, 0.01f);
        assertEquals(0, HudTitle.shift(330, CaptionLayout.heights(laid, 1080), 24), 0);
        laid = frame.lay(Arrays.asList(top, Caption.atTheFoot("Au pied\nde la bande")), 270,
                152, 67, 14, text -> 30 * text.length());
        assertEquals(-(270 + 134 + 24 - 330), HudTitle.shift(330,
                CaptionLayout.heights(laid, 1080), 24), 0.01f);
    }

    /**
     * The title stands above the captions as they stand under the full HUD, which the
     * screen tells it whether that HUD is up or not: a caption of two lines at the foot
     * stands 54 px above the bottom with the HUD hidden and 270 px with it up, and the title
     * is 98 px higher from the moment the HUD rises. Told where it was drawn, the HUD
     * hidden, the caption reached nothing, and the title rose once the HUD was up. One at
     * the top still leaves it where it is.
     */
    @Test public void theTitleIsInItsPlaceBeforeTheHudRises() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 1080);
        CueLines.Measure measure = text -> 30 * text.length();
        List<Caption> foot = Arrays.asList(Caption.atTheFoot("Une replique\nau pied"));
        float[] told = frame.heightsUnder(foot, 270, 152, 67, 14, measure);
        assertArrayEquals("as drawn under the full HUD", CaptionLayout.heights(
                frame.lay(foot, 270, 152, 67, 14, measure), 1080), told, 0.01f);
        assertEquals(270, told[0], 0.01f);
        assertEquals(-(270 + 134 + 24 - 330), HudTitle.shift(330, told, 24), 0.01f);
        float[] drawnHidden = CaptionLayout.heights(frame.lay(foot, 0, 0, 67, 14, measure),
                1080);
        assertEquals(54, drawnHidden[0], 0.01f);
        assertEquals("drawn with the HUD hidden it reaches nothing", 0,
                HudTitle.shift(330, drawnHidden, 24), 0);
        Caption top = new Caption("Une replique\nen haut", 0, true, Caption.Anchor.START, 0,
                Caption.Anchor.START, Caption.Anchor.START);
        assertEquals(0, HudTitle.shift(330, frame.heightsUnder(Arrays.asList(top), 270, 152,
                67, 14, measure), 24), 0);
    }

    /**
     * Above captions as high as the screen, the column of the title would leave it at the
     * top: it rises no higher than its ceiling, where its top meets the band at the top of
     * the screen, and is told how far it would have gone.
     */
    @Test public void theTitleRisesNoHigherThanItsCeiling() {
        float[] high = {0, 900};
        assertEquals(912, HudTitle.bottom(300, high, 12), 0);
        assertEquals(700, HudTitle.bottom(300, high, 12, 700), 0);
        assertEquals(-400, HudTitle.shift(300, high, 12, 700), 0);
        assertEquals("under its ceiling it stands where it would", 187,
                HudTitle.bottom(165, new float[] {135, 175}, 12, 700), 0);
        assertEquals("a ceiling lower than its place never lowers it", 300,
                HudTitle.bottom(300, high, 12, 200), 0);
    }

    /**
     * A view counts its moves downwards: the title that rises above captions moves by less
     * than 0, by as much as it rises, and stays where it is without them.
     */
    @Test public void theTitleRisesAboveTheCaptions() {
        assertEquals(-22, HudTitle.shift(165, new float[] {135, 175}, 12), 0);
        assertEquals(0, HudTitle.shift(165, new float[0], 12), 0);
        assertEquals(0, HudTitle.shift(165, new float[] {135, 153}, 12), 0);
    }

    /**
     * the reference layout: a size holds the title on two lines at the most and
     * 88 dp high at the most; a title of two lines of 58 sp is higher than that.
     */
    @Test public void aSizeHoldsTheTitleOnItsLinesAndWithinItsHeight() {
        assertTrue(HudTitle.holds(1, 58, 2, 88));
        assertTrue(HudTitle.holds(2, 88, 2, 88));
        assertFalse("three lines", HudTitle.holds(3, 84, 2, 88));
        assertFalse("too high", HudTitle.holds(2, 116, 2, 88));
    }
}
