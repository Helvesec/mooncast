package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/** Which track of text is shown, from the caption setting of Android and the languages. */
public class CaptionChoiceTest {
    private static CaptionTrack plain(String language) {
        return new CaptionTrack(language, false, false, false, true);
    }

    private static CaptionTrack forced(String language) {
        return new CaptionTrack(language, true, false, false, true);
    }

    private static CaptionTrack forHardOfHearing(String language) {
        return new CaptionTrack(language, false, false, true, true);
    }

    private static CaptionTrack byDefault(String language) {
        return new CaptionTrack(language, false, true, false, true);
    }

    private static CaptionSetting on(String... languages) {
        return new CaptionSetting(true, Arrays.asList(languages));
    }

    private static CaptionSetting off(String... languages) {
        return new CaptionSetting(false, Arrays.asList(languages));
    }

    private static int chosen(CaptionSetting setting, String sound, CaptionTrack... tracks) {
        return CaptionChoice.of(Arrays.asList(tracks), setting, sound);
    }

    @Test public void aVideoWithoutTextShowsNoneWhateverTheSetting() {
        List<CaptionTrack> none = Collections.emptyList();
        assertEquals(CaptionChoice.NONE, CaptionChoice.of(none, on("fr"), "fr"));
        assertEquals(CaptionChoice.NONE, CaptionChoice.of(none, off("fr"), null));
    }

    @Test public void settingOnShowsTheTrackInTheLanguageWanted() {
        assertEquals(1, chosen(on("fr"), "en", plain("en"), plain("fr"), plain("de")));
        assertEquals(0, chosen(on("en"), "en", plain("en"), plain("fr"), plain("de")));
    }

    /** The language the setting names comes before those of the device. */
    @Test public void theMostWantedLanguageComesFirst() {
        assertEquals(2, chosen(on("de", "fr", "en"), null, plain("en"), plain("fr"),
                plain("de")));
        assertEquals(1, chosen(on("it", "fr", "en"), null, plain("en"), plain("fr"),
                plain("de")));
    }

    @Test public void aLanguageIsTheSameWhateverItsCountryAndItsSpelling() {
        assertEquals(1, chosen(on("fr-CH"), null, plain("en"), plain("fr")));
        assertEquals(1, chosen(on("fr"), null, plain("en-US"), plain("fr-CA")));
        assertEquals(1, chosen(on("fr_FR"), null, plain("eng"), plain("fra")));
        assertEquals(1, chosen(on("FRA"), null, plain("en"), plain("Fr")));
        assertTrue(CaptionChoice.same("pt-BR", "por"));
        assertFalse(CaptionChoice.same("fr", "fi"));
        // A tag that says no language is the same as nothing, not even as itself.
        assertFalse(CaptionChoice.same("und", "und"));
        assertFalse(CaptionChoice.same(null, null));
        assertFalse(CaptionChoice.same("", "fr"));
    }

    @Test public void settingOnPrefersTheTrackForTheHardOfHearingInTheLanguage() {
        assertEquals(1, chosen(on("fr"), "fr", plain("fr"), forHardOfHearing("fr"),
                plain("en")));
        // Never one in a language less wanted for that.
        assertEquals(0, chosen(on("fr", "en"), "fr", plain("fr"), forHardOfHearing("en")));
    }

    /** A forced track holds a few lines only: who asked for captions wants them all. */
    @Test public void settingOnPrefersAWholeTrackToAForcedOne() {
        assertEquals(1, chosen(on("fr"), "fr", forced("fr"), plain("fr")));
        // A forced track for the hard of hearing would still be a few lines.
        assertEquals(1, chosen(on("fr"), "fr",
                new CaptionTrack("fr", true, true, true, true), plain("fr")));
        // Alone in the language wanted, it is shown.
        assertEquals(0, chosen(on("fr"), "fr", forced("fr"), plain("en")));
    }

    @Test public void settingOnTakesTheDefaultOfTheStreamAmongEquals() {
        assertEquals(1, chosen(on("fr"), null, plain("fr"), byDefault("fr")));
        assertEquals(0, chosen(on("fr"), null, plain("fr"), plain("fr")));
    }

    /** Who asks for captions reads those of the film rather than none. */
    @Test public void settingOnShowsAnotherLanguageWhenTheOneWantedIsMissing() {
        assertEquals(0, chosen(on("fr"), "en", plain("en")));
        assertEquals(1, chosen(on("fr"), "en", plain("de"), byDefault("en")));
        assertEquals(1, chosen(on("fr"), "en", plain("de"), forHardOfHearing("en")));
    }

    /**
     * A track that names no language, which a list or a file may leave out: one whose
     * language is said comes before it, and it is shown when it is all there is.
     */
    @Test public void aTrackThatSaysItsLanguageComesBeforeOneThatSaysNone() {
        assertEquals(1, chosen(on("fr"), "en", forHardOfHearing(null), plain("en")));
        assertEquals(1, chosen(on("fr"), "en", forHardOfHearing("und"), plain("en")));
        assertEquals(0, chosen(on("fr"), "en", forHardOfHearing(null)));
        assertEquals(0, chosen(on(), null, plain(null)));
    }

    @Test public void settingOffShowsNothingOfAVideoWithoutForcedTrack() {
        assertEquals(CaptionChoice.NONE, chosen(off("fr"), "fr", plain("fr"),
                byDefault("fr"), forHardOfHearing("fr")));
    }

    @Test public void settingOffShowsTheForcedTrackOfTheLanguageOfTheSound() {
        assertEquals(2, chosen(off("fr"), "en", plain("en"), forced("fr"), forced("en")));
        assertEquals(1, chosen(off("en"), "fr", plain("en"), forced("fr"), forced("en")));
    }

    @Test public void settingOffShowsAForcedTrackTheViewerReadsWhenNoneIsOfTheSound() {
        assertEquals(1, chosen(off("de", "fr"), "ja", forced("en"), forced("fr")));
        assertEquals(1, chosen(off("de", "fr"), "ja", forced("fr"), forced("de")));
        // The sound does not say its language: the viewer's decides.
        assertEquals(0, chosen(off("fr"), null, forced("fr"), forced("en")));
    }

    @Test public void settingOffShowsAForcedTrackWhenALanguageIsNotSaid() {
        assertEquals(0, chosen(off("fr"), "en", forced(null)));
        assertEquals(0, chosen(off("fr"), null, forced("ja")));
        // One whose language is known to be the sound's still comes first.
        assertEquals(1, chosen(off("fr"), "en", forced(null), forced("en")));
    }

    /** Of two forced tracks nothing else tells apart, the one the stream marks. */
    @Test public void settingOffTakesTheDefaultOfTheStreamAmongEqualForcedTracks() {
        CaptionTrack forcedByDefault = new CaptionTrack("fr", true, true, false, true);
        assertEquals(1, chosen(off("fr"), "fr", forced("fr"), forcedByDefault));
        assertEquals(1, chosen(off("fr"), null, forced(null), new CaptionTrack(null, true,
                true, false, true)));
        assertEquals(0, chosen(off("fr"), "fr", forced("fr"), forced("fr")));
        // Never before one of the language of the sound, nor one the viewer reads better.
        assertEquals(0, chosen(off("fr"), "en", forced("en"), forcedByDefault));
        assertEquals(0, chosen(off("de", "fr"), "ja", forced("de"), forcedByDefault));
        // A track that is not forced stays out, marked or not.
        assertEquals(CaptionChoice.NONE, chosen(off("fr"), "fr", byDefault("fr")));
    }

    /** Its lines would translate into a language nobody here listens to or reads. */
    @Test public void settingOffLeavesAForcedTrackOfALanguageThatIsNobodys() {
        assertEquals(CaptionChoice.NONE, chosen(off("fr"), "ja", forced("en")));
    }

    @Test public void subtitlesThatAreImagesAreNeverChosen() {
        CaptionTrack images = new CaptionTrack("fr", false, true, true, false);
        CaptionTrack forcedImages = new CaptionTrack("fr", true, true, false, false);
        assertEquals(CaptionChoice.NONE, chosen(on("fr"), "fr", images));
        assertEquals(1, chosen(on("fr"), "fr", images, plain("en")));
        assertEquals(CaptionChoice.NONE, chosen(off("fr"), "fr", forcedImages));
    }

    /** The language the setting names, then those of the device, each once. */
    @Test public void theLanguagesOfTheSettingComeBeforeThoseOfTheDevice() {
        assertEquals(on("fr", "en-US", "de-CH"),
                CaptionSetting.of(true, "fr", Arrays.asList("en-US", "de-CH")));
        assertEquals(off("en-US", "fr-CH"),
                CaptionSetting.of(false, "en-US", Arrays.asList("en-US", "fr-CH")));
        // The setting leaves the language to the device.
        assertEquals(on("en-US"), CaptionSetting.of(true, null, Arrays.asList("en-US")));
        assertEquals(on("en-US"), CaptionSetting.of(true, " ", Arrays.asList("en-US")));
    }

    @Test public void theLogSaysWhichTrackWasTakenAndFromWhat() {
        List<CaptionTrack> tracks = Arrays.asList(plain("en"),
                new CaptionTrack("fr", false, true, true, true));
        assertEquals("track 2 of 2 (fr, by default, for the hard of hearing), captions on, "
                + "languages [fr, en-US]", CaptionChoice.said(tracks, 1, on("fr", "en-US")));
        assertEquals("none of 2, captions off, languages [en-US]",
                CaptionChoice.said(tracks, CaptionChoice.NONE, off("en-US")));
    }

    @Test public void twoSettingsThatAskTheSameAreEqual() {
        assertEquals(on("fr", "en"), on("fr", "en"));
        assertFalse(on("fr").equals(off("fr")));
        assertFalse(on("fr", "en").equals(on("en", "fr")));
    }
}
