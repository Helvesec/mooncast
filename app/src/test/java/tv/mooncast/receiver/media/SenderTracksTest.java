package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;

/** What the sender of a video chose among its tracks, as its players hear it. */
public class SenderTracksTest {
    private static final MediaSelection ENGLISH = new MediaSelection(List.of(
            new MediaSelection.Group(MediaSelection.SUBTITLES, false,
                    MediaSelection.Option.of("en", "English"))));
    private static final MediaSelection OFF = new MediaSelection(List.of(
            new MediaSelection.Group(MediaSelection.SUBTITLES, false, null)));

    private final SenderTracks tracks = new SenderTracks();
    private final List<MediaSelection> heard = new ArrayList<>();
    private final SenderTracks.Reader player = heard::add;

    @Test public void aReaderIsToldWhatIsChosenFromThenOn() {
        assertSame(MediaSelection.NONE, tracks.read(player));
        tracks.say(ENGLISH);
        tracks.say(OFF);
        assertEquals(List.of(ENGLISH, OFF), heard);
    }

    /** As the player of a video an iPhone chose for as it handed it over. */
    @Test public void aReaderThatComesLaterReadsWhatWasChosen() {
        tracks.say(ENGLISH);
        assertEquals(ENGLISH, tracks.read(player));
        assertEquals(List.of(), heard);
    }

    @Test public void theSameChoiceIsToldOnce() {
        tracks.read(player);
        tracks.say(ENGLISH);
        tracks.say(new MediaSelection(ENGLISH.groups));
        assertEquals(List.of(ENGLISH), heard);
    }

    @Test public void aReaderThatLeftIsToldNothing() {
        tracks.read(player);
        tracks.leave(player);
        tracks.say(ENGLISH);
        assertEquals(List.of(), heard);
    }

    @Test public void forgettingTellsThatNothingIsChosen() {
        tracks.read(player);
        tracks.say(ENGLISH);
        tracks.forget();
        assertEquals(List.of(ENGLISH, MediaSelection.NONE), heard);
        assertSame(MediaSelection.NONE, tracks.read(heard::add));
    }
}
