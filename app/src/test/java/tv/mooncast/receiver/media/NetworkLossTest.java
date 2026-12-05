package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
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
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * What its sender and its screen are told of a video whose network is lost while it
 * plays: the code of the app, run on a thread the test drives, with a player that notes
 * its orders and a relay the test answers for. Which failure is waited out, for how long,
 * and what the player is told meanwhile have their own tests ({@link NetworkWaitTest},
 * {@link PatientPlayerTest}); here a video that no longer waits, or waits for what it
 * must not, fails.
 */
public class NetworkLossTest {
    private static final String LOST = "media3 error 2001 "
            + "(ERROR_CODE_IO_NETWORK_CONNECTION_FAILED): ConnectException";
    private static final String ONLY_SENDER = "mlhls://localhost/a1/master.m3u8?token=t";
    private static final String LOCAL = "http://127.0.0.1:40123/0123abcd/0.m3u8";

    private static final class NotingScreen implements MediaPresenter.Screen {
        boolean ended;

        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }
    }

    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final List<Relays.Host> relayHosts = new ArrayList<>();
    private int relaysClosed;
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new Relays() {
        @Override public Relay open(String address, SenderResources sender, Host host) {
            relayHosts.add(host);
            return () -> relaysClosed++;
        }

        @Override public Relay look(String address, SenderResources sender, Host host) {
            throw new AssertionError("a video that loaded is not looked at");
        }
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}

        @Override public void sayFailure(FailureCause cause) { failure = cause; }
    }, ReceiverLog.NONE, 1920, 1080);
    /** Why the card was told the video failed; null when it was not. */
    private FailureCause failure;
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private NotingScreen screen;

    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    /** A video of the web that has played for {@code millis}. */
    private NotingPlayer playedFor(long millis) {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        return loadedAndPlayedFor(millis);
    }

    private NotingPlayer loadedAndPlayedFor(long millis) {
        thread.pass(0);
        NotingPlayer player = players.get(players.size() - 1);
        screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        thread.pass(millis);
        player.positionMs = millis;
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        told.clear();
        return player;
    }

    @Test public void theSenderReadsAVideoThatLoadsAndTheScreenStays() {
        NotingPlayer player = playedFor(12_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);

        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        assertFalse(player.released);
        assertNull(failure);
        assertFalse(screen.ended);
        assertTrue(presenter.showing());
        thread.pass(1_000);
        PlaybackState read = presenter.playbackState();
        assertTrue(read.readyToPlay);
        assertEquals("it stands where it stopped", 12.0, read.positionSeconds, 0.0);
        assertEquals(0.0, read.rate, 0.0);
        assertEquals(45.0, read.durationSeconds, 0.0);
    }

    @Test public void theVideoGoesOnWhereItStoppedOnceItsSourceAnswers() {
        NotingPlayer player = playedFor(12_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(1, player.loadedAgain);
        thread.pass(3_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(2, player.loadedAgain);
        thread.pass(600);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");

        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertEquals("the same player, the same address, loaded once", 1, players.size());
        assertEquals(Arrays.asList(), player.moves);
        assertTrue(player.running);
        thread.pass(250);
        PlaybackState read = presenter.playbackState();
        assertEquals(12.0, read.positionSeconds, 0.0);
        assertEquals(1.0, read.rate, 0.0);
        // It plays on, long after the minute of that wait.
        thread.pass(2 * NetworkWait.LASTS_MS);
        assertEquals(2, told.size());
        assertNull(failure);
    }

    @Test public void afterAMinuteTheVideoFailsAsItDidAtOnceBefore() {
        NotingPlayer player = playedFor(12_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.LASTS_MS - 1);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        assertFalse(player.released);
        assertNull(failure);

        thread.pass(1);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
        assertEquals(FailureCause.UNREACHABLE, failure);
        assertTrue("its screen closes at once", screen.ended);
    }

    @Test public void aFailureThatIsNotOfTheNetworkEndsTheVideoAtOnce() {
        NotingPlayer player = playedFor(12_000);
        player.reports.onError(FailureCause.UNSUPPORTED, "media3 error 4003");
        assertEquals(Arrays.asList(PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertEquals(FailureCause.UNSUPPORTED, failure);
        assertEquals(0, player.loadedAgain);
    }

    /** Paused by its sender, it stays paused for its sender while its network is away. */
    @Test public void aPausedVideoWaitsForItsNetworkAsOneThatPlays() {
        NotingPlayer player = playedFor(12_000);
        presenter.onRate(0);
        thread.pass(0);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(1, player.loadedAgain);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PAUSED), told);
    }

    @Test public void aStopOfTheSenderEndsTheWait() {
        NotingPlayer player = playedFor(12_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        presenter.onStop();
        thread.pass(0);
        assertTrue(player.released);
        thread.pass(2 * NetworkWait.LASTS_MS);
        assertEquals(0, player.loadedAgain);
        assertEquals("no failure follows a video its sender stopped",
                Arrays.asList(PlaybackStatus.LOADING), told);
        assertNull(failure);
    }

    // ---- A video read through its sender ----

    private NotingPlayer playedThroughTheRelayFor(long millis) {
        presenter.onPlay(new PlaybackRequest(ONLY_SENDER, 0, 0, 1, Collections.emptyMap()),
                told::add, (address, waitMs) -> {
                    throw new AssertionError("only the relay asks the sender");
                });
        thread.pass(0);
        relayHosts.get(0).onRelayReady(LOCAL);
        return loadedAndPlayedFor(millis);
    }

    @Test public void aVideoReadThroughItsSenderWaitsForItsNetworkTheSameWay() {
        NotingPlayer player = playedThroughTheRelayFor(12_000);
        // A piece on the web is not fetched: the player says so.
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        assertEquals("its relay stays: the player loads through it again", 0, relaysClosed);

        // Told to load again it asks the relay, which cannot read the playlist either.
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(1, player.loadedAgain);
        relayHosts.get(0).onRelayFailed(FailureCause.UNREACHABLE,
                "resource 3 cannot be fetched from the web: timeout");
        assertFalse(player.released);
        assertEquals(0, relaysClosed);
        thread.pass(3_000);
        player.reports.onError(FailureCause.UNREACHABLE, "media3 error 2004: 502");
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(2, player.loadedAgain);
        player.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertEquals(LOCAL, player.location);
    }

    /** The relay fails first, the player still playing what it has: nothing is said yet. */
    @Test public void aRelayThatLosesTheNetworkLeavesTheVideoToItsPlayer() {
        NotingPlayer player = playedThroughTheRelayFor(12_000);
        relayHosts.get(0).onRelayFailed(FailureCause.UNREACHABLE,
                "resource 3 cannot be fetched from the web: timeout");
        assertEquals(Arrays.asList(), told);
        assertFalse(player.released);
        assertEquals(0, relaysClosed);
        assertEquals(0, player.loadedAgain);

        // The player has had enough of asking: from here the minute counts.
        thread.pass(4_000);
        player.reports.onError(FailureCause.UNREACHABLE, "media3 error 2004: 502");
        thread.pass(NetworkWait.LASTS_MS - 1);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        thread.pass(1);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertEquals(1, relaysClosed);
        assertEquals(FailureCause.UNREACHABLE, failure);
    }

    @Test public void whatTheRelaySaysThatIsNotOfTheNetworkEndsTheVideoAtOnceEvenInAWait() {
        NotingPlayer player = playedThroughTheRelayFor(12_000);
        player.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        relayHosts.get(0).onRelayFailed(FailureCause.PROTECTED,
                "its content is protected (METHOD=SAMPLE-AES): it plays on its sender only");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertEquals(1, relaysClosed);
        assertEquals(FailureCause.PROTECTED, failure);
    }

    /** Before it is loaded nothing is waited for: its sender takes the video back. */
    @Test public void aRelayThatFailsBeforeTheVideoIsLoadedEndsIt() {
        presenter.onPlay(new PlaybackRequest(ONLY_SENDER, 0, 0, 1, Collections.emptyMap()),
                told::add, (address, waitMs) -> {
                    throw new AssertionError("only the relay asks the sender");
                });
        thread.pass(0);
        relayHosts.get(0).onRelayFailed(FailureCause.UNREACHABLE,
                "the video cannot be fetched from the web: timeout");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
    }
}
