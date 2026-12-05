package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.AirPlayReceiver;
import tv.mooncast.receiver.airplay.MediaSink;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverConfig;
import tv.mooncast.receiver.airplay.ReceiverIdentity;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TimeRange;
import tv.mooncast.receiver.harness.FakeSender;
import tv.mooncast.receiver.harness.PlaybackSender;

/**
 * What the presenter does with the player of the platform and with its screen, from what
 * a sender asks to what the player is told: the code of the app itself, run on a thread
 * the test drives, with a player that notes its orders. The rules each have their own
 * test; here an order that no longer reaches the player, or the screen, fails.
 */
public class MediaPresenterTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final NotingHost host = new NotingHost();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, host, ReceiverLog.NONE, 1920, 1080);
    /** A surface, as far as the presenter looks at it: there or not. */
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    /**
     * What is tested here is what the presenter does with a video that plays. How long a
     * video is first kept on "loading" has its own tests, in {@link HeldStartTest}; these
     * run as a trial that asks for no hold.
     */
    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    private static final class NotingHost implements MediaPresenter.Host {
        int screensAsked;
        /** Each time the host was told that something starts being shown, or nothing is. */
        final List<Boolean> showing = new ArrayList<>();

        @Override public void openMediaScreen() { screensAsked++; }

        /** How many times the receiver core was asked to end what was shown. */
        int viewerLeft;

        @Override public void onViewerLeft() { viewerLeft++; }

        @Override public void onShowing(boolean now) { showing.add(now); }

        /** Why the card was last told a video failed; null when it was not. */
        FailureCause failure;

        @Override public void sayFailure(FailureCause cause) { failure = cause; }

        /** Whether a card can be laid over the other apps: not as a rule here. */
        boolean cardsAllowed;
        /** The card is refused when it is laid all the same, as a window Android turns down. */
        boolean cardRefused;
        /** Every card of a sound laid, the last one last. */
        final List<NotingCard> cards = new ArrayList<>();

        @Override public boolean mayLaySoundCards() { return cardsAllowed; }

        @Override public SoundCard laySoundCard() {
            if (!cardsAllowed || cardRefused) return null;
            NotingCard card = new NotingCard();
            cards.add(card);
            return card;
        }

        NotingCard card() { return cards.get(cards.size() - 1); }

        /** The number of each video the host was told follows the volume of its session. */
        final List<Integer> videoVolumes = new ArrayList<>();

        @Override public void onVideoVolume(int video) { videoVolumes.add(video); }
    }

    private static final class NotingCard implements SoundCard {
        /** What the card was last told; null before any word. */
        Overlay shown;
        int told;
        boolean lifted;

        /** Everything the card was told, in order. */
        final List<Overlay> said = new ArrayList<>();

        @Override public void show(Overlay now) {
            shown = now;
            told++;
            said.add(now);
        }

        @Override public void lift() { lifted = true; }
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        boolean video;
        /** What the screen was last told of a sound without pictures; null before any word. */
        Boolean soundOnly;
        /** What the screen was last told is laid over the video; null before any word. */
        Overlay overlay;
        boolean ended;

        /** As the screen of the app: a video starts without the words of a sound. */
        @Override public void onVideo() {
            video = true;
            soundOnly = null;
            overlay = null;
        }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) { soundOnly = sound; }

        @Override public void onOverlay(Overlay shown) { overlay = shown; }

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }

        /** Each time the screen was told that another card of the app is up, or none is. */
        final List<Boolean> otherCards = new ArrayList<>();

        @Override public void onOtherCard(boolean up) { otherCards.add(up); }
    }

    private static PlaybackRequest request(String location, Object... parameters) {
        Map<String, Object> said = new LinkedHashMap<>();
        for (int i = 0; i < parameters.length; i += 2) {
            said.put((String) parameters[i], parameters[i + 1]);
        }
        return new PlaybackRequest(location, 0, 0, 1, said);
    }

    /** The sender asks for a video; the presenter opens its player on the main thread. */
    private NotingPlayer play(PlaybackRequest request) {
        presenter.onPlay(request, told::add);
        thread.pass(0);
        return players.get(players.size() - 1);
    }

    /** The screen the presenter asked for comes up and offers its surface. */
    private NotingScreen screenUp() {
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    /**
     * What an iPhone sent at 09:46:17: {@code /play} with {@code muted=true}, and 15 ms
     * later {@code setProperty?muted {value=false}}, before the video was loaded. The
     * player kept the volume 0 of the play request.
     */
    @Test public void thePlayerGetsItsSoundBackWhenTheSenderTakesTheSilenceOff() {
        NotingPlayer player = play(request("http://192.0.2.1/hls/clip.m3u8",
                "muted", true, "volume", 1.0));
        assertEquals("http://192.0.2.1/hls/clip.m3u8", player.location);
        assertEquals(0f, player.volume, 0);

        presenter.onMuted(false);
        thread.pass(0);
        assertEquals(1f, player.volume, 0);

        // And while it plays: silenced again, then given back.
        screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        presenter.onMuted(true);
        thread.pass(0);
        assertEquals(0f, player.volume, 0);
        presenter.onMuted(false);
        thread.pass(0);
        assertEquals(1f, player.volume, 0);
        assertTrue(player.running);
    }

    /**
     * The volume keys of an iPhone set the volume of its session; the core passes it on to
     * the video of that sender. The player that plays takes it at once, and goes on.
     */
    @Test public void thePlayerFollowsTheVolumeItsSenderSetsOnItsSession() {
        NotingPlayer player = play(request("http://192.0.2.1/hls/clip.m3u8", "volume", 0.5));
        assertEquals(0.5f, player.volume, 0);
        presenter.onVolume(-20);
        thread.pass(0);
        assertEquals(0.05f, player.volume, 1e-6f);

        screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        presenter.onVolume(-144);
        thread.pass(0);
        assertEquals(0f, player.volume, 0);
        assertPlaysOn(player);
        presenter.onVolume(-6);
        thread.pass(0);
        assertEquals(0.2506f, player.volume, 1e-4f);
        assertPlaysOn(player);

        // The silence of the sender has the last word.
        presenter.onMuted(true);
        thread.pass(0);
        assertEquals(0f, player.volume, 0);
        presenter.onVolume(0);
        thread.pass(0);
        assertEquals(0f, player.volume, 0);
        presenter.onMuted(false);
        thread.pass(0);
        assertEquals(0.5f, player.volume, 0);
        assertPlaysOn(player);
    }

    /**
     * The service shows the volume over the video that follows it, and only over that one:
     * it is told the number of the video each volume reached, which no other video has.
     */
    @Test public void theHostHearsWhichVideoFollowsTheVolumeOfItsSendersSession() {
        presenter.onVolume(-20);
        thread.pass(0);
        assertEquals(List.of(), host.videoVolumes);
        assertEquals(0, presenter.playing());

        play(request("http://192.0.2.1/hls/clip.m3u8"));
        int first = presenter.playing();
        assertNotEquals(0, first);
        presenter.onVolume(-20);
        thread.pass(0);
        assertEquals(List.of(first), host.videoVolumes);

        presenter.onStop();
        thread.pass(0);
        assertEquals(0, presenter.playing());
        presenter.onVolume(-6);
        thread.pass(0);
        assertEquals(List.of(first), host.videoVolumes);

        play(request("http://192.0.2.1/hls/next.m3u8"));
        int second = presenter.playing();
        assertNotEquals(0, second);
        assertNotEquals(first, second);
        presenter.onVolume(-6);
        thread.pass(0);
        assertEquals(List.of(first, second), host.videoVolumes);
    }

    /** The same player plays on, never stopped: the change is heard without a gap. */
    private void assertPlaysOn(NotingPlayer player) {
        assertTrue(player.running);
        assertFalse(player.released);
        assertEquals(1, players.size());
    }

    /** The core tells the volume of the session right after the video, as it starts. */
    @Test public void aVolumeToldRightAfterAVideoIsAskedForIsTheOneItStartsAt() {
        presenter.onPlay(request("http://192.0.2.1/hls/clip.m3u8"), told::add);
        presenter.onVolume(-15);
        thread.pass(0);
        assertEquals(0.17782794f, players.get(0).volume, 1e-6f);
    }

    /** It is for the core to say the volume again for the next video, which it does. */
    @Test public void theNextVideoDoesNotInheritTheVolumeOfTheOneBefore() {
        presenter.onPlay(request("http://192.0.2.1/hls/clip.m3u8"), told::add);
        presenter.onVolume(-15);
        thread.pass(0);
        NotingPlayer next = play(request("http://192.0.2.1/hls/next.m3u8"));
        assertEquals(2, players.size());
        assertEquals(1f, next.volume, 0);
    }

    @Test public void aVolumeWithoutAVideoIsDropped() {
        presenter.onVolume(-10);
        thread.pass(0);
        assertTrue(players.isEmpty());
    }

    /**
     * What the player of an emulator reported for a video 853 wide an iPhone handed over:
     * 805, no decoder for its pictures, after it had started. The sender was left on
     * "playing" and the screen black, with the sound going on.
     */
    @Test public void aVideoWhosePicturesCannotBeDecodedFailsForItsSender() {
        NotingPlayer player = play(request("http://192.0.2.1/trailer_480p.mov"));
        NotingScreen screen = screenUp();
        player.reports.onLoaded(32_995, 853, 480);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertTrue(player.running);

        player.reports.onNews(PlayerNews.of(805), "player info 805, 0");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        assertFalse(player.running);
        closesAfterSaying(screen, FailureCause.UNSUPPORTED);
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
    }

    /**
     * The option of a trial reaches what the sender reads: asked of the presenter, a
     * video is read as loaded whole at the first reading that finds it ready; not asked,
     * it is read as loaded up to what it has played.
     */
    @Test public void aTrialReadsAVideoLoadedWholeAsSoonAsItIsReady() {
        NotingPlayer ordinary = play(request("http://192.0.2.1/clip.mp4"));
        screenUp();
        ordinary.reports.onLoaded(45_000, 1280, 720);
        ordinary.positionMs = 865;
        thread.pass(250);
        PlaybackState read = presenter.playbackState();
        assertTrue(read.readyToPlay);
        assertEquals(new TimeRange(0, 0.865), read.loadedRanges.get(0));
        assertFalse(read.bufferFull);

        presenter.trial().readAsLoaded(true);
        NotingPlayer whole = play(request("http://192.0.2.1/clip.mp4"));
        whole.reports.onLoaded(45_000, 1280, 720);
        whole.positionMs = 865;
        thread.pass(250);
        read = presenter.playbackState();
        assertTrue(read.readyToPlay);
        assertEquals(0.865, read.positionSeconds, 0);
        assertEquals(new TimeRange(0, 45), read.loadedRanges.get(0));
        assertTrue(read.bufferFull);
    }

    @Test public void theSenderReadsTheAcceptedRateAndThePlayersPosition() {
        NotingPlayer player = play(request("https://example.invalid/clip.mp4"));
        screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.positionMs = 7_000;
        presenter.onRate(1.5);
        thread.pass(0);
        assertSenderClock(7, 1.5);

        player.refusesSpeed = true;
        presenter.onRate(2);
        thread.pass(0);
        assertSenderClock(7, 1.5);

        player.positionMs = 7_366;
        thread.pass(250);
        assertSenderClock(7.366, 1.5);

        presenter.onRate(0);
        thread.pass(1_000);
        assertSenderClock(7.366, 0);
    }

    @Test(timeout = 30_000) public void theSendersBarFollowsLocalSpeedChanges()
            throws Exception {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        ReceiverConfig config = ReceiverConfig.builder("Test", ReceiverIdentity.generate())
                .bindAddress(loopback).controlPort(0).mediaPlayback(true).build();
        MediaSink mirror = (MediaSink) Proxy.newProxyInstance(MediaSink.class.getClassLoader(),
                new Class<?>[] {MediaSink.class}, (proxy, method, args) -> {
                    throw new AssertionError("unexpected mirroring call " + method.getName());
                });
        try (AirPlayReceiver receiver = new AirPlayReceiver(config, mirror, presenter)) {
            receiver.start();
            try (FakeSender sender = new FakeSender(loopback.getHostAddress(), receiver.port(),
                    new FakeSender.Options())) {
                PlaybackSender playback = sender.playback();
                playback.play("https://example.invalid/clip.mp4", 0, 0);
                thread.pass(0);
                screenUp();
                NotingPlayer player = players.get(0);
                player.reports.onLoaded(45_000, 1280, 720);

                player.positionMs = 6_100;
                presenter.onVideoSpeed(0.5f);
                assertWireClock(playback, 6.1, 0.5);
                player.positionMs = 6_217;
                thread.pass(250);
                assertWireClock(playback, 6.217, 0.5);

                presenter.onVideoSpeed(2f);
                assertWireClock(playback, 6.217, 2);
                player.positionMs = 6_708;
                thread.pass(250);
                assertWireClock(playback, 6.708, 2);

                playback.rate(0);
                thread.pass(250);
                assertWireClock(playback, 6.708, 0);
            }
        }
    }

    private static void assertWireClock(PlaybackSender playback, double position, double rate)
            throws Exception {
        Map<String, Object> info = playback.playbackInfo();
        assertEquals(true, info.get("readyToPlay"));
        assertEquals(position, info.get("position"));
        assertEquals(rate, info.get("rate"));
        assertArrayEquals(new double[] {45, position}, playback.position(), 0);
    }

    private void assertSenderClock(double position, double rate) {
        PlaybackState read = presenter.playbackState();
        assertTrue(read.readyToPlay);
        assertEquals(position, read.positionSeconds, 0);
        assertEquals(rate, read.rate, 0);
    }

    /**
     * A video whose sound cannot be decoded would play to its end without a sound, its
     * sender told that it plays: it is given up, as one without its pictures is.
     */
    @Test public void aVideoWhoseSoundCannotBeDecodedIsGivenUp() {
        NotingPlayer player = play(request("http://192.0.2.1/clip.mp4"));
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onNews(PlayerNews.of(804), "player info 804, -2147483648");
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.FAILED), told);
        assertTrue(player.released);
        closesAfterSaying(screen, FailureCause.UNSUPPORTED);
        assertSame(PlaybackState.NOT_READY, presenter.playbackState());
    }

    /**
     * The sound of a page of Safari, which an iPhone hands over by its address like a
     * video: the screen that opened for it stayed black for as long as it lasted.
     */
    @Test public void theScreenIsToldThatASoundWithoutPicturesPlays() {
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);
        NotingScreen screen = screenUp();
        assertTrue(screen.video);
        // Nobody knows before it is loaded.
        assertEquals(null, screen.soundOnly);

        player.reports.onLoaded(40_046, 0, 0);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertTrue(player.running);

        // A player that learns of its pictures late takes the words off.
        player.reports.onPictureSize(1280, 720);
        assertEquals(Boolean.FALSE, screen.soundOnly);
    }

    /**
     * A sound a web page hands over is held on "loading" like its videos. The screen said
     * "Playing audio" from the moment the sound was loaded, 39 ms after its request, over
     * 1 to 1.5 s of silence: it is told when the hold ends and the sound starts.
     */
    @Test public void theScreenSaysASoundPlaysOnlyOnceItsHoldIsOver() {
        presenter.trial().holdStarts(StartHold.BY_RULE);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3",
                "clientBundleID", "com.apple.WebKit.GPU"));
        NotingScreen screen = screenUp();
        thread.pass(39);
        player.reports.onLoaded(20_036, 0, 0);
        assertFalse(player.running);
        assertEquals("held: nothing plays yet", null, screen.soundOnly);
        // A screen that opens meanwhile is not told either.
        presenter.detach(screen, false);
        NotingScreen second = screenUp();
        assertEquals(null, second.soundOnly);

        thread.pass(StartHold.RULE_MS - 39 - 1);
        assertEquals(null, second.soundOnly);
        assertFalse(player.running);
        thread.pass(1);
        assertTrue(player.running);
        assertEquals(Boolean.TRUE, second.soundOnly);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
    }

    /** A sound loads in 26 ms; its screen takes longer to open, and must still be told. */
    @Test public void aScreenThatOpensAfterTheSoundLoadedIsToldAsWell() {
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        NotingScreen screen = screenUp();
        assertEquals(Boolean.TRUE, screen.soundOnly);

        // The video that follows on the same screen is told to it as a video, and no
        // word of a sound comes after.
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        assertEquals(null, screen.soundOnly);
        video.reports.onLoaded(45_000, 1280, 720);
        assertEquals(null, screen.soundOnly);
        // And the sound after it is said again.
        NotingPlayer again = play(request("http://192.0.2.1/tone.mp3"));
        again.reports.onLoaded(40_046, 0, 0);
        assertEquals(Boolean.TRUE, screen.soundOnly);
    }

    /**
     * A sound without pictures plays in its card over what is in front, without its screen,
     * which goes: the player runs on without a surface, and its sender reads it as before.
     */
    @Test public void aSoundPlaysInItsCardWithoutItsScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();

        player.reports.onLoaded(40_046, 0, 0);

        assertEquals(1, host.cards.size());
        assertTrue("the screen goes", screen.ended);
        assertEquals("the screen was not told of a sound", null, screen.soundOnly);
        presenter.clearDisplay(surface);
        assertFalse(player.onScreen);
        assertTrue(player.running);
        assertTrue(presenter.showing());
        assertEquals(List.of(true), host.showing);
        Overlay shown = host.card().shown;
        assertTrue(shown.sound);
        assertFalse(shown.paused);
        assertEquals("0:00", shown.played);
        assertEquals("0:40", shown.length);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING), told);
        assertFalse("no screen comes for it", presenter.attach(new NotingScreen()));
    }

    /**
     * An address asks for a loading screen before its tracks are known. A sound then
     * leaves it for its card; the next address asks for a screen of its own at once.
     */
    @Test public void anAddressLoadsOnItsScreenThenASoundLeavesForItsCard() {
        host.cardsAllowed = true;
        NotingPlayer sound = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);
        NotingScreen loading = screenUp();
        assertEquals("shown all the same", List.of(true), host.showing);
        sound.reports.onLoaded(40_046, 0, 0);
        assertEquals(1, host.cards.size());
        assertTrue(sound.running);
        assertEquals(1, host.screensAsked);
        assertTrue(loading.ended);
        presenter.clearDisplay(surface);

        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        assertTrue(host.card().lifted);
        assertEquals(2, host.screensAsked);
        assertFalse(video.running);
        video.reports.onLoaded(45_000, 1280, 720);
        assertEquals(2, host.screensAsked);
        assertFalse("still until a screen shows it", video.running);
        assertTrue(screenUp().video);
        assertTrue(video.running);
        assertEquals(1, host.cards.size());
    }

    /**
     * The screen is requested before preparation, and its arrival limit starts then.
     * Preparation must not restart that limit if the screen still has not arrived.
     */
    @Test public void theScreenArrivalLimitStartsWithTheRequestBeforePreparation() {
        host.cardsAllowed = true;
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        thread.pass(10_000);
        video.reports.onLoaded(45_000, 1280, 720);
        thread.pass(4_999);
        assertFalse(video.released);
        thread.pass(1);
        assertTrue("given up for want of a screen", video.released);
    }

    /**
     * The home screen of the app in front, a sound lays no card over its words: it asks for
     * its screen at once, which says it.
     */
    @Test public void overTheHomeScreenOfTheAppASoundShowsOnItsScreen() {
        host.cardsAllowed = true;
        presenter.onAppHome(true, false);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(40_046, 0, 0);
        assertEquals(0, host.cards.size());
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertFalse(screen.ended);
    }

    /**
     * The screen a sound asked for over the home screen of the app stops that screen, which
     * says it is no longer in front, before the sound is known for one: the sound stays on
     * its screen. It laid its card, the screen went, the home screen came back under the
     * card, then took it to the screen again.
     */
    @Test public void aSoundAskedForOverTheHomeScreenStaysOnItsScreen() {
        host.cardsAllowed = true;
        presenter.onAppHome(true, false);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();
        presenter.onAppHome(false, false);

        player.reports.onLoaded(40_046, 0, 0);

        assertTrue("no card", host.cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertEquals(1, host.screensAsked);

        NotingPlayer next = play(request("http://192.0.2.1/tone.mp3"));
        next.reports.onLoaded(40_046, 0, 0);
        assertTrue("the next sound, on the screen still up, stays on it", host.cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertEquals(1, host.screensAsked);

        presenter.onStop();
        thread.pass(0);
        assertTrue(screen.ended);
        NotingPlayer after = play(request("http://192.0.2.1/tone.mp3"));
        after.reports.onLoaded(40_046, 0, 0);
        assertEquals("a sound with no screen up, the home screen gone, lays its card", 1,
                host.cards.size());
    }

    /**
     * A sound that replaces another on its screen, still up, stays on it, as the one before
     * did: it laid its card, the screen went, the home screen of the app came back under the
     * card, then took it to the screen again. A sound that replaces a video opened where
     * cards are allowed still leaves the screen for its card.
     */
    @Test public void aSoundThatReplacesASoundOnItsScreenStaysOnIt() {
        host.cardsAllowed = true;
        presenter.onAppHome(true, false);
        NotingPlayer first = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();
        first.reports.onLoaded(40_046, 0, 0);
        presenter.onAppHome(false, false);

        NotingPlayer second = play(request("http://192.0.2.1/tone.m4a"));
        second.reports.onLoaded(9_000, 0, 0);
        presenter.onAppHome(true, false);

        assertTrue(host.cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertEquals(1, host.screensAsked);
        assertTrue(second.running);
    }

    /** A sound replacing a video opened where cards are allowed leaves its screen for its card. */
    @Test public void aSoundThatReplacesAVideoOpenedOverOtherAppsLaysItsCard() {
        host.cardsAllowed = true;
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        video.reports.onLoaded(45_000, 1280, 720);
        NotingScreen screen = screenUp();

        NotingPlayer sound = play(request("http://192.0.2.1/tone.mp3"));
        sound.reports.onLoaded(40_046, 0, 0);

        assertEquals(1, host.cards.size());
        assertTrue("its screen goes", screen.ended);
    }

    /**
     * A sound in its card when the home screen of the app comes in front: the card goes,
     * and its screen is asked for, which it has 15 s to come for. The home screen that goes
     * again leaves the sound on its screen.
     */
    @Test public void theHomeScreenOfTheAppTakesASoundFromItsCardToItsScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        NotingCard card = host.card();

        presenter.onAppHome(true, false);
        assertTrue(card.lifted);
        assertEquals(2, host.screensAsked);
        NotingScreen screen = screenUp();
        assertTrue(screen.video);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        presenter.onAppHome(false, false);
        assertEquals(1, host.cards.size());
        assertFalse(screen.ended);
        assertTrue(player.running);
    }

    /**
     * The home screen of the app comes in front while an address still loads: the screen
     * already requested serves the sound too, and no second request is needed.
     */
    @Test public void theHomeScreenKeepsTheScreenAlreadyRequestedForAnAddress() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);

        presenter.onAppHome(true, false);

        assertEquals(1, host.screensAsked);
        NotingScreen screen = screenUp();
        player.reports.onLoaded(40_046, 0, 0);
        assertTrue(host.cards.isEmpty());
        assertEquals(Boolean.TRUE, screen.soundOnly);
    }

    /**
     * The screen of the music of a session in front, a sound handed over by its address lays
     * no card on the large card of that screen: it asks for its screen once it is known for a
     * sound, which covers the screen of the music as a video does. Its card lay there for the
     * whole sound. Hidden under that screen, the screen of the music leaves the sound
     * on it, and the next sound too.
     */
    @Test public void overTheScreenOfTheMusicASoundShowsOnItsScreen() {
        host.cardsAllowed = true;
        presenter.onMusicScreenInFront(true);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals("held for its pictures", 0, host.screensAsked);

        player.reports.onLoaded(40_046, 0, 0);

        assertEquals(1, host.screensAsked);
        assertTrue("no card", host.cards.isEmpty());
        NotingScreen screen = screenUp();
        presenter.onMusicScreenInFront(false);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertFalse(screen.ended);
        NotingPlayer next = play(request("http://192.0.2.1/tone.m4a"));
        next.reports.onLoaded(9_000, 0, 0);
        assertTrue(host.cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(1, host.screensAsked);
    }

    /**
     * The screen of the music in front, the clip of its track handed over: its screen is
     * asked for once its player found pictures, not before. Asked for at once, the black
     * screen of the video lay over the music with its ring for 0.8 to 2.4 s before the first
     * picture, seventeen times at the trial of 18 November 2026, and once for 1.2 s before a
     * clip taken back without a picture. Its screen has its whole time to come from then.
     */
    @Test public void overTheScreenOfTheMusicAClipAsksForItsScreenOnceItHasPictures() {
        host.cardsAllowed = true;
        presenter.onMusicScreenInFront(true);
        NotingPlayer clip = play(request("http://192.0.2.1/clip.mp4"));
        assertEquals(0, host.screensAsked);
        assertEquals("shown all the same", List.of(true), host.showing);
        thread.pass(10_000);
        assertEquals(0, host.screensAsked);

        clip.reports.onLoaded(45_000, 1280, 720);

        assertEquals(1, host.screensAsked);
        thread.pass(14_999);
        assertFalse(clip.released);
        assertTrue(screenUp().video);
        assertTrue(clip.running);
        assertEquals(1, host.screensAsked);
        assertTrue(host.cards.isEmpty());
    }

    /** The same where no card may be laid over the other apps: the music is MoonCast's. */
    @Test public void overTheScreenOfTheMusicAClipWaitsForItsPicturesWithoutTheCardsAsWell() {
        presenter.onMusicScreenInFront(true);
        NotingPlayer clip = play(request("http://192.0.2.1/clip.mp4"));
        assertEquals(0, host.screensAsked);
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, host.screensAsked);
    }

    /** A clip taken back while it loads over the screen of the music opens no screen at all. */
    @Test public void aClipTakenBackWhileItLoadsOverTheMusicOpensNoScreen() {
        host.cardsAllowed = true;
        presenter.onMusicScreenInFront(true);
        NotingPlayer clip = play(request("http://192.0.2.1/clip.mp4"));
        presenter.onStop();
        thread.pass(0);
        clip.reports.onLoaded(45_000, 1280, 720);

        assertEquals(0, host.screensAsked);
        assertEquals(List.of(true, false), host.showing);
        NotingPlayer next = play(request("http://192.0.2.1/clip.mp4"));
        assertEquals("nothing held for the next", 0, host.screensAsked);
        next.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, host.screensAsked);
    }

    /**
     * The screen of the music back in front while a clip is held for its pictures asks for no
     * screen: a clip handed over again a second after the return to the cover, as at 23:06:52
     * of the trial, would open the black screen again.
     */
    @Test public void theScreenOfTheMusicBackInFrontAsksNoScreenHeldForPictures() {
        host.cardsAllowed = true;
        presenter.onMusicScreenInFront(true);
        NotingPlayer first = play(request("http://192.0.2.1/clip.mp4"));
        first.reports.onLoaded(45_000, 1280, 720);
        NotingScreen screen = screenUp();
        presenter.onMusicScreenInFront(false);
        presenter.onStop();
        thread.pass(0);
        assertTrue(screen.ended);
        presenter.onMusicScreenInFront(true);
        host.screensAsked = 0;

        NotingPlayer again = play(request("http://192.0.2.1/clip.mp4"));
        presenter.onMusicScreenInFront(false);
        presenter.onMusicScreenInFront(true);

        assertEquals(0, host.screensAsked);
        again.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, host.screensAsked);
    }

    /**
     * The screen of the music comes in front while a sound plays in its card: the card goes,
     * and the sound asks for its screen, as when the home screen of the app comes in front.
     */
    @Test public void theScreenOfTheMusicTakesASoundFromItsCardToItsScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        NotingCard card = host.card();

        presenter.onMusicScreenInFront(true);

        assertTrue(card.lifted);
        assertEquals(2, host.screensAsked);
        assertEquals(Boolean.TRUE, screenUp().soundOnly);
        assertEquals(1, host.cards.size());
        assertTrue(player.running);
    }

    /**
     * The screen of the music that came in front and went again lets the next sound lay its
     * card after preparation: no test fell if the screen of the music was taken for in front
     * for ever, and no sound was laid in its card after that screen was seen once.
     */
    @Test public void theScreenOfTheMusicGoneASoundLaysItsCardAgain() {
        host.cardsAllowed = true;
        presenter.onMusicScreenInFront(true);
        presenter.onMusicScreenInFront(false);

        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);
        player.reports.onLoaded(40_046, 0, 0);

        assertEquals(1, host.cards.size());
        assertEquals("no further screen for a sound", 1, host.screensAsked);
        assertTrue(player.running);
    }

    /** A sound whose screen never comes after the home screen took its card is given up. */
    @Test public void aSoundTakenFromItsCardWaitsForItsScreenNoLongerThanAVideo() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onAppHome(true, false);
        thread.pass(14_999);
        assertFalse(player.released);
        thread.pass(1);
        assertTrue(player.released);
    }

    /** A card refused when the sound turns out leaves its screen to say it: it is asked for. */
    @Test public void aSoundWhoseCardIsRefusedAsksForItsScreen() {
        host.cardsAllowed = true;
        host.cardRefused = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        assertEquals(1, host.screensAsked);
        player.reports.onLoaded(40_046, 0, 0);
        assertEquals(1, host.screensAsked);
        NotingScreen screen = screenUp();
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertTrue(player.running);
    }

    /** Paused by its sender or through the media session, the card says so; the sender hears it. */
    @Test public void aSoundInItsCardPausesAndGoesOn() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        screenUp();
        player.reports.onLoaded(40_046, 0, 0);
        presenter.clearDisplay(surface);

        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);
        assertFalse(player.running);
        assertTrue(host.card().shown.paused);
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
        presenter.onRate(1);
        thread.pass(0);
        assertTrue(player.running);
        assertFalse(host.card().shown.paused);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
    }

    /**
     * A device that goes to sleep pauses the media session of the app: a sound in its card,
     * which has no screen to end with, ends there, its card lifted and its sender told. It
     * stayed paused, its card laid, while its sender read "paused". Paused awake, it stays.
     */
    @Test public void aSoundInItsCardEndsWhenTheDeviceGoingToSleepPausesIt() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);
        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);
        assertFalse(host.card().lifted);
        assertEquals(0, host.viewerLeft);

        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertTrue(host.card().lifted);
        assertTrue(player.released);
        assertEquals(1, host.viewerLeft);
        assertFalse(presenter.showing());
    }

    /** It waits for no screen: a sound in its card is not given up after the limit of one. */
    @Test public void aSoundInItsCardIsNotGivenUpForWantOfAScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(400_046, 0, 0);
        assertEquals(1, host.cards.size());
        assertTrue(player.running);

        thread.pass(60_000);

        assertFalse(player.released);
        assertTrue(player.running);
        assertFalse(host.card().lifted);
        int told = host.card().told;
        player.positionMs = 61_000;
        thread.pass(1_000);
        assertTrue("the card follows the time", host.card().told > told);
    }

    /** Stopped, ended or replaced, the sound takes its card with it. */
    @Test public void theCardGoesWithItsSound() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onStop();
        thread.pass(0);
        assertTrue(host.card().lifted);
        assertFalse(presenter.showing());
        assertEquals(List.of(true, false), host.showing);

        NotingPlayer second = play(request("http://192.0.2.1/tone.mp3"));
        second.reports.onLoaded(40_046, 0, 0);
        assertEquals(2, host.cards.size());
        second.reports.onEnd();
        assertTrue(host.card().lifted);

        NotingPlayer third = play(request("http://192.0.2.1/tone.mp3"));
        third.reports.onLoaded(40_046, 0, 0);
        int asked = host.screensAsked;
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        assertTrue("a video replaces it", host.card().lifted);
        video.reports.onLoaded(45_000, 1280, 720);
        assertEquals("and has a screen of its own", asked + 1, host.screensAsked);
    }

    /**
     * One card at a time: the card of a code, or of a failure, comes up while a sound plays
     * in its card. The card of the sound lay over the veil and the sentence of the code. It
     * goes meanwhile, and comes back
     * once that card went, saying what plays at once; the sound plays on, without a screen.
     */
    @Test public void theCardOfASoundGoesUnderAnotherCardAndComesBackAfterIt() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        NotingCard first = host.card();

        presenter.onOtherCard(true);
        assertTrue(first.lifted);
        player.positionMs = 2_000;
        thread.pass(2_000);
        assertEquals("none laid under the other card", 1, host.cards.size());
        presenter.onOtherCard(false);

        assertEquals(2, host.cards.size());
        NotingCard back = host.card();
        assertFalse(back.lifted);
        assertTrue(back.shown.sound);
        assertEquals("0:02", back.shown.played);
        assertTrue(player.running);
        assertFalse(player.released);
        assertEquals("the card did not request another screen", 1, host.screensAsked);
        assertEquals(List.of(true), host.showing);
    }

    /**
     * The card of a sound refused as it comes back after another card, the permission taken
     * meanwhile: the sound leaves its card for its screen, asked for once, and lays no card.
     * No test held that branch.
     */
    @Test public void aCardRefusedAsItComesBackLeavesTheSoundToItsScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onOtherCard(true);
        host.cardRefused = true;

        presenter.onOtherCard(false);

        assertEquals(2, host.screensAsked);
        assertEquals(1, host.cards.size());
        NotingScreen screen = screenUp();
        assertEquals(Boolean.TRUE, screen.soundOnly);
        presenter.onOtherCard(true);
        presenter.onOtherCard(false);
        assertEquals("no card laid again", 1, host.cards.size());
        assertEquals(2, host.screensAsked);
    }

    /**
     * The card that comes back after another card says at once what plays, also when it did
     * not move meanwhile, as a sound paused: it came back empty until the sound moved. Held
     * only for a sound that moved meanwhile.
     */
    @Test public void aCardThatComesBackSaysAtOnceAPausedSound() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, true);
        Overlay paused = host.card().shown;
        assertTrue(paused.paused);

        presenter.onOtherCard(true);
        thread.pass(2_000);
        presenter.onOtherCard(false);

        NotingCard back = host.card();
        assertEquals(2, host.cards.size());
        assertEquals(1, back.told);
        assertEquals(paused, back.shown);
    }

    /** The card of the next sound says only that sound, never the words of the one before. */
    @Test public void theCardOfTheNextSoundSaysOnlyThatSound() {
        host.cardsAllowed = true;
        NotingPlayer first = play(request("http://192.0.2.1/tone.mp3"));
        first.reports.onLoaded(40_046, 0, 0);
        first.positionMs = 30_000;
        thread.pass(250);
        assertEquals("0:30", host.card().shown.played);

        NotingPlayer next = play(request("http://192.0.2.1/tone.m4a"));
        next.reports.onLoaded(9_000, 0, 0);

        assertEquals(2, host.cards.size());
        for (Overlay each : host.card().said) assertNotEquals("0:40", each.length);
        assertEquals("0:09", host.card().shown.length);
    }

    /** A sound found while another card is up lays its card once that card went. */
    @Test public void aSoundFoundUnderAnotherCardLaysItsCardAfterIt() {
        host.cardsAllowed = true;
        presenter.onOtherCard(true);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        assertTrue(host.cards.isEmpty());
        assertEquals("no further screen in its place", 1, host.screensAsked);
        assertTrue(player.running);

        presenter.onOtherCard(false);

        assertEquals(1, host.cards.size());
        assertTrue(host.card().shown.sound);
    }

    /**
     * A sound whose card waits under another card is still a sound in its card: the device
     * going to sleep ends it, and its card does not come back after it ended.
     */
    @Test public void aSoundWhoseCardWaitsUnderAnotherCardIsStillInItsCard() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onOtherCard(true);

        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertTrue(player.released);
        assertEquals(1, host.viewerLeft);
        presenter.onOtherCard(false);
        assertEquals(1, host.cards.size());
    }

    /**
     * The home screen of the app comes in front while the card of a sound waits under
     * another card: the sound asks for its screen, as from its card, and no card comes back.
     */
    @Test public void theHomeScreenTakesASoundWhoseCardWaitsToItsScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        presenter.onOtherCard(true);

        presenter.onAppHome(true, false);
        presenter.onOtherCard(false);

        assertEquals(2, host.screensAsked);
        assertEquals(1, host.cards.size());
        assertEquals(Boolean.TRUE, screenUp().soundOnly);
    }

    /**
     * One card at a time on the screen of a sound as well: the card of a code came over the
     * large card in the middle of that screen, whose sides reached past it and whose title
     * was read through it. The screen is told, and lets its card go until that card is gone; the
     * sound plays on its screen meanwhile.
     */
    @Test public void theScreenOfASoundIsToldOfAnotherCardOverIt() {
        presenter.onAppHome(true, false);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();
        player.reports.onLoaded(40_046, 0, 0);

        presenter.onOtherCard(true);
        assertEquals(List.of(true), screen.otherCards);
        presenter.onOtherCard(false);

        assertEquals(List.of(true, false), screen.otherCards);
        assertTrue(host.cards.isEmpty());
        assertFalse(screen.ended);
        assertTrue(player.running);
    }

    /**
     * A screen that attaches under another card is told at once, and so is one whose sound is
     * found under it: it shows no card of the sound until that card is gone. With no other
     * card up a screen is told nothing.
     */
    @Test public void aScreenThatAttachesUnderAnotherCardIsToldAtOnce() {
        presenter.onOtherCard(true);
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();
        assertEquals(List.of(true), screen.otherCards);
        player.reports.onLoaded(40_046, 0, 0);
        assertEquals(Boolean.TRUE, screen.soundOnly);
        assertEquals(List.of(true), screen.otherCards);
        presenter.onOtherCard(false);
        assertEquals(List.of(true, false), screen.otherCards);

        presenter.onStop();
        thread.pass(0);
        play(request("http://192.0.2.1/tone.mp3"));
        assertTrue(screenUp().otherCards.isEmpty());
    }

    /**
     * A video under another card plays on, its screen kept: the screen is told all the same,
     * and moves only the card of a sound, which a video does not show; told whatever plays,
     * it has its card hidden already when a sound is found under that card.
     */
    @Test public void aVideoUnderAnotherCardPlaysOnItsScreen() {
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        NotingScreen screen = screenUp();
        video.reports.onLoaded(45_000, 1280, 720);

        presenter.onOtherCard(true);

        assertEquals(List.of(true), screen.otherCards);
        assertTrue(video.running);
        assertFalse(screen.ended);
        assertFalse("no sound said", Boolean.TRUE.equals(screen.soundOnly));
        assertEquals(1, host.screensAsked);
    }

    /** The other card going while no sound is in a card lays nothing. */
    @Test public void anotherCardGoingLaysNoCardOfASoundForAVideo() {
        host.cardsAllowed = true;
        NotingPlayer video = play(request("http://192.0.2.1/clip.mp4"));
        presenter.onOtherCard(true);
        video.reports.onLoaded(45_000, 1280, 720);
        presenter.onOtherCard(false);
        assertTrue(host.cards.isEmpty());
        assertEquals(1, host.screensAsked);
    }

    /**
     * Pictures that come after the card was laid ask for a screen, which has its time to
     * come: no screen within it, the video is given up, as any video whose screen does not
     * come. Without its limit set again, it waited on for ever, unseen.
     */
    @Test public void picturesAfterTheCardWaitForAScreenNoLongerThanAnyVideo() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/late.mp4"));
        player.reports.onLoaded(40_046, 0, 0);
        thread.pass(20_000);
        assertFalse("a sound in its card waits for no screen", player.released);

        player.reports.onPictureSize(1280, 720);
        thread.pass(14_999);
        assertFalse(player.released);
        thread.pass(1);
        assertTrue(player.released);
        assertEquals(PlaybackStatus.FAILED, told.get(told.size() - 1));
    }

    /**
     * The card is told what is laid over its sound when that changed, not at each look at
     * the player, four times a second.
     */
    @Test public void theCardIsToldOnlyWhatChanged() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        player.reports.onLoaded(40_046, 0, 0);
        int told = host.card().told;
        thread.pass(900);
        assertEquals("nothing moved", told, host.card().told);
        player.positionMs = 1_000;
        thread.pass(250);
        assertEquals(told + 1, host.card().told);
    }

    /** Pictures after all take the card away, and need a screen again. */
    @Test public void picturesAfterAllTakeTheCardAwayAndAskForAScreen() {
        host.cardsAllowed = true;
        NotingPlayer player = play(request("http://192.0.2.1/late.mp4"));
        screenUp();
        player.reports.onLoaded(40_046, 0, 0);
        presenter.clearDisplay(surface);
        assertEquals("the initial loading screen was asked for", 1, host.screensAsked);

        player.reports.onPictureSize(1280, 720);

        assertTrue(host.card().lifted);
        assertEquals("pictures need a screen again", 2, host.screensAsked);
        assertFalse("still until a screen shows it", player.running);
        NotingScreen screen = screenUp();
        assertTrue(screen.video);
        assertTrue(player.running);
    }

    /**
     * Without the permission to display over other apps no card is laid: the screen of the
     * sound stays, and says it.
     */
    @Test public void withoutACardTheScreenSaysTheSound() {
        NotingPlayer player = play(request("http://192.0.2.1/tone.mp3"));
        NotingScreen screen = screenUp();

        player.reports.onLoaded(40_046, 0, 0);

        assertTrue(host.cards.isEmpty());
        assertFalse(screen.ended);
        assertEquals(Boolean.TRUE, screen.soundOnly);
    }

    /**
     * The service keeps the Wi-Fi radio and the processor awake for as long as it is
     * told that something is shown: an end that is not told leaves them held for ever.
     */
    @Test public void theHostIsToldWhenAVideoStartsBeingShownAndEachWayItEnds() {
        play(request("http://192.0.2.1/clip.mp4"));
        assertEquals(Arrays.asList(true), host.showing);
        // The next video of the sender takes the place of the first: still shown.
        NotingPlayer second = play(request("http://192.0.2.1/next.mp4"));
        assertEquals(Arrays.asList(true), host.showing);

        // The sender stops it.
        presenter.onStop();
        thread.pass(0);
        assertEquals(Arrays.asList(true, false), host.showing);
        assertTrue(second.released);

        // The player gives it up: its screen closes at once, and the card says why.
        NotingPlayer failing = play(request("http://192.0.2.1/clip.mp4"));
        NotingScreen saying = screenUp();
        failing.reports.onLoaded(45_000, 1280, 720);
        failing.reports.onNews(PlayerNews.of(805), "player info 805, 0");
        closesAfterSaying(saying, FailureCause.UNSUPPORTED);
        assertEquals(Arrays.asList(true, false, true, false), host.showing);

        // The viewer leaves its screen.
        play(request("http://192.0.2.1/clip.mp4"));
        NotingScreen screen = screenUp();
        presenter.detach(screen, true);
        assertEquals(Arrays.asList(true, false, true, false, true, false), host.showing);

        // The service goes away under it.
        play(request("http://192.0.2.1/clip.mp4"));
        presenter.shutdown();
        assertEquals(Arrays.asList(true, false, true, false, true, false, true, false),
                host.showing);
    }

    /** The screen closes at once, and the card says why over what it covered. */
    private void closesAfterSaying(NotingScreen screen, FailureCause why) {
        assertEquals(why, host.failure);
        assertTrue(screen.ended);
    }
}
