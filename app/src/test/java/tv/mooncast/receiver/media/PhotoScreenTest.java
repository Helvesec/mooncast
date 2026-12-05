package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TestPhotos;

/**
 * A photo a sender hands over, from the request to the screen: the code of the app itself,
 * on a thread the test drives. The photo is read on a thread of its own, as in the app, into
 * a size without a picture, which no test can make.
 */
public class PhotoScreenTest {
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
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, SenderRelay.relays(main, ReceiverLog.NONE), host, ReceiverLog.NONE, 1920, 1080,
            data -> new DecodedPhoto(null, 4032, 3024));

    private static final class NotingHost implements MediaPresenter.Host {
        int screensAsked;
        /** Each time the host was told that something starts being shown, or nothing is. */
        final List<Boolean> showing = new ArrayList<>();

        /** How many times the receiver core was asked to end what was shown. */
        int endsAsked;

        @Override public void openMediaScreen() { screensAsked++; }

        @Override public void onViewerLeft() { endsAsked++; }

        @Override public void onShowing(boolean now) { showing.add(now); }

        /** What the card of a failure was told, in order: the cause, or "over". */
        final List<Object> card = new ArrayList<>();

        @Override public void sayFailure(FailureCause cause) { card.add(cause); }

        @Override public void endFailure() { card.add("over"); }
    }

    private static final class NotingScreen implements MediaPresenter.Screen {
        int photos;
        boolean ended;

        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) { photos++; }

        @Override public void onMediaEnded() { ended = true; }
    }

    @After public void theServiceGoesAway() {
        presenter.shutdown();
    }

    /** The sender hands a photo over; it is read, then shown on the main thread. */
    private void photo(String key) throws InterruptedException {
        presenter.onPhoto(TestPhotos.of(new byte[1], key));
        assertTrue("the photo was read", read.tryAcquire(10, TimeUnit.SECONDS));
        pass(0);
    }

    private void pass(long millis) {
        synchronized (main) {
            thread.pass(millis);
        }
    }

    @Test public void aPhotoAsksForAScreenAndIsShownOnTheOneThatComes() throws Exception {
        photo("first");
        assertEquals(Arrays.asList(true), host.showing);
        assertEquals(1, host.screensAsked);

        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        assertEquals(1, screen.photos);
        // The next photo of the sender takes the screen that is up.
        photo("second");
        assertEquals(2, screen.photos);
        assertEquals(1, host.screensAsked);
        assertEquals(Arrays.asList(true), host.showing);

        // The sender takes its photo back.
        presenter.onPhotoCleared();
        pass(0);
        assertTrue(screen.ended);
        assertEquals(Arrays.asList(true, false), host.showing);
    }

    /**
     * The system drops the request to open a screen from the background without a word when
     * the app may not display over others. The photo then counted as shown for as long as
     * its sender kept a connection open, a sender that fell silent included, and the service
     * kept the Wi-Fi radio and the processor awake all that time for a screen nobody saw: six
     * minutes and a half on the bench, until the sender was killed.
     */
    @Test public void aPhotoNoScreenComesForIsGivenUpAndTheCoreAskedToEndIt()
            throws Exception {
        photo("unseen");
        assertEquals(1, host.screensAsked);
        pass(14_999);
        assertEquals(Arrays.asList(true), host.showing);
        assertEquals(0, host.endsAsked);

        pass(1);
        assertEquals("nothing is shown any more: the service lets go of what it held for it",
                Arrays.asList(true, false), host.showing);
        assertEquals("the core ends the photo, which tells its sender", 1, host.endsAsked);
        // A screen that comes after all finds nothing to show, and the stop of the core
        // nothing to end.
        assertFalse(presenter.attach(new NotingScreen()));
        presenter.onPhotoCleared();
        pass(60_000);
        assertEquals(Arrays.asList(true, false), host.showing);
        assertEquals(1, host.endsAsked);
    }

    /** A slide every few seconds must not keep going a show that nobody sees. */
    @Test public void thePhotosThatFollowAnUnseenOneShareItsWait() throws Exception {
        photo("first");
        pass(6_000);
        photo("second");
        pass(6_000);
        photo("third");
        assertEquals("asked once: a screen is on its way, as far as anybody knows", 1,
                host.screensAsked);
        pass(2_999);
        assertEquals(Arrays.asList(true), host.showing);
        pass(1);
        assertEquals(Arrays.asList(true, false), host.showing);
        assertEquals(1, host.endsAsked);

        // What the sender hands over next is given its own screen and its own time.
        photo("fourth");
        assertEquals(2, host.screensAsked);
        pass(14_999);
        assertEquals(Arrays.asList(true, false, true), host.showing);
        pass(1);
        assertEquals(Arrays.asList(true, false, true, false), host.showing);
        assertEquals(2, host.endsAsked);
    }

    @Test public void aPhotoWhoseScreenCameStaysAsLongAsItsSenderShowsIt() throws Exception {
        photo("seen");
        pass(2_000);
        NotingScreen screen = new NotingScreen();
        assertTrue(presenter.attach(screen));
        pass(3_600_000);
        assertEquals(Arrays.asList(true), host.showing);
        assertEquals(0, host.endsAsked);
        assertFalse(screen.ended);
    }

    /** The wait of a photo ends with it: the next one is not given what was left of it. */
    @Test public void aPhotoTakenBackLeavesItsWaitToNoOther() throws Exception {
        photo("first");
        pass(5_000);
        presenter.onPhotoCleared();
        pass(7_000);
        photo("second");
        // Fifteen seconds after the first, three after the second.
        pass(3_000);
        assertEquals(Arrays.asList(true, false, true), host.showing);
        assertEquals(0, host.endsAsked);
        pass(11_999);
        assertEquals(Arrays.asList(true, false, true), host.showing);
        pass(1);
        assertEquals(Arrays.asList(true, false, true, false), host.showing);
        assertEquals(1, host.endsAsked);
    }

    /**
     * The service is destroyed while a photo still waits for its screen. Left running, the
     * wait would give the photo up ten seconds later: a line in the log of a service that
     * is gone, and its receiver core, closed by then, asked to end what it showed.
     */
    @Test public void theWaitOfAPhotoEndsWithTheService() throws Exception {
        photo("unseen");
        pass(5_000);
        presenter.shutdown();
        List<Boolean> toldByTheEnd = new ArrayList<>(host.showing);

        pass(60_000);
        assertEquals("the core of a service that went away is asked nothing", 0,
                host.endsAsked);
        assertEquals(toldByTheEnd, host.showing);
        assertFalse(presenter.attach(new NotingScreen()));
    }

    /** A video has a wait of its own, which its player ends by telling its sender. */
    @Test public void aVideoThatReplacesAnUnseenPhotoIsNotGivenUpInItsPlace()
            throws Exception {
        photo("unseen");
        pass(10_000);
        presenter.trial().holdStarts(0);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                new LinkedHashMap<>()), told::add);
        pass(0);
        NotingPlayer player = players.get(0);
        // Fifteen seconds after the photo, five after the video.
        pass(5_000);
        assertFalse(player.released);
        assertEquals(Arrays.asList(true), host.showing);
        assertEquals("the core is not asked to end a photo that is gone", 0, host.endsAsked);
        pass(10_000);
        assertTrue("the video waited its own fifteen seconds", player.released);
        // The card says why: nothing is shown from now on.
        assertEquals(Arrays.asList(true, false), host.showing);
        assertEquals(0, host.endsAsked);
    }

    /** A photo is what is shown next after a video that failed: the card of its failure goes. */
    @Test public void aPhotoTakesTheCardOfAVideoThatFailedAway() throws Exception {
        presenter.trial().holdStarts(0);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/gone.mp4", 0, 0, 1,
                new LinkedHashMap<>()), told::add);
        pass(0);
        players.get(0).reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        assertEquals(Arrays.asList(FailureCause.NOT_FOUND), host.card);

        photo("after");
        assertEquals(Arrays.asList(FailureCause.NOT_FOUND, "over"), host.card);
    }
}
