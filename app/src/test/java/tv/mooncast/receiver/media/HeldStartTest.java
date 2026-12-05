package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.TimeRange;

/**
 * The held start, with the code of the app: the presenter and its player on a thread the
 * test runs by hand, a player that notes its orders, and a sender that reads the state at
 * the pace measured of a real one. What is asserted is when the sender is told "playing"
 * and what it reads until then. The sender is a page of Safari, as when the hold was
 * measured, unless said otherwise. How long the rule holds is in {@link StartHoldTest}.
 */
public class HeldStartTest {
    /** What a page of Safari says it is when it hands a video over. */
    private static final Map<String, Object> PAGE = Map.of("clientBundleID",
            "com.apple.WebKit.GPU");
    /** What X says it is. */
    private static final Map<String, Object> APP = Map.of("clientBundleID",
            "com.atebits.Tweetie2");
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    /** Each status the sender was told, with the time it was told at: "LOADING@0". */
    private final List<String> told = new ArrayList<>();
    /** The lines of the log that end a hold. */
    private final List<String> holds = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}
    }, new ReceiverLog() {
        @Override public void info(String message) {
            if (message.startsWith("Player: held on loading")) holds.add(message);
        }

        @Override public void warn(String message, Throwable cause) {}
    }, 1920, 1080);

    private static final class BlankScreen implements MediaPresenter.Screen {
        @Override public void onVideo() {}

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean soundOnly) {}

        @Override public void onOverlay(Overlay shown) {}

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() {}
    }

    /** The sender asks for a video, its player is made, and the screen comes up for it. */
    private NotingPlayer play(String location, double startSeconds, double rate) {
        ask(location, startSeconds, rate);
        return made();
    }

    /** The sender asks for a video, from the thread of its request: no player exists yet. */
    private void ask(String location, double startSeconds, double rate) {
        ask(location, startSeconds, rate, PAGE);
    }

    private void ask(String location, double startSeconds, double rate,
            Map<String, Object> said) {
        presenter.onPlay(new PlaybackRequest(location, 0, startSeconds, rate, said),
                status -> told.add(status + "@" + thread.nowMs()));
    }

    /** The main thread makes the player of the video asked for last. */
    private NotingPlayer made() {
        thread.pass(0);
        if (players.size() == 1) {
            assertTrue(presenter.attach(new BlankScreen()));
            presenter.setDisplay((SurfaceHolder) Proxy.newProxyInstance(
                    SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                    (proxy, method, arguments) -> null));
        }
        return players.get(players.size() - 1);
    }

    private NotingPlayer play(String location) {
        return play(location, 0, 1);
    }

    /** Lets time pass until {@code atMs} on the clock of the main thread. */
    private void until(long atMs) {
        thread.pass(atMs - thread.nowMs());
    }

    /**
     * The sender reads the state: answered on the spot, from the thread of its request;
     * what the reading sets off on the main thread then runs.
     */
    private PlaybackState read() {
        PlaybackState read = presenter.playbackState();
        thread.pass(0);
        return read;
    }

    private static void assertLoading(PlaybackState read, double positionSeconds) {
        assertFalse(read.readyToPlay);
        assertEquals(0, read.durationSeconds, 0);
        assertEquals(0, read.rate, 0);
        assertEquals(positionSeconds, read.positionSeconds, 0);
        assertTrue(read.loadedRanges.isEmpty());
    }

    /**
     * The file an iPhone handed over at 09:40:45: loaded in 136 ms, "playing" 140 ms after
     * the request, and the clock of the page stood at 0. Held for 1.5 s it was "playing"
     * 1502 ms after "loading", and the clock followed. The phone reads the state within
     * 0.14 s of its request and then once a second: the held file is read as loading at
     * both readings before it plays, and neither ends its hold.
     */
    @Test public void aFileLoadedAtOnceIsHeldForOneAndAHalfSeconds() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        until(100);
        assertLoading(read(), 0);
        until(136);
        player.reports.onLoaded(45_000, 1280, 720);
        assertFalse("held", player.running);
        until(1_100);
        assertLoading(read(), 0);
        // Read as loading twice, as by the phone, and still held: 1.1 s is a hold no
        // phone was tried with.
        assertFalse(player.running);
        until(1_499);
        assertFalse(player.running);
        assertEquals(Arrays.asList("LOADING@0"), told);

        until(1_500);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
        assertEquals(1, holds.size());
        assertTrue(holds.get(0), holds.get(0).startsWith(
                "Player: held on loading for 1500 ms, read as loading 2 times by its sender"));

        player.positionMs = 590;
        until(2_100);
        PlaybackState third = read();
        assertTrue(third.readyToPlay);
        assertEquals(1, third.rate, 0);
        assertEquals(45, third.durationSeconds, 0);
        assertEquals(0.59, third.positionSeconds, 0);
        assertEquals(new TimeRange(0, 0.59), third.loadedRanges.get(0));
    }

    /**
     * An app is not held: X hands its videos over one after the other as its viewer swipes,
     * each loaded in some 300 to 440 ms, and each stood on its first picture until 1.5 s
     * after its request while it was held. Its video plays as soon as it is loaded, and
     * its sender is told so then.
     */
    @Test public void aVideoAnAppHandsOverPlaysAsSoonAsItIsLoaded() {
        ask("https://video.example/pl/clip.m3u8", 0, 1, APP);
        NotingPlayer player = made();
        until(100);
        assertLoading(read(), 0);
        until(343);
        player.reports.onLoaded(13_000, 720, 1280);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@343"), told);
        until(1_600);
        assertTrue("no hold ends", holds.isEmpty());
    }

    /**
     * The first reading comes milliseconds after the request, from another thread than
     * the one that makes the player: it may find no player yet, and is in the count the
     * log gives when the hold ends.
     */
    @Test public void aReadingThatComesBeforeThePlayerIsMadeIsCounted() {
        ask("http://192.0.2.1/clip.mp4", 0, 1);
        assertLoading(presenter.playbackState(), 0);
        NotingPlayer player = made();
        until(100);
        player.reports.onLoaded(45_000, 1280, 720);
        until(1_005);
        assertLoading(read(), 0);
        until(1_500);
        assertTrue(player.running);
        assertTrue(holds.toString(), holds.get(0).contains("read as loading 2 times"));
    }

    /** A sound an iPhone hands over by its address is held as a video is. */
    @Test public void aSoundIsHeldAsAVideoIs() {
        NotingPlayer player = play("http://192.0.2.1/tone.mp3");
        until(80);
        assertLoading(read(), 0);
        player.reports.onLoaded(40_046, 0, 0);
        until(1_080);
        assertLoading(read(), 0);
        until(1_499);
        assertFalse(player.running);
        until(1_500);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
    }

    /**
     * The hold is a time, not an answer the video waits for: a sender that never reads
     * the state is told "playing" 1.5 s after "loading" like any other.
     */
    @Test public void aSenderThatNeverReadsWaitsNoLonger() {
        NotingPlayer unread = play("http://192.0.2.1/clip.mp4");
        until(100);
        unread.reports.onLoaded(45_000, 1280, 720);
        until(1_499);
        assertFalse(unread.running);
        until(1_500);
        assertTrue(unread.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
        assertTrue(holds.toString(), holds.get(0).contains("read as loading 0 times"));
    }

    /**
     * "Read twice" is not "seen loading for long enough". A sender that reads in pairs,
     * by {@code GET /playback-info} and {@code GET /scrub} one after the other, has read
     * a file as loading twice within 6 ms of its request, and Safari does so when it asks
     * for a move during the hold. When two readings ended the hold, such a file was
     * "playing" as soon as it was loaded, 136 ms after its request: the start the hold is
     * there to prevent.
     */
    @Test public void readingsCloseTogetherDoNotShortenTheHold() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        until(5);
        assertLoading(read(), 0);
        until(6);
        assertLoading(read(), 0);
        until(136);
        player.reports.onLoaded(45_000, 1280, 720);
        assertFalse(player.running);
        assertEquals(Arrays.asList("LOADING@0"), told);
        until(1_005);
        assertLoading(read(), 0);
        until(1_006);
        assertLoading(read(), 0);
        until(1_499);
        assertFalse(player.running);
        until(1_500);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
        assertTrue(holds.toString(), holds.get(0).contains("read as loading 4 times"));
    }

    /**
     * The hold adds nothing to a loading that outlasts it and takes nothing off one: a
     * video that takes 3 s to load plays when it is loaded. One that takes 1372 ms, as
     * the first the iPhone handed over, is held for the rest of its 1.5 s.
     */
    @Test public void aVideoSlowerThanItsHoldPlaysWhenItIsLoaded() {
        NotingPlayer slower = play("http://192.0.2.1/trailer.mov");
        until(100);
        assertLoading(read(), 0);
        until(1_100);
        assertLoading(read(), 0);
        until(2_100);
        // The hold is over, and nothing to play yet: still a video that loads.
        assertLoading(read(), 0);
        assertFalse(slower.running);
        assertEquals(Arrays.asList("LOADING@0"), told);
        until(3_000);
        slower.reports.onLoaded(32_995, 852, 480);
        assertTrue(slower.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@3000"), told);

        told.clear();
        until(10_000);
        NotingPlayer slow = play("http://192.0.2.1/trailer.mov");
        until(11_372);
        slow.reports.onLoaded(32_995, 852, 480);
        assertFalse(slow.running);
        until(11_500);
        assertTrue(slow.running);
        assertEquals(Arrays.asList("LOADING@10000", "PLAYING@11500"), told);
    }

    /**
     * Safari on a Mac reads the state 5 ms after its request and runs a clock of its own
     * from the position it reads then; a length read while the video loads makes it ask
     * for a move to 0. Handed over at 32.551 s, a file loaded in 100 ms is held, and
     * reads all that time as it did when a file took 1.5 s to load: at its start, not
     * ready, of no length.
     */
    @Test public void safariReadsAHeldVideoAtItsStartAndOfNoLength() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 32.551336479, 1);
        until(5);
        assertLoading(read(), 32.551);

        until(100);
        player.reports.onLoaded(45_000, 1280, 720);
        assertEquals("moved to its start while held", 32_551, player.positionMs);
        player.reports.onMoved();
        assertFalse(player.running);
        until(1_005);
        assertLoading(read(), 32.551);
        assertFalse(player.running);
        assertEquals(Arrays.asList("LOADING@0"), told);

        until(1_500);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
        player.positionMs = 33_050;
        until(2_005);
        PlaybackState playing = read();
        assertTrue(playing.readyToPlay);
        assertEquals(45, playing.durationSeconds, 0);
        assertEquals(33.05, playing.positionSeconds, 0);
    }

    /**
     * Safari reads the state a millisecond or two after each move it asks for, and keeps
     * what it reads. A move asked of a video that is loaded and still held is read at
     * once, as the position of a video that loads; the video stays held, and plays from
     * where it was moved to.
     */
    @Test public void aMoveAskedOfAHeldVideoIsReadAtOnce() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 30, 1);
        until(5);
        assertLoading(read(), 30);
        until(100);
        player.reports.onLoaded(45_000, 1280, 720);
        player.reports.onMoved();
        assertFalse(player.running);

        until(300);
        presenter.onSeek(12);
        // Read before the main thread has handed the move over.
        assertLoading(presenter.playbackState(), 12);
        thread.pass(0);
        assertEquals(12_000, player.positionMs);
        assertLoading(read(), 12);
        assertFalse(player.running);
        until(1_500);
        assertTrue(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@1500"), told);
        PlaybackState moved = presenter.playbackState();
        assertTrue(moved.readyToPlay);
        assertEquals(12, moved.positionSeconds, 0);
    }

    /** A video asked for at speed 0 is held too, and then paused as its sender wants it. */
    @Test public void aVideoAskedForPausedIsPausedOnceItsHoldIsOver() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4", 0, 0);
        until(100);
        assertLoading(read(), 0);
        player.reports.onLoaded(45_000, 1280, 720);
        until(1_499);
        assertLoading(read(), 0);
        until(1_500);
        assertFalse(player.running);
        assertEquals(Arrays.asList("LOADING@0", "PAUSED@1500"), told);
        assertTrue(presenter.playbackState().readyToPlay);
    }

    /**
     * A video replaces the one before: its hold runs from its own request, and the
     * readings its sender made of the one before are not counted as its own.
     */
    @Test public void theNextVideoIsHeldFromItsOwnRequest() {
        NotingPlayer first = play("http://192.0.2.1/first.mp4");
        until(100);
        assertLoading(read(), 0);

        until(200);
        NotingPlayer second = play("http://192.0.2.1/second.mp4");
        assertTrue(first.released);
        until(205);
        assertLoading(read(), 0);
        until(300);
        second.reports.onLoaded(45_000, 1280, 720);
        until(1_500);
        // The hold of the first one would have ended here.
        assertFalse(second.running);
        until(1_700);
        assertTrue(second.running);
        assertEquals(Arrays.asList("LOADING@0", "LOADING@200", "PLAYING@1700"), told);
        assertEquals(1, holds.size());
        assertTrue(holds.get(0), holds.get(0).contains("read as loading 1 times"));
    }

    /** A video stopped while it is held is gone: the end of its hold starts nothing. */
    @Test public void aVideoStoppedWhileHeldNeverStarts() {
        NotingPlayer player = play("http://192.0.2.1/clip.mp4");
        until(100);
        player.reports.onLoaded(45_000, 1280, 720);
        until(400);
        presenter.onStop();
        thread.pass(0);
        assertTrue(player.released);
        until(3_000);
        read();
        assertFalse(player.running);
        assertEquals(Arrays.asList("LOADING@0"), told);
        assertTrue(holds.isEmpty());
    }

    /**
     * The option of the bench: a hold of the length a trial asks for, shorter or longer
     * than the rule, to look for the threshold with a phone; and 0, which is no hold:
     * the video plays when it is loaded, as before any video was held.
     */
    @Test public void aTrialSetsTheHoldOrTakesItAway() {
        presenter.trial().holdStarts(500);
        NotingPlayer half = play("http://192.0.2.1/clip.mp4");
        until(100);
        assertLoading(read(), 0);
        half.reports.onLoaded(45_000, 1280, 720);
        until(499);
        assertFalse(half.running);
        until(500);
        assertTrue(half.running);
        assertEquals(Arrays.asList("LOADING@0", "PLAYING@500"), told);

        told.clear();
        presenter.trial().holdStarts(3_000);
        until(10_000);
        NotingPlayer three = play("http://192.0.2.1/clip.mp4");
        until(10_100);
        three.reports.onLoaded(45_000, 1280, 720);
        until(12_999);
        assertFalse(three.running);
        until(13_000);
        assertTrue(three.running);
        assertEquals(Arrays.asList("LOADING@10000", "PLAYING@13000"), told);

        told.clear();
        holds.clear();
        presenter.trial().holdStarts(0);
        until(20_000);
        NotingPlayer none = play("http://192.0.2.1/clip.mp4");
        until(20_136);
        none.reports.onLoaded(45_000, 1280, 720);
        assertTrue(none.running);
        assertEquals(Arrays.asList("LOADING@20000", "PLAYING@20136"), told);
        // Read ready, and with its length, as soon as it is loaded.
        PlaybackState unheld = read();
        assertTrue(unheld.readyToPlay);
        assertEquals(45, unheld.durationSeconds, 0);
        assertTrue("no hold, and no line of one", holds.isEmpty());

        // And asked for nothing again, the bench gets the rule back.
        told.clear();
        presenter.trial().holdStarts(StartHold.BY_RULE);
        until(30_000);
        NotingPlayer ruled = play("http://192.0.2.1/clip.mp4");
        until(30_136);
        ruled.reports.onLoaded(45_000, 1280, 720);
        assertFalse(ruled.running);
        until(31_500);
        assertTrue(ruled.running);
        assertEquals(Arrays.asList("LOADING@30000", "PLAYING@31500"), told);
    }
}
