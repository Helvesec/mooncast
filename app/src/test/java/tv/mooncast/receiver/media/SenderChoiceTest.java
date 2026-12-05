package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MediaSelection;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The tracks the sender of a video chose reach the players of that video, and of no other.
 * Run with the presenter of the app and players that only note what they are told.
 */
public class SenderChoiceTest {
    private static final MediaSelection ENGLISH = new MediaSelection(List.of(
            new MediaSelection.Group(MediaSelection.SUBTITLES, false,
                    MediaSelection.Option.of("en", "English"))));

    private final HandRunThread thread = new HandRunThread();
    /** What each player was given to read the choices of its sender from, in order. */
    private final List<SenderTracks> given = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread,
            new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}

                @Override public void onViewerLeft() {}
            }, ReceiverLog.NONE, 1920, 1080, SenderRelay.relays(thread, ReceiverLog.NONE),
            (trial, captions, chosen) -> reports -> {
                given.add(chosen);
                return new NotingPlayer(reports);
            });
    private final List<MediaSelection> heard = new ArrayList<>();
    private final SenderTracks.Reader player = heard::add;

    private void play(String location) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                status -> {});
        thread.pass(0);
    }

    @Test public void theChoiceOfTheSenderReachesThePlayerOfItsVideo() {
        play("http://192.0.2.1/hls/clip.m3u8");
        assertSame(MediaSelection.NONE, given.get(0).read(player));
        presenter.onSelection(ENGLISH);
        thread.pass(0);
        assertEquals(List.of(ENGLISH), heard);
    }

    /** As an iPhone chooses as it hands a video over, and as a slow player is replaced. */
    @Test public void aChoiceMadeBeforeThePlayerIsThereIsKeptForIt() {
        play("http://192.0.2.1/hls/clip.m3u8");
        presenter.onSelection(ENGLISH);
        thread.pass(0);
        assertEquals(ENGLISH, given.get(0).read(player));
    }

    @Test public void theNextVideoStartsWithoutTheChoiceOfTheOneBefore() {
        play("http://192.0.2.1/hls/a.m3u8");
        given.get(0).read(player);
        presenter.onSelection(ENGLISH);
        thread.pass(0);
        play("http://192.0.2.1/hls/b.m3u8");
        assertSame(MediaSelection.NONE, given.get(1).read(heard::add));
        assertEquals(List.of(ENGLISH, MediaSelection.NONE), heard);
    }

    @Test public void explicitIntentAndSessionEndReachTelevisionPreferencesOnTheMainThread() {
        play("https://example.test/a.m3u8");
        TelevisionTracks local = presenter.televisionTracks();
        local.attach(() -> {});
        assertEquals(true, local.choose(local.menu(TelevisionTracks.Kind.SUBTITLES).choices.get(0)));
        assertEquals(true, local.owns(TelevisionTracks.Kind.SUBTITLES));
        presenter.onSelectionRequested(ENGLISH);
        assertEquals(true, local.owns(TelevisionTracks.Kind.SUBTITLES));
        thread.pass(0);
        assertEquals(false, local.owns(TelevisionTracks.Kind.SUBTITLES));
        local.choose(local.menu(TelevisionTracks.Kind.SUBTITLES).choices.get(0));
        presenter.onSessionEnded();
        assertEquals(false, local.owns(TelevisionTracks.Kind.SUBTITLES));
    }

    @Test public void reverseSessionEndDoesNotEndChoicesOfAStillConnectedMusicSession() {
        play("https://example.test/a.m3u8");
        TelevisionTracks local = presenter.televisionTracks();
        local.attach(() -> {});
        local.choose(local.menu(TelevisionTracks.Kind.SUBTITLES).choices.get(0));
        presenter.sessionUnder(() -> false); // the song has reopened
        presenter.sessionConnected(() -> true);
        presenter.onSenderSessionEnded(null);
        thread.pass(0);
        assertEquals(true, local.owns(TelevisionTracks.Kind.SUBTITLES));
        presenter.sessionConnected(() -> false);
        presenter.onSenderSessionEnded(null);
        assertEquals(true, local.owns(TelevisionTracks.Kind.SUBTITLES));
        thread.pass(0);
        assertEquals(false, local.owns(TelevisionTracks.Kind.SUBTITLES));
    }

    @Test public void everyPlayerIsGivenTheSameChoices() {
        play("http://192.0.2.1/hls/a.m3u8");
        play("http://192.0.2.1/hls/b.m3u8");
        assertEquals(2, given.size());
        assertSame(given.get(0), given.get(1));
    }
}
