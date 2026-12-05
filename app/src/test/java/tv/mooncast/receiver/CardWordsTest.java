package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * The texts of the app once the cards were merged: one name for a
 * text two cards say, the same names in both languages, and the word of the design for
 * what a sender brings, "diffusion", where the viewer reads it.
 */
public class CardWordsTest {
    private static final Pattern STRING =
            Pattern.compile("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", Pattern.DOTALL);
    /** The two texts not translated: the name of the app, and of the receiver by default. */
    private static final Set<String> NOT_TRANSLATED = Set.of("app_name", "default_receiver_name");

    @Test public void bothLanguagesHaveTheSameNamesAndNoneTwice() throws Exception {
        List<String> english = names("values");
        List<String> french = names("values-fr");
        assertEquals("a name twice in English", new TreeSet<>(english).size(), english.size());
        assertEquals("a name twice in French", new TreeSet<>(french).size(), french.size());
        Set<String> translated = new TreeSet<>(english);
        translated.removeAll(NOT_TRANSLATED);
        assertEquals(translated, new TreeSet<>(french));
    }

    /** "Fermer" and "Connexion" are the buttons of the home card and of a failure alike. */
    @Test public void theButtonsTheCardsShareHaveOneName() throws Exception {
        Map<String, String> french = texts("values-fr");
        Map<String, String> english = texts("values");
        assertEquals("Fermer", french.get("card_close"));
        assertEquals("Close", english.get("card_close"));
        assertEquals("Connexion", french.get("card_connection"));
        assertEquals("Network", english.get("card_connection"));
        for (String gone : new String[] {"home_close", "failure_close", "home_connection",
                "failure_network"}) {
            assertFalse(gone, french.containsKey(gone) || english.containsKey(gone));
        }
        assertEquals(R.string.card_close, FailureWords.CLOSE);
        assertEquals(R.string.card_connection, FailureWords.Remedy.NETWORK.label);
        String home = read("res/layout/home_card.xml");
        assertTrue(home.contains("android:text=\"@string/card_close\""));
        assertTrue(home.contains("android:text=\"@string/card_connection\""));
        assertTrue(read("res/layout/failure_card.xml")
                .contains("android:text=\"@string/card_close\""));
    }

    /** The channel of the notifications, which the settings of Android show, says "diffusion". */
    @Test public void theChannelOfTheRemindersSaysDiffusion() throws Exception {
        assertEquals("Diffusions non affichées", texts("values-fr").get("alert_channel"));
        assertEquals("Streams that could not be shown", texts("values").get("alert_channel"));
        for (String text : texts("values-fr").values()) {
            assertFalse(text, text.toLowerCase(Locale.ROOT).contains("session"));
        }
    }

    /** The comments of the French texts are in French. */
    @Test public void theFrenchFileSpeaksFrench() throws Exception {
        String french = read("res/values-fr/strings.xml");
        assertFalse(french.contains("<!-- The "));
    }

    /** Every name the texts of {@code folder} say, each time it is said. */
    private static List<String> names(String folder) throws Exception {
        List<String> names = new ArrayList<>();
        Matcher found = STRING.matcher(read("res/" + folder + "/strings.xml"));
        while (found.find()) names.add(found.group(1));
        return names;
    }

    private static Map<String, String> texts(String folder) throws Exception {
        Map<String, String> texts = new LinkedHashMap<>();
        Matcher found = STRING.matcher(read("res/" + folder + "/strings.xml"));
        while (found.find()) texts.put(found.group(1), found.group(2));
        return texts;
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + path).toPath()),
                StandardCharsets.UTF_8);
    }
}
