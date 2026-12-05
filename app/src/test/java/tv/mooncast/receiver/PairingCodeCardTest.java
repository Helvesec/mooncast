package tv.mooncast.receiver;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The sums of the card of a code that do not depend on its resources. */
public class PairingCodeCardTest {
    /**
     * Instrument Sans is 1.22 em high: in a line of 1 em, as the figures are, CSS sets it
     * 0.11 em higher than the line box at its top, and at its bottom; in a line of 1.55 em,
     * as the sentence is, 0.165 em inside it.
     */
    @Test public void theHalfLeadingIsWhatTheLineHasMoreThanTheFontOnEachSide() {
        assertEquals(-7.48f, PairingCodeCard.halfLeading(68, -0.97f * 68, 0.25f * 68), 1e-4);
        assertEquals(0.165f * 20, PairingCodeCard.halfLeading(1.55f * 20, -0.97f * 20,
                0.25f * 20), 1e-4);
    }

    @Test public void twoMarginsThatTouchKeepTheLarger() {
        assertEquals(18.2f, PairingCodeCard.collapsed(18.2f, 11f), 0);
        assertEquals(11f, PairingCodeCard.collapsed(4f, 11f), 0);
    }

    /**
     * The figures keep their room over them and their half leading on both sides; the
     * sentence keeps the larger of the two margins between them, and its half leading.
     */
    @Test public void eachLineHasItsMarginsAndItsHalfLeadingOnBothSides() {
        PairingCodeCard.Margins placed = PairingCodeCard.margins(
                new PairingCodeCard.Line(68, 1, -0.97f * 68, 0.25f * 68),
                new PairingCodeCard.Line(20, 1.55f, -0.97f * 20, 0.25f * 20), 23, 19, 11.5f);
        assertEquals(23 - 7.48f, placed.figuresAbove, 1e-4);
        assertEquals(-7.48f, placed.figuresBelow, 1e-4);
        assertEquals(19 + 3.3f, placed.sentenceAbove, 1e-4);
        assertEquals(3.3f, placed.sentenceBelow, 1e-4);
        assertEquals("the larger margin is the sentence's", 25 + 3.3f, PairingCodeCard.margins(
                new PairingCodeCard.Line(68, 1, -0.97f * 68, 0.25f * 68),
                new PairingCodeCard.Line(20, 1.55f, -0.97f * 20, 0.25f * 20), 23, 19, 25)
                .sentenceAbove, 1e-4);
    }

    @Test public void eachFigureHasItsSpanAndNothingOfACodeIsLost() {
        assertArrayEquals(new String[] {"5", "1", "7", "2"}, PairingCodeCard.figures("5172", 4));
        assertArrayEquals(new String[] {"0", "0", "4", "21"},
                PairingCodeCard.figures("00421", 4));
        assertArrayEquals(new String[] {"1", "2", "", ""}, PairingCodeCard.figures("12", 4));
        assertArrayEquals(new String[] {"", "", "", ""}, PairingCodeCard.figures("", 4));
    }

    @Test public void aReaderOfTheScreenSaysTheFiguresOneByOne() {
        assertEquals("5 1 7 2", PairingCodeCard.spoken("5172"));
        assertEquals("", PairingCodeCard.spoken(""));
    }
}
