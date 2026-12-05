package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * Which of the app's two players a video gets: media3 as a rule, the player of the
 * platform when a bench asks for it. Run with the presenter of the app and players that
 * only note what they are told.
 */
public class PlayerEngineTest {
    private final HandRunThread thread = new HandRunThread();
    /** The engine each player was asked from, in order. */
    private final List<PlayerEngine> asked = new ArrayList<>();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<CaptionBoard> boards = new ArrayList<>();
    /** Whether each player was asked for a device taken for one of little memory. */
    private final List<Boolean> littleMemory = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread,
            new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}

                @Override public void onViewerLeft() {}
            }, ReceiverLog.NONE, 1920, 1080, SenderRelay.relays(thread, ReceiverLog.NONE),
            (trial, captions, chosen) -> reports -> {
                asked.add(trial.engine());
                littleMemory.add(trial.littleMemory());
                boards.add(captions);
                NotingPlayer made = new NotingPlayer(reports);
                players.add(made);
                return made;
            });

    private void play(String location) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                status -> {});
        thread.pass(0);
    }

    @Test public void aVideoIsPlayedByMedia3AsARule() {
        assertSame(PlayerEngine.MEDIA3, PlayerEngine.BY_RULE);
        play("http://192.0.2.1/clip.mp4");
        assertEquals(Arrays.asList(PlayerEngine.MEDIA3), asked);
        assertEquals("http://192.0.2.1/clip.mp4", players.get(0).location);
    }

    @Test public void aBenchHasTheNextVideosPlayedByThePlatformAndBackAgain() {
        presenter.trial().playWith(PlayerEngine.PLATFORM);
        play("http://192.0.2.1/clip.mp4");
        assertEquals(Arrays.asList(PlayerEngine.PLATFORM), asked);

        // The video that plays keeps its player; the next one gets the engine asked for.
        presenter.trial().playWith(PlayerEngine.MEDIA3);
        assertEquals(1, players.size());
        assertFalse(players.get(0).released);
        play("http://192.0.2.1/hls/clip.m3u8");
        assertEquals(Arrays.asList(PlayerEngine.PLATFORM, PlayerEngine.MEDIA3), asked);
        assertTrue(players.get(0).released);
    }

    /** What a trial asks of the memory of the device reaches whoever makes the players. */
    @Test public void whoeverMakesThePlayersHearsThatTheDeviceIsTakenForOneOfLittleMemory() {
        play("http://192.0.2.1/clip.mp4");
        assertEquals(Arrays.asList(false), littleMemory);
        presenter.trial().littleMemory(true);
        play("http://192.0.2.1/clip.mp4");
        assertEquals(Arrays.asList(false, true), littleMemory);
    }

    /** One board for every video: the screen reads the one the player writes on. */
    @Test public void everyPlayerIsGivenTheBoardTheScreenReadsItsCaptionsFrom() {
        play("http://192.0.2.1/clip.mp4");
        play("http://192.0.2.1/hls/clip.m3u8");
        assertEquals(2, boards.size());
        assertSame(presenter.captions(), boards.get(0));
        assertSame(presenter.captions(), boards.get(1));
    }

    @Test public void aBenchNamesAnEngineByOneOfTwoWords() {
        assertSame(PlayerEngine.MEDIA3, PlayerEngine.named("media3"));
        assertSame(PlayerEngine.PLATFORM, PlayerEngine.named("platform"));
        assertNull(PlayerEngine.named("Media3"));
        assertNull(PlayerEngine.named(null));
        assertEquals("media3", PlayerEngine.MEDIA3.toString());
        assertEquals("the player of the platform", PlayerEngine.PLATFORM.toString());
    }
}
