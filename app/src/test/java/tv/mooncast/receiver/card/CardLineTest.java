package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

/**
 * A line of a card is as high as CSS makes it, a share of the size of its text, on every
 * card. The card of a failure and its buttons took a share of the line their font asks for,
 * 1.22 times the size of Instrument Sans: a sentence of two lines stood higher on the card of
 * a failure than on the others.
 */
public class CardLineTest {
    /** The sentence of the cards, 20 px, in lines of 1.55: 31 px, not 1.55 × 1.22 × 20. */
    @Test public void aLineIsAShareOfTheSizeOfItsText() {
        assertEquals(31, CardLine.height(1.55f, 20));
        assertEquals(36, CardLine.height(1.12f, 32));
        assertEquals(68, CardLine.height(1, 68));
        assertEquals(15, CardLine.height(1.1f, 14));
    }

    /**
     * The one place every card sets its lines takes its share of the size of the text, not
     * of the line the font asks for ({@code getLineHeight}, 1.22 times that size): the
     * defect of C11, which every caller would carry back at once.
     */
    @Test public void theLineIsSetFromTheSizeOfTheText() throws Exception {
        String set = CardSource.body("CardLine", "public static void set(");
        assertTrue(set, set.contains(
                "{ text.setLineHeight(height(share, text.getTextSize()));"));
        assertFalse(set, set.contains("getLineHeight("));
    }

    /** Every screen of a card sets its lines through this one rule, none by its font's line. */
    @Test public void everyCardSetsItsLinesSo() throws Exception {
        String home = source("HomeCardViews");
        assertTrue(home, home.contains("CardLine.set(sentenceView, resources.getFloat("
                + "R.dimen.card_sentence_line));"));
        assertTrue(home, home.contains("CardLine.set(nameView, resources.getFloat("
                + "R.dimen.card_title_line));"));
        String failure = source("FailureCardActivity");
        assertTrue(failure, failure.contains("CardLine.set(title, resources.getFloat("
                + "R.dimen.card_title_line));"));
        assertTrue(failure, failure.contains("CardLine.set(sentence, resources.getFloat("
                + "R.dimen.card_sentence_line));"));
        assertTrue(source("PairingCodeActivity").contains("CardLine.set(sentence, "
                + "sentenceLine.lineHeight);"));
        assertTrue(source("card/CardButton").contains("CardLine.set(this, resources.getFloat("
                + "R.dimen.card_button_line));"));
        for (String screen : new String[] {"HomeCardViews", "FailureCardActivity",
                "PairingCodeActivity", "card/CardButton"}) {
            String code = source(screen);
            assertFalse(screen, code.contains("setLineSpacing("));
            assertFalse(screen, code.contains("setLineHeight("));
        }
    }

    private static String source(String name) throws Exception {
        return new String(Files.readAllBytes(new File(
                "src/main/java/tv/mooncast/receiver/" + name + ".java").toPath()),
                StandardCharsets.UTF_8).replaceAll("\\s+", " ");
    }
}
