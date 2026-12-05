package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The English of the cards, read again in the tone of the French: the
 * design is written in French only. Short, plain words a person reads from
 * a sofa, as the French ones. The texts are read from the resource files as they are in the
 * sources: the test runs from the directory of the app module.
 */
public class EnglishWordsTest {
    private static final Pattern STRING =
            Pattern.compile("<string name=\"([a-z_0-9]+)\"([^>]*)>(.*?)</string>", Pattern.DOTALL);

    private static Map<String, String> texts(String directory, boolean translatableOnly)
            throws Exception {
        Map<String, String> texts = new LinkedHashMap<>();
        Matcher found = STRING.matcher(new String(Files.readAllBytes(
                new File("src/main/res/" + directory + "/strings.xml").toPath()),
                StandardCharsets.UTF_8));
        while (found.find()) {
            if (translatableOnly && found.group(2).contains("translatable=\"false\"")) continue;
            texts.put(found.group(1), found.group(3));
        }
        return texts;
    }

    /** Every text the French says, the English says too, and nothing more. */
    @Test public void bothLanguagesSayTheSameTexts() throws Exception {
        assertEquals(new TreeSet<>(texts("values-fr", true).keySet()),
                new TreeSet<>(texts("values", true).keySet()));
    }

    /**
     * The texts of the cards whose first English was a word-for-word French: each says it
     * now as an English speaker would, as short as the French.
     */
    @Test public void theCardsSpeakPlainEnglish() throws Exception {
        Map<String, String> english = texts("values", false);
        assertEquals("Receiver unavailable", english.get("home_start_failed"));
        assertEquals("Receive in any app", english.get("home_allow_title"));
        assertEquals("Or allow MoonCast from a computer over adb:",
                english.get("home_command_also"));
        assertEquals("This device has no setting for this. Allow MoonCast from a computer"
                + " over adb:", english.get("home_command_only"));
        assertEquals("Be notified when a stream could not be shown.",
                english.get("home_notifications_say"));
        assertEquals("Open MoonCast and allow it to appear, then start again.",
                english.get("unshown_allow"));
        assertEquals("Try something else from your device.",
                english.get("media_failed_unsupported_hint"));
        assertEquals("Access to content denied", english.get("media_failed_refused"));
        assertEquals("Start it again from your device.",
                english.get("media_failed_refused_hint"));
        assertEquals("A VPN, iCloud Private Relay or mobile data on the sending device may be"
                + " the cause.", english.get("media_failed_refused_more"));
    }

    /**
     * Words of a first English that read as translated: "Receiving unavailable" for a
     * receiver, "connected by adb", "be told", "allow it to show", "other content",
     * "refused" for an access.
     */
    @Test public void noTextKeepsAWordForWordFrench() throws Exception {
        for (Map.Entry<String, String> text : texts("values", false).entrySet()) {
            String said = text.getValue();
            for (String translated : new String[] {"Receiving unavailable", "connected by adb",
                    "Be told", "allow it to show", "other content", "content refused",
                    "can be the cause"}) {
                assertFalse(text.getKey() + ": " + said, said.contains(translated));
            }
        }
    }
}
