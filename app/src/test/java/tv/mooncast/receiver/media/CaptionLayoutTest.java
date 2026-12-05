package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/**
 * Where captions stand over a picture of 1920 by 1080 at the left top of the screen,
 * unless said otherwise, with lines 60 high, every character 30 wide and 15 of ground on
 * either side of the words. A picture that begins further right is in the middle of the
 * screen: as much of the screen is beside it on its right as on its left.
 */
public class CaptionLayoutTest {
    private static final CueLines.Measure THIRTY_EACH = text -> 30 * text.length();
    private static final float LINE = 60;
    private static final float PAD = 15;
    private static final float NEAR = 0.01f;

    private static List<CaptionLayout.Block> over(float left, float top, float right,
            float bottom, float lowest, Caption... said) {
        return CaptionLayout.of(Arrays.asList(said), left, top, right, bottom, left, lowest,
                0, LINE, PAD, THIRTY_EACH);
    }

    private static List<CaptionLayout.Block> laid(Caption... said) {
        return over(0, 0, 1920, 1080, 1080, said);
    }

    private static Caption placed(String text, float line, boolean counted,
            Caption.Anchor lineAnchor, float position, Caption.Anchor positionAnchor) {
        return new Caption(text, line, counted, lineAnchor, position, positionAnchor,
                Caption.Anchor.MIDDLE);
    }

    @Test public void aCaptionWithoutAPlaceStandsInTheMiddleAtTheFoot() {
        List<CaptionLayout.Block> blocks = laid(Caption.atTheFoot("0123456789"));
        assertEquals(1, blocks.size());
        CaptionLayout.Block block = blocks.get(0);
        // Its foot on the edge left free, a twentieth of the height above the bottom.
        assertEquals(1080 * 0.95f, block.bottom, NEAR);
        assertEquals(block.bottom - LINE, block.top, NEAR);
        // Ten characters and the ground on either side, about the middle.
        assertEquals(960 - 165, block.left, NEAR);
        assertEquals(960 + 165, block.right, NEAR);
        assertEquals(1, block.lines.size());
        assertEquals("0123456789", block.lines.get(0).text);
        assertEquals(960 - 150, block.lines.get(0).left, NEAR);
        assertEquals(300, block.lines.get(0).width, NEAR);
        assertEquals(block.top, block.lines.get(0).top, NEAR);
    }

    @Test public void theLinesOfACaptionStandOneUnderTheOtherEachInTheMiddle() {
        CaptionLayout.Block block = laid(Caption.atTheFoot("0123456789\n0123")).get(0);
        assertEquals(2, block.lines.size());
        assertEquals(1080 * 0.95f - 2 * LINE, block.top, NEAR);
        assertEquals(block.top, block.lines.get(0).top, NEAR);
        assertEquals(block.top + LINE, block.lines.get(1).top, NEAR);
        // The ground is as wide as the widest line; the short one is centred in it.
        assertEquals(330, block.right - block.left, NEAR);
        assertEquals(960 - 60, block.lines.get(1).left, NEAR);
    }

    @Test public void linesAreSetAgainstTheSideTheCaptionAsksFor() {
        Caption toTheLeft = new Caption("0123456789\n0123", Float.NaN, false,
                Caption.Anchor.START, Float.NaN, Caption.Anchor.MIDDLE, Caption.Anchor.START);
        CaptionLayout.Block block = laid(toTheLeft).get(0);
        assertEquals(block.left + PAD, block.lines.get(1).left, NEAR);
        Caption toTheRight = new Caption("0123456789\n0123", Float.NaN, false,
                Caption.Anchor.START, Float.NaN, Caption.Anchor.MIDDLE, Caption.Anchor.END);
        block = laid(toTheRight).get(0);
        assertEquals(block.right - PAD - 120, block.lines.get(1).left, NEAR);
    }

    /** The first does not move when the second comes: the second stands on it. */
    @Test public void aSecondCaptionWithoutAPlaceStandsOnTheFirst() {
        List<CaptionLayout.Block> alone = laid(Caption.atTheFoot("first"));
        List<CaptionLayout.Block> both = laid(Caption.atTheFoot("first"),
                Caption.atTheFoot("second\nline"));
        assertEquals(alone.get(0).top, both.get(0).top, NEAR);
        assertEquals(alone.get(0).bottom, both.get(0).bottom, NEAR);
        assertEquals(both.get(0).top, both.get(1).bottom, NEAR);
        assertEquals(both.get(0).top - 2 * LINE, both.get(1).top, NEAR);
    }

    /**
     * As media3 hands over the subtitles of a stream that name no place, measured on the
     * bench: the first on the last line, the second on the last but one, each by its
     * top. The first, in two lines, takes both; the second stands on it.
     */
    @Test public void subtitlesOnTheLastLinesDoNotCoverEachOther() {
        Caption last = placed("first\nin two", -1, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE);
        Caption lastButOne = placed("second", -2, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE);
        List<CaptionLayout.Block> both = laid(last, lastButOne);
        assertEquals(1080 * 0.95f, both.get(0).bottom, NEAR);
        assertEquals(both.get(0).top, both.get(1).bottom, NEAR);
        // Alone on the last line, a caption of one line stands at the foot.
        assertEquals(1080 * 0.95f, laid(placed("one", -1, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE)).get(0).bottom, NEAR);
    }

    /**
     * Two captions named at the same place in the middle of the picture, with room above
     * them and under them: the second stands on the first, and goes under it only when
     * there is no room above.
     */
    @Test public void aSecondCaptionWithRoomAboveAndUnderStandsOnTheFirst() {
        Caption first = placed("first", 0.5f, false, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE);
        Caption second = placed("second", 0.5f, false, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE);
        List<CaptionLayout.Block> both = laid(first, second);
        assertEquals(540, both.get(0).top, NEAR);
        assertEquals("the second on the first", both.get(0).top, both.get(1).bottom, NEAR);
        assertEquals(540 - LINE, both.get(1).top, NEAR);
    }

    /** Captions side by side cover nothing, and stay where they are. */
    @Test public void captionsThatDoNotTouchKeepTheirPlaces() {
        List<CaptionLayout.Block> both = laid(
                placed("left", 0.5f, false, Caption.Anchor.START, 0.1f, Caption.Anchor.START),
                placed("right", 0.5f, false, Caption.Anchor.START, 0.9f, Caption.Anchor.END));
        assertEquals(540, both.get(0).top, NEAR);
        assertEquals(540, both.get(1).top, NEAR);
    }

    /** More captions than the picture holds: the last is drawn where it stands. */
    @Test public void aCaptionWithNoRoomLeftAboveIsDrawnWhereItStands() {
        List<CaptionLayout.Block> blocks = over(0, 0, 1920, 200, 200,
                Caption.atTheFoot("a\nb"), Caption.atTheFoot("c\nd"));
        assertEquals(blocks.get(0).top, blocks.get(1).top, NEAR);
    }

    @Test public void aCaptionTooWideIsBrokenWithinThePicture() {
        // 90 % of 1920 less the ground: 1698, which holds 56 characters.
        String sixty = "aaaaaaaaa bbbbbbbbb ccccccccc ddddddddd eeeeeeeee fffffffff";
        CaptionLayout.Block block = laid(Caption.atTheFoot(sixty)).get(0);
        assertEquals(2, block.lines.size());
        assertEquals("aaaaaaaaa bbbbbbbbb ccccccccc", block.lines.get(0).text);
        assertTrue(block.left >= 96 - NEAR && block.right <= 1824 + NEAR);
    }

    @Test public void aCaptionStandsAtTheShareOfThePictureItNames() {
        // Its top at a tenth of the height, its left end at a fifth of the width.
        CaptionLayout.Block block = laid(placed("0123", 0.1f, false, Caption.Anchor.START,
                0.2f, Caption.Anchor.START)).get(0);
        assertEquals(108, block.top, NEAR);
        assertEquals(384, block.left, NEAR);
        // Its foot at nine tenths, its right end at four fifths.
        block = laid(placed("0123", 0.9f, false, Caption.Anchor.END, 0.8f,
                Caption.Anchor.END)).get(0);
        assertEquals(972, block.bottom, NEAR);
        assertEquals(1536, block.right, NEAR);
        // Its middle in the middle.
        block = laid(placed("0123", 0.5f, false, Caption.Anchor.MIDDLE, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(540, (block.top + block.bottom) / 2, NEAR);
        assertEquals(960, (block.left + block.right) / 2, NEAR);
    }

    /** As closed captions give their place: so many lines from the top or the bottom. */
    @Test public void aCaptionStandsAtTheCountOfLinesItNames() {
        CaptionLayout.Block block = laid(placed("0123", 3, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(3 * LINE, block.top, NEAR);
        // The last line but one, by its foot: one line is left free under it.
        block = laid(placed("0123\n4567", -2, true, Caption.Anchor.END, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(1080 - LINE, block.bottom, NEAR);
        assertEquals(1080 - 3 * LINE, block.top, NEAR);
        // The fourth line from the bottom, by its top: three lines are free under one.
        block = laid(placed("0123", -4, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(1080 - 4 * LINE, block.top, NEAR);
        // The line in the middle of which the middle of the caption stands.
        block = laid(placed("0123\n4567", 5, true, Caption.Anchor.MIDDLE, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(5.5f * LINE, (block.top + block.bottom) / 2, NEAR);
    }

    /** A television may cut the edges of its picture. */
    @Test public void noCaptionComesCloserThanTheEdgeLeftFree() {
        CaptionLayout.Block block = laid(placed("0123", 0, false, Caption.Anchor.START, 0,
                Caption.Anchor.START)).get(0);
        assertEquals(54, block.top, NEAR);
        assertEquals(96, block.left, NEAR);
        block = laid(placed("0123", 1, false, Caption.Anchor.START, 1,
                Caption.Anchor.START)).get(0);
        assertEquals(1080 - 54, block.bottom, NEAR);
        assertEquals(1920 - 96, block.right, NEAR);
        // The last line counted from the bottom, given by its top as subtitles do.
        block = laid(placed("0123", -1, true, Caption.Anchor.START, 0.5f,
                Caption.Anchor.MIDDLE)).get(0);
        assertEquals(1080 - 54, block.bottom, NEAR);
    }

    @Test public void aCaptionStaysAboveTheBarOfTheVideo() {
        // The bar is up from 900 down.
        List<CaptionLayout.Block> blocks = over(0, 0, 1920, 1080, 900,
                Caption.atTheFoot("first"), Caption.atTheFoot("second"),
                placed("0123", 0.95f, false, Caption.Anchor.END, 0.5f, Caption.Anchor.MIDDLE));
        assertEquals(900, blocks.get(0).bottom, NEAR);
        assertEquals(900 - LINE, blocks.get(1).bottom, NEAR);
        // Moved above the bar, it would cover the two others: it stands on them.
        assertEquals(900 - 2 * LINE, blocks.get(2).bottom, NEAR);
        // A limit under the place of the captions moves nothing.
        assertEquals(1080 * 0.95f, over(0, 0, 1920, 1080, 1060,
                Caption.atTheFoot("first")).get(0).bottom, NEAR);
    }

    /** A picture with black bars beside it or above and under it: within the picture. */
    @Test public void captionsStandWithinThePictureNotTheScreen() {
        // 4:3 in the middle of a 1920 by 1080 screen.
        CaptionLayout.Block block = over(240, 0, 1680, 1080, 1080,
                placed("0123", 0.5f, false, Caption.Anchor.START, 0, Caption.Anchor.START))
                .get(0);
        assertEquals(240 + 72, block.left, NEAR);
        // A band of 1920 by 800, 140 down the screen.
        block = over(0, 140, 1920, 940, 1080, Caption.atTheFoot("0123")).get(0);
        assertEquals(940 - 40, block.bottom, NEAR);
        assertEquals(960, (block.left + block.right) / 2, NEAR);
    }

    /** A picture held upright on a television, 608 by 1080 in the middle of 1920. */
    private static List<CaptionLayout.Block> upright(Caption... said) {
        return over(656, 0, 1264, 1080, 1080, said);
    }

    /**
     * The lines of whoever wrote the caption are the ones read: the picture holds
     * seventeen characters, the screen holds these, of 48 and of 40.
     */
    @Test public void aLineTooWideForANarrowPictureRunsOverTheBandsBesideIt() {
        String first = "Elle a dit qu'elle viendrait demain vers midi et";
        String second = "qu'il faudrait l'attendre devant la gare";
        assertEquals(48, first.length());
        CaptionLayout.Block block = upright(Caption.atTheFoot(first + "\n" + second)).get(0);
        assertEquals(2, block.lines.size());
        assertEquals(first, block.lines.get(0).text);
        assertEquals(second, block.lines.get(1).text);
        // About the middle of the picture, which is that of the screen.
        assertEquals(960 - 24 * 30 - PAD, block.left, NEAR);
        assertEquals(960 + 24 * 30 + PAD, block.right, NEAR);
        assertEquals(960 - 20 * 30, block.lines.get(1).left, NEAR);
        assertEquals(1080 * 0.95f, block.bottom, NEAR);
    }

    /** No further than the edge left free of the screen, where it is broken. */
    @Test public void aLineTooWideForTheScreenIsBrokenWithinItsFreeEdges() {
        // 90 % of 1920 less the ground: 1698, which holds 56 characters.
        String sixty = "aaaaaaaaa bbbbbbbbb ccccccccc ddddddddd eeeeeeeee fffffffff";
        CaptionLayout.Block block = upright(Caption.atTheFoot(sixty)).get(0);
        assertEquals(2, block.lines.size());
        assertEquals("aaaaaaaaa bbbbbbbbb ccccccccc", block.lines.get(0).text);
        assertTrue(block.left >= 96 - NEAR && block.right <= 1824 + NEAR);
        // A word wider than the screen is cut at that edge, not at the picture's.
        String word = "abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefgh";
        block = upright(Caption.atTheFoot(word)).get(0);
        assertEquals(word.substring(0, 56), block.lines.get(0).text);
        assertEquals(960 - 28 * 30 - PAD, block.left, NEAR);
        assertEquals(960 + 28 * 30 + PAD, block.right, NEAR);
    }

    /** The bands are for what the picture cannot hold only. */
    @Test public void aCaptionANarrowPictureHoldsStaysWithinItsFreeEdges() {
        // The free edges of the picture: 686.4 and 1233.6.
        CaptionLayout.Block block = upright(placed("0123", 0.5f, false, Caption.Anchor.START,
                0, Caption.Anchor.START)).get(0);
        assertEquals(686.4f, block.left, NEAR);
        block = upright(placed("0123", 0.5f, false, Caption.Anchor.START, 1,
                Caption.Anchor.END)).get(0);
        assertEquals(1233.6f, block.right, NEAR);
    }

    /**
     * One that names its place and is wider than the picture: it covers the picture from
     * one free edge to the other, and runs over the band on the side it has to. One
     * character more than the picture holds moves it by less than that character, not
     * by a band.
     */
    @Test public void aPlacedCaptionWiderThanANarrowPictureCoversItAndRunsOverOneBand() {
        // Its left end at three tenths of the width, as closed captions name a column.
        CaptionLayout.Block block = upright(placed("012345678901234567890123456789", 0.5f,
                false, Caption.Anchor.START, 0.3f, Caption.Anchor.START)).get(0);
        assertEquals(686.4f, block.left, NEAR);
        assertEquals(686.4f + 930, block.right, NEAR);
        // Its right end at seven tenths: over the left band.
        block = upright(placed("012345678901234567890123456789", 0.5f, false,
                Caption.Anchor.START, 0.7f, Caption.Anchor.END)).get(0);
        assertEquals(1233.6f, block.right, NEAR);
        assertEquals(1233.6f - 930, block.left, NEAR);
        // Never past the edge left free of the screen: 48 characters end on it.
        block = upright(placed("012345678901234567890123456789012345678901234567", 0.5f,
                false, Caption.Anchor.START, 0.3f, Caption.Anchor.START)).get(0);
        assertEquals(1824, block.right, NEAR);
        assertEquals(1824 - 1470, block.left, NEAR);
        // Seventeen characters are held, 540 wide in 547.2; eighteen are not.
        block = upright(placed("01234567890123456", 0.5f, false, Caption.Anchor.START, 1,
                Caption.Anchor.END)).get(0);
        assertEquals(1233.6f - 540, block.left, NEAR);
        block = upright(placed("012345678901234567", 0.5f, false, Caption.Anchor.START, 1,
                Caption.Anchor.END)).get(0);
        assertEquals(686.4f, block.left, NEAR);
        assertEquals(686.4f + 570, block.right, NEAR);
    }

    /** A screen beside the picture changes nothing of how high a caption stands. */
    @Test public void theBandsBesideAPictureMoveNoCaptionUpOrDown() {
        List<CaptionLayout.Block> blocks = upright(Caption.atTheFoot("first"),
                Caption.atTheFoot("second"), placed("0123", 3, true, Caption.Anchor.START,
                        0.5f, Caption.Anchor.MIDDLE));
        assertEquals(1080 * 0.95f, blocks.get(0).bottom, NEAR);
        assertEquals(blocks.get(0).top, blocks.get(1).bottom, NEAR);
        assertEquals(3 * LINE, blocks.get(2).top, NEAR);
    }

    @Test public void aCaptionWithoutWordsIsNotDrawn() {
        assertEquals(0, laid(Caption.atTheFoot(" \n ")).size());
        assertEquals(1, laid(Caption.atTheFoot(""), Caption.atTheFoot("words")).size());
    }

    /**
     * More lines than the picture holds: the last ones are the ones kept in it, as low
     * as the edge left free allows, so that as few of the first as can be are lost.
     */
    @Test public void aCaptionTallerThanThePictureKeepsItsFootClear() {
        CaptionLayout.Block block = over(0, 0, 1920, 200, 200,
                Caption.atTheFoot("a\nb\nc\nd\ne")).get(0);
        assertEquals(200 * 0.95f, block.bottom, NEAR);
        assertTrue(block.top < 0);
    }

    @Test public void theTextIsAFifteenthOfTheSafeHeightTimesTheScaleOfTheSetting() {
        assertEquals(57.6f, CaptionLayout.textSize(1080, 1920, 1080, 1), NEAR);
        assertEquals(115.2f, CaptionLayout.textSize(1080, 1920, 1080, 2), NEAR);
        assertEquals(28.8f, CaptionLayout.textSize(1080, 1920, 1080, 0.5f), NEAR);
        // A band of 1920 by 800: by the height of the picture.
        assertEquals(800 * 0.8f / 15, CaptionLayout.textSize(800, 1920, 1080, 1), NEAR);
        // A screen less wide than a television's changes nothing: 4:3, and 16:10.
        assertEquals(768 * 0.8f / 15, CaptionLayout.textSize(768, 1024, 768, 1), NEAR);
        assertEquals(57.6f, CaptionLayout.textSize(1080, 1920, 1200, 1), NEAR);
    }

    /** A picture that is a thin band across the screen is still read from afar. */
    @Test public void theTextIsNeverLessThanAShareOfTheScreen() {
        assertEquals(1080 * 0.035f, CaptionLayout.textSize(300, 1920, 1080, 1), NEAR);
        assertEquals(1080 * 0.035f * 1.5f, CaptionLayout.textSize(300, 1920, 1080, 1.5f), NEAR);
    }

    /**
     * A screen held upright, 1080 by 1920: its height is its long side and says nothing
     * of the room a line has. A picture of 1080 by 608 across it has text of that share
     * of the width, which is a little more than a fifteenth of its safe height, and not
     * the double that the same share of 1920 would be.
     */
    @Test public void theTextOfAScreenHeldUprightIsSizedByItsWidth() {
        assertEquals(1080 * 0.035f, CaptionLayout.textSize(608, 1080, 1920, 1), NEAR);
        // However tall the screen is.
        assertEquals(1080 * 0.035f, CaptionLayout.textSize(608, 1080, 2400, 1), NEAR);
        assertEquals(1080 * 0.035f * 2, CaptionLayout.textSize(608, 1080, 1920, 2), NEAR);
    }

    /**
     * A picture that fills a screen held upright: sized by its height the text would
     * leave a line eighteen characters. It is sized as for a picture of 1080 by 810, the
     * narrowest it is made for, and a line holds more than forty.
     */
    @Test public void theTextOfAPictureAsTallAsAScreenHeldUprightFitsItsWidth() {
        float size = CaptionLayout.textSize(1920, 1080, 1920, 1);
        assertEquals(810 * 0.8f / 15, size, NEAR);
        // Letters half as wide as they are tall, as those of a screen are about.
        assertTrue(1080 * (1 - 2 * CaptionLayout.EDGE) / (size / 2) >= 42);
    }

    /** What the screen draws from: it gives its size and that of the picture, no more. */
    @Test public void aPictureIsInTheMiddleOfItsScreenAndCoversItWhileItsSizeIsNotKnown() {
        CaptionLayout.Frame upright = CaptionLayout.frame(1920, 1080, 608, 1080);
        assertEquals(656, upright.left, NEAR);
        assertEquals(0, upright.top, NEAR);
        assertEquals(1264, upright.right, NEAR);
        assertEquals(1080, upright.bottom, NEAR);
        CaptionLayout.Frame band = CaptionLayout.frame(1920, 1080, 1920, 800);
        assertEquals(0, band.left, NEAR);
        assertEquals(140, band.top, NEAR);
        assertEquals(1920, band.right, NEAR);
        assertEquals(940, band.bottom, NEAR);
        for (CaptionLayout.Frame whole : new CaptionLayout.Frame[] {
                CaptionLayout.frame(1920, 1080, 0, 0), CaptionLayout.frame(1920, 1080, 0, 1080),
                CaptionLayout.frame(1920, 1080, 4096, 2304)}) {
            assertEquals(0, whole.left, NEAR);
            assertEquals(0, whole.top, NEAR);
            assertEquals(1920, whole.right, NEAR);
            assertEquals(1080, whole.bottom, NEAR);
        }
    }

    /**
     * The text over a picture is sized by that picture on that screen, the width of the
     * screen taken for its width: with the two the other way round the text of a
     * television was 43.2 high for 57.6.
     */
    @Test public void theTextOverAPictureIsSizedByThePictureOnItsScreen() {
        assertEquals(57.6f, CaptionLayout.frame(1920, 1080, 1920, 1080).textSize(1), NEAR);
        assertEquals(57.6f, CaptionLayout.frame(1920, 1080, 0, 0).textSize(1), NEAR);
        assertEquals(115.2f, CaptionLayout.frame(1920, 1080, 1920, 1080).textSize(2), NEAR);
        assertEquals(800 * 0.8f / 15, CaptionLayout.frame(1920, 1080, 1920, 800).textSize(1),
                NEAR);
        assertEquals(810 * 0.8f / 15, CaptionLayout.frame(1080, 1920, 1080, 1920).textSize(1),
                NEAR);
        assertEquals(1080 * 0.035f, CaptionLayout.frame(1080, 1920, 1080, 608).textSize(1),
                NEAR);
    }

    /**
     * A line of 47 characters over a picture held upright on a television, as the lines
     * of a film are: the picture is 608 wide and the line 1410. With no screen counted
     * beside the picture it was cut into three.
     */
    @Test public void aLineOverANarrowPictureIsGivenTheScreenBesideIt() {
        String line = "01234567890123456789012345678901234567890123456";
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 608, 1080);
        CaptionLayout.Block block = frame.lay(Arrays.asList(Caption.atTheFoot(line)), 0, 0,
                LINE, PAD, THIRTY_EACH).get(0);
        assertEquals(1, block.lines.size());
        assertEquals(960 - 705 - PAD, block.left, NEAR);
        assertEquals(960 + 705 + PAD, block.right, NEAR);
        // The bar of the video, when it is up, is what nothing is drawn under.
        block = frame.lay(Arrays.asList(Caption.atTheFoot(line)), 280, 0, LINE, PAD,
                THIRTY_EACH).get(0);
        assertEquals(800, block.bottom, NEAR);
    }

    /**
     * What is laid over the video takes so much of the bottom of the screen, counted from
     * the bottom of the screen and not of the picture: the band of the HUD 135 dp high on
     * a television, over a picture with black bands above and under it.
     */
    @Test public void captionsStayAboveWhatTakesTheBottomOfTheScreen() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 800);
        List<Caption> said = Arrays.asList(Caption.atTheFoot("0123456789"));
        // Nothing taken: the foot of the picture, less its free edge.
        assertEquals(940 - 40, frame.lay(said, 0, 0, LINE, PAD, THIRTY_EACH).get(0).bottom,
                NEAR);
        assertEquals(1080 - 270, frame.lay(said, 270, 0, LINE, PAD, THIRTY_EACH).get(0).bottom,
                NEAR);
        // Less than the band under the picture takes nothing of it.
        assertEquals(900, frame.lay(said, 100, 0, LINE, PAD, THIRTY_EACH).get(0).bottom, NEAR);
    }

    /**
     * The title of the HUD stands above the captions that would reach it: each is told by
     * how high its foot and its head stand above the bottom of the screen, in the order laid.
     */
    @Test public void eachCaptionIsToldByHowHighItStandsAboveTheBottom() {
        assertEquals(0, CaptionLayout.heights(Arrays.asList(), 1080).length);
        List<CaptionLayout.Block> blocks = laid(
                placed("0123", 0.1f, false, Caption.Anchor.START, 0.5f, Caption.Anchor.MIDDLE),
                Caption.atTheFoot("0123456789\n0123"),
                placed("01\n23\n45", 0.2f, false, Caption.Anchor.START, 0.5f,
                        Caption.Anchor.MIDDLE));
        float[] heights = CaptionLayout.heights(blocks, 1080);
        float[] expected = {1080 - 108 - LINE, 1080 - 108, 54, 54 + 2 * LINE,
                1080 - 216 - 3 * LINE, 1080 - 216};
        assertEquals(expected.length, heights.length);
        for (int i = 0; i < expected.length; i++) assertEquals(expected[i], heights[i], NEAR);
    }

    /**
     * While the HUD is up its band of the top takes 76 dp of a television, 152 px, where its
     * arrow is: a caption its stream puts at the top on the left stands under it, moved
     * whole the least that keeps it clear, and one already under it does not move.
     */
    @Test public void captionsStayUnderWhatTakesTheTopOfTheScreen() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 1080);
        List<Caption> top = Arrays.asList(placed("En haut\na gauche", 0, false,
                Caption.Anchor.START, 0, Caption.Anchor.START));
        CaptionLayout.Block free = frame.lay(top, 0, 0, LINE, PAD, THIRTY_EACH).get(0);
        assertEquals(1080 * 0.05f, free.top, NEAR);
        CaptionLayout.Block under = frame.lay(top, 270, 152, LINE, PAD, THIRTY_EACH).get(0);
        assertEquals(152, under.top, NEAR);
        assertEquals(152 + 2 * LINE, under.bottom, NEAR);
        assertEquals(free.left, under.left, NEAR);
        assertEquals(under.top, under.lines.get(0).top, NEAR);
        List<Caption> lower = Arrays.asList(placed("0123", 0.5f, false, Caption.Anchor.START,
                0, Caption.Anchor.START));
        assertEquals(540, frame.lay(lower, 270, 152, LINE, PAD, THIRTY_EACH).get(0).top, NEAR);
    }

    /**
     * Two captions on the second and third lines from the top, as closed captions name
     * their rows: under the band of the top of the HUD both are moved down to it, and the
     * second, with no room above the first, stands under it. Before, it was drawn over it,
     * and one of the two was read for as long as the HUD was up.
     */
    @Test public void twoCaptionsKeptUnderTheBandOfTheTopStandOneUnderTheOther() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 1080);
        List<Caption> rows = Arrays.asList(
                placed("Premiere en haut", 1, true, Caption.Anchor.START, 0,
                        Caption.Anchor.START),
                placed("Seconde dessous", 2, true, Caption.Anchor.START, 0,
                        Caption.Anchor.START));
        List<CaptionLayout.Block> free = frame.lay(rows, 0, 0, LINE, PAD, THIRTY_EACH);
        assertEquals(LINE, free.get(0).top, NEAR);
        assertEquals(2 * LINE, free.get(1).top, NEAR);
        List<CaptionLayout.Block> under = frame.lay(rows, 270, 152, LINE, PAD, THIRTY_EACH);
        assertEquals(152, under.get(0).top, NEAR);
        assertEquals("the second under the first", under.get(0).bottom, under.get(1).top, NEAR);
        assertEquals(152 + 2 * LINE, under.get(1).bottom, NEAR);
        assertEquals(under.get(1).top, under.get(1).lines.get(0).top, NEAR);
    }

    /** Under the first there is no room either: the second is drawn where it stands. */
    @Test public void aCaptionWithNoRoomAboveNorUnderIsDrawnWhereItStands() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 300, 1920, 300);
        List<CaptionLayout.Block> blocks = frame.lay(Arrays.asList(
                placed("a\nb", 0, true, Caption.Anchor.START, 0, Caption.Anchor.START),
                placed("c", 1, true, Caption.Anchor.START, 0, Caption.Anchor.START)),
                100, 80, LINE, PAD, THIRTY_EACH);
        assertEquals(80, blocks.get(0).top, NEAR);
        assertEquals(80, blocks.get(1).top, NEAR);
    }

    /** Of two limits that leave no room between them, the foot of the caption is kept clear. */
    @Test public void theFootIsKeptClearBeforeTheHead() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 200, 1920, 200);
        CaptionLayout.Block block = frame.lay(Arrays.asList(Caption.atTheFoot("0123\n4567")),
                100, 50, LINE, PAD, THIRTY_EACH).get(0);
        assertEquals(100, block.bottom, NEAR);
    }

    /**
     * A panel of the HUD takes the right of the screen, from x = 1288 (280 dp and 36 dp of a
     * television, 2 px a dp, plus 24 dp): a caption in the middle at the foot stands left
     * of it, and one too long for that room is broken, its foot still where it was.
     */
    @Test public void aCaptionStaysLeftOfAPanelOfTheHud() {
        CaptionLayout.Frame frame = CaptionLayout.frame(1920, 1080, 1920, 1080);
        List<Caption> said = Arrays.asList(Caption.atTheFoot("0123456789012345678901234"));
        CaptionLayout.Block free = frame.lay(said, 0, 0, LINE, PAD, THIRTY_EACH).get(0);
        assertTrue("without a panel it crosses x = 1288", free.right > 1288);
        CaptionLayout.Block kept = frame.lay(said, 0, 0, 1920 - 1288, LINE, PAD, THIRTY_EACH)
                .get(0);
        assertTrue(kept.right <= 1288 + NEAR);
        assertEquals(free.bottom, kept.bottom, NEAR);
        assertEquals(1, kept.lines.size());
        List<Caption> longer = Arrays.asList(Caption.atTheFoot(
                "0123456789 0123456789 0123456789 0123456789 0123456789"));
        CaptionLayout.Block broken = frame.lay(longer, 0, 0, 1920 - 1288, LINE, PAD,
                THIRTY_EACH).get(0);
        assertTrue(broken.lines.size() > 1);
        assertTrue(broken.right <= 1288 + NEAR);
        assertTrue(broken.left >= 1920 * CaptionLayout.EDGE - NEAR);
        float[] heights = frame.heightsUnder(longer, 0, 0, 1920 - 1288, LINE, PAD,
                THIRTY_EACH);
        assertEquals(1080 - broken.top, heights[1], NEAR);
    }
}
