package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** The lines a caption is written in, with every character ten wide. */
public class CueLinesTest {
    private static final CueLines.Measure TEN_EACH = text -> 10 * text.length();

    private static List<String> lines(String text, float widest) {
        return CueLines.of(text, widest, TEN_EACH);
    }

    @Test public void aCaptionThatFitsIsOneLine() {
        assertEquals(Arrays.asList("Bonjour tout le monde"), lines("Bonjour tout le monde", 400));
        // Exactly as wide as its place.
        assertEquals(Arrays.asList("abcd efgh"), lines("abcd efgh", 90));
    }

    @Test public void theLineBreaksOfACaptionAreKept() {
        assertEquals(Arrays.asList("- Tu viens ?", "- Non."), lines("- Tu viens ?\n- Non.", 400));
        assertEquals(Arrays.asList("one", "two", "three"), lines("one\r\ntwo\nthree", 400));
    }

    @Test public void aLineWithoutAWordIsNoLine() {
        assertEquals(Arrays.asList("one", "two"), lines("\n  one\n\n \t \ntwo  \n", 400));
        assertEquals(Arrays.asList(), lines("", 400));
        assertEquals(Arrays.asList(), lines(" \n\t\n", 400));
    }

    @Test public void runsOfSpacesBecomeOne() {
        assertEquals(Arrays.asList("a b c"), lines("  a   b\tc ", 400));
    }

    @Test public void aLineTooWideIsBrokenBetweenWords() {
        List<String> broken = lines("the quick brown fox jumps over the lazy dog", 250);
        assertEquals(Arrays.asList("the quick brown fox", "jumps over the lazy dog"), broken);
        for (String line : broken) assertTrue(line, TEN_EACH.width(line) <= 250);
    }

    /** Not a full line and a word left over. */
    @Test public void theLinesOfABrokenLineAreAboutAsWide() {
        // All but the last word would fit the first line.
        assertEquals(Arrays.asList("aaaa bbbb cccc", "dddd eeee ffff"),
                lines("aaaa bbbb cccc dddd eeee ffff", 240));
        assertEquals(Arrays.asList("aa bb cc", "dd ee ff", "gg hh ii"),
                lines("aa bb cc dd ee ff gg hh ii", 110));
    }

    /** Evening the lines out never costs a line more. */
    @Test public void aBrokenLineTakesNoMoreLinesThanItNeeds() {
        assertEquals(2, lines("aaaaaaaaaaaaaaaaaaaa b", 200).size());
        assertEquals(Arrays.asList("aaaaaaaaaaaaaaaaaaaa", "b"),
                lines("aaaaaaaaaaaaaaaaaaaa b", 200));
    }

    @Test public void eachLineOfACaptionIsBrokenByItself() {
        assertEquals(Arrays.asList("aaaa bbbb", "cccc dddd", "ee"),
                lines("aaaa bbbb cccc dddd\nee", 100));
    }

    @Test public void aWordWiderThanThePlaceIsCut() {
        assertEquals(Arrays.asList("abcdefghij", "klmnopqrst", "uvwxyz"),
                lines("abcdefghijklmnopqrstuvwxyz", 100));
        assertEquals(Arrays.asList("to", "abcdefghij", "kl"), lines("to abcdefghijkl", 100));
    }

    /** A place narrower than one character still ends: one character a line. */
    @Test public void aPlaceTooNarrowForACharacterTakesOneALine() {
        assertEquals(Arrays.asList("a", "b", "c"), lines("abc", 5));
        assertEquals(Arrays.asList("a", "b"), lines("ab", 0));
    }

    /** A character written in two halves, as an emoji is, stays whole. */
    @Test public void aCharacterWrittenInTwoIsNeverCutInHalf() {
        String face = "😀";
        List<String> cut = lines(face + face + face, 40);
        assertEquals(Arrays.asList(face + face, face), cut);
        assertEquals(Arrays.asList(face, face), lines(face + face, 10));
        // A place that ends in the middle of one: two and a half are as wide as it.
        assertEquals(Arrays.asList(face + face, face), lines(face + face + face, 50));
        assertEquals(Arrays.asList("a" + face, face + "b"), lines("a" + face + face + "b", 40));
    }
}
