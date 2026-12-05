package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;

import java.util.Locale;
import org.junit.Test;

/**
 * How the HUD names a track of sound or of text, after "Audio ·" and "Sous-titres ·": in the
 * words of the app, as the reference layout names its own, from what the stream
 * says of the track; nothing when it says nothing the viewer could read.
 */
public class TrackWordsTest {
    private static final Locale FR = Locale.FRENCH;
    private static final Locale EN = Locale.ENGLISH;

    @Test public void aLanguageIsNamedInTheWordsOfTheApp() {
        assertEquals("Anglais", TrackWords.of("en", null, FR));
        assertEquals("English", TrackWords.of("en", null, EN));
        assertEquals("Français", TrackWords.of("fr", null, FR));
        assertEquals("French", TrackWords.of("fr", null, EN));
        // In three letters, as a stream may write it.
        assertEquals("Français", TrackWords.of("fra", null, FR));
        assertEquals("Allemand", TrackWords.of("de", null, FR));
    }

    @Test public void theCountryOfALanguageIsSaidAfterIt() {
        assertEquals("Français (Canada)", TrackWords.of("fr-CA", null, FR));
        assertEquals("English (Canada)", TrackWords.of("en_CA", null, EN));
    }

    @Test public void aNameThatIsTheLanguageIsSaidInTheWordsOfTheApp() {
        // The names the stream of the bench gives its tracks, in any of the usual languages.
        assertEquals("Anglais", TrackWords.of("en", "English", FR));
        assertEquals("English", TrackWords.of("en", "Anglais", EN));
        assertEquals("French", TrackWords.of("fr", "Français", EN));
        assertEquals("Anglais", TrackWords.of("en", " english ", FR));
        assertEquals("Français (Canada)", TrackWords.of("fr-CA", "French (Canada)", FR));
    }

    @Test public void whatANameAddsToItsLanguageIsKept() {
        assertEquals("French (SDH)", TrackWords.of("fr", "Français (SDH)", EN));
        assertEquals("Anglais · AD", TrackWords.of("en", "English · AD", FR));
        assertEquals("Anglais [CC]", TrackWords.of("en", "English [CC]", FR));
        assertEquals("Anglais - Audio Description",
                TrackWords.of("en", "English - Audio Description", FR));
        assertEquals("Anglais – Audio Description",
                TrackWords.of("en", "English – Audio Description", FR));
    }

    /**
     * A name that is a language with its country is read whole, and its country not as
     * something it adds: "latin", the same word in French and in English, would otherwise be
     * read before "Latin (Vatican City)", and the country said twice.
     */
    @Test public void aLanguageWithItsCountryIsReadBeforeTheLanguageAlone() {
        assertEquals(TrackWords.of("la-VA", null, FR),
                TrackWords.of("la-VA", "Latin (Vatican City)", FR));
        assertEquals("Latin (État de la Cité du Vatican)", TrackWords.of("la-VA", null, FR));
    }

    @Test public void aNameThatIsMoreThanItsLanguageIsSaidAsTheStreamWritesIt() {
        assertEquals("Commentaire du réalisateur",
                TrackWords.of("fr", "Commentaire du réalisateur", EN));
        // Not cut where a word of the language begins another word.
        assertEquals("English commentary", TrackWords.of("en", "English commentary", FR));
        assertEquals("Englishman", TrackWords.of("en", "Englishman", FR));
    }

    @Test public void aTrackWithoutLanguageIsNamedByItsName() {
        assertEquals("Track 1", TrackWords.of(null, "Track 1", FR));
        assertEquals("Version originale", TrackWords.of("und", "Version originale", EN));
        assertEquals("CC1", TrackWords.of("xx", "CC1", FR));
    }

    @Test public void aTrackThatSaysNothingIsNamedByNothing() {
        assertNull(TrackWords.of(null, null, FR));
        assertNull(TrackWords.of("und", null, FR));
        assertNull(TrackWords.of("", "  ", EN));
        assertNull(TrackWords.of(" ", "", EN));
        // A code no language answers is no name the viewer reads.
        assertNull(TrackWords.of("xx", null, FR));
        assertNull(TrackWords.of("zzz", null, EN));
    }
    @Test public void forcedQualifiersAreRecognisedAsWordsInEitherAppLanguage() {
        for (String name : new String[] {"French (Forced)", "Français · Forcés",
                "English - FORCED", "Français (forcé)", "French (forces)"}) {
            assertEquals(name, TrackWords.forced(name, "Forced"));
            assertEquals(name, TrackWords.forced(name, "Forcés"));
        }
        assertEquals("Unforced · Forced", TrackWords.forced("Unforced", "Forced"));
        assertEquals("Piste 2 · Forcés", TrackWords.forced("Piste 2", "Forcés"));
        assertNull(TrackWords.forced(null, "Forcés"));
    }

    @Test public void forcedQualifiersInOtherFormsAndLanguagesAreSaidOnce() {
        for (String name : new String[] {"Français (forcées)", "Français (forcée)",
                "French (forcees)", "Espagnol (Forzados)", "Italien (forzati)",
                "Portugais (forçadas)", "Allemand (erzwungen)", "eng_forced", "English_Forced",
                "English - Force", "Français [forces]", "fre_force"}) {
            assertEquals(name, TrackWords.forced(name, "Forced"));
            assertEquals(name, TrackWords.forced(name, "Forcés"));
        }
    }

    @Test public void aPlainForceInATitleStillMarksAForcedTrack() {
        assertEquals("The Force Awakens commentary · Forced",
                TrackWords.forced("The Force Awakens commentary", "Forced"));
        assertEquals("Forces spéciales · Forcés", TrackWords.forced("Forces spéciales", "Forcés"));
        assertEquals("Forces spéciales - SDH · Forcés",
                TrackWords.forced("Forces spéciales - SDH", "Forcés"));
    }

    @Test public void forcedLabelsDoNotDependOnHostOnlyRegularExpressionFlags() throws Exception {
        String source = new String(java.nio.file.Files.readAllBytes(new java.io.File(
                "src/main/java/tv/mooncast/receiver/media/TrackWords.java").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertFalse("Android ICU and the host JDK do not share every regex flag",
                source.contains("java.util.regex") || source.contains("Pattern.compile"));
        assertEquals("Français (force\u0301s)",
                TrackWords.forced("Français (force\u0301s)", "Forcés"));
        assertEquals("Unforced · Forced", TrackWords.forced("Unforced", "Forced"));
    }

}
