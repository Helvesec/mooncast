package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.Timeout;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TestPhotos;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A decoded photo must not cover the app that won playback while it replaced a clip. */
public class PhotoReplacementYieldTest {
    @Rule public final Timeout limit = Timeout.seconds(30);

    private final HandRunThread thread = new HandRunThread();
    private final Semaphore decoded = new Semaphore(0);
    private volatile Thread immediateOwner;
    private final MainThread main = new MainThread() {
        @Override public synchronized void post(Runnable task) {
            if (Thread.currentThread() == immediateOwner) {
                task.run();
                return;
            }
            thread.post(task);
            if (Thread.currentThread().getName().equals("photo-decode")) decoded.release();
        }

        @Override public synchronized void postDelayed(Runnable task, long delay) {
            thread.postDelayed(task, delay);
        }

        @Override public synchronized void removeCallbacks(Runnable task) {
            thread.removeCallbacks(task);
        }

        @Override public synchronized long nowMs() { return thread.nowMs(); }
    };
    private final List<String> focus = new ArrayList<>();
    private final List<Boolean> showing = new ArrayList<>();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
        @Override public boolean request() { focus.add("request"); return true; }
        @Override public void abandon() { focus.add("abandon"); }
    }, main);
    private final SharedFocus.Part sessionPart = shared.part();
    private final SharedFocus.Part mediaPart = shared.part();
    private int screensAsked;
    private int yielded;
    private final MediaPresenter presenter = new MediaPresenter(main, reports -> {
        NotingPlayer player = new NotingPlayer(reports);
        players.add(player);
        return player;
    }, SenderRelay.relays(main, ReceiverLog.NONE), new MediaPresenter.Host() {
        @Override public void openMediaScreen() { screensAsked++; }
        @Override public void onViewerLeft() {}
        @Override public void onShowing(boolean shown) { showing.add(shown); }
        @Override public void onPlaybackTaken() {
            yielded++;
            sessionPart.abandon();
        }
    }, ReceiverLog.NONE, 1920, 1080, data -> new DecodedPhoto(null, 1920, 1080));

    private void clipOverSession() {
        sessionPart.tell(new SharedFocus.Listener() {
            @Override public void onLost() { presenter.yieldPlayback(); }
            @Override public void onLostForAMoment() {}
            @Override public void onRegained() {}
        });
        assertTrue(sessionPart.request());
        Presence presence = presenter.presentOn(new Presence.Session() {
            @Override public void open(SessionFacts initial) {}
            @Override public void say(SessionFacts facts) {}
            @Override public void close() {}
        }, mediaPart);
        mediaPart.tell(presence);
        presenter.trial().holdStarts(0);
        presenter.onPlay(new PlaybackRequest("https://cdn.example/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), status -> {});
        pass(0);
        assertEquals(1, screensAsked);
        assertTrue(presenter.holdsScreen());
        pass(500);
    }

    private void photo() throws InterruptedException {
        presenter.onPhoto(TestPhotos.of(new byte[1], "photo"));
        awaitPhoto();
    }

    private void awaitPhoto() throws InterruptedException {
        assertTrue("the decoded photo waits on the main thread",
                decoded.tryAcquire(10, TimeUnit.SECONDS));
        pass(0);
    }

    private void pass(long millis) {
        synchronized (main) { thread.pass(millis); }
    }

    @After public void close() {
        presenter.shutdown();
        sessionPart.abandon();
    }

    @Test public void aPhotoReplacingTheClipThatYieldsCannotShowAfterTheYield() throws Exception {
        clipOverSession();
        shared.onLost();
        assertEquals("the clip's arrival still protects the loss", 0, yielded);

        photo();

        assertEquals("releasing the clip delivered the retained loss", 1, yielded);
        assertTrue(players.get(0).released);
        assertEquals("no focus is requested after the yield", List.of("request"), focus);
        assertEquals("the photo does not request a replacement screen", 1, screensAsked);
        assertFalse("neither the photo nor the clip retains the screen", presenter.holdsScreen());
        assertEquals("nothing is presented after stepping aside", List.of(true, false), showing);
        pass(60_000);
        assertFalse("no delayed photo can revive the screen", presenter.holdsScreen());
    }

    @Test public void withoutACompetingAppThePhotoStillReplacesTheClip() throws Exception {
        clipOverSession();

        photo();

        assertEquals(0, yielded);
        assertTrue(players.get(0).released);
        assertEquals(0, presenter.playing());
        assertTrue(presenter.holdsScreen());
        assertEquals(List.of(true), showing);
    }

    @Test public void aPhotoQueuedBehindTheCoreStopCannotReopenAfterItsYield() throws Exception {
        clipOverSession();
        shared.onLost();
        assertEquals(0, yielded);

        // A separate stop and photo can both reach the presenter before the main thread
        // handles the stop; the queued photo still belongs to the presentation that yields.
        presenter.onStop();
        photo();

        assertEquals("the queued stop delivered the protected loss", 1, yielded);
        assertTrue(players.get(0).released);
        assertEquals("the decoded replacement cannot request a screen", 1, screensAsked);
        assertFalse(presenter.holdsScreen());
        assertEquals(List.of(true, false), showing);
        assertEquals(List.of("request"), focus);
        pass(60_000);
        assertFalse(presenter.holdsScreen());
    }

    @Test public void aSeparatePhotoAfterACompletedYieldRemainsANewPresentation() throws Exception {
        clipOverSession();
        presenter.yieldPlayback();
        assertFalse(presenter.holdsScreen());
        assertEquals(1, yielded);

        photo();

        assertTrue("a past yield does not discard a later photo", presenter.holdsScreen());
        assertEquals(2, screensAsked);
        assertEquals(List.of(true, false, true), showing);
        assertEquals("the photo needs no audio focus", List.of("request", "abandon"), focus);
        assertEquals(1, yielded);
    }

    @Test public void anImmediateStopCannotMakeItsOwnReplacementPhotoLookLikeANewRequest()
            throws Exception {
        clipOverSession();
        shared.onLost();
        immediateOwner = Thread.currentThread();
        try {
            presenter.onPhoto(TestPhotos.of(new byte[1], "replacement"), true);
        } finally {
            immediateOwner = null;
        }
        assertEquals("the stop already ran, before photo decoding could finish", 1, yielded);

        awaitPhoto();

        assertTrue(players.get(0).released);
        assertEquals("the photo belongs to the request that yielded", 1, screensAsked);
        assertFalse(presenter.holdsScreen());
        assertEquals(List.of(true, false), showing);
        assertEquals(List.of("request"), focus);
    }
}
