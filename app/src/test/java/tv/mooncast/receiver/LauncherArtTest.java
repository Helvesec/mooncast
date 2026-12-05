package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Launcher art uses the official outlines on a white ground. */
public class LauncherArtTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void theIconUsesTheOfficialInitialsWithoutChangingTheirColour()
            throws Exception {
        Element vector = drawable("app_icon");
        assertEquals(3, vector.getElementsByTagName("path").getLength());
        assertEquals(3, vector.getElementsByTagName("group").getLength());
        for (int i = 1; i <= 2; i++) {
            Element path = (Element) vector.getElementsByTagName("path").item(i);
            assertTrue("below the compiled resource limit", attribute(path, "pathData")
                    .length() < 30_000);
            assertEquals("#FA093E", attribute(path, "fillColor"));
            assertEquals("only the filled outline and its name", 3,
                    path.getAttributes().getLength());
        }
        assertFalse(vector.hasAttributeNS(ANDROID, "tint"));
        assertFalse(vector.hasAttributeNS(ANDROID, "alpha"));
    }

    @Test public void theInitialsAreLargeAndCentredInsideTheIcon() throws Exception {
        Element vector = drawable("app_icon");
        double width = number(vector, "viewportWidth");
        double height = number(vector, "viewportHeight");
        assertEquals(108, width, 0);
        assertEquals(108, height, 0);
        Element place = (Element) vector.getElementsByTagName("group").item(0);
        assertEquals("monogram", attribute(place, "name"));
        double scale = number(place, "scaleX");
        assertEquals("no stretching", scale, number(place, "scaleY"), 0);
        double drawnWidth = 2051 * scale;
        double drawnHeight = 1005 * scale;
        assertEquals(99.36, drawnWidth, .000001);
        assertEquals("equal horizontal margins", (width - drawnWidth) / 2,
                number(place, "translateX"), .000001);
        assertEquals("equal vertical margins", (height - drawnHeight) / 2,
                number(place, "translateY"), .000001);
        assertTrue("both initials stay inside the tile", drawnWidth < width && drawnHeight < height);
    }

    @Test public void theIconUsesAnUnshadedWhiteGround() throws Exception {
        Element vector = drawable("app_icon");
        Element ground = (Element) vector.getElementsByTagName("path").item(0);
        assertEquals("#FFFFFF", attribute(ground, "fillColor"));
        assertEquals(0, vector.getElementsByTagName("gradient").getLength());
    }

    @Test public void theTvBannerShowsTheWholeWordmarkCentredOnWhite() throws Exception {
        Element banner = drawable("tv_banner");
        assertEquals("the banner must show the full MoonCast wordmark", "layer-list", banner.getTagName());
        NodeList layers = banner.getElementsByTagName("item");
        assertEquals(2, layers.getLength());
        Element ground = (Element) layers.item(0);
        Element size = (Element) ground.getElementsByTagName("size").item(0);
        assertEquals("320dp", attribute(size, "width"));
        assertEquals("180dp", attribute(size, "height"));
        Element solid = (Element) ground.getElementsByTagName("solid").item(0);
        assertEquals("#FFFFFF", attribute(solid, "color"));

        Element logoLayer = (Element) layers.item(1);
        Element inset = (Element) logoLayer.getElementsByTagName("inset").item(0);
        assertEquals("@drawable/mooncast_logo", attribute(inset, "drawable"));
        double left = fraction(inset, "insetLeft");
        double top = fraction(inset, "insetTop");
        assertEquals(left, fraction(inset, "insetRight"), 0);
        assertEquals(top, fraction(inset, "insetBottom"), 0);
        assertEquals(280, 320 * (1 - 2 * left), 0);
        Element logo = drawable("mooncast_logo");
        double logoRatio = number(logo, "viewportWidth") / number(logo, "viewportHeight");
        assertEquals(logoRatio, 280 / (180 * (1 - 2 * top)), .001);
    }

    @Test public void theLauncherHasNoSeparateOldIcon() throws Exception {
        Element manifest = parse(new File("src/main/AndroidManifest.xml"));
        Element application = (Element) manifest.getElementsByTagName("application").item(0);
        assertEquals("@mipmap/app_icon", attribute(application, "icon"));
        assertEquals("@drawable/tv_banner", attribute(application, "banner"));
        assertFalse(application.hasAttributeNS(ANDROID, "roundIcon"));
        NodeList activities = application.getElementsByTagName("activity");
        for (int i = 0; i < activities.getLength(); i++) {
            Element activity = (Element) activities.item(i);
            assertFalse("activities inherit the updated icon",
                    activity.hasAttributeNS(ANDROID, "icon"));
            assertFalse("activities inherit the updated banner",
                    activity.hasAttributeNS(ANDROID, "banner"));
        }
    }

    private static Element drawable(String name) throws Exception {
        return parse(new File("src/main/res/drawable/" + name + ".xml"));
    }

    private static Element parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file).getDocumentElement();
    }

    private static String attribute(Element element, String name) {
        return element.getAttributeNS(ANDROID, name);
    }

    private static double number(Element element, String name) {
        return Double.parseDouble(attribute(element, name));
    }

    private static double fraction(Element element, String name) {
        String percent = attribute(element, name);
        assertTrue(percent.endsWith("%"));
        return Double.parseDouble(percent.substring(0, percent.length() - 1)) / 100;
    }
}
