package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * The track of text a player reads follows the caption setting of Android while its
 * video plays, with a player that only notes what it is told.
 */
public class CaptionTurnTest {
    private final List<Integer> read = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final List<CaptionTrack> shown = new ArrayList<>();
    private final CaptionTurn.Player player = new CaptionTurn.Player() {
        @Override public void read(int track) { read.add(track); }

        @Override public void shows(CaptionTrack track) { shown.add(track); }

        @Override public void said(String words) { logged.add(words); }
    };

    private static final List<CaptionTrack> ENGLISH_FRENCH_AND_FORCED = Arrays.asList(
            new CaptionTrack("en", false, true, false, true),
            new CaptionTrack("fr", false, false, false, true),
            new CaptionTrack("fr", true, false, false, true));

    private static CaptionSetting on(String... languages) {
        return new CaptionSetting(true, Arrays.asList(languages));
    }

    private static CaptionSetting off(String... languages) {
        return new CaptionSetting(false, Arrays.asList(languages));
    }

    private int last() {
        return read.get(read.size() - 1);
    }

    @Test public void theTrackIsChosenOnceThePlayerSaysWhichTheVideoHas() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        assertEquals(Arrays.asList(), read);
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, "fr");
        assertEquals(Arrays.asList(1), read);
        assertEquals(Arrays.asList("track 2 of 3 (fr), captions on, languages [fr]"), logged);
    }

    @Test public void theJournalOmitsUnrecognizedTrackLanguages() {
        for (String language : List.of("fixture-language", "zz", "qaa", "x-fixture", "und",
                "\u212A\u212A")) {
            CaptionTrack track = new CaptionTrack(language, false, false, false, true);
            CaptionTurn turn = new CaptionTurn(player, on("fr"));
            turn.tracks(List.of(track), null);

            assertEquals(0, last());
            assertEquals(track, shown.get(shown.size() - 1));
            assertEquals(read.size(), logged.size());
            assertEquals(language, "its captions: track 1 of 1 (no language said), captions on, "
                            + "languages [fr]",
                    PlayerNews.CAPTIONS.logged(logged.get(logged.size() - 1)));
        }
    }

    @Test public void theJournalKeepsOnlyTheRecognizedPrimaryTrackLanguage() {
        CaptionTrack track = new CaptionTrack("FRA-CA-x-fixture", false, false, false, true);
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(List.of(ENGLISH_FRENCH_AND_FORCED.get(0), track), null);

        assertEquals(1, last());
        assertEquals(List.of(track), shown);
        assertEquals("its captions: track 2 of 2 (fr), captions on, languages [fr]",
                PlayerNews.CAPTIONS.logged(logged.get(0)));
    }

    /**
     * The track read is told for the HUD each time it is chosen, or that none is, but never
     * before the player told its tracks: nothing is known then of what it reads.
     */
    @Test public void theTrackReadIsToldOnlyOnceThePlayerToldItsTracks() {
        CaptionTurn turn = new CaptionTurn(player, off("fr"));
        turn.asked(on("fr"));
        assertEquals("nothing is told before the tracks", Arrays.asList(), shown);
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, "fr");
        assertEquals(Arrays.asList(ENGLISH_FRENCH_AND_FORCED.get(1)), shown);
        turn.asked(off("fr"));
        assertEquals("the forced track", ENGLISH_FRENCH_AND_FORCED.get(2), shown.get(1));
        turn.tracks(ENGLISH_FRENCH_AND_FORCED.subList(0, 2), "fr");
        assertEquals("none read", 3, shown.size());
        assertEquals(null, shown.get(2));
    }

    /** In the middle of a video: nothing is loaded again, the player is told another track. */
    @Test public void aChangeOfTheSettingWhileTheVideoPlaysIsAppliedAtOnce() {
        CaptionTurn turn = new CaptionTurn(player, off("fr"));
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, "fr");
        assertEquals("off: the forced track", 2, last());

        turn.asked(on("fr"));
        assertEquals("on: the whole track in French", 1, last());

        turn.asked(on("en", "fr"));
        assertEquals("another language", 0, last());

        turn.asked(off("en", "fr"));
        assertEquals("off again: the forced track", 2, last());
        assertEquals(4, logged.size());
        assertTrue(logged.get(3), logged.get(3).startsWith("track 3 of 3 (fr, forced), "));
    }

    @Test public void turnedOffWithoutAForcedTrackThePlayerReadsNone() {
        CaptionTurn turn = new CaptionTurn(player, on("en"));
        turn.tracks(ENGLISH_FRENCH_AND_FORCED.subList(0, 2), null);
        assertEquals(0, last());
        turn.asked(off("en"));
        assertEquals(CaptionChoice.NONE, last());
        assertEquals("none of 2, captions off, languages [en]", logged.get(1));
    }

    /** A system that tells of a change that changed nothing is not passed on. */
    @Test public void theSameSettingToldAgainAsksNothingOfThePlayer() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, null);
        turn.asked(on("fr"));
        assertEquals(Arrays.asList(1), read);
        assertEquals(1, logged.size());
    }

    /**
     * The player says its tracks again when it took the one it was told, and when they
     * are no longer the same ones: it is told the choice each time, the log once.
     */
    @Test public void tracksToldAgainAreChosenAmongAgainAndLoggedOncePerChange() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, null);
        turn.tracks(ENGLISH_FRENCH_AND_FORCED, null);
        assertEquals(Arrays.asList(1, 1), read);
        assertEquals(1, logged.size());
        // Other tracks, as a stream that goes on to another programme has.
        turn.tracks(ENGLISH_FRENCH_AND_FORCED.subList(0, 1), null);
        assertEquals(Arrays.asList(1, 1, 0), read);
        assertEquals(2, logged.size());
    }

    /** The sound may be chosen after the text was: the forced track follows it. */
    @Test public void theLanguageOfTheSoundIsTakenAsItIsToldLast() {
        List<CaptionTrack> forced = Arrays.asList(
                new CaptionTrack("en", true, false, false, true),
                new CaptionTrack("fr", true, false, false, true));
        CaptionTurn turn = new CaptionTurn(player, off("de"));
        turn.tracks(forced, "en");
        assertEquals(0, last());
        turn.tracks(forced, "fr");
        assertEquals(1, last());
    }

    /** It plays as it did before there were captions: no track, and no line in the log. */
    @Test public void aVideoWithoutTextReadsNoneAndIsNoNews() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(Collections.emptyList(), "fr");
        turn.asked(off("fr"));
        turn.asked(on("en"));
        assertEquals(Arrays.asList(CaptionChoice.NONE, CaptionChoice.NONE, CaptionChoice.NONE),
                read);
        assertEquals(Arrays.asList(), logged);
    }

    /** What the player goes on doing with its list changes nothing of the choice. */
    @Test public void theTracksAreKeptAsTheyWereTold() {
        List<CaptionTrack> told = new ArrayList<>(ENGLISH_FRENCH_AND_FORCED);
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(told, null);
        told.clear();
        turn.asked(on("en"));
        assertEquals(0, last());
    }
}
