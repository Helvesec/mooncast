package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The system gives neither the Wi-Fi lock nor the lock of the processor to an app that does
 * not hold {@code WAKE_LOCK}: it throws, and a sender is then served without them. The
 * manifest took the permission out of what media3 brings for as long as nothing here held
 * a lock.
 */
public class LockPermissionTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String TOOLS = "http://schemas.android.com/tools";

    @Test public void theManifestAsksForThePermissionTheSessionLocksNeed() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        // Unit tests run in the directory of the module.
        NodeList asked = factory.newDocumentBuilder()
                .parse(new File("src/main/AndroidManifest.xml"))
                .getElementsByTagName("uses-permission");
        int found = 0;
        for (int i = 0; i < asked.getLength(); i++) {
            Element permission = (Element) asked.item(i);
            if (!"android.permission.WAKE_LOCK".equals(
                    permission.getAttributeNS(ANDROID, "name"))) {
                continue;
            }
            found++;
            assertFalse("nothing takes it out of the merged manifest",
                    permission.hasAttributeNS(TOOLS, "node"));
        }
        assertEquals(1, found);
    }

    @Test public void theProcessorLockLastsForTheSenderSessionRatherThanAClock() throws Exception {
        String source = new String(Files.readAllBytes(Path.of(
                "src/main/java/tv/mooncast/receiver/RadioLocks.java")),
                StandardCharsets.UTF_8);
        assertEquals("the lint exception stays on the single session wake lock", 1,
                occurrences(source, "@SuppressLint(\"WakelockTimeout\")"));
        assertTrue(source, source.contains("a session lasts as long as its sender wants"));
        assertTrue(source, source.contains("@Override public void take() { lock.acquire(); }"));
    }

    private static int occurrences(String source, String needle) {
        int count = 0;
        for (int at = 0; (at = source.indexOf(needle, at)) >= 0; at += needle.length()) {
            count++;
        }
        return count;
    }
}
