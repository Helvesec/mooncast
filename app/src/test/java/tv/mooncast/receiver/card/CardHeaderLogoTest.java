package tv.mooncast.receiver.card;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;

/** The outlined wordmark used by every scene header, without a font or a colour override. */
public class CardHeaderLogoTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void theVectorKeepsTheOfficialOutlineAndItsSingleRed() throws Exception {
        Element vector = vector();
        assertEquals("vector", vector.getTagName());
        assertEquals(1, vector.getElementsByTagName("path").getLength());
        assertEquals(1, vector.getElementsByTagName("group").getLength());
        assertEquals(0, vector.getElementsByTagName("clip-path").getLength());
        assertFalse(vector.hasAttributeNS(ANDROID, "tint"));
        assertFalse(vector.hasAttributeNS(ANDROID, "alpha"));
        Element path = (Element) vector.getElementsByTagName("path").item(0);
        assertEquals("#FA093E", path.getAttributeNS(ANDROID, "fillColor"));
        assertFalse(path.hasAttributeNS(ANDROID, "fillAlpha"));
        assertFalse(path.hasAttributeNS(ANDROID, "strokeColor"));
        assertTrue("path leaves room below the resource compiler string limit",
                path.getAttributeNS(ANDROID, "pathData").length() < 30_000);
        String outline = path.getAttributeNS(ANDROID, "pathData").replaceAll("\\s+", "");
        assertEquals("the compact contours, with whitespace removed only",
                "f60c482ab12d33ad58f41f69d315e8770a2bb6467f5f22729fd6d3376b02b732",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(outline.getBytes(StandardCharsets.UTF_8))));
    }

    @Test public void theVectorCropsOnlyEmptyCanvasAndKeepsItsProportions() throws Exception {
        Element vector = vector();
        assertEquals(CardHeaderLogo.VIEWPORT_WIDTH, number(vector, "viewportWidth"), 0);
        assertEquals(CardHeaderLogo.VIEWPORT_HEIGHT, number(vector, "viewportHeight"), 0);
        Element group = (Element) vector.getElementsByTagName("group").item(0);
        // Coordinates use one tenth of the original units; the viewport is unchanged.
        assertEquals(40, number(group, "scaleX"), 0);
        assertEquals(-40, number(group, "scaleY"), 0);
        assertEquals(-4360 * 4, number(group, "translateX"), 0);
        assertEquals(13241.75 * 4, number(group, "translateY"), 0);
        assertEquals((44080 - 4360) * 4, number(vector, "viewportWidth"), 0);
        assertEquals((13241.75 - 3200) * 4, number(vector, "viewportHeight"), 0);
        assertEquals(3.9554858465904847, dimension(vector, "width")
                / dimension(vector, "height"), 0.000001);
    }

    @Test public void itsPresenceScalesFromFullHdToFourKWithoutStretching() {
        for (float height : new float[] {26, 52, 104}) {
            assertEquals(height, CardHeaderLogo.VIEWPORT_HEIGHT * CardHeaderLogo.scale(height),
                    0.00001);
            assertEquals(3.9554858465904847, CardHeaderLogo.width(height) / height, 0.000001);
        }
        assertEquals(205.68526, CardHeaderLogo.width(52), 0.0001);
        assertEquals(411.37053, CardHeaderLogo.width(104), 0.0001);
    }

    @Test public void theRealSceneDrawsTheVectorAtTheExistingCornerWithoutEffects()
            throws Exception {
        String create = CardSource.body("CardScene",
                "public CardScene(Context context, AttributeSet attributes)");
        assertTrue(create.contains("logo = resources.getDrawable(R.drawable.mooncast_logo, null);"));
        assertTrue(create.contains("logo.setBounds(0, 0, CardHeaderLogo.VIEWPORT_WIDTH, "
                + "CardHeaderLogo.VIEWPORT_HEIGHT);"));
        assertTrue(create.contains("logoHeight = resources.getDimension(R.dimen.card_logo_height);"));
        String draw = CardSource.body("CardScene", "private void drawLogo(");
        assertTrue(draw.contains("canvas.translate(width * logoLeft, height * logoTop);"));
        assertTrue(draw.contains("float scale = CardHeaderLogo.scale(logoHeight);"));
        assertTrue(draw.contains("canvas.scale(scale, scale);"));
        assertTrue(draw.contains("logo.draw(canvas);"));
        String scene = read("src/main/java/tv/mooncast/receiver/card/CardScene.java");
        assertFalse(scene.contains("logo.setTint"));
        assertFalse(scene.contains("logo.setColorFilter"));
        assertFalse(scene.contains("logo.setShadowLayer"));
        assertFalse(draw.contains("drawText"));
        assertFalse(draw.contains("drawBitmap"));
        for (String layout : new String[] {"main_activity", "music_activity", "media_activity",
                "pairing_code_activity"}) {
            assertTrue(layout, read("src/main/res/layout/" + layout + ".xml")
                    .contains("tv.mooncast.receiver.card.CardScene"));
        }
    }

    private static Element vector() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(new File(
                "src/main/res/drawable/mooncast_logo.xml")).getDocumentElement();
    }

    private static double number(Element element, String name) {
        return Double.parseDouble(element.getAttributeNS(ANDROID, name));
    }

    private static double dimension(Element element, String name) {
        return Double.parseDouble(element.getAttributeNS(ANDROID, name).replace("dp", ""));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
