package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Google Play offers an app only to the devices that have every feature its manifest
 * requires. MoonCast is offered to televisions only: the launcher of a television (leanback)
 * is required; a touchscreen and Wi-Fi are not.
 */
public class PlayDevicesTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void googlePlayOffersTheAppToTelevisionsOnly() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        NodeList features = factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml"))
                .getElementsByTagName("uses-feature");
        Map<String, String> required = new HashMap<>();
        for (int i = 0; i < features.getLength(); i++) {
            Element feature = (Element) features.item(i);
            required.put(feature.getAttributeNS(ANDROID, "name"),
                    feature.getAttributeNS(ANDROID, "required"));
        }
        assertEquals(Map.of(
                "android.software.leanback", "true",
                "android.hardware.touchscreen", "false",
                "android.hardware.wifi", "false"), required);
    }
}
