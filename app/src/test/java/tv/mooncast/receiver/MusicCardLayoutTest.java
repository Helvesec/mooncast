package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The layout of the card of the music (res/layout/music_card.xml), read as a file: the test
 * runs from the directory of the app module.
 */
public class MusicCardLayoutTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private static Document layout() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new File("src/main/res/layout/music_card.xml"));
    }

    private static Element byId(Document layout, String id) {
        NodeList all = layout.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element element = (Element) all.item(i);
            if (element.getAttributeNS(ANDROID, "id").equals("@+id/" + id)) return element;
        }
        throw new AssertionError("no " + id);
    }

    /**
     * The line that says the sound is off or back on here wraps as far as it needs: on a
     * telephone held upright the card is 328 dp wide, and "Son coupé sur ce téléphone" lost
     * its last word under an ellipsis there (step 8 of the cards, at the bench).
     */
    @Test public void theLineOfTheSoundHereIsNeverCut() throws Exception {
        Element state = byId(layout(), "music_state");
        for (String cut : List.of("maxLines", "lines", "singleLine", "ellipsize", "maxHeight")) {
            assertFalse("music_state has " + cut, state.hasAttributeNS(ANDROID, cut));
        }
        assertEquals("wrap_content", state.getAttributeNS(ANDROID, "layout_height"));
    }
}
