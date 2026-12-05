package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.ForegroundPlace.Note;

/**
 * What the viewer reads of a place in the foreground the system refused, in both languages:
 * the card of the design (state 13), short, and true of each note.
 */
public class ForegroundWordsTest {
    @Test public void nothingIsSaidOfAPlaceThatWasNeverRefused() {
        assertEquals(0, ForegroundWords.title(Note.NONE));
        assertEquals(0, ForegroundWords.sentence(Note.NONE));
    }

    @Test public void aRefusalThatLastsSaysWhatMayHappenAndWhatToDo() throws Exception {
        assertEquals("Receiving not guaranteed", text("values", ForegroundWords.title(Note.REFUSED)));
        assertEquals("Android may stop MoonCast once it is closed. Open it again if your device"
                + " no longer finds it.", text("values", ForegroundWords.sentence(Note.REFUSED)));
        assertEquals("Réception non garantie",
                text("values-fr", ForegroundWords.title(Note.REFUSED)));
        assertEquals("Android peut arrêter MoonCast une fois fermé. Rouvrez-le si votre appareil"
                + " ne le trouve plus.", text("values-fr", ForegroundWords.sentence(Note.REFUSED)));
    }

    /** The title of the design, for the refusal that did happen; the sentence says it is over. */
    @Test public void aRefusalThatWasMendedSaysThatItHappenedAndThatItIsOver() throws Exception {
        assertEquals("Réception interrompue",
                text("values-fr", ForegroundWords.title(Note.WAS_REFUSED)));
        String french = text("values-fr", ForegroundWords.sentence(Note.WAS_REFUSED));
        assertTrue(french, french.endsWith("Il reçoit de nouveau."));
        String english = text("values", ForegroundWords.sentence(Note.WAS_REFUSED));
        assertTrue(english, english.endsWith("It is receiving again."));
    }

    /** The two are told apart by whoever reads them, in each language. */
    @Test public void theTwoNotesDoNotReadTheSame() throws Exception {
        for (String language : new String[] {"values", "values-fr"}) {
            assertFalse(language, text(language, ForegroundWords.title(Note.REFUSED))
                    .equals(text(language, ForegroundWords.title(Note.WAS_REFUSED))));
            assertFalse(language, text(language, ForegroundWords.sentence(Note.REFUSED))
                    .equals(text(language, ForegroundWords.sentence(Note.WAS_REFUSED))));
        }
    }

    /** The text {@code id} in {@code src/main/res/<folder>/strings.xml}. */
    private static String text(String folder, int id) throws Exception {
        // Unit tests run in the directory of the module.
        NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/strings.xml"))
                .getElementsByTagName("string");
        Map<String, String> byName = new HashMap<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element text = (Element) declared.item(i);
            byName.put(text.getAttribute("name"), text.getTextContent());
        }
        String name = name(id);
        String text = byName.get(name);
        assertNotNull(name + " in " + folder, text);
        assertFalse("an escape this reader does not undo: " + text, text.contains("\\"));
        return text;
    }

    /** The name the texts give to {@code id}. */
    private static String name(int id) throws Exception {
        for (Field text : R.string.class.getFields()) {
            if (text.getInt(null) == id) return text.getName();
        }
        throw new AssertionError("no text has the id " + id);
    }
}
