package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * The news of a player that are a line in the log and nothing else: its sender is told
 * nothing, and the video plays on. Run with the presenter of the app and a player that
 * only notes what it is told.
 */
public class PlayerNewsLogTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final List<Throwable> journalCauses = new ArrayList<>();
    private Runnable onLoad = () -> {};
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        made.loaded = onLoad;
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}
    }, new ReceiverLog() {
        @Override public void info(String message) { logged.add(message); }

        @Override public void warn(String message, Throwable cause) {
            logged.add(message);
            if (cause != null) journalCauses.add(cause);
        }
    }, 1920, 1080);

    @Test public void aPlayerThatRejectsAnAddressDoesNotForwardItsExceptionToTheJournal() {
        onLoad = () -> { throw new IllegalArgumentException("https://fixture-host.invalid/video"); };
        presenter.onPlay(new PlaybackRequest("https://example.invalid/clip.m3u8", 0, 0, 1,
                Collections.emptyMap()), status -> {});
        thread.pass(0);

        assertEquals(1, linesOf("Player: ").stream()
                .filter(line -> line.contains("the player refused the address")).count());
        assertTrue("The player forwarded an exception that can expose an address",
                journalCauses.isEmpty());
    }

    /** A video that plays: loaded, not held, its sender told "playing". */
    private NotingPlayer playing() {
        presenter.trial().holdStarts(0);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/hls/clip.m3u8", 0, 0, 1,
                Collections.emptyMap()), status -> told.add(status.toString()));
        thread.pass(0);
        NotingPlayer player = players.get(0);
        // The screen comes up and offers its surface.
        assertTrue(presenter.attach(new MediaPresenter.Screen() {
            @Override public void onVideo() {}

            @Override public void onVideoSize(int width, int height) {}

            @Override public void onSoundOnly(boolean soundOnly) {}

            @Override public void onOverlay(Overlay shown) {}

            @Override public void onPhoto(Bitmap photo) {}

            @Override public void onMediaEnded() {}
        }));
        presenter.setDisplay((SurfaceHolder) Proxy.newProxyInstance(
                SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
                (proxy, method, arguments) -> null));
        player.reports.onLoaded(60_000, 1280, 720);
        thread.pass(0);
        assertTrue(told.toString(), player.running);
        told.clear();
        logged.clear();
        return player;
    }

    private List<String> linesOf(String start) {
        List<String> lines = new ArrayList<>();
        for (String line : logged) {
            if (line.startsWith(start)) lines.add(line);
        }
        return lines;
    }

    @Test public void aPlayerThatCannotKeepUpIsALineInTheLogAndTheVideoPlaysOn() {
        NotingPlayer player = playing();
        player.reports.onNews(PlayerNews.SLOW, "50 pictures dropped in 812 ms");
        thread.pass(0);
        List<String> lines = linesOf("Player: cannot keep up: 50 pictures dropped in 812 ms, ");
        assertEquals(logged.toString(), 1, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains("state=PLAYING"));
        assertEquals(Arrays.asList(), told);
        assertTrue(player.running);
        assertFalse(player.released);
        assertFalse(PlayerNews.SLOW.endsTheVideo());
    }

    /**
     * A video stopped as it plays: media3 says the pictures it dropped fifty at a time, and
     * the rest when it stops, once its player is released, which no one hears. They are read
     * from the player before its release, and are a line of the log with where it stood.
     */
    @Test public void aVideoStoppedAsItPlaysSaysThePicturesItsPlayerDroppedAndDidNotSay() {
        NotingPlayer player = playing();
        player.positionMs = 12_345;
        player.droppedUnsaid = 17;

        presenter.onStop();
        thread.pass(0);

        assertTrue(player.released);
        assertFalse("asked before its release", player.droppedAskedReleased);
        List<String> lines = linesOf("Player: cannot keep up: 17 more pictures dropped, decoded"
                + " too late to be shown, counted as it is released, ");
        assertEquals(logged.toString(), 1, lines.size());
        assertTrue(lines.get(0), lines.get(0).contains("state=PLAYING position=12.345 s"));
        assertTrue("after the line of the stop",
                logged.indexOf(lines.get(0)) > logged.indexOf(linesOf("Player: stopped").get(0)));
    }

    /** A player that left nothing unsaid adds no line to its stop. */
    @Test public void aVideoStoppedWithNothingUnsaidAddsNoLine() {
        NotingPlayer player = playing();

        presenter.onStop();
        thread.pass(0);

        assertTrue(player.released);
        assertEquals(1, linesOf("Player: stopped").size());
        assertEquals(logged.toString(), Arrays.asList(), linesOf("Player: cannot keep up"));
    }

    /**
     * media3 is asked for its own count of the pictures it dropped, made current, and what it
     * said already is taken off; the player that waits for media3 asks the one it wraps.
     */
    @Test public void media3CountsWhatItDroppedLessWhatItSaid() throws IOException {
        String media3 = PictureSizesTest.source("Media3Player.java");
        assertTrue(media3.contains("news = new Media3News(course, reports, () -> released);"
                + " player.addAnalyticsListener(news);"));
        assertTrue(media3.contains("@Override public int droppedUnsaid() {"
                + " return news.droppedUnsaid(player.getVideoDecoderCounters()); }"));
        assertTrue(PictureSizesTest.source("PatientPlayer.java").contains(
                "@Override public int droppedUnsaid() { return player.droppedUnsaid(); }"));
    }

    /** Releasing the player also stops its caption listeners and clears their displayed text. */
    @Test public void media3ReleasesCaptionsBeforeItsUnderlyingPlayer() throws IOException {
        String media3 = PictureSizesTest.source("Media3Player.java");
        int release = media3.indexOf("@Override public void release() {");
        int captions = media3.indexOf("captions.release();", release);
        int underlying = media3.indexOf("player.release();", release);
        assertTrue("caption resources are released", captions > release);
        assertTrue("captions leave before the underlying player", underlying > captions);
    }

    @Test public void aChangeOfQualityIsALineInTheLogAndTheVideoPlaysOn() {
        NotingPlayer player = playing();
        player.reports.onNews(PlayerNews.QUALITY, "854x480 at 1473 kbit/s, with a new decoder");
        thread.pass(0);
        List<String> lines = linesOf(
                "Player: its pictures are now 854x480 at 1473 kbit/s, with a new decoder, ");
        assertEquals(logged.toString(), 1, lines.size());
        assertEquals(Arrays.asList(), told);
        assertTrue(player.running);
        assertFalse(player.released);
    }

    @Test public void aChoiceOfCaptionsIsALineInTheLogAndTheVideoPlaysOn() {
        NotingPlayer player = playing();
        player.reports.onNews(PlayerNews.CAPTIONS, "track 2 of 2 (fr), captions on");
        thread.pass(0);
        List<String> lines = linesOf("Player: its captions: track 2 of 2 (fr), captions on, ");
        assertEquals(logged.toString(), 1, lines.size());
        assertEquals(Arrays.asList(), told);
        assertTrue(player.running);
        assertFalse(player.released);
        assertFalse(PlayerNews.CAPTIONS.endsTheVideo());
    }

    /** News that mean nothing here leave no line at all. */
    @Test public void newsOfNothingAreNotLogged() {
        NotingPlayer player = playing();
        player.reports.onNews(PlayerNews.OTHER, "player info 703, 1200");
        thread.pass(0);
        assertEquals(Arrays.asList(), logged);
        assertEquals(Arrays.asList(), told);
        assertTrue(player.running);
    }

    @Test public void aChoiceOfSoundIsALineInTheLogAndTheVideoPlaysOn() {
        NotingPlayer player = playing();
        player.reports.onNews(PlayerNews.SOUND, "track 2 of 2 (fr), chosen by its sender");
        thread.pass(0);
        List<String> lines = linesOf("Player: its sound: track 2 of 2 (fr), chosen by its"
                + " sender, ");
        assertEquals(logged.toString(), 1, lines.size());
        assertEquals(Arrays.asList(), told);
        assertTrue(player.running);
        assertFalse(player.released);
        assertFalse(PlayerNews.SOUND.endsTheVideo());
    }
}
