package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The screens of the cards, and the window of a card, let what is under them show: the four
 * lines that make a screen a transparent card are said once, in CardTheme, and each theme of a
 * card takes them from it and says only what it adds.
 */
public class CardThemeTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Map<String, String> TRANSPARENT = Map.of(
            "android:windowBackground", "@android:color/transparent",
            "android:windowIsTranslucent", "true",
            "android:backgroundDimEnabled", "false",
            "android:windowAnimationStyle", "@null");
    /** The themes of the cards: the home screen, the card of a failure, a card window. */
    private static final List<String> OF_CARDS =
            List.of("ReceiverTheme", "FailureCardTheme", "CardWindowBase");

    @Test public void cardThemeSaysTheFourLines() throws Exception {
        Map<String, String> card = StyleSheet.said("values", "CardTheme");
        assertNotNull(card);
        assertEquals("@android:style/Theme.Material.NoActionBar", card.get("parent"));
        for (Map.Entry<String, String> line : TRANSPARENT.entrySet()) {
            assertEquals(line.getKey(), line.getValue(), card.get(line.getKey()));
        }
    }

    @Test public void eachThemeOfACardTakesThemFromIt() throws Exception {
        for (String theme : OF_CARDS) {
            Map<String, String> said = StyleSheet.said("values", theme);
            assertNotNull(theme, said);
            assertEquals(theme, "CardTheme", said.get("parent"));
            for (Map.Entry<String, String> line : TRANSPARENT.entrySet()) {
                assertFalse(theme + " says " + line.getKey() + " again",
                        said.containsKey(line.getKey()));
                assertEquals(theme, line.getValue(),
                        StyleSheet.resolved("values", theme, line.getKey()));
            }
        }
        for (String folder : new String[] {"values", "values-v31"}) {
            assertEquals("true", StyleSheet.resolved(folder, "CardWindowTheme",
                    "android:windowIsTranslucent"));
        }
    }

    /** The screen of a code adds nothing: it is a card, and has the theme of a card. */
    @Test public void theScreenOfACodeHasTheThemeOfACard() throws Exception {
        assertEquals("@style/CardTheme", themeOf(".PairingCodeActivity"));
        assertEquals(null, StyleSheet.said("values", "PairingCodeTheme"));
    }

    private static String themeOf(String activity) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        NodeList activities = factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml")).getElementsByTagName("activity");
        for (int i = 0; i < activities.getLength(); i++) {
            Element each = (Element) activities.item(i);
            if (each.getAttributeNS(ANDROID, "name").equals(activity)) {
                return each.getAttributeNS(ANDROID, "theme");
            }
        }
        throw new AssertionError("no activity " + activity);
    }
}
