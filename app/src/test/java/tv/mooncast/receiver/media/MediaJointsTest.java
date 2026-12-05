package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SenderResources;
import tv.mooncast.receiver.airplay.TestPhotos;
import tv.mooncast.receiver.music.SoundFocus;

/**
 * Where the presenter hands a video or a photo over to what shows it, and where a player
 * hands its video over to its relay: what one does when the other ends, replaces it or goes
 * away. The code of the app, on a thread the test drives, with players that note their
 * orders, a relay the test answers for, and photos read on a thread of their own as in the
 * app.
 */
public class MediaJointsTest {
    private static final String ONLY_SENDER = "mlhls://localhost/a1/master.m3u8?token=t";

    @Rule public final Timeout limit = Timeout.seconds(30);

    private final HandRunThread thread = new HandRunThread();
    /** One permit for each photo that was read and waits on the main thread to be shown. */
    private final Semaphore read = new Semaphore(0);
    /** The main thread of the test, which the thread that reads the photos posts to. */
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
    private final NotingHost host = new NotingHost();
    private final List<String> log = Collections.synchronizedList(new ArrayList<>());
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final NotingRelays relays = new NotingRelays();
    /** How many photos were read. */
    private final AtomicInteger photosRead = new AtomicInteger();
    /** The next player refuses the address it is given to load. */
    private boolean refuseLoads;
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        if (refuseLoads) return new RefusingPlayer();
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, relays, host, new ReceiverLog() {
        @Override public void info(String message) { log.add(message); }

        @Override public void warn(String message, Throwable cause) { log.add(message); }
    }, 1920, 1080, data -> {
        photosRead.incrementAndGet();
        return new DecodedPhoto(null, 4032, 3024);
    });
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);
    /** Stands for the sender of a video; only its relay would ask it for anything. */
    private final SenderResources sender = (address, waitMs) -> {
        throw new AssertionError("the player asks the sender for nothing by itself");
    };

    private static final class NotingHost implements MediaPresenter.Host {
        int screensAsked;
        /** How many times the receiver core was asked to end what was shown. */
        int viewerLeft;
        int playbackTaken;
        int cardsLifted;
        /** What the card of a failure was told, in order: the cause, or "over". */
        final List<Object> card = new ArrayList<>();
        /** Whether a card of a sound can be laid over the other apps. */
        boolean cardsAllowed;
        int soundCards;
        /** What the service was told of a video or a photo shown, in order. */
        final List<Boolean> showing = new ArrayList<>();

        @Override public void openMediaScreen() { screensAsked++; }

        @Override public void onViewerLeft() { viewerLeft++; }

        @Override public void onPlaybackTaken() { playbackTaken++; }

        @Override public void sayFailure(FailureCause cause) { card.add(cause); }

        @Override public void endFailure() { card.add("over"); }

        @Override public void onShowing(boolean shown) { showing.add(shown); }

        @Override public boolean mayLaySoundCards() { return cardsAllowed; }

        @Override public SoundCard laySoundCard() {
            if (!cardsAllowed) return null;
            soundCards++;
            return new SoundCard() {
                @Override public void show(Overlay now) {}

                @Override public void lift() { cardsLifted++; }
            };
        }
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        /** What the screen was told to show, in order: "video" or "photo". */
        final List<String> shown = new ArrayList<>();
        boolean ended;

        @Override public void onVideo() { shown.add("video"); }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay laid) {}

        @Override public void onPhoto(Bitmap photo) { shown.add("photo"); }

        @Override public void onMediaEnded() { ended = true; }
    }

    /** Relays that open nothing: the test reports for them, as a relay would. */
    private static final class NotingRelays implements Relays {
        final List<Host> hosts = new ArrayList<>();

        @Override public Relay open(String address, SenderResources sender, Host host) {
            hosts.add(host);
            return () -> {};
        }

        @Override public Relay look(String address, SenderResources sender, Host host) {
            hosts.add(host);
            return () -> {};
        }
    }

    /** A player that refuses on the spot any address it is given, as the platform's may. */
    private static final class RefusingPlayer implements PlatformPlayer {
        @Override public void setVolume(float gain) {}

        @Override public void load(String location) throws IOException {
            throw new IOException("refused: " + location);
        }

        @Override public boolean loadAgain() { return false; }

        @Override public void setDisplay(SurfaceHolder holder) {}

        @Override public void seekTo(long positionMs) {}

        @Override public void start() {}

        @Override public void pause() {}

        @Override public void setSpeed(float speed) {}

        @Override public long positionMs() { return 0; }

        @Override public long earliestMs() { return 0; }

        @Override public long latestMs() { return 0; }

        @Override public void release() {}
    }

    /** A session of the device that counts how often it opened and closed. */
    private static final class NotingSession implements Presence.Session {
        int opened;
        int closed;
        /** What it was last told; null when told nothing yet. */
        SessionFacts facts;

        @Override public void open(SessionFacts initial) { opened++; facts = initial; }

        @Override public void say(SessionFacts said) { facts = said; }

        @Override public void close() { closed++; }
    }

    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    @After public void theServiceGoesAway() {
        presenter.shutdown();
    }

    private static PlaybackRequest request(String location) {
        return new PlaybackRequest(location, 0, 0, 1, new LinkedHashMap<>());
    }

    private void pass(long millis) {
        synchronized (main) {
            thread.pass(millis);
        }
    }

    /** The sender hands a photo over; it is read, then shown on the main thread. */
    private void photo(String key) throws InterruptedException {
        presenter.onPhoto(TestPhotos.of(new byte[1], key));
        assertTrue("the photo was read", read.tryAcquire(10, TimeUnit.SECONDS));
        pass(0);
    }

    private NotingPlayer play(String location) {
        presenter.onPlay(request(location), told::add);
        pass(0);
        return players.get(players.size() - 1);
    }

    private NotingScreen screenUp() {
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        return screen;
    }

    /** The photo is what is shown now: the video it replaces lets go of its player. */
    @Test public void aPhotoThatReplacesAVideoReleasesItsPlayerAndClosesItsSession()
            throws Exception {
        NotingSession session = new NotingSession();
        presenter.presentOn(session, new SoundFocus.Platform() {
            @Override public boolean request() { return true; }

            @Override public void abandon() {}
        });
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        NotingScreen screen = screenUp();
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        assertEquals(1, session.opened);

        photo("after");

        assertTrue("the video plays on under the photo no more", player.released);
        assertEquals(1, session.closed);
        assertEquals(Arrays.asList("video", "photo"), screen.shown);
    }

    /** The viewer ended the photo: the core asked to end it finds nothing left to clear. */
    @Test public void aPhotoTheViewerLeftIsNotClearedAgain() throws Exception {
        photo("seen");
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        presenter.detach(screen, true);
        assertEquals(1, host.viewerLeft);

        presenter.onPhotoCleared();
        pass(0);

        assertFalse(log.toString(), log.contains("Photo: cleared"));
    }

    /** The service is gone: a photo that a sender hands over afterwards is not read. */
    @Test public void noPhotoIsReadOnceTheServiceIsGone() throws Exception {
        photo("before");
        assertEquals(1, photosRead.get());
        presenter.shutdown();

        presenter.onPhoto(TestPhotos.of(new byte[1], "after"));

        assertFalse("nothing read reaches the main thread", read.tryAcquire(2, TimeUnit.SECONDS));
        assertEquals(1, photosRead.get());
    }

    /**
     * The player refused the address of the video on the spot, under a screen that shows a
     * photo: the video is given up before it is shown, and the card says why, once.
     */
    @Test public void aVideoRefusedOnTheSpotIsNotShownOnTheScreenThatIsUp() throws Exception {
        photo("before");
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));

        refuseLoads = true;
        presenter.onPlay(request("http://192.0.2.1/clip.mp4"), told::add);
        pass(0);

        assertEquals(Collections.singletonList("photo"), screen.shown);
        assertEquals(Collections.singletonList(FailureCause.OTHER), host.card);
        assertEquals(PlaybackStatus.FAILED, told.get(told.size() - 1));
    }

    /**
     * A photo waits for the screen it asked for, and the video that replaces it is refused on
     * the spot: nothing is left to show. The service hears it, and the screen that comes for
     * the photo is turned away; it was told to show a photo let go, and threw on the main
     * thread.
     */
    @Test public void aVideoRefusedOnTheSpotWhileAPhotoWaitsForItsScreenLeavesNothingShown()
            throws Exception {
        photo("waiting");
        assertEquals(1, host.screensAsked);

        refuseLoads = true;
        presenter.onPlay(request("http://192.0.2.1/clip.mp4"), told::add);
        pass(0);

        assertEquals(Collections.singletonList(FailureCause.OTHER), host.card);
        assertFalse("nothing is shown", presenter.showing());
        assertEquals(Arrays.asList(true, false), host.showing);
        assertFalse("the screen of the photo has nothing to show",
                presenter.attach(new NotingScreen()));
    }

    /**
     * The same refusal under the screen of a photo: the photo is let go for the video, so
     * the screen closes, rather than stay on a photo nothing shows any more.
     */
    @Test public void aVideoRefusedOnTheSpotClosesTheScreenOfThePhotoItReplaced()
            throws Exception {
        photo("before");
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));

        refuseLoads = true;
        presenter.onPlay(request("http://192.0.2.1/clip.mp4"), told::add);
        pass(0);

        assertTrue("the screen of the photo closes", screen.ended);
        assertFalse("nothing is shown", presenter.showing());
        assertEquals(Arrays.asList(true, false), host.showing);
        assertEquals(Collections.singletonList(FailureCause.OTHER), host.card);
    }

    /**
     * Only a pause the device gives as it goes to sleep ends a sound in its card: a jump
     * that comes through the media session while it sleeps leaves the sound playing.
     */
    @Test public void aSoundInItsCardThatJumpsAsTheDeviceSleepsPlaysOn() {
        host.cardsAllowed = true;
        NotingPlayer player = play("http://192.0.2.1/tone.mp3");
        player.reports.onLoaded(40_046, 0, 0);
        assertEquals("the sound is in its card", 1, host.soundCards);

        presenter.onSessionOrder(ViewerCommand.FORWARD, false);

        assertFalse(player.released);
        assertEquals(0, host.viewerLeft);
        assertTrue(presenter.showing());
    }

    /**
     * A sound handed over by its address without a title, in its card: its session is named as
     * the card names it, by the words the card says for what has no title, where it said
     * nothing, and the home screen of Google TV showed "Unknown" above the card. On its screen, it names itself.
     */
    @Test public void aSoundInItsCardIsNamedAsItsCardNamesIt() {
        NotingSession session = new NotingSession();
        presenter.presentOn(session, new SoundFocus.Platform() {
            @Override public boolean request() { return true; }

            @Override public void abandon() {}
        });
        host.cardsAllowed = true;
        NotingPlayer player = play("http://192.0.2.1/tone.mp3");
        player.reports.onLoaded(40_046, 0, 0);
        assertEquals("the sound is in its card", 1, host.soundCards);
        pass(250);

        assertEquals(PlaybackStatus.PLAYING, session.facts.status);
        assertNull(session.facts.title);
        assertTrue("named by the words of its card", session.facts.named);
        assertTrue("under them its line of origin, not Unknown", session.facts.saysOrigin());
        assertEquals("a sender without a name: AirPlay alone", "", session.facts.origin);

        host.cardsAllowed = false;
        NotingPlayer second = play("http://192.0.2.1/tone.mp3");
        screenUp();
        second.reports.onLoaded(40_046, 0, 0);
        pass(250);
        assertEquals("no card for it", 1, host.soundCards);
        assertEquals(PlaybackStatus.PLAYING, session.facts.status);
        assertFalse("on its screen, as it names itself", session.facts.named);
        assertFalse(session.facts.saysOrigin());
    }

    /** Each presentation uses the same yield, before the service ends its sender. */
    @Test public void aPermanentLossRemovesVideoAddressSoundAndAClipHeardAlone() {
        for (String presentation : List.of("screen", "card", "heard")) {
            NotingSession session = new NotingSession();
            Presence presence = presenter.presentOn(session, new SoundFocus.Platform() {
                @Override public boolean request() { return true; }
                @Override public void abandon() {}
            });
            host.cardsAllowed = presentation.equals("card");
            int beforeYield = host.playbackTaken;
            int beforeLift = host.cardsLifted;
            NotingPlayer player = play("http://192.0.2.1/item");
            NotingScreen screen = null;
            if (!host.cardsAllowed) {
                screen = screenUp();
                if (presentation.equals("heard")) {
                    presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, () -> true);
                }
            }
            player.reports.onLoaded(45_000, host.cardsAllowed ? 0 : 1280,
                    host.cardsAllowed ? 0 : 720);
            assertTrue(presentation, player.running);
            presence.onLost();
            assertTrue(presentation, player.released);
            assertFalse(presentation, presenter.showing());
            assertFalse(presentation, presenter.attach(new NotingScreen()));
            assertEquals(presentation, beforeYield + 1, host.playbackTaken);
            assertEquals(presentation, 1, session.closed);
            assertEquals("yield does not mean the viewer left", 0, host.viewerLeft);
            if (host.cardsAllowed) assertEquals(beforeLift + 1, host.cardsLifted);
            if (presentation.equals("screen")) assertTrue(screen.ended);
            presenter.onViewer(ViewerCommand.PLAY);
            presenter.onRate(1);
            presence.onRegained();
            presence.onLost();
            pass(5_000);
            assertFalse(presentation, player.running);
            assertEquals(presentation, beforeYield + 1, host.playbackTaken);
            assertEquals(presentation, 1, session.closed);
            assertFalse("yield is not a bad-format report", host.card.stream()
                    .anyMatch(FailureCause.class::isInstance));
        }
    }

    /** The relay of a video that is over reports late: its sender hears nothing of it. */
    @Test public void whatTheRelayOfAStoppedVideoSaysLateReachesNoSender() {
        presenter.onPlay(request(ONLY_SENDER), told::add, sender);
        pass(0);
        NotingPlayer player = players.get(0);
        Relays.Host relay = relays.hosts.get(0);
        presenter.onStop();
        pass(0);
        assertTrue(player.released);
        List<PlaybackStatus> before = new ArrayList<>(told);

        relay.onRelayFailed(FailureCause.OTHER, "its sender did not give the video");
        relay.onNotOnTheWeb(FailureCause.NOT_FOUND, "the address answers 404");

        assertEquals(before, told);
        assertEquals(Collections.emptyList(), host.card);
    }
}
