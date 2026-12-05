package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** What the home screen says of how long the receiver lives, in both languages. */
public class LifetimeWordsTest {
    @Test public void aTelevisionSaysNothing() {
        assertEquals(0, LifetimeWords.text(DeviceKind.TELEVISION));
    }

    @Test public void aDeviceHeldInHandSaysThatTheReceiverLivesWhileTheAppIsOpen()
            throws Exception {
        assertEquals(R.string.lifetime_while_open, LifetimeWords.text(DeviceKind.HANDHELD));
        assertEquals("The receiver stays active while this app is open.",
                text("values", "lifetime_while_open"));
        assertEquals("Le récepteur reste actif tant que cette appli est ouverte.",
                text("values-fr", "lifetime_while_open"));
    }

    /** One line: it sits between the state of the receiver and what there is to mend. */
    @Test public void itIsOneShortLineInEachLanguage() throws Exception {
        for (String language : new String[] {"values", "values-fr"}) {
            String line = text(language, "lifetime_while_open");
            assertFalse(line, line.contains("\n"));
            assertFalse(line, line.length() > 70);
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
