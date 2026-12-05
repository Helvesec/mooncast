package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Which screens turn the display on and show over the lock screen, as the manifest says it:
 * the system reads it there, before the screen runs a line of its own.
 */
public class ScreenWakeTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    /**
     * A sender that starts while the device sleeps, or shows its screensaver, used to play
     * to a dark screen: the session opened, its screen was started, and nothing lit the
     * display.
     */
    @Test public void mediaMirrorAndMessagesCanTurnTheDisplayOnAndShowOverTheLock()
            throws Exception {
        Map<String, Element> activities = activities();
        for (Class<?> screen : List.of(MirrorActivity.class, MediaActivity.class,
                PairingCodeActivity.class, FailureCardActivity.class)) {
            Element declared = activities.get("." + screen.getSimpleName());
            assertNotNull(screen.getSimpleName(), declared);
            assertEquals(screen.getSimpleName() + " turns the display on", "true",
                    declared.getAttributeNS(ANDROID, "turnScreenOn"));
            assertEquals(screen.getSimpleName() + " shows over the lock screen", "true",
                    declared.getAttributeNS(ANDROID, "showWhenLocked"));
        }
    }

    /** Music only wakes through a current deliberate request, never from its declaration. */
    @Test public void theMusicScreenDoesNotWakeWithoutAnExplicitIntention() throws Exception {
        Element music = activities().get("." + MusicActivity.class.getSimpleName());
        assertNotNull(music);
        assertEquals("false", music.getAttributeNS(ANDROID, "turnScreenOn"));
        assertEquals("true", music.getAttributeNS(ANDROID, "showWhenLocked"));
    }

    /** Opened by the viewer, who is then in front of a lit screen; and a notification opens it. */
    @Test public void theHomeScreenDoesNeither() throws Exception {
        Element home = activities().get("." + MainActivity.class.getSimpleName());
        assertNotNull(home);
        assertFalse(home.hasAttributeNS(ANDROID, "turnScreenOn"));
        assertFalse(home.hasAttributeNS(ANDROID, "showWhenLocked"));
    }

    /** The activities of the manifest, by the name it gives them. */
    private static Map<String, Element> activities() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        NodeList declared = factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml"))
                .getElementsByTagName("activity");
        Map<String, Element> byName = new HashMap<>();
        for (int i = 0; i < declared.getLength(); i++) {
            Element activity = (Element) declared.item(i);
            byName.put(activity.getAttributeNS(ANDROID, "name"), activity);
        }
        return byName;
    }
}
