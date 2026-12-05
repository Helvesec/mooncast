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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;

/**
 * A video the player cannot fetch by itself, from what a sender asks to what the player
 * is told: the code of the app, on a thread the test drives, with a player that notes its
 * orders and a relay the test answers for. The relay itself has its own test.
 */
public class SenderVideoTest {
    private static final String ONLY_SENDER = "mlhls://localhost/a1/master.m3u8?token=t";
    private static final String LOCAL = "http://127.0.0.1:40123/0123abcd/0.m3u8";

    /** Relays that open nothing: the test reports for them, as a relay would. */
    private static final class NotingRelays implements Relays {
        final List<String> asked = new ArrayList<>();
        final List<Host> hosts = new ArrayList<>();
        final List<SenderResources> senders = new ArrayList<>();
        int closed;

        @Override public Relay open(String address, SenderResources sender, Host host) {
            return note("open " + address, sender, host);
        }

        @Override public Relay look(String address, SenderResources sender, Host host) {
            return note("look " + address, sender, host);
        }

        private Relay note(String what, SenderResources sender, Host host) {
            asked.add(what);
            senders.add(sender);
            hosts.add(host);
            return () -> closed++;
        }

        Host host() { return hosts.get(hosts.size() - 1); }
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        boolean ended;
        boolean soundOnly;

        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) { soundOnly = sound; }

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }
    }

    /** Why the card was told the video failed; null when it was not. */
    private FailureCause failure;
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final List<String> log = new ArrayList<>();
    private final NotingRelays relays = new NotingRelays();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, relays, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}

        @Override public void sayFailure(FailureCause cause) { failure = cause; }
    }, new ReceiverLog() {
        @Override public void info(String message) { log.add(message); }

        @Override public void warn(String message, Throwable cause) { log.add(message); }
    }, 1920, 1080);
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    /** Stands for the sender of the video; only the relay would ask it for anything. */
    private final SenderResources sender = (address, waitMs) -> {
        throw new AssertionError("the player asks the sender for nothing by itself");
    };

    /**
     * What is tested here is how a video reaches its player. How long a video is first
     * kept on "loading" has its own tests, in {@link HeldStartTest}; these run as a trial
     * that asks for no hold, but for the three at the end, which hold by the rule.
     */
    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    private static PlaybackRequest request(String location, Object... parameters) {
        Map<String, Object> said = new LinkedHashMap<>();
        for (int i = 0; i < parameters.length; i += 2) {
            said.put((String) parameters[i], parameters[i + 1]);
        }
        return new PlaybackRequest(location, 0, 0, 1, said);
    }

    private NotingPlayer play(PlaybackRequest request) {
        presenter.onPlay(request, told::add, sender);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    private NotingScreen screenUp() {
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    @Test public void thisDeviceSaysItPlaysAVideoOnlyItsSenderReads() {
        assertTrue(presenter.playsThroughSender());
    }

    @Test public void aVideoOnlyItsSenderReadsIsLoadedFromTheRelayAndNeverFromItsAddress() {
        NotingPlayer player = play(request(ONLY_SENDER, "muted", true));
        assertEquals(Arrays.asList("open " + ONLY_SENDER), relays.asked);
        assertSame(sender, relays.senders.get(0));
        assertNull("the player is not given an address it cannot fetch", player.location);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        NotingScreen screen = screenUp();

        // What the sender asks meanwhile reaches the player that waits.
        presenter.onMuted(false);
        presenter.onSeek(12.5);
        thread.pass(0);
        assertEquals(1f, player.volume, 0);
        assertEquals(12.5, presenter.playbackState().positionSeconds, 0);

        relays.host().onRelayReady(LOCAL);
        assertEquals(LOCAL, player.location);
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals(12_500, player.positionMs);
        player.reports.onMoved();
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertEquals(1, players.size());

        // The video stops: so does its relay.
        presenter.onStop();
        thread.pass(0);
        assertTrue(player.released);
        assertEquals(1, relays.closed);
        assertTrue(screen.ended);
        // The token of its address is nowhere in the log.
        assertFalse(log.toString(), log.toString().contains("token=t"));
    }

    @Test public void theVideoYouTubeHandsOverFromAnIphoneIsLoadedFromTheRelay() {
        // What the play request of YouTube on an iPhone 18 (iOS 27.2.1) said, measured on
        // 15 November 2026; the name of the video and where it starts are made up.
        String handedOver = "mlhls://localhost/master.m3u8";
        NotingPlayer player = play(new PlaybackRequest(handedOver, 0, 5.14, 1, request(
                handedOver, "mediaType", "streaming", "streamType", 1L, "volume", 1.0,
                "uuid", "00000000-0000-4000-8000-000000000001",
                "referenceRestrictions", 2L, "playbackRestrictions", 0L,
                "mightSupportStorePastisKeyRequests", true, "clientProcName", "YouTube",
                "clientBundleID", "com.google.ios.youtube").parameters));
        assertEquals(Arrays.asList("open " + handedOver), relays.asked);
        assertSame(sender, relays.senders.get(0));
        assertNull("the player is not given an address it cannot fetch", player.location);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        screenUp();

        relays.host().onRelayReady(LOCAL);
        assertEquals(LOCAL, player.location);
        player.reports.onLoaded(600_000, 1920, 1080);
        assertEquals(5_140, player.positionMs);
    }

    @Test public void whenTheSenderGivesNothingTheVideoFailsAndTheScreenCloses() {
        NotingPlayer player = play(request(ONLY_SENDER));
        NotingScreen screen = screenUp();
        relays.host().onRelayFailed(FailureCause.OTHER,
                "its sender did not give the video (timed out)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertNull(player.location);
        assertTrue(player.released);
        assertEquals(1, relays.closed);
        closesAfterSaying(screen, FailureCause.OTHER);
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
        assertTrue(log.toString(), log.toString().contains(
                "cannot be played: its sender did not give the video (timed out)"));

        // What its relay says afterwards reaches nothing.
        relays.host().onRelayReady(LOCAL);
        relays.host().onRelayFailed(FailureCause.OTHER, "again");
        assertNull(player.location);
        assertEquals(2, told.size());
    }

    @Test public void protectedContentFoundWhileTheVideoPlaysEndsItForItsSender() {
        NotingPlayer player = play(request(ONLY_SENDER));
        NotingScreen screen = screenUp();
        relays.host().onRelayReady(LOCAL);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);

        relays.host().onRelayFailed(FailureCause.PROTECTED,
                "its content is protected (METHOD=SAMPLE-AES): it plays on its sender only");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        closesAfterSaying(screen, FailureCause.PROTECTED);
    }

    @Test public void withoutAnythingToAskTheSenderWithTheVideoFailsAtOnce() {
        presenter.onPlay(request(ONLY_SENDER), told::add);
        thread.pass(0);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertNull(players.get(0).location);
        assertTrue(players.get(0).released);
        assertEquals(Arrays.asList(), relays.asked);
    }

    @Test public void aVideoOfTheWebIsLoadedFromItsAddressAndAsksNothingOfTheRelay() {
        NotingPlayer player = play(request("http://192.0.2.1/hls/clip.m3u8"));
        screenUp();
        assertEquals("http://192.0.2.1/hls/clip.m3u8", player.location);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        // An error once it is loaded is the end of it, as it always was.
        thread.pass(5_000);
        assertEquals("a video that loaded is not looked at", Arrays.asList(), relays.asked);
        player.reports.onError(FailureCause.OTHER, "player error 1 (-1004)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertEquals(Arrays.asList(), relays.asked);
    }

    /**
     * What the player of the emulator did with a playlist of the web that names a
     * resource under mlhls://: it asked the web server for that name as for a relative
     * one, twice, got 404, and reported nothing for the 14 s the trial lasted. The video
     * is looked at while its player is still at it.
     */
    @Test public void aVideoOfTheWebSlowToLoadIsLookedAtBesideItsPlayer() {
        NotingPlayer first = play(request("http://192.0.2.1/hls/master.m3u8", "muted", true));
        NotingScreen screen = screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS - 1);
        assertEquals(Arrays.asList(), relays.asked);
        thread.pass(1);
        assertEquals(Arrays.asList("look http://192.0.2.1/hls/master.m3u8"), relays.asked);
        // The player goes on meanwhile: it may only be slow.
        assertFalse(first.released);
        assertEquals(1, players.size());

        relays.host().onRelayReady(LOCAL);
        assertTrue(first.released);
        NotingPlayer second = players.get(1);
        assertEquals(LOCAL, second.location);
        assertEquals(0f, second.volume, 0);
        assertTrue(second.onScreen);
        second.reports.onLoaded(45_000, 1280, 720);
        assertTrue(second.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertFalse(screen.ended);
    }

    @Test public void theRelayReplacementDoesNotStartDecodingPicturesOfAClipHeardAlone() {
        NotingPlayer first = play(request("http://192.0.2.1/hls/master.m3u8"));
        NotingScreen screen = screenUp();
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        presenter.clearDisplay(surface);
        assertFalse(first.picturesNeeded);
        thread.pass(LoadLimits.LOOK_AFTER_MS);

        relays.host().onRelayReady(LOCAL);

        assertTrue(first.released);
        NotingPlayer second = players.get(1);
        assertEquals(LOCAL, second.location);
        assertFalse("already disabled when the relay is loaded", second.picturesAtLoad);
        assertFalse(second.picturesNeeded);
        second.reports.onLoaded(45_000, 1280, 720);
        assertTrue(second.running);
        assertFalse(second.picturesNeeded);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertNull(failure);
    }

    @Test public void aVideoTrackWithoutDecodedDimensionsStillReturnsAsAVideo() {
        NotingPlayer clip = play(request("http://192.0.2.1/clip.mp4"));
        NotingScreen screen = screenUp();
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        presenter.clearDisplay(surface);
        assertFalse(clip.picturesNeeded);

        clip.reports.onVideoTrack();
        clip.reports.onLoaded(45_000, 0, 0);

        assertTrue(clip.running);
        assertTrue(presenter.unseenUnpaused());
        assertFalse(clip.picturesNeeded);
        presenter.onAppHome(true, false);
        NotingScreen again = screenUp();
        assertFalse("available pictures keep the video identity", again.soundOnly);
        assertTrue(clip.picturesNeeded);
        assertTrue(clip.onScreen);
        assertTrue(clip.running);
        assertNull(failure);
    }

    /**
     * The player that replaces a slow one with the relay of the receiver plays at the volume
     * the sender set on its session meanwhile, and the log says each step of that volume.
     */
    @Test public void thePlayerThatReplacesOneKeepsTheVolumeOfTheSession() {
        play(request("http://192.0.2.1/hls/master.m3u8", "volume", 0.5));
        screenUp();
        presenter.onVolume(-20);
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        relays.host().onRelayReady(LOCAL);

        assertEquals(0.05f, players.get(1).volume, 1e-6f);
        assertTrue(log.toString(),
                log.contains("Player: its session is set to -20.0 dB, volume 0.05"));
    }

    @Test public void aLookThatFindsNothingLeavesASlowVideoToItsPlayer() {
        NotingPlayer player = play(request("http://192.0.2.1/slow.mp4"));
        screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        relays.host().onRelayFailed(FailureCause.OTHER,
                "its playlists name nothing only its sender reads");
        assertEquals(1, relays.closed);
        assertFalse(player.released);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);

        // It loads after all, and plays; it is not looked at again, whatever follows.
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        player.reports.onError(FailureCause.OTHER, "player error 1 (-1004)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertEquals(1, relays.asked.size());
    }

    /**
     * The player of the platform goes on asking an address that answers 404 for as long
     * as the video is given to load. The look knows after two seconds: the video is given
     * up then, its sender told, the screen closed.
     */
    @Test public void aVideoTheLookFindsIsNotOnTheWebIsGivenUpAtOnce() {
        NotingPlayer player = play(request("http://192.0.2.1/gone.mp4"));
        NotingScreen screen = screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        relays.host().onNotOnTheWeb(FailureCause.NOT_FOUND,
                "the video is not there: its address answers 404");
        assertTrue(player.released);
        assertEquals(1, relays.closed);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        closesAfterSaying(screen, FailureCause.NOT_FOUND);
        assertTrue(log.toString(), log.stream().anyMatch(line -> line.endsWith(
                "cannot be played: the video is not there: its address answers 404")));
    }

    /** Whatever the web answered the relay, a video its player has loaded plays. */
    @Test public void aVideoThatLoadedWhileTheLookWasToldItIsNotThereIsLeftToItsPlayer() {
        NotingPlayer player = play(request("http://192.0.2.1/there.mp4"));
        screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        player.reports.onLoaded(45_000, 1280, 720);
        relays.host().onNotOnTheWeb(FailureCause.REFUSED,
                "the video is not there: its address answers 403");
        assertFalse(player.released);
        assertTrue(player.running);
        assertEquals(1, relays.closed);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }

    @Test public void aVideoThatLoadsWhileItIsLookedAtIsLeftToItsPlayer() {
        NotingPlayer player = play(request("http://192.0.2.1/hls/master.m3u8"));
        screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);

        relays.host().onRelayReady(LOCAL);
        assertEquals("http://192.0.2.1/hls/master.m3u8", player.location);
        assertFalse(player.released);
        assertEquals(1, players.size());
        assertEquals(1, relays.closed);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }

    @Test public void aPlayerThatGivesUpWhileItsVideoIsLookedAtWaitsForTheLook() {
        NotingPlayer first = play(request("http://192.0.2.1/hls/master.m3u8"));
        NotingScreen screen = screenUp();
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        first.reports.onError(FailureCause.OTHER, "player error 1 (-1004)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);
        assertEquals(1, relays.asked.size());
        assertTrue(first.released);

        // Found: the player made when the first broke loads through the relay.
        relays.host().onRelayReady(LOCAL);
        assertEquals(2, players.size());
        assertEquals(LOCAL, players.get(1).location);
        assertFalse(screen.ended);
    }

    /**
     * A playlist of the web that names what only its sender reads: the player gives up
     * before it has loaded anything, and the video is then read through the relay.
     */
    @Test public void aVideoOfTheWebThePlayerCannotLoadIsLookedAtOnceThroughTheRelay() {
        NotingPlayer first = play(request("http://192.0.2.1/hls/master.m3u8", "muted", true));
        NotingScreen screen = screenUp();
        first.reports.onError(FailureCause.OTHER, "player error 1 (-2147483648)");
        assertEquals(Arrays.asList("look http://192.0.2.1/hls/master.m3u8"), relays.asked);
        assertEquals("the sender is told nothing yet", Arrays.asList(PlaybackStatus.LOADING),
                told);
        assertFalse(screen.ended);
        // The player that broke is replaced by one that has the sound and the screen of
        // the first, and is given nothing to load yet.
        assertTrue(first.released);
        assertEquals(2, players.size());
        NotingPlayer second = players.get(1);
        assertEquals(0f, second.volume, 0);
        assertTrue(second.onScreen);
        assertNull(second.location);

        relays.host().onRelayReady(LOCAL);
        assertEquals(LOCAL, second.location);
        second.reports.onLoaded(45_000, 1280, 720);
        assertTrue(second.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);

        // It is looked at once: the next error is the end of the video.
        second.reports.onError(FailureCause.OTHER, "player error 1 (-1004)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertEquals(1, relays.asked.size());
        assertEquals(1, relays.closed);
        closesAfterSaying(screen, FailureCause.OTHER);
    }

    @Test public void aLookThatFindsNothingLeavesTheVideoFailedAsItsPlayerLeftIt() {
        NotingPlayer first = play(request("http://192.0.2.1/gone.mp4"));
        NotingScreen screen = screenUp();
        first.reports.onError(FailureCause.UNREACHABLE, "player error 1 (-1004)");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);

        relays.host().onRelayFailed(FailureCause.OTHER,
                "its playlists name nothing only its sender reads");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertTrue(players.get(1).released);
        // The screen says why the player gave it up, not what the look did not find.
        closesAfterSaying(screen, FailureCause.UNREACHABLE);
        assertTrue(log.toString(), log.toString().contains(
                "cannot be played: player error 1 (-1004)"));
    }

    @Test public void aVideoThatDoesNotLoadInTimeFailsWhateverItIsReadThrough() {
        NotingPlayer player = play(request(ONLY_SENDER));
        screenUp();
        // The relay never reports: the sender is not left on "loading" for ever.
        thread.pass(30_000);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertEquals(1, relays.closed);
    }

    /**
     * Under a trial that holds every video, a video read through its sender is held on
     * "loading" as any other, and its hold counts from its request: not from the moment
     * its relay is ready, nor from the one it is loaded. The apps that hand over such an
     * address are not held as a rule.
     */
    @Test public void aVideoReadThroughItsSenderIsHeldFromItsRequest() {
        presenter.trial().holdStarts(StartHold.RULE_MS);
        NotingPlayer player = play(request(ONLY_SENDER));
        screenUp();
        thread.pass(400);
        relays.host().onRelayReady(LOCAL);
        thread.pass(300);
        player.reports.onLoaded(45_000, 1280, 720);
        assertFalse("loaded 700 ms after its request: held", player.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING), told);

        thread.pass(StartHold.RULE_MS - 700 - 1);
        assertFalse(player.running);
        thread.pass(1);
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }

    /** The hold adds nothing to a loading that outlasts it: a sender that took 2.5 s. */
    @Test public void aVideoItsSenderWasSlowToGiveStartsOnceItIsLoaded() {
        presenter.trial().holdStarts(StartHold.RULE_MS);
        NotingPlayer player = play(request(ONLY_SENDER));
        screenUp();
        thread.pass(2_500);
        relays.host().onRelayReady(LOCAL);
        assertFalse(player.running);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }

    /**
     * The player made for a video that its first player could not load, and that is then
     * read through the relay, is the player of the same video: the hold of that video is
     * over, and it is not held again.
     */
    @Test public void thePlayerThatLoadsThroughTheRelayAfterALookIsNotHeldAgain() {
        presenter.trial().holdStarts(StartHold.RULE_MS);
        NotingPlayer first = play(request("http://192.0.2.1/hls/master.m3u8"));
        screenUp();
        // Slow to load: the look comes due, after the hold of the video has ended.
        thread.pass(LoadLimits.LOOK_AFTER_MS);
        assertEquals(Arrays.asList("look http://192.0.2.1/hls/master.m3u8"), relays.asked);
        assertFalse(first.running);

        relays.host().onRelayReady(LOCAL);
        assertEquals(2, players.size());
        NotingPlayer second = players.get(1);
        assertEquals(LOCAL, second.location);
        second.reports.onLoaded(45_000, 1280, 720);
        assertTrue(second.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }
    /** The screen closes at once, and the card says why over what it covered. */
    private void closesAfterSaying(NotingScreen screen, FailureCause why) {
        assertEquals(why, failure);
        assertTrue(screen.ended);
    }
}
