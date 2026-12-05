package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tv.mooncast.receiver.StyleSheet;

/**
 * The theme of the window of a card, read from res/values and res/values-v31 as Android
 * reads them: Android 12 and later take the radius of the blur behind the window from the
 * theme, which Android 11 does not know. A style said again in values-v31 takes the place
 * of the whole style: what both share is in CardWindowBase.
 */
public class CardWindowThemeTest {
    /** The items of the style {@code name} in {@code folder}, or null where it is not. */
    private static Map<String, String> style(String folder, String name) throws Exception {
        NodeList styles = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/" + folder + "/styles.xml"))
                .getElementsByTagName("style");
        for (int i = 0; i < styles.getLength(); i++) {
            Element style = (Element) styles.item(i);
            if (!style.getAttribute("name").equals(name)) continue;
            Map<String, String> items = new HashMap<>();
            items.put("parent", style.getAttribute("parent"));
            NodeList found = style.getElementsByTagName("item");
            for (int j = 0; j < found.getLength(); j++) {
                Element item = (Element) found.item(j);
                items.put(item.getAttribute("name"), item.getTextContent().trim());
            }
            return items;
        }
        return null;
    }

    @Test public void fromAndroid12TheWindowOfACardBlursBehindIt() throws Exception {
        Map<String, String> blurring = style("values-v31", "CardWindowTheme");
        assertNotNull(blurring);
        assertEquals("CardWindowBase", blurring.get("parent"));
        assertEquals("@dimen/card_glass_blur", blurring.get("android:windowBackgroundBlurRadius"));
        Map<String, String> plain = style("values", "CardWindowTheme");
        assertNotNull(plain);
        assertEquals("CardWindowBase", plain.get("parent"));
        assertNull(plain.get("android:windowBackgroundBlurRadius"));
        assertNull(style("values", "CardWindowBase").get("android:windowBackgroundBlurRadius"));
    }

    /**
     * A window just as large as the card, which lets what is under it through, as Android
     * blurs only behind a translucent window, dims nothing, moves by itself, and has no
     * shadow of Android: the card has the shadow of the design, drawn under it.
     */
    @Test public void theWindowIsTheCardAndNothingElse() throws Exception {
        Map<String, String> base = style("values", "CardWindowBase");
        assertNotNull(base);
        assertEquals("true", base.get("android:windowIsFloating"));
        for (String[] line : new String[][] {{"android:windowIsTranslucent", "true"},
                {"android:windowBackground", "@android:color/transparent"},
                {"android:backgroundDimEnabled", "false"},
                {"android:windowAnimationStyle", "@null"}}) {
            assertEquals(line[0], line[1],
                    StyleSheet.resolved("values", "CardWindowBase", line[0]));
        }
        assertEquals("0dp", base.get("android:windowElevation"));
        assertEquals("false", base.get("android:windowCloseOnTouchOutside"));
    }
}
