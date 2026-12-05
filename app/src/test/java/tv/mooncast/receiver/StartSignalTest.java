package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.io.File;
import java.util.Set;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** What starts the receiver without the app being opened. */
public class StartSignalTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    @Test public void theDeviceThatHasStartedStartsTheReceiver() {
        assertSame(StartSignal.BOOT, StartSignal.of("android.intent.action.BOOT_COMPLETED"));
    }

    /**
     * The system stops the app to put a new version in its place and starts nothing of it
     * again: the receiver stayed gone until somebody opened the app.
     */
    @Test public void theAppThatWasUpdatedStartsTheReceiver() {
        assertSame(StartSignal.UPDATE,
                StartSignal.of("android.intent.action.MY_PACKAGE_REPLACED"));
    }

    @Test public void nothingElseStartsIt() {
        // Told of every app that is replaced, to whoever asks for it.
        assertNull(StartSignal.of("android.intent.action.PACKAGE_REPLACED"));
        assertNull(StartSignal.of("android.intent.action.LOCKED_BOOT_COMPLETED"));
        assertNull(StartSignal.of("android.intent.action.MAIN"));
        assertNull(StartSignal.of(""));
        assertNull(StartSignal.of(null));
    }

    /**
     * An app let out of a forced stop is told that the device has started, from Android 15
     * on: the log read "the device has started" on a device that had not.
     */
    @Test public void theLogSaysOfABootWhatTheSystemSaidAndNoMore() {
        assertEquals("the system says that the device has started", StartSignal.BOOT.event);
        assertEquals("the app was updated", StartSignal.UPDATE.event);
    }

    /** A signal the manifest does not ask for never reaches the app. */
    @Test public void theManifestAsksForEachSignalAndForNothingElse() throws Exception {
        Set<String> known = new TreeSet<>();
        for (StartSignal signal : StartSignal.values()) known.add(signal.action);
        assertEquals(known, askedOf(".BootReceiver"));
    }

    /** The actions the manifest asks to be told of, for the receiver {@code name}. */
    private static Set<String> askedOf(String name) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        NodeList receivers = factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml"))
                .getElementsByTagName("receiver");
        Set<String> asked = new TreeSet<>();
        for (int i = 0; i < receivers.getLength(); i++) {
            Element receiver = (Element) receivers.item(i);
            if (!receiver.getAttributeNS(ANDROID, "name").equals(name)) continue;
            NodeList actions = receiver.getElementsByTagName("action");
            for (int j = 0; j < actions.getLength(); j++) {
                asked.add(((Element) actions.item(j)).getAttributeNS(ANDROID, "name"));
            }
        }
        return asked;
    }
}
