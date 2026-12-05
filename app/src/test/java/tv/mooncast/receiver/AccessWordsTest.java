package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * What the home screen says of the code a device the receiver does not know is shown, in both
 * languages. The line that said a code will come has left the card for the log (HomeCard).
 */
public class AccessWordsTest {
    /**
     * Without "Display over other apps" the code of a device the receiver does not know is
     * not shown while another app is in front, as a session is not: the card that asks for
     * the permission (design, state 9) says so of both.
     */
    @Test public void theCardOfThePermissionNamesTheCodeAsWellAsWhatIsReceived()
            throws Exception {
        String english = text("values", "home_allow_say");
        assertTrue(english, english.contains("codes"));
        assertTrue(english, english.contains("what it receives"));
        assertTrue(english, english.contains("over your apps"));
        String french = text("values-fr", "home_allow_say");
        assertTrue(french, french.contains("codes"));
        assertTrue(french, french.contains("contenus reçus"));
        assertTrue(french, french.contains("au-dessus de vos applications"));
    }

    /** The command that gives the permission is named, and named as a computer's. */
    @Test public void theLinesOverTheCommandSayWhereItIsTyped() throws Exception {
        for (String name : new String[] {"home_command_also", "home_command_only"}) {
            assertTrue(text("values", name).endsWith("computer over adb:"));
            assertTrue(text("values-fr", name).endsWith("ordinateur relié par adb :"));
        }
    }

    /** The text named {@code name} in {@code src/main/res/<folder>/strings.xml}. */
    private static String text(String folder, String name) throws Exception {
        // Unit tests run in the directory of the module.
        NodeList declared = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/strings.xml"))
                .getElementsByTagName("string");
        Map<String, String> byName = new HashMap<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element text = (Element) declared.item(i);
            byName.put(text.getAttribute("name"), text.getTextContent());
        }
        String text = byName.get(name);
        assertNotNull(name + " in " + folder, text);
        assertFalse("an escape this reader does not undo: " + text, text.contains("\\"));
        return text;
    }
}
