package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.music.SoundFocus;

/**
 * What a video played from its address has on the device beside its screen: the code of
 * the app from the request of a sender to the media session, run on a thread the test
 * drives, with a player and a session that note what they are told.
 */
public class PresenceTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}
    }, ReceiverLog.NONE, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private final NotingSession session = new NotingSession();
    private final MediaPresenter.Screen screen = new MediaPresenter.Screen() {
        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() {}
    };

    private static final class NotingSession implements Presence.Session {
        /** "open", "close", and what the video did each time the session was told. */
        final List<String> events = new ArrayList<>();
        /** What it was last told; null when closed or told nothing yet. */
        SessionFacts facts;
        boolean open;

        @Override public void open(SessionFacts initial) {
            assertFalse("a session is closed before the next one opens", open);
            assertEquals(PlaybackStatus.LOADING, initial.status);
            open = true;
            facts = initial;
            events.add("open");
        }

        @Override public void say(SessionFacts said) {
            assertTrue("nothing is said to a session that is not open", open);
            facts = said;
            events.add(said.status.toString());
        }

        @Override public void close() {
            open = false;
            facts = null;
            events.add("close");
        }
    }

    @Before public void aSessionThatNotesAndNoHeldStart() {
        presenter.presentOn(session, new SoundFocus.Platform() {
            @Override public boolean request() { return true; }

            @Override public void abandon() {}
        });
        presenter.trial().holdStarts(0);
    }

    private NotingPlayer ask(String location) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                told::add);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    /** A video of 45 s that plays on its screen. */
    private NotingPlayer playing() {
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4");
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        return player;
    }

    /** Lets a video that plays go on for a while, as its player would say. */
    private void play(NotingPlayer player, long millis) {
        for (long passed = 0; passed < millis; passed += 250) {
            player.positionMs += 250;
            thread.pass(250);
        }
    }

    @Test public void theSessionOpensWithTheRequestAndSaysWhatTheVideoDoes() {
        assertFalse(session.open);
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4");
        assertTrue(session.open);
        assertEquals(PlaybackStatus.LOADING, session.facts.status);
        assertEquals(0, session.facts.durationMs);
        assertNull(session.facts.title);

        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(PlaybackStatus.PLAYING, session.facts.status);
        assertEquals(45_000, session.facts.durationMs);
        assertEquals(1.0, session.facts.speed, 0);
        assertEquals(Arrays.asList("open", "PLAYING"), session.events);
    }

    @Test public void aVideoThatPlaysOnTellsItsSessionNothingMore() {
        NotingPlayer player = playing();
        int words = session.events.size();
        play(player, 30_000);
        assertEquals(words, session.events.size());
    }

    @Test public void theSessionReadsTheTitleOnceThePlayerHasReadIt() {
        NotingPlayer player = playing();
        player.reports.onTitle("Big Buck Bunny");
        assertEquals("Big Buck Bunny", session.facts.title);
    }

    @Test public void aPauseAJumpAndAMoveOfTheSenderAreEachToldWithThePlaceTheyLeaveTheVideoAt() {
        NotingPlayer player = playing();
        play(player, 12_000);

        presenter.onViewer(ViewerCommand.PAUSE);
        assertEquals(PlaybackStatus.PAUSED, session.facts.status);
        assertEquals(12_000, session.facts.positionMs);
        assertEquals(0.0, session.facts.speed, 0);

        presenter.onViewer(ViewerCommand.FORWARD);
        assertEquals(PlaybackStatus.PAUSED, session.facts.status);
        assertEquals(22_000, session.facts.positionMs);

        presenter.onRate(1);
        thread.pass(0);
        assertEquals(PlaybackStatus.PLAYING, session.facts.status);

        presenter.onSeek(3);
        thread.pass(0);
        assertEquals(3_000, session.facts.positionMs);
    }

    /** Asked of its player at each look: a player may only learn it once all is loaded. */
    @Test public void theSessionIsToldWhetherTheVideoMayBeMoved() {
        NotingPlayer player = playing();
        assertTrue(session.facts.moves);
        int words = session.events.size();
        player.latestMs = -1;
        play(player, 250);
        assertFalse(session.facts.moves);
        assertEquals(words + 1, session.events.size());
        play(player, 5_000);
        assertEquals(words + 1, session.events.size());
    }

    /**
     * The player of the platform, asked how long a video is before it has loaded it,
     * gives the video up: every video failed within a second of its request.
     */
    @Test public void aPlayerIsAskedNothingOfAVideoItHasNotLoaded() {
        NotingPlayer player = ask("http://192.0.2.1/clip.mp4");
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        thread.pass(5_000);
        presenter.onViewer(ViewerCommand.FORWARD);
        presenter.playbackState();
        assertEquals(0, player.asked);
        assertFalse(session.facts.moves);

        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(session.facts.moves);
    }

    @Test public void aVideoThatWaitsForDataIsSaidToAndWhereItGoesOnFrom() {
        NotingPlayer player = playing();
        play(player, 5_000);
        player.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        assertEquals(PlaybackStatus.LOADING, session.facts.status);
        thread.pass(4_000);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertEquals(PlaybackStatus.PLAYING, session.facts.status);
        assertEquals(5_000, session.facts.positionMs);
    }

    @Test public void theSessionClosesWhenTheVideoEnds() {
        NotingPlayer player = playing();
        player.reports.onEnd();
        assertFalse(session.open);
        assertEquals("close", session.events.get(session.events.size() - 1));
    }

    @Test public void theSessionClosesWhenTheVideoFails() {
        NotingPlayer player = playing();
        player.reports.onError(FailureCause.REFUSED, "its link has expired");
        assertFalse(session.open);
        // Its screen closes at once: a card says why, and no session stays with it.
        assertFalse(presenter.showing());
    }

    @Test public void theSessionClosesWhenTheSenderStopsOrTheViewerDoes() {
        playing();
        presenter.onStop();
        thread.pass(0);
        assertFalse(session.open);

        playing();
        assertTrue(session.open);
        presenter.onViewer(ViewerCommand.STOP);
        assertFalse(session.open);

        playing();
        presenter.detach(screen, true);
        assertFalse(session.open);
    }

    /** The next video has a session of its own: nothing of the one before is left in it. */
    @Test public void aVideoThatReplacesAnotherClosesItsSessionAndOpensItsOwn() {
        NotingPlayer first = playing();
        first.reports.onTitle("First");
        session.events.clear();
        NotingPlayer second = ask("http://192.0.2.1/other.mp4");
        assertEquals(Arrays.asList("close", "open"), session.events);
        assertNull(session.facts.title);
        second.reports.onLoaded(90_000, 1280, 720);
        assertEquals(90_000, session.facts.durationMs);
    }

    /** The track the card of the music names, as its sender said it. */
    private TrackInfo musicTrack = new TrackInfo("Morceau d'essai", "Artiste d'essai", "Album");

    /**
     * The clip of a track heard alone, its viewer gone elsewhere: its session is named as the
     * card of the music names the track, its title and its artist, and, for a track without a
     * title, by the words the card says for it. Seen again, it is named as it names itself.
     * The session said no title nor artist, and the home screen of Google TV showed "Unknown"
     * above the card that named the track.
     */
    @Test public void theClipHeardAloneIsNamedAsTheCardOfTheMusicNamesItsTrack() {
        presenter.nameClipHeardAloneBy(() -> musicTrack, () -> "iPhone d'essai");
        NotingPlayer player = playing();
        assertNull(session.facts.title);
        assertFalse(session.facts.named);

        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true));
        play(player, 250);

        assertTrue(presenter.unseenUnpaused());
        assertEquals(PlaybackStatus.PLAYING, session.facts.status);
        assertEquals("Morceau d'essai", session.facts.title);
        assertEquals("Artiste d'essai", session.facts.artist);
        assertTrue(session.facts.named);
        assertFalse("its artist under its title", session.facts.saysOrigin());

        musicTrack = new TrackInfo("", "", "");
        play(player, 250);
        assertNull(session.facts.title);
        assertNull(session.facts.artist);
        assertTrue("the words of the card for a track without a title", session.facts.named);
        assertTrue("the line of origin of the card, not Unknown", session.facts.saysOrigin());
        assertEquals("iPhone d'essai", session.facts.origin);

        presenter.onAppHome(true, false);
        play(player, 250);
        assertNull(session.facts.title);
        assertNull(session.facts.artist);
        assertFalse(session.facts.named);
        assertFalse(session.facts.saysOrigin());
        assertNull(session.facts.origin);
    }

    /** A video on its screen is named as it names itself, whatever the card of the music says. */
    @Test public void aVideoOnItsScreenIsNotNamedByTheTrackOfTheMusic() {
        presenter.nameClipHeardAloneBy(() -> musicTrack, () -> "iPhone d'essai");
        NotingPlayer player = playing();
        play(player, 1_000);
        assertNull(session.facts.title);
        assertNull(session.facts.artist);
        assertFalse(session.facts.named);
    }

    @Test public void theSessionClosesWhenTheServiceGoesAway() {
        playing();
        presenter.shutdown();
        assertFalse(session.open);
    }
}
