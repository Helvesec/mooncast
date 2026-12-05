package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/**
 * The subtitles the sender of a video chose in the player of its device go before the
 * caption setting of Android for as long as the video lasts, with a player that only notes
 * what it is told.
 */
public class SenderCaptionTurnTest {
    private final List<Integer> read = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final List<CaptionTrack> shown = new ArrayList<>();
    private final CaptionTurn.Player player = new CaptionTurn.Player() {
        @Override public void read(int track) { read.add(track); }

        @Override public void shows(CaptionTrack track) { shown.add(track); }

        @Override public void said(String words) { logged.add(words); }
    };

    /** English by default, French, and French for the hard of hearing. */
    private static final List<CaptionTrack> BENCH = SenderCaptionsTest.BENCH;

    private static final MediaSelection.Group ENGLISH = new MediaSelection.Group(
            MediaSelection.SUBTITLES, false, MediaSelection.Option.of("en", "English"));
    private static final MediaSelection.Group OFF = new MediaSelection.Group(
            MediaSelection.SUBTITLES, false, null);

    private static CaptionSetting on(String... languages) {
        return new CaptionSetting(true, Arrays.asList(languages));
    }

    private static CaptionSetting off(String... languages) {
        return new CaptionSetting(false, Arrays.asList(languages));
    }

    private int last() {
        return read.get(read.size() - 1);
    }

    @Test public void theChoiceOfTheSenderGoesBeforeTheSetting() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(BENCH, "en");
        assertEquals("the setting: French for the hard of hearing", 2, last());
        turn.chosen(ENGLISH);
        assertEquals(0, last());
        assertEquals("track 1 of 3, chosen by its sender",
                logged.get(logged.size() - 1));
    }

    /** As an iPhone does: it chooses as it hands the video over, before the player is ready. */
    @Test public void aChoiceMadeBeforeThePlayerKnowsItsTracksIsAppliedWhenItDoes() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.chosen(ENGLISH);
        assertEquals(List.of(), logged);
        turn.tracks(BENCH, "en");
        assertEquals(0, last());
        assertEquals(List.of("track 1 of 3, chosen by its sender"), logged);
    }

    /** The track the sender chose is told for the HUD once the player told its tracks. */
    @Test public void theTrackTheSenderChoseIsToldOnceThePlayerToldItsTracks() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.chosen(ENGLISH);
        assertEquals("nothing is told before the tracks", List.of(), shown);
        turn.tracks(BENCH, "en");
        assertEquals(List.of(BENCH.get(0)), shown);
        turn.chosen(OFF);
        assertEquals(2, shown.size());
        assertEquals("none read", null, shown.get(1));
    }

    @Test public void theSameChoiceSaidAgainAsksNothingOfThePlayer() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(BENCH, "en");
        turn.chosen(ENGLISH);
        int asked = read.size();
        turn.chosen(new MediaSelection.Group(MediaSelection.SUBTITLES, false,
                MediaSelection.Option.of("en", "English")));
        assertEquals(asked, read.size());
        assertEquals(2, logged.size());
    }

    @Test public void aChangeOfTheSettingDoesNotUndoTheChoiceOfTheSender() {
        CaptionTurn turn = new CaptionTurn(player, off("fr"));
        turn.tracks(BENCH, "en");
        turn.chosen(OFF);
        assertEquals(CaptionChoice.NONE, last());
        int lines = logged.size();
        turn.asked(on("fr"));
        assertEquals(CaptionChoice.NONE, last());
        assertEquals(lines, logged.size());
    }

    @Test public void withoutAChoiceOfTheSenderTheSettingDecidesAgain() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(BENCH, "en");
        turn.chosen(ENGLISH);
        turn.chosen(null);
        assertEquals(2, last());
        assertEquals("track 3 of 3 (fr, for the hard of hearing), captions on, languages [fr]",
                logged.get(logged.size() - 1));
        // The next video has a turn of its own.
        CaptionTurn next = new CaptionTurn(player, on("fr"));
        next.tracks(BENCH, "en");
        assertEquals(2, last());
    }

    /** The setting of Android would show the forced track: the sender said none. */
    @Test public void turnedOffByTheSenderNothingIsShownNotEvenAForcedTrack() {
        List<CaptionTrack> withForced = Arrays.asList(
                new CaptionTrack("en", "English", false, true, false, false, true),
                new CaptionTrack("en", "English (forced)", true, false, false, false, true));
        CaptionTurn turn = new CaptionTurn(player, off("en"));
        turn.tracks(withForced, "en");
        assertEquals("the setting turned off shows the forced track", 1, last());
        turn.chosen(OFF);
        assertEquals(CaptionChoice.NONE, last());
        assertEquals("none of 2, turned off by its sender", logged.get(logged.size() - 1));
    }

    /** "Else nothing, and the log says so": even of a video without a track of text. */
    @Test public void aChoiceNoTrackAnswersIsSaidEvenOfAVideoWithoutText() {
        CaptionTurn turn = new CaptionTurn(player, on("fr"));
        turn.tracks(Collections.emptyList(), null);
        assertEquals(List.of(), logged);
        turn.chosen(ENGLISH);
        assertEquals(CaptionChoice.NONE, last());
        assertEquals(List.of("none of 0, no track answers its sender's choice"), logged);
    }
}
