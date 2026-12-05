package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * The track of sound that answers the one a sender chose in the player of its device, on
 * tracks such as those of the stream of the bench (sound/master.m3u8).
 */
public class SenderSoundTest {
    private static final List<SoundTrack> BENCH = Arrays.asList(
            new SoundTrack("en", "English", true), new SoundTrack("fr", "Français", true));

    /** What an iPhone took by itself for its sound when it handed a video of YouTube over. */
    private static final MediaSelection.Group AUTOMATIC = new MediaSelection.Group(
            MediaSelection.SOUND, true,
            new MediaSelection.Option(null, "Default", false, false, false, null, 0, -1));

    private static MediaSelection.Group chosen(String language, String name) {
        return new MediaSelection.Group(MediaSelection.SOUND, false,
                MediaSelection.Option.of(language, name));
    }

    /** The player keeps its own choice, held to no track and told to prefer nothing. */
    private static void assertToldNothing(SenderSound.Pick pick) {
        assertEquals(SenderSound.NONE, pick.held);
        assertNull(pick.language);
        assertEquals(List.of(), pick.names);
    }

    @Test public void theTrackInTheLanguageOfTheChoiceIsPlayed() {
        SenderSound.Pick pick = SenderSound.of(BENCH, chosen("fr", "Français"));
        assertEquals(List.of(1), pick.tracks);
        assertEquals(1, pick.held);
        assertEquals("track 2 of 2, chosen by its sender", pick.said(BENCH));
        assertEquals(List.of(0), SenderSound.of(BENCH, chosen("eng", null)).tracks);
    }

    @Test public void theJournalOmitsTheSenderNameOfTheChosenTrack() {
        SenderSound.Pick pick = SenderSound.of(BENCH, chosen("en", "fixture-sender-label"));

        assertEquals(0, pick.held);
        assertFalse("Sender label in the journal", pick.said(BENCH).contains("fixture-sender-label"));
    }

    @Test public void theJournalOmitsTheStreamNameOfTheChosenTrack() {
        List<SoundTrack> tracks = List.of(new SoundTrack("en", "fixture-stream-label", true),
                new SoundTrack("fr", null, true));
        SenderSound.Pick pick = SenderSound.of(tracks, chosen("en", null));

        assertEquals(0, pick.held);
        assertFalse("Stream label in the journal", pick.said(tracks).contains("fixture-stream-label"));
    }

    @Test public void theJournalOmitsTheIdOfTheChosenTrack() {
        MediaSelection.Group group = new MediaSelection.Group(MediaSelection.SOUND, false,
                new MediaSelection.Option("en", null, false, false, false, null, 803104L, -1));
        SenderSound.Pick pick = SenderSound.of(BENCH, group);

        assertEquals(0, pick.held);
        assertFalse("Sender track ID in the journal", pick.said(BENCH).contains("803104"));
    }

    @Test public void amongTracksOfOneLanguageTheNameDecides() {
        List<SoundTrack> two = Arrays.asList(new SoundTrack("en", "English", true),
                new SoundTrack("en", "Commentary", true));
        assertEquals(List.of(1), SenderSound.of(two, chosen("en", "commentary")).tracks);
        assertEquals(List.of(0), SenderSound.of(two, chosen(null, "English")).tracks);
        assertEquals(List.of(1), SenderSound.of(two, chosen(null, "Commentary")).tracks);
        // Its language alone tells neither apart: the player keeps its own.
        assertTrue(SenderSound.of(two, chosen("en", null)).left());
    }

    /**
     * One sound in two qualities and another language, as a stream gives each quality its
     * list of sound under one name: the player is told to prefer the language and the name of
     * those that answer, and keeps its own choice among them. Held to both, it would play the
     * first.
     */
    @Test public void tracksThatAnswerAlikeAreAllLeftToThePlayer() {
        List<SoundTrack> three = Arrays.asList(new SoundTrack("en", "English", true),
                new SoundTrack("en", "English", true), new SoundTrack("fr", "Français", true));
        SenderSound.Pick english = SenderSound.of(three, chosen("en", "English"));
        assertEquals(List.of(0, 1), english.tracks);
        assertEquals("tracks 1, 2 of 3, chosen by its sender", english.said(three));
        assertEquals(SenderSound.NONE, english.held);
        assertEquals("en", english.language);
        assertEquals(List.of("English"), english.names);
        SenderSound.Pick french = SenderSound.of(three, chosen("fr", "Français"));
        assertEquals(List.of(2), french.tracks);
        assertEquals(2, french.held);
        assertNull(french.language);
        assertEquals(List.of(), french.names);
    }

    /**
     * Only what told the tracks that answer apart is preferred: their name as the stream
     * spells it, which the player matches letter for letter, or their language alone.
     */
    @Test public void onlyWhatToldTheTracksApartIsPreferred() {
        List<SoundTrack> byName = Arrays.asList(new SoundTrack(null, "English", true),
                new SoundTrack(null, "English", true), new SoundTrack(null, "Français", true));
        SenderSound.Pick name = SenderSound.of(byName, chosen("de", " english"));
        assertEquals(List.of(0, 1), name.tracks);
        assertEquals(SenderSound.NONE, name.held);
        assertNull(name.language);
        assertEquals(List.of("English"), name.names);
        List<SoundTrack> byLanguage = Arrays.asList(new SoundTrack("en", "Stereo", true),
                new SoundTrack("en", "Surround", true), new SoundTrack("fr", "Stéréo", true));
        SenderSound.Pick language = SenderSound.of(byLanguage, chosen("en", "Original"));
        assertEquals(List.of(0, 1), language.tracks);
        assertEquals(SenderSound.NONE, language.held);
        assertEquals("en", language.language);
        assertEquals(List.of(), language.names);
    }

    /**
     * What an iPhone takes by itself for each video of the application YouTube, on a stream
     * whose two lists of sound are both named "Default": a choice that tells nothing apart
     * changes nothing.
     */
    @Test public void aChoiceEveryTrackAnswersLeavesThePlayerItsOwn() {
        List<SoundTrack> both = Arrays.asList(new SoundTrack(null, "Default", true),
                new SoundTrack(null, "Default", true));
        SenderSound.Pick pick = SenderSound.of(both, AUTOMATIC);
        assertTrue(pick.left());
        assertToldNothing(pick);
        assertEquals("its own choice among 2, every playable track answers its sender's choice",
                pick.said(both));
        List<SoundTrack> sameLanguage = Arrays.asList(new SoundTrack("en", "English", true),
                new SoundTrack("en", "English", true));
        assertTrue(SenderSound.of(sameLanguage, chosen("en", "English")).left());
        // A track it cannot play does not count among those to tell apart.
        List<SoundTrack> oneUnplayable = Arrays.asList(new SoundTrack(null, "Default", true),
                new SoundTrack(null, "Default", false));
        assertTrue(SenderSound.of(oneUnplayable, AUTOMATIC).left());
    }

    @Test public void withoutAChoiceThePlayerKeepsItsOwn() {
        SenderSound.Pick none = SenderSound.of(BENCH, null);
        assertTrue(none.left());
        assertNull(none.why);
        assertToldNothing(none);
        SenderSound.Pick empty = SenderSound.of(BENCH,
                new MediaSelection.Group(MediaSelection.SOUND, false, null));
        assertTrue(empty.left());
        assertNull(empty.why);
    }

    @Test public void aChoiceNoTrackAnswersLeavesThePlayerItsOwn() {
        SenderSound.Pick pick = SenderSound.of(BENCH, chosen("de", "Deutsch"));
        assertTrue(pick.left());
        assertToldNothing(pick);
        assertEquals("its own choice among 2, no track answers its sender's choice",
                pick.said(BENCH));
    }

    /** What the application YouTube on an iPhone said of its sound at the hand-over. */
    @Test public void whatTheSenderTookByItselfAndNamesNoLanguageChangesNothing() {
        assertTrue(SenderSound.of(BENCH, AUTOMATIC).left());
        assertTrue(SenderSound.of(Arrays.asList(new SoundTrack(null, null, true)), AUTOMATIC)
                .left());
    }

    @Test public void aTrackTheDeviceCannotPlayIsNotTaken() {
        List<SoundTrack> unplayable = Arrays.asList(new SoundTrack("fr", "Français", false),
                new SoundTrack("fr", "Français", true), new SoundTrack("en", "English", true));
        assertEquals(List.of(1), SenderSound.of(unplayable, chosen("fr", "Français")).tracks);
        assertTrue(SenderSound.of(unplayable.subList(0, 1), chosen("fr", "Français")).left());
    }
}
