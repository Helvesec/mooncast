package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TestPhotos;

/**
 * One video after another, as X hands them over when its viewer swipes: the sender takes each
 * back 145 to 504 ms before it asks for the next (trial of 20 November 2026). The screen of the
 * one taken back is kept for the next ({@link KeptScreen}); the code of the app from the core
 * to the screen, on a thread the test drives.
 *
 * <p>Seen on the television before this was written: the screen closed at each video, Android
 * showed the launcher 0.55 to 1.30 s, the card of the music came and went over it, and a new
 * screen opened for the next.
 */
public class FollowingVideoTest {
    private final HandRunThread thread = new HandRunThread();
    /** One permit for each photo that was read and waits on the main thread to be shown. */
    private final Semaphore read = new Semaphore(0);
    private final MainThread main = new MainThread() {
        @Override public synchronized void post(Runnable task) {
            thread.post(task);
            if (Thread.currentThread().getName().equals("photo-decode")) read.release();
        }

        @Override public synchronized void postDelayed(Runnable task, long delayMs) {
            thread.postDelayed(task, delayMs);
        }

        @Override public synchronized void removeCallbacks(Runnable task) {
            thread.removeCallbacks(task);
        }

        @Override public synchronized long nowMs() { return thread.nowMs(); }
    };
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final List<String> journal = Collections.synchronizedList(new ArrayList<>());
    private final NotingHost host = new NotingHost();
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, SenderRelay.relays(main, ReceiverLog.NONE), host, new ReceiverLog() {
        @Override public void info(String message) { journal.add(message); }

        @Override public void warn(String message, Throwable cause) { journal.add(message); }
    }, 1920, 1080, data -> new DecodedPhoto(null, 4032, 3024));
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    private final NotingScreen screen = new NotingScreen();
    /** What became of the session under the screen, in order. */
    private final List<String> session = new ArrayList<>();
    private final BooleanSupplier leaveTheSessionUnder = () -> {
        session.add("left");
        return false;
    };

    private static final class NotingHost implements MediaPresenter.Host {
        int screensAsked;
        int viewerLeft;
        boolean cardsAllowed;
        int soundCards;
        /** What the service was told of a video or a photo shown, in order. */
        final List<Boolean> showing = new ArrayList<>();
        /** The causes the card of a failure was told, in order. */
        final List<FailureCause> failures = new ArrayList<>();

        @Override public void openMediaScreen() { screensAsked++; }

        @Override public void onViewerLeft() { viewerLeft++; }

        @Override public void onShowing(boolean shown) { showing.add(shown); }

        @Override public void sayFailure(FailureCause cause) { failures.add(cause); }

        @Override public boolean mayLaySoundCards() { return cardsAllowed; }

        @Override public SoundCard laySoundCard() {
            if (!cardsAllowed) return null;
            soundCards++;
            return new SoundCard() {
                @Override public void show(Overlay now) {}

                @Override public void lift() {}
            };
        }
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        int videos;
        int photos;
        int ended;
        boolean soundOnly;
        /** What was laid over the video, in order. */
        final List<Overlay> overlays = new ArrayList<>();

        @Override public void onVideo() { videos++; }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) { soundOnly = sound; }

        @Override public void onOverlay(Overlay shown) { overlays.add(shown); }

        @Override public void onPhoto(Bitmap photo) { photos++; }

        @Override public void onMediaEnded() { ended++; }

        Overlay last() { return overlays.get(overlays.size() - 1); }
    }

    @Test public void aWithdrawnVideoWaitsTenSecondsForItsLiveSessionSong() {
        presenter.sessionUnder(() -> true);
        NotingPlayer player = musicClip();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(120_000, 1920, 1080);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        pass(0);
        presenter.onTakenBack();
        pass(0);
        assertTrue(screen.last().waiting);
        pass(9_999);
        assertEquals(0, screen.ended);
        pass(1);
        assertEquals(1, screen.ended);
    }

    @Test public void otherClientsAndUnidentifiedVideosKeepOnlyTheUsualShortHandover() {
        for (Map<String, Object> parameters : List.of(
                Map.<String, Object>of("clientBundleID", "com.google.ios.youtube"),
                Map.<String, Object>of("clientBundleID", "com.apple.WebKit.GPU"),
                Map.<String, Object>of("clientBundleID", "other.video.app"),
                Map.<String, Object>of())) {
            presenter.sessionUnder(() -> true);
            presenter.onPlay(new PlaybackRequest("http://media.example/clip.mp4", 0, 0, 1,
                    parameters), told::add);
            pass(0);
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            NotingPlayer player = players.get(players.size() - 1);
            player.reports.onLoaded(120_000, 1920, 1080);
            player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            pass(0);
            int ended = screen.ended;
            presenter.onTakenBack();
            pass(0);
            assertFalse(parameters.toString(), screen.last().waiting);
            pass(1_499);
            assertEquals(ended, screen.ended);
            pass(1);
            assertEquals(parameters.toString(), ended + 1, screen.ended);
            presenter.detach(screen, false);
            presenter.clearDisplay(surface);
        }
    }

    private NotingPlayer musicClip() {
        presenter.onPlay(new PlaybackRequest("http://media.example/clip.mp4", 0, 0, 1,
                Map.of("clientBundleID", "com.google.ios.youtubemusic")), told::add);
        pass(0);
        return players.get(players.size() - 1);
    }

    @Test public void sessionSoundOrSessionEndReturnsTheKeptScreenAtOnce() {
        for (String why : List.of("sound returned", "session ended")) {
            presenter.sessionUnder(() -> true);
            musicClip();
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            presenter.onTakenBack();
            pass(0);
            int before = screen.ended;
            pass(2_000);
            presenter.giveKeptScreenBack(why);
            assertEquals(before + 1, screen.ended);
            pass(10_000);
            assertEquals(before + 1, screen.ended);
        }
    }

    @Test public void aQueuedMusicItemWaitsForTheSongAndThenGivesItsScreenBack() {
        boolean[] waiting = {true};
        presenter.sessionUnder(() -> waiting[0]);
        presenter.onPlay(new PlaybackRequest("http://media.example/clip.mp4", 0, 0, 1,
                Map.of("clientBundleID", "com.google.ios.youtubemusic")), told::add);
        pass(0);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        presenter.onTakenBack();
        pass(0);
        assertTrue(presenter.keepsScreen());
        presenter.onQueued();
        pass(0);
        assertTrue("the song has not opened yet", presenter.keepsScreen());
        assertEquals(0, screen.ended);
        waiting[0] = false;
        presenter.onQueued();
        pass(0);
        assertFalse(presenter.keepsScreen());
        assertEquals(1, screen.ended);
    }

    @Test public void onlyAnIdentifiedOtherClientPreventsClosedMusicFromReturning() {
        assertTrue(presenter.returnsClosedMusic());
        for (Object client : List.of("com.google.ios.youtube", "com.apple.WebKit.GPU",
                "other.video.app", "com.google.ios.youtubemusic", "", "  ", 17)) {
            PlaybackRequest request = new PlaybackRequest("http://media.example/video.mp4",
                    0, 0, 1, Map.of("clientBundleID", client));
            presenter.onPlay(request, told::add);
            pass(0);
            assertEquals(client.toString(), !(client instanceof String)
                    || ((String) client).isBlank() || client.equals("com.google.ios.youtubemusic"),
                    presenter.returnsClosedMusic());
        }
        play("http://media.example/unknown-client.mp4");
        assertTrue("no client identity preserves the existing return",
                presenter.returnsClosedMusic());
    }

    @Test public void aPhotoReturnsThePausedMusicEvenAfterAnotherClientsVideo() throws Exception {
        presenter.onPlay(new PlaybackRequest("http://media.example/video.mp4", 0, 0, 1,
                Map.of("clientBundleID", "com.google.ios.youtube")), told::add);
        pass(0);
        assertFalse(presenter.returnsClosedMusic());
        presenter.onPhoto(TestPhotos.of(new byte[1], "photo"));
        assertTrue("the photo was read", read.tryAcquire(10, TimeUnit.SECONDS));
        pass(0);
        assertTrue(presenter.returnsClosedMusic());
    }

    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    private void pass(long millis) {
        synchronized (main) {
            thread.pass(millis);
        }
    }

    private NotingPlayer play(String location) {
        presenter.onPlay(new PlaybackRequest(location, 0, 0, 1, Collections.emptyMap()),
                told::add);
        pass(0);
        return players.get(players.size() - 1);
    }

    /** A video of X that plays on its screen, its sound open in a session under it. */
    private NotingPlayer playing() {
        NotingPlayer player = play("http://192.0.2.1/a.mp4");
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 406, 720);
        player.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        pass(2_000);
        assertTrue(player.running);
        return player;
    }

    /** What X does as its viewer swipes: a pause, then the video taken back 8 ms later. */
    private void takenBack() {
        screen.overlays.clear(); // Observe only the gap after the video, not its startup.
        presenter.onRate(0);
        pass(8);
        presenter.onTakenBack();
        pass(0);
    }

    private boolean anyWait() {
        return screen.overlays.stream().anyMatch(laid -> laid.waiting);
    }

    @Test public void aVideoTakenBackBeforeItsFirstPictureKeepsLoadingUntilTheWindowExpires() {
        for (boolean prepared : new boolean[] {false, true}) {
            NotingPlayer first = play("http://192.0.2.1/a.mp4");
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            if (prepared) first.reports.onLoaded(45_000, 406, 720);
            int ended = screen.ended;
            takenBack();
            assertTrue(first.released);
            assertEquals(Overlay.keptWaiting(), screen.last());
            pass(KeptScreen.KEPT_MS - 1);
            assertTrue(screen.last().waitInTheMiddle());
            assertEquals(ended, screen.ended);
            pass(1);
            assertEquals(ended + 1, screen.ended);
            presenter.detach(screen, false);
            presenter.clearDisplay(surface);
        }
    }

    @Test public void aVideoEndingBeforeItsFirstPictureKeepsLoadingUntilTheWindowExpires() {
        for (boolean drawn : new boolean[] {false, true}) {
            NotingPlayer first = play("http://192.0.2.1/a.mp4");
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            first.reports.onLoaded(45_000, 406, 720);
            if (drawn) first.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            int ended = screen.ended;
            first.reports.onEnd();
            assertTrue(first.released);
            Overlay kept = drawn ? Overlay.keptDark() : Overlay.keptWaiting();
            assertEquals(kept, screen.last());
            pass(KeptScreen.KEPT_MS - 1);
            assertEquals(kept, screen.last());
            assertEquals(ended, screen.ended);
            pass(1);
            assertEquals(ended + 1, screen.ended);
            presenter.detach(screen, false);
            presenter.clearDisplay(surface);
        }
    }

    @Test public void aReplacementAfterAnUnseenNaturalEndReusesItsWaitingWindow() {
        for (long gap : new long[] {145, 504}) {
            NotingPlayer first = play("http://192.0.2.1/a.mp4");
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            first.reports.onLoaded(45_000, 406, 720);
            int requests = host.screensAsked;
            int ended = screen.ended;
            first.reports.onEnd();
            assertEquals(Overlay.keptWaiting(), screen.last());
            pass(gap);
            NotingPlayer next = play("http://192.0.2.1/b.mp4");
            assertTrue(next.onScreen);
            assertEquals(requests, host.screensAsked);
            assertEquals(ended, screen.ended);
            next.reports.onLoaded(45_000, 1280, 720);
            assertTrue(screen.last().waitInTheMiddle());
            next.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertFalse(screen.last().waiting);
            presenter.onStop();
            pass(0);
            presenter.detach(screen, false);
            presenter.clearDisplay(surface);
        }
    }

    @Test public void aReplacementAfterAnUnseenVideoUsesTheSameWindowAndLoadingRing() {
        for (long gap : new long[] {145, 504}) {
            play("http://192.0.2.1/a.mp4");
            assertTrue(presenter.attach(screen));
            presenter.setDisplay(surface);
            int requests = host.screensAsked;
            int videos = screen.videos;
            int ended = screen.ended;
            takenBack();
            assertEquals(Overlay.keptWaiting(), screen.last());
            pass(gap);
            NotingPlayer next = play("http://192.0.2.1/b.mp4");
            assertTrue(next.onScreen);
            assertEquals(requests, host.screensAsked);
            assertEquals(videos, screen.videos);
            assertEquals(ended, screen.ended);
            next.reports.onLoaded(45_000, 1280, 720);
            assertTrue(screen.last().waitInTheMiddle());
            assertTrue(screen.last().covered);
            next.reports.onNews(PlayerNews.FIRST_PICTURE, "");
            assertFalse(screen.last().waitInTheMiddle());
            assertFalse(screen.last().covered);
            presenter.onStop();
            pass(0);
            presenter.detach(screen, false);
            presenter.clearDisplay(surface);
        }
    }

    @Test public void theNextVideoTakesTheScreenKeptWithin150Ms() {
        NotingPlayer first = playing();
        takenBack();
        assertTrue(first.released);
        assertEquals("dark, nothing over it", Overlay.keptDark(), screen.last());
        assertFalse(anyWait());
        pass(150);

        NotingPlayer next = play("http://192.0.2.1/b.mp4");
        assertTrue("the next video draws on the surface kept", next.onScreen);
        Overlay laid = screen.last();
        assertTrue("the ring from the request", laid.waitInTheMiddle());
        assertTrue("black over the picture before", laid.covered);
        assertEquals("the screen is not told of a new video", 1, screen.videos);
        next.reports.onLoaded(45_000, 1280, 720);
        assertTrue(screen.last().covered);
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        pass(250);
        assertFalse(screen.last().covered);
        assertFalse(screen.last().waiting);

        assertEquals("one screen for both", 1, host.screensAsked);
        assertEquals("never shown nothing", Collections.singletonList(true), host.showing);
        assertEquals(0, screen.ended);
        assertEquals(0, host.viewerLeft);
        assertTrue(journal.contains("The video follows on the screen kept for it, 150 ms after"));
    }

    @Test public void theLongestWaitOfTheMorningFindsTheScreenKept() {
        playing();
        takenBack();
        pass(504);
        NotingPlayer next = play("http://192.0.2.1/b.mp4");
        assertTrue(next.onScreen);
        assertEquals(1, host.screensAsked);
        assertEquals(Collections.singletonList(true), host.showing);
        assertEquals(0, screen.ended);
    }

    @Test public void nothingThatFollowsGivesTheScreenBackAfterItsTime() {
        playing();
        takenBack();
        pass(KeptScreen.KEPT_MS - 1);
        assertEquals(0, screen.ended);
        assertEquals(Collections.singletonList(true), host.showing);
        pass(1);
        assertEquals(1, screen.ended);
        assertEquals(List.of(true, false), host.showing);
        assertEquals("nothing for the core to end", 0, host.viewerLeft);
        assertFalse("no ring for what never came", anyWait());

        // A video that comes after that is said: the screen was not kept long enough for it.
        pass(300);
        play("http://192.0.2.1/b.mp4");
        assertTrue(journal.contains("A video came 300 ms after the kept screen was given back"));
    }

    /** A music app back from the clip of its track to its cover queues a video 31 ms after. */
    @Test public void aVideoQueuedByItsSenderGivesTheScreenBackAtOnce() {
        playing();
        takenBack();
        pass(31);
        presenter.onQueued();
        pass(0);
        assertEquals(1, screen.ended);
        assertEquals(List.of(true, false), host.showing);
        assertEquals(0, host.viewerLeft);
        pass(2_000);
        assertEquals("given back once", 1, screen.ended);
    }

    @Test public void homeGivesTheScreenKeptBackAtTheWordOfAndroid() {
        playing();
        takenBack();
        pass(1_000);
        presenter.leaveKeptScreen(screen, ScreenStop.VIEWER_LEFT, false, leaveTheSessionUnder);
        assertEquals(List.of(true, false), host.showing);
        assertEquals("the session stays", Collections.emptyList(), session);
        pass(700);
        assertEquals("nothing more at the end of the time it was kept", List.of(true, false),
                host.showing);
        assertEquals("the screen closes itself", 0, screen.ended);
        assertEquals(0, host.viewerLeft);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aKeptScreenThatClosesIsGivenBackAtOnce() {
        playing();
        takenBack();
        pass(300);
        presenter.leaveKeptScreen(screen, ScreenStop.VIEWER_LEFT, true, leaveTheSessionUnder);
        assertEquals(List.of(true, false), host.showing);
        assertEquals(Collections.emptyList(), session);
        assertEquals(0, host.viewerLeft);
    }

    /** The device that sleeps leaves the session under the screen, as under a video. */
    @Test public void theDeviceThatTakesTheScreenKeptLeavesTheSessionUnderIt() {
        playing();
        takenBack();
        pass(300);
        presenter.clearDisplay(surface);
        assertFalse("the screen closes",
                presenter.onScreenStopped(screen, ScreenStop.DEVICE_TOOK_IT, false,
                        leaveTheSessionUnder));
        assertEquals(Collections.singletonList("left"), session);
        assertEquals(List.of(true, false), host.showing);
        assertEquals(0, host.viewerLeft);
    }

    @Test public void theEndOfItsSessionGivesTheScreenKeptBack() {
        playing();
        takenBack();
        pass(300);
        presenter.giveKeptScreenBack("its session ended");
        assertEquals(1, screen.ended);
        assertEquals(List.of(true, false), host.showing);
        assertTrue(journal.contains("The screen kept is given back: its session ended"));
    }

    @Test public void aPhotoTakesTheScreenKept() throws InterruptedException {
        playing();
        takenBack();
        pass(300);
        presenter.onPhoto(TestPhotos.of(new byte[1], "p"));
        assertTrue("the photo was read", read.tryAcquire(10, TimeUnit.SECONDS));
        pass(0);
        assertEquals(1, screen.photos);
        assertEquals(0, screen.ended);
        assertEquals(Collections.singletonList(true), host.showing);
        pass(KeptScreen.KEPT_MS);
        assertEquals("the photo stays", 0, screen.ended);
    }

    /** A short video that loops: X plays it again 167 ms after its end (11:43:42). */
    @Test public void aVideoPlayedAgainAfterItsEndKeepsItsScreen() {
        NotingPlayer first = playing();
        first.reports.onEnd();
        pass(167);
        assertEquals(0, screen.ended);
        NotingPlayer again = play("http://192.0.2.1/a.mp4");
        assertTrue(again.onScreen);
        assertEquals(1, host.screensAsked);
        assertEquals(Collections.singletonList(true), host.showing);
    }

    /**
     * A sound that follows a video opened over the home screen of the app stays on the screen
     * kept, where the screen of the video was asked for at once: its card, laid in place of that
     * screen, would let the home screen of the app come back under it and take it again.
     */
    @Test public void aSoundThatFollowsOverTheHomeScreenOfTheAppStaysOnTheScreenKept() {
        host.cardsAllowed = true;
        presenter.onAppHome(true, false);
        playing();
        // The screen of the video covers the home screen of the app, which stops.
        presenter.onAppHome(false, true);
        takenBack();
        pass(300);
        NotingPlayer sound = play("http://192.0.2.1/tone.mp3");
        sound.reports.onLoaded(40_046, 0, 0);
        pass(0);
        assertEquals("no card", 0, host.soundCards);
        assertTrue("the screen says the sound", screen.soundOnly);
        assertEquals(0, screen.ended);
    }

    /** Over the launcher, the sound lays its card and the screen kept goes. */
    @Test public void aSoundThatFollowsOverTheLauncherLaysItsCard() {
        host.cardsAllowed = true;
        playing();
        takenBack();
        pass(300);
        NotingPlayer sound = play("http://192.0.2.1/tone.mp3");
        sound.reports.onLoaded(40_046, 0, 0);
        pass(0);
        assertEquals(1, host.soundCards);
        assertEquals(1, screen.ended);
        assertEquals("the sound plays all the same", Collections.singletonList(true),
                host.showing);
    }

    /**
     * The decoder of the television refused the next video three times in a thread of
     * fourteen, before its first picture, and X sent another 0.74 to 2.1 s later: the screen
     * closed each time, the launcher and the card of the failure in sight 2.5 to 3.6 s.
     */
    private NotingPlayer followerRefused() {
        playing();
        takenBack();
        pass(150);
        NotingPlayer next = play("http://192.0.2.1/b.mp4");
        pass(300);
        next.reports.onError(FailureCause.UNSUPPORTED, "media3 error 4003");
        pass(0);
        return next;
    }

    @Test public void theNextVideoRefusedBeforeItsPictureKeepsTheScreenForWhatIsSentAgain() {
        followerRefused();
        assertTrue("its sender read the failure", told.contains(PlaybackStatus.FAILED));
        assertEquals("the ring stays", Overlay.keptWaiting(), screen.last());
        assertTrue(screen.last().waitInTheMiddle());
        pass(2_100);
        NotingPlayer again = play("http://192.0.2.1/b.mp4");
        assertTrue(again.onScreen);
        assertEquals("no card of the failure", Collections.emptyList(), host.failures);
        assertEquals(Collections.singletonList(true), host.showing);
        assertEquals(0, screen.ended);
        assertEquals(1, host.screensAsked);
    }

    @Test public void theNextVideoRefusedAndNothingAfterSaysItsFailureOnceTheScreenIsBack() {
        followerRefused();
        pass(KeptScreen.FAILED_KEPT_MS - 1);
        assertEquals(0, screen.ended);
        assertEquals(Collections.emptyList(), host.failures);
        pass(1);
        assertEquals(1, screen.ended);
        assertEquals(List.of(true, false), host.showing);
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), host.failures);
        pass(10_000);
        assertEquals("said once", 1, host.failures.size());
    }

    @Test public void homeAfterTheNextVideoWasRefusedSaysItsFailureAfterTheScreenIsBack() {
        followerRefused();
        pass(1_000);
        presenter.leaveKeptScreen(screen, ScreenStop.VIEWER_LEFT, false, leaveTheSessionUnder);
        assertEquals(List.of(true, false), host.showing);
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), host.failures);
        pass(KeptScreen.FAILED_KEPT_MS);
        assertEquals(1, host.failures.size());
    }

    @Test public void theNextVideoThatFailsAfterItsFirstPictureClosesTheScreenAsBefore() {
        playing();
        takenBack();
        pass(150);
        NotingPlayer next = play("http://192.0.2.1/b.mp4");
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "first picture");
        pass(0);
        next.reports.onError(FailureCause.UNSUPPORTED, "media3 error 4003");
        pass(0);
        assertEquals(1, screen.ended);
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), host.failures);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aFailureEndsTheScreenAtOnceAsBefore() {
        NotingPlayer first = playing();
        first.reports.onError(FailureCause.UNSUPPORTED, "media3 error 4003");
        pass(0);
        assertEquals(1, screen.ended);
        assertEquals(Collections.singletonList(FailureCause.UNSUPPORTED), host.failures);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aStopThatIsNotItsSendersClosesTheScreenAtOnce() {
        playing();
        presenter.onStop();
        pass(0);
        assertEquals(1, screen.ended);
        assertEquals(List.of(true, false), host.showing);
    }

    @Test public void aSoundOnTheSceneOfMoonCastIsNotKept() {
        NotingPlayer sound = play("http://192.0.2.1/tone.mp3");
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        sound.reports.onLoaded(40_046, 0, 0);
        pass(250);
        presenter.onTakenBack();
        pass(0);
        assertEquals(1, screen.ended);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aVideoWhoseScreenTheDeviceTookIsNotKept() {
        playing();
        presenter.onRate(0);
        pass(0);
        presenter.clearDisplay(surface);
        assertTrue(presenter.onScreenTaken(screen));
        presenter.onTakenBack();
        pass(0);
        assertEquals("the screen the device took is let go", 1, screen.ended);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aClipHeardAloneIsNotKept() {
        NotingPlayer clip = playing();
        presenter.clearDisplay(surface);
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        assertFalse(clip.picturesNeeded);
        assertEquals("its screen let go", 1, screen.ended);
        presenter.onTakenBack();
        pass(0);
        assertEquals(List.of(true, false), host.showing);
        assertFalse(presenter.keepsScreen());
    }

    @Test public void aClipSeenAgainKeepsItsWindowAndPicturesForTheFollowingVideo() {
        NotingPlayer first = playing();
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
        presenter.clearDisplay(surface);
        assertFalse(first.picturesNeeded);
        presenter.onAppHome(true, false);
        NotingScreen again = new NotingScreen();
        assertTrue(presenter.attach(again));
        assertFalse(first.picturesNeeded);
        presenter.setDisplay(surface);
        assertTrue(first.picturesNeeded);
        int requests = host.screensAsked;

        first.reports.onEnd();
        assertTrue(first.released);
        assertTrue(presenter.keepsScreen());
        pass(145);
        NotingPlayer next = play("http://192.0.2.1/b.mp4");

        assertTrue("the following video starts with pictures", next.picturesAtLoad);
        assertTrue(next.picturesNeeded);
        assertTrue(next.onScreen);
        assertEquals(requests, host.screensAsked);
        assertEquals(0, again.ended);
        next.reports.onLoaded(45_000, 1280, 720);
        next.reports.onNews(PlayerNews.FIRST_PICTURE, "");
        assertTrue(next.running);
        assertFalse(again.last().waiting);
    }

    /**
     * Home on the clip of a music, its departure said: the clip plays on for its sound, its
     * screen let go once, the core told nothing.
     */
    @Test public void homeOnTheClipLetsItsScreenGoOnce() {
        NotingPlayer clip = playing();
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                () -> true));
        assertEquals("its screen let go", 1, screen.ended);
        assertFalse("it plays on for its sound", clip.released);
        assertEquals(0, host.viewerLeft);
        assertEquals("still played, without a screen", Collections.singletonList(true),
                host.showing);
        assertFalse(presenter.keepsScreen());
    }

    /** The mirror screen of the session under the video comes back at once, as it did. */
    @Test public void aVideoOverTheMirrorScreenIsNotKept() {
        presenter.picturesUnder(() -> true);
        playing();
        presenter.onTakenBack();
        pass(0);
        assertEquals(1, screen.ended);
        assertFalse(presenter.keepsScreen());
    }
}
