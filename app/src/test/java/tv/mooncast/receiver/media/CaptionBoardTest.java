package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/** What the player writes of its captions reaches the screen that is up, and only it. */
public class CaptionBoardTest {
    private final CaptionBoard board = new CaptionBoard();

    /** Notes, as their words, each thing it is told to show. */
    private static final class Screen implements CaptionBoard.Reader {
        final List<String> told = new ArrayList<>();

        @Override public void onCaptions(List<Caption> said) {
            List<String> words = new ArrayList<>();
            for (Caption caption : said) words.add(caption.text);
            told.add(words.toString());
        }
    }

    private static List<Caption> captions(String... words) {
        List<Caption> said = new ArrayList<>();
        for (String text : words) said.add(Caption.atTheFoot(text));
        return said;
    }

    @Test public void theScreenIsToldOfEachChange() {
        Screen screen = new Screen();
        board.read(screen);
        board.say(captions("one"));
        board.say(captions("one", "two"));
        board.say(captions());
        assertEquals(Arrays.asList("[]", "[one]", "[one, two]", "[]"), screen.told);
    }

    /** A screen that opens in the middle of a line shows that line at once. */
    @Test public void aScreenThatComesUpIsToldWhatIsSaidNow() {
        board.say(captions("already said"));
        Screen screen = new Screen();
        board.read(screen);
        assertEquals(Arrays.asList("[already said]"), screen.told);
    }

    @Test public void aScreenThatIsGoneIsToldNothingMore() {
        Screen screen = new Screen();
        board.read(screen);
        board.leave(screen);
        board.say(captions("unseen"));
        assertEquals(Arrays.asList("[]"), screen.told);
    }

    /** The screen of the next video may be up before the one before has closed. */
    @Test public void aScreenThatLeavesAfterAnotherCameTakesNothingFromIt() {
        Screen first = new Screen();
        Screen second = new Screen();
        board.read(first);
        board.read(second);
        board.leave(first);
        board.say(captions("for the second"));
        assertEquals(Arrays.asList("[]"), first.told);
        assertEquals(Arrays.asList("[]", "[for the second]"), second.told);
    }

    /** A player that had nothing to say and is released is no news. */
    @Test public void nothingAfterNothingIsNotTold() {
        Screen screen = new Screen();
        board.read(screen);
        board.say(Collections.emptyList());
        board.say(captions());
        assertEquals(Arrays.asList("[]"), screen.told);
    }

    /** What the player goes on doing with its list changes nothing on the screen. */
    @Test public void whatIsWrittenIsKeptAsItWas() {
        List<Caption> written = captions("one");
        board.say(written);
        written.add(Caption.atTheFoot("two"));
        Screen screen = new Screen();
        board.read(screen);
        assertEquals(Arrays.asList("[one]"), screen.told);
    }
}
