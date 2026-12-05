package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.media.FailureCause;

/**
 * Which words, sign and settings the card says and offers for which cause a video failed
 * for, and that the words are written in both languages of the app. The texts are read from the resource files as
 * they are in the sources: the test runs from the directory of the app module.
 */
public class FailureWordsTest {
    private static final Pattern STRING =
            Pattern.compile("<string name=\"([a-z_0-9]+)\"[^>]*>(.*?)</string>");
    private static final Set<FailureCause> CARD_CAUSES = EnumSet.of(
            FailureCause.UNSUPPORTED, FailureCause.PROTECTED, FailureCause.REFUSED,
            FailureCause.NOT_FOUND, FailureCause.UNREACHABLE, FailureCause.CLOCK,
            FailureCause.UNTRUSTED, FailureCause.OTHER);

    private static Map<String, String> texts(String directory) throws Exception {
        File file = new File("src/main/res/" + directory + "/strings.xml");
        Map<String, String> texts = new HashMap<>();
        Matcher found = STRING.matcher(
                new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        while (found.find()) texts.put(found.group(1), found.group(2));
        return texts;
    }

    /** The name of a text, from the number the app refers to it by. */
    private static String name(int text) throws Exception {
        for (Field field : R.string.class.getFields()) {
            if (field.getInt(null) == text) return field.getName();
        }
        throw new AssertionError("no text has the number " + text);
    }

    @Test public void onlyAReclaimedDecoderHasNoFailureCardWords() throws Exception {
        Set<FailureCause> silent = EnumSet.allOf(FailureCause.class);
        silent.removeAll(CARD_CAUSES);
        assertEquals(EnumSet.of(FailureCause.DECODER_RECLAIMED), silent);
        for (String language : new String[] {"values", "values-fr"}) {
            for (String name : texts(language).keySet()) {
                assertFalse(name, name.startsWith("media_failed_decoder_reclaimed"));
            }
        }
    }

    @Test public void everyDisplayedCauseHasWordsOfItsOwnNamedAfterIt() throws Exception {
        Set<String> seen = new HashSet<>();
        for (FailureCause cause : CARD_CAUSES) {
            String expected = "media_failed_" + cause.name().toLowerCase(Locale.ROOT);
            assertEquals(expected, name(FailureWords.title(cause)));
            assertEquals(expected + "_hint", name(FailureWords.hint(cause)));
            assertTrue(seen.add(expected));
        }
    }

    @Test public void theWordsAreWrittenInEnglishAndInFrench() throws Exception {
        Map<String, String> english = texts("values");
        Map<String, String> french = texts("values-fr");
        Set<String> said = new HashSet<>();
        for (FailureCause cause : CARD_CAUSES) {
            for (int text : new int[] {FailureWords.title(cause), FailureWords.hint(cause)}) {
                String name = name(text);
                assertNotNull(name + " in English", english.get(name));
                assertNotNull(name + " in French", french.get(name));
                assertFalse(name, english.get(name).trim().isEmpty());
                assertFalse(name + " is not translated",
                        english.get(name).equals(french.get(name)));
                assertTrue(name + " says what another says", said.add(english.get(name)));
                assertTrue(name + " says what another says", said.add(french.get(name)));
            }
        }
    }

    /**
     * Read from across a room in the time the card is up: a short title and one sentence,
     * the card of the design. The second line of a
     * refusal is the only one, and it is short too.
     */
    @Test public void theWordsAreShortEnoughToBeReadBeforeTheCardGoes() throws Exception {
        for (Map<String, String> texts : Arrays.asList(texts("values"), texts("values-fr"))) {
            for (FailureCause cause : CARD_CAUSES) {
                String title = texts.get(name(FailureWords.title(cause)));
                String hint = texts.get(name(FailureWords.hint(cause)));
                assertTrue(title, title.length() <= 32);
                assertTrue(hint, hint.length() <= 64);
                assertTrue(hint + " is one sentence", hint.endsWith(".")
                        && hint.indexOf('.') == hint.length() - 1);
            }
            String more = texts.get(name(FailureWords.more(FailureCause.REFUSED)));
            assertTrue(more, more.length() <= 120);
        }
    }

    /** The French of the card is the design's, word for word. */
    @Test public void theFrenchWordsAreThoseOfTheDesign() throws Exception {
        Map<String, String> french = texts("values-fr");
        String[][] said = {
            {"UNSUPPORTED", "Format non pris en charge",
                "Essayez un autre contenu depuis votre appareil."},
            {"PROTECTED", "Contenu protégé",
                "Ce contenu doit être lu sur l’appareil qui l’envoie."},
            {"REFUSED", "Accès au contenu refusé", "Relancez le contenu depuis votre appareil."},
            {"NOT_FOUND", "Contenu introuvable",
                "Choisissez à nouveau le contenu sur votre appareil."},
            {"UNREACHABLE", "Connexion impossible", "Vérifiez la connexion, puis réessayez."},
            {"CLOCK", "Vérifiez la date de la TV",
                "Réglez la date et l’heure, puis renvoyez votre contenu."},
            {"UNTRUSTED", "Connexion sécurisée impossible", "Le contenu n’a pas pu être chargé."},
            {"OTHER", "Lecture impossible", "Renvoyez le contenu depuis votre appareil."},
        };
        assertEquals(CARD_CAUSES.size(), said.length);
        for (String[] card : said) {
            FailureCause cause = FailureCause.valueOf(card[0]);
            // On a television, where the design is: the title of a clock names it.
            assertEquals(card[1], String.format(Locale.ROOT,
                    french.get(name(FailureWords.title(cause))), french.get("device_television")));
            assertEquals(card[2], french.get(name(FailureWords.hint(cause))));
        }
    }

    /**
     * A refusal by the server keeps, under the sentence of the design, the line that
     * names what most often causes it (the failure-card wording); no other cause has a second
     * line.
     */
    @Test public void aRefusalAloneSaysWhatMayCauseIt() throws Exception {
        assertEquals("media_failed_refused_more", name(FailureWords.more(FailureCause.REFUSED)));
        String english = texts("values").get("media_failed_refused_more");
        String french = texts("values-fr").get("media_failed_refused_more");
        assertTrue(english, english.contains("VPN") && english.contains("iCloud Private Relay"));
        assertTrue(french, french.contains("VPN") && french.contains("Relais privé iCloud"));
        for (FailureCause cause : CARD_CAUSES) {
            if (cause != FailureCause.REFUSED) {
                assertEquals(cause.name(), 0, FailureWords.more(cause));
            }
        }
    }

    /** The sign above the title, as the design draws each. */
    @Test public void eachCauseHasTheSignOfTheDesign() {
        for (FailureCause cause : CARD_CAUSES) {
            int expected;
            switch (cause) {
                case PROTECTED:
                case UNTRUSTED:
                    expected = R.drawable.card_lock;
                    break;
                case UNREACHABLE:
                    expected = R.drawable.card_wifi;
                    break;
                case CLOCK:
                    expected = R.drawable.card_clock;
                    break;
                default:
                    expected = R.drawable.card_warning;
            }
            assertEquals(cause.name(), expected, FailureWords.icon(cause));
        }
    }

    /**
     * Beside "Close", a server that cannot be reached offers the settings of the network
     * and a wrong clock those of the date and the time; nothing else offers more.
     */
    @Test public void twoCausesOfferTheSettingsThatMendThem() throws Exception {
        for (FailureCause cause : CARD_CAUSES) {
            FailureWords.Remedy expected = cause == FailureCause.UNREACHABLE
                    ? FailureWords.Remedy.NETWORK
                    : cause == FailureCause.CLOCK ? FailureWords.Remedy.DATE
                    : FailureWords.Remedy.NONE;
            assertEquals(cause.name(), expected, FailureWords.remedy(cause));
        }
        Map<String, String> french = texts("values-fr");
        assertEquals("Connexion", french.get(name(FailureWords.Remedy.NETWORK.label)));
        assertEquals("Date et heure", french.get(name(FailureWords.Remedy.DATE.label)));
        assertEquals("Fermer", french.get(name(FailureWords.CLOSE)));
        assertEquals("Close", texts("values").get(name(FailureWords.CLOSE)));
    }

    /** "Close" is the faint button of the design, a remedy the light one. */
    @Test public void closeIsTheFaintButtonAndARemedyTheLightOne() {
        assertTrue(FailureWords.quiet(FailureWords.CLOSE));
        for (FailureWords.Remedy offered : FailureWords.Remedy.values()) {
            if (offered.label == 0) continue;
            assertFalse(offered.name(), FailureWords.quiet(offered.label));
        }
    }

    /** The viewer whose clock is wrong is told what to set. */
    @Test public void aWrongClockIsToldWithWhatToDoAboutIt() throws Exception {
        String english = texts("values").get(name(FailureWords.hint(FailureCause.CLOCK)));
        String french = texts("values-fr").get(name(FailureWords.hint(FailureCause.CLOCK)));
        assertTrue(english, english.contains("Set the date and time"));
        assertTrue(french, french.contains("Réglez la date et l’heure"));
    }

    /**
     * No words of a failure name an address: none is given to them. The one place in them
     * is the device whose clock is wrong (DeviceWord), filled by the card.
     */
    @Test public void noWordsHaveAPlaceForAnAddress() throws Exception {
        for (String language : new String[] {"values", "values-fr"}) {
            for (Map.Entry<String, String> text : texts(language).entrySet()) {
                if (!text.getKey().startsWith("media_failed_")) continue;
                String said = text.getKey().equals("media_failed_clock")
                        ? text.getValue().replace("%1$s", "") : text.getValue();
                assertFalse(language + " " + text.getKey(), said.contains("%"));
            }
        }
    }
}
