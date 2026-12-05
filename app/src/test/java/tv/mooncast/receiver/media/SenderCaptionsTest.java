package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * The track of text that answers the subtitles a sender chose in the player of its device,
 * on tracks such as those of the stream of the bench (captions/master.m3u8).
 */
public class SenderCaptionsTest {
    /** English by default, French, and French for the hard of hearing. */
    static final List<CaptionTrack> BENCH = Arrays.asList(
            new CaptionTrack("en", "English", false, true, false, false, true),
            new CaptionTrack("fr", "Français", false, false, false, false, true),
            new CaptionTrack("fr", "Français (SDH)", false, false, true, false, true));

    private static MediaSelection.Group chosen(MediaSelection.Option option) {
        return new MediaSelection.Group(MediaSelection.SUBTITLES, false, option);
    }

    private static int pick(List<CaptionTrack> tracks, MediaSelection.Option option) {
        return SenderCaptions.of(tracks, chosen(option)).track;
    }

    private static MediaSelection.Option closedCaptions(String language, String name) {
        return new MediaSelection.Option(language, name, true, false, false, null, 1, -1);
    }

    private static MediaSelection.Option translated(String into, String from) {
        return new MediaSelection.Option(into, null, false, false, true, from, 102, 2);
    }

    @Test public void theTrackInTheLanguageOfTheChoiceIsTaken() {
        assertEquals(0, pick(BENCH, MediaSelection.Option.of("en", "English")));
        assertEquals(1, pick(BENCH, MediaSelection.Option.of("fra", null)));
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(MediaSelection.Option.of("en", "English")));
        assertEquals("track 1 of 3, chosen by its sender", pick.said(BENCH));
    }

    @Test public void theJournalOmitsTheNameOfTheChosenTrack() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(MediaSelection.Option.of("en", "fixture-sender-label")));

        assertEquals(0, pick.track);
        assertFalse("Sender label in the journal", pick.said(BENCH).contains("fixture-sender-label"));
    }

    @Test public void theJournalOmitsTheIdOfTheChosenTrack() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(new MediaSelection.Option("en", null, false, false, false, null, 803104L,
                        -1)));

        assertEquals(0, pick.track);
        assertFalse("Sender track ID in the journal", pick.said(BENCH).contains("803104"));
    }

    @Test public void theJournalOmitsSenderTextFromTranslatedTrackLanguages() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(translated("fixture-language-label", "en-fixture-language-label")));

        assertEquals(0, pick.track);
        assertFalse("Sender language field in the journal",
                pick.said(BENCH).contains("fixture-language-label"));
    }

    @Test public void amongTracksOfOneLanguageTheNameDecides() {
        assertEquals(2, pick(BENCH, MediaSelection.Option.of("fr", "Français (SDH)")));
        assertEquals(2, pick(BENCH, MediaSelection.Option.of("fr", "français (sdh)")));
        assertEquals(1, pick(BENCH, MediaSelection.Option.of("fr", "Français")));
    }

    @Test public void theNameAloneFindsATrackWhoseLanguageIsNotSaid() {
        List<CaptionTrack> unsaid = Arrays.asList(
                new CaptionTrack(null, "Commentary", false, false, false, false, true),
                new CaptionTrack(null, "Director", false, false, false, false, true));
        assertEquals(1, pick(unsaid, MediaSelection.Option.of(null, "Director")));
        assertEquals(1, pick(unsaid, MediaSelection.Option.of("en", "Director")));
    }

    @Test public void closedCaptionsAreTheTrackThePicturesCarry() {
        List<CaptionTrack> both = Arrays.asList(
                new CaptionTrack("en", "English", false, false, false, false, true),
                new CaptionTrack("en", "English", false, false, true, true, true));
        assertEquals(1, pick(both, closedCaptions("en", "English")));
        assertEquals(0, pick(both, MediaSelection.Option.of("en", "English")));
        SenderCaptions.Pick pick = SenderCaptions.of(both, chosen(closedCaptions("en", "English")));
        assertEquals("track 2 of 2, the closed captions its sender chose", pick.said(both));
        // Of two, the one of the language chosen.
        List<CaptionTrack> two = Arrays.asList(
                new CaptionTrack("es", null, false, false, true, true, true),
                new CaptionTrack("en", null, false, false, true, true, true));
        assertEquals(1, pick(two, closedCaptions("en", "English")));
        assertEquals(0, pick(two, closedCaptions("de", null)));
    }

    /**
     * In the order media3 gives the tracks of a stream such as the one an iPhone plays,
     * closed captions "English" before subtitles "English" of the same language: a choice
     * of subtitles does not take the closed captions, nor do translated ones.
     */
    @Test public void closedCaptionsTheyComeFirstAreTakenOnlyForThemselves() {
        List<CaptionTrack> asMedia3 = Arrays.asList(
                new CaptionTrack("en", "English", false, false, true, true, true),
                new CaptionTrack("en", "English", false, false, false, false, true),
                new CaptionTrack("fr", "Français", false, false, false, false, true));
        assertEquals(1, pick(asMedia3, MediaSelection.Option.of("en", "English")));
        assertEquals(1, pick(asMedia3, translated("fr-FR", "en")));
        assertEquals(0, pick(asMedia3, closedCaptions("en", "English")));
        assertEquals(2, pick(asMedia3, MediaSelection.Option.of("fr", "Français")));
    }

    @Test public void closedCaptionsThePlayerDoesNotReadShowNothing() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(closedCaptions("en", "English")));
        assertEquals(CaptionChoice.NONE, pick.track);
        assertEquals("none of 3, the closed captions its sender chose are no track the player"
                + " reads", pick.said(BENCH));
        List<CaptionTrack> unread = Arrays.asList(
                new CaptionTrack("en", null, false, false, true, true, false));
        assertEquals(CaptionChoice.NONE, pick(unread, closedCaptions("en", null)));
    }

    /**
     * Turned off, nothing is shown, not even forced lines: a sender that wants those alone
     * says so with an option of its own.
     */
    @Test public void noneOfTheGroupShowsNothingNotEvenAForcedTrack() {
        List<CaptionTrack> withForced = Arrays.asList(
                new CaptionTrack("en", "English", false, true, false, false, true),
                new CaptionTrack("en", "English (forced)", true, false, false, false, true));
        SenderCaptions.Pick none = SenderCaptions.of(withForced, chosen(null));
        assertEquals(CaptionChoice.NONE, none.track);
        assertEquals("none of 2, turned off by its sender", none.said(withForced));
        assertEquals(1, pick(withForced, new MediaSelection.Option("en", null, false, true,
                false, null, -1, -1)));
    }

    /** The phone translates into French: the English it translates from is shown. */
    @Test public void translatedSubtitlesShowTheTrackTheyAreTranslatedFrom() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH, chosen(translated("fr-FR", "en")));
        assertEquals(0, pick.track);
        assertEquals("track 1 of 3, the track its sender translates from is shown", pick.said(BENCH));
        SenderCaptions.Pick none = SenderCaptions.of(BENCH, chosen(translated("fr-FR", "de")));
        assertEquals(CaptionChoice.NONE, none.track);
        assertEquals("none of 3, the track its sender translates from is unavailable",
                none.said(BENCH));
        assertEquals(CaptionChoice.NONE, pick(BENCH, translated("fr-FR", null)));
    }

    @Test public void aChoiceNoTrackAnswersShowsNothing() {
        SenderCaptions.Pick pick = SenderCaptions.of(BENCH,
                chosen(MediaSelection.Option.of("de", "Deutsch")));
        assertEquals(CaptionChoice.NONE, pick.track);
        assertEquals("none of 3, no track answers its sender's choice", pick.said(BENCH));
    }

    @Test public void subtitlesThatAreImagesAreNeverTaken() {
        List<CaptionTrack> images = Arrays.asList(
                new CaptionTrack("en", "English", false, false, false, false, false),
                new CaptionTrack("en", "English", false, false, false, false, true));
        assertEquals(1, pick(images, MediaSelection.Option.of("en", "English")));
        assertEquals(1, pick(images, translated("fr", "en")));
        assertEquals(CaptionChoice.NONE, pick(images.subList(0, 1),
                MediaSelection.Option.of("en", "English")));
    }

    @Test public void aTrackOfForcedLinesIsNotTakenForTheWholeOne() {
        List<CaptionTrack> forcedFirst = Arrays.asList(
                new CaptionTrack("fr", null, true, false, false, false, true),
                new CaptionTrack("fr", null, false, false, false, false, true));
        assertEquals(1, pick(forcedFirst, MediaSelection.Option.of("fr", null)));
        assertEquals(0, pick(forcedFirst, new MediaSelection.Option("fr", null, false, true,
                false, null, -1, -1)));
        assertEquals(1, pick(forcedFirst, translated("de", "fr")));
    }
}
