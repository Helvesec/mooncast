package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * How high the card of the home screen is on a telephone held on its side, where the line
 * that says a telephone receives only while the app is open must be seen without scrolling.
 * The sizes are read from the sources, as {@link MediaLayoutTest} does; the trial on the
 * bench shows the screen itself.
 */
public class HomeHeightTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    /** How high a line of text is at the most, for a size of 1: see {@link MediaLayoutTest}. */
    private static final double LINE = 1.37;
    /** The sentence of a card is set with more room between its lines (card_sentence_line). */
    private static final double SENTENCE_LINE = 1.55;
    /**
     * A telephone held on its side is 360 dp high; its status bar takes 24 dp of that, and
     * the bar of its buttons 48 dp when it is not at the side.
     */
    private static final double TELEPHONE_ON_ITS_SIDE = 360 - 24 - 48;
    private static final Pattern DIMEN =
            Pattern.compile("<dimen name=\"([a-z_0-9]+)\">([^<]+)</dimen>");

    /** The sizes of the card in {@code values} or in {@code values-h480dp}: card.xml, then home_dimens.xml. */
    private static Map<String, String> sizes(String directory) throws Exception {
        Map<String, String> sizes = new HashMap<>();
        for (String file : new String[] {"values/card.xml", directory + "/home_dimens.xml"}) {
            String source = new String(Files.readAllBytes(
                    new File("src/main/res/" + file).toPath()), StandardCharsets.UTF_8);
            Matcher found = DIMEN.matcher(source);
            while (found.find()) sizes.put(found.group(1), found.group(2).trim());
        }
        return sizes;
    }

    /** The view that is the card of the home screen, holding all the others. */
    private static Element root() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder()
                .parse(new File("src/main/res/layout/home_card.xml"))
                .getDocumentElement();
    }

    /** The view of the home screen with {@code id}, of whatever class. */
    private static Element view(String id) throws Exception {
        NodeList views = root().getElementsByTagName("*");
        for (int i = 0; i < views.getLength(); i++) {
            Element view = (Element) views.item(i);
            if (view.getAttributeNS(ANDROID, "id").equals("@+id/" + id)) return view;
        }
        throw new AssertionError("no view " + id + " on the home screen");
    }

    /** {@code value} in dp: a size written in the layout, or one it takes from the resources. */
    private static double dp(String value, Map<String, String> sizes) {
        while (value.startsWith("@dimen/")) {
            String named = sizes.get(value.substring("@dimen/".length()));
            assertNotNull(value, named);
            value = named;
        }
        return Double.parseDouble(value.replaceAll("(dp|sp)$", ""));
    }

    private static double attribute(String id, String name, Map<String, String> sizes)
            throws Exception {
        String value = view(id).getAttributeNS(ANDROID, name);
        return value.isEmpty() ? 0 : dp(value, sizes);
    }

    /** {@code lines} lines of the text {@code id}, and the space above it. */
    private static double text(String id, int lines, double line, Map<String, String> sizes)
            throws Exception {
        return attribute(id, "layout_marginTop", sizes)
                + lines * line * attribute(id, "textSize", sizes);
    }

    /**
     * The card that says the most on a telephone, where the app is open: the pictogram, the
     * name, the line of state, the sentence on its two lines and the note of the lifetime,
     * in the margins of the card.
     */
    private static double card(Map<String, String> sizes) throws Exception {
        return dp("@dimen/home_card_padding", sizes)
                + attribute("home_icon", "layout_height", sizes)
                + attribute("home_icon", "layout_marginBottom", sizes)
                + text("receiver_name", 1, LINE, sizes)
                + attribute("home_status", "layout_marginTop", sizes)
                + LINE * attribute("receiver_state", "textSize", sizes)
                + text("home_sentence", 2, SENTENCE_LINE, sizes)
                + text("lifetime_note", 1, LINE, sizes)
                + dp("@dimen/home_card_padding_bottom", sizes);
    }

    /**
     * Under the row of the name and the clock of the scene, which the card no longer passes
     * under (card/CardLayers.middleY): 5.4 % of the height, the row, a gutter.
     */
    @Test public void onATelephoneHeldOnItsSideTheCardIsSeenWhole() throws Exception {
        Map<String, String> sizes = sizes("values");
        double high = card(sizes);
        double clearance = 0.054 * TELEPHONE_ON_ITS_SIDE + dp("@dimen/home_scene_row", sizes)
                + dp("@dimen/home_gutter", sizes);
        assertTrue("the card is " + high + " dp high", high <= TELEPHONE_ON_ITS_SIDE - clearance);
    }

    /** A television and a telephone held upright have the card of the design. */
    @Test public void aTallerScreenHasTheSizesOfTheDesign() throws Exception {
        Map<String, String> sizes = sizes("values-h480dp");
        assertEquals("@dimen/card_padding", sizes.get("home_card_padding"));
        assertEquals("@dimen/card_padding_bottom", sizes.get("home_card_padding_bottom"));
        assertEquals("@dimen/card_icon_size", sizes.get("home_icon_size"));
        assertEquals("@dimen/card_icon_below", sizes.get("home_icon_below"));
    }

    /**
     * Each size of the home screen that is smaller on a telephone held on its side is
     * named, with a value for the lowest screens and one for the taller: a size written
     * in the layout itself would be the same on both.
     */
    @Test public void everySizeThatChangesWithTheHeightIsNamedForBoth() throws Exception {
        String[][] named = {
            {"home_icon", "layout_width", "home_icon_size"},
            {"home_icon", "layout_height", "home_icon_size"},
            {"home_icon", "layout_marginBottom", "home_icon_below"},
        };
        Map<String, String> low = sizes("values");
        Map<String, String> tall = sizes("values-h480dp");
        for (String[] size : named) {
            assertEquals(size[0] + " " + size[1], "@dimen/" + size[2],
                    view(size[0]).getAttributeNS(ANDROID, size[1]));
        }
        for (String name : new String[] {"home_gutter", "home_card_padding",
                "home_card_padding_bottom", "home_icon_size", "home_icon_below"}) {
            assertNotNull(name, low.get(name));
            assertNotNull(name, tall.get(name));
        }
    }

    /**
     * What the screen does not hold at once on the lowest screens, it scrolls to: every
     * text it says, from the name to the command.
     */
    @Test public void theHomeScreenScrollsWhereItIsTooLow() throws Exception {
        for (String id : new String[] {"receiver_name", "receiver_state", "home_sentence",
                "lifetime_note", "overlay_command_hint", "overlay_command", "home_actions"}) {
            Node above = view(id).getParentNode();
            while (above instanceof Element
                    && !((Element) above).getTagName().equals("ScrollView")) {
                above = above.getParentNode();
            }
            assertTrue(id + " scrolls", above instanceof Element);
        }
    }
}
