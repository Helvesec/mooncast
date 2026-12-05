package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What a player that waits for its network passes back of the failures of the player it
 * stands for, and when it tells that player to load again: by a clock the test runs.
 */
public class PatientPlayerTest {
    private static final String LOST = "media3 error 2001 "
            + "(ERROR_CODE_IO_NETWORK_CONNECTION_FAILED): ConnectException";

    /** Notes every report in order. */
    private static final class Heard implements PlatformPlayer.Reports {
        final List<String> said = new ArrayList<>();

        @Override public void onLoaded(long durationMs, int width, int height) {
            said.add("loaded");
        }

        @Override public void onMoved() { said.add("moved"); }

        @Override public void onNews(PlayerNews news, String how) { said.add(news.name()); }

        @Override public void onBuffered(int percent) {}

        @Override public void onPictureSize(int width, int height) {}

        @Override public void onVideoTrack() { said.add("video track"); }

        @Override public void onTitle(String title) {}

        @Override public void onTracks(HudTracks played) { said.add("tracks " + played); }

        @Override public void onEnd() { said.add("end"); }

        @Override public void onError(FailureCause cause, String how) {
            said.add("error " + cause + ": " + how);
        }

        List<String> andForget() {
            List<String> before = new ArrayList<>(said);
            said.clear();
            return before;
        }
    }

    private final HandRunThread thread = new HandRunThread();
    private final Heard heard = new Heard();
    private final List<String> log = new ArrayList<>();
    private NotingPlayer inner;
    private final PatientPlayer player = new PatientPlayer(reports -> {
        inner = new NotingPlayer(reports);
        return inner;
    }, heard, thread, new ReceiverLog() {
        @Override public void info(String message) { log.add(message); }

        @Override public void warn(String message, Throwable cause) { log.add(message); }
    });

    private void playFor(long millis) {
        inner.reports.onLoaded(45_000, 1280, 720);
        heard.andForget();
        thread.pass(millis);
        inner.positionMs = millis;
    }

    @Test public void picturesCanBeStoppedAndRestoredThroughANetworkRetryWithoutMovingTheSound() {
        playFor(12_000);
        player.start();
        int starts = inner.starts;
        int pauses = inner.pauses;

        player.setPicturesNeeded(false);
        assertFalse(inner.picturesNeeded);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(1, inner.loadedAgain);
        assertFalse("a retry keeps the same choice", inner.picturesNeeded);
        player.setPicturesNeeded(true);

        assertEquals(Arrays.asList(false, true), inner.pictureOrders);
        assertTrue(inner.picturesNeeded);
        assertTrue(inner.running);
        assertEquals(starts, inner.starts);
        assertEquals(pauses, inner.pauses);
        assertEquals(12_000, inner.positionMs);
        assertTrue(inner.moves.isEmpty());
        assertEquals(0, inner.loads);
        assertFalse(inner.released);
    }

    @Test public void theVideoTrackIsReportedEvenWithoutADecodedPicture() {
        inner.reports.onVideoTrack();
        inner.reports.onLoaded(45_000, 0, 0);
        assertEquals(Arrays.asList("video track", "loaded"), heard.said);
    }

    @Test public void aNetworkLostWhileTheVideoPlaysIsAWaitForDataAndNoFailure() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        assertTrue(player.awaitsNetwork());
        assertFalse(inner.released);
        assertEquals("not told to load again at once", 0, inner.loadedAgain);
        assertEquals("Player: its network is lost at 12.000 s, 0 ms after it ran out of "
                + "data (" + LOST + "); it is waited for, 60 s more at the most",
                log.get(log.size() - 1));
    }

    @Test public void thePlayerIsToldToLoadAgainTwoSecondsAfterEachFailure() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS - 1);
        assertEquals(0, inner.loadedAgain);
        thread.pass(1);
        assertEquals(1, inner.loadedAgain);
        // It is at it: nothing more is asked until it has said how that went.
        thread.pass(8_000);
        assertEquals(1, inner.loadedAgain);

        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(2, inner.loadedAgain);
        assertEquals("told once that it waits", Arrays.asList("STALLED"), heard.said);
    }

    @Test public void theVideoGoesOnFromWhereItStoppedWhenItsSourceAnswersAgain() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        heard.andForget();

        // The player that loads again says that it waits, which was said, then that it has data.
        inner.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        assertEquals(Arrays.asList(), heard.said);
        thread.pass(700);
        inner.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        assertEquals(Arrays.asList("RESUMED"), heard.andForget());
        assertFalse(player.awaitsNetwork());
        assertEquals("loaded again from its place: never moved, never loaded anew",
                Arrays.asList(), inner.moves);
        assertEquals(12_000, player.positionMs());
        assertEquals("Player: its network is back after 2700 ms without data; the video "
                + "goes on from 12.000 s", log.get(log.size() - 1));

        // Nothing of the wait is left: no order, no failure, however long it plays on.
        thread.pass(10 * NetworkWait.LASTS_MS);
        assertEquals(1, inner.loadedAgain);
        assertEquals(Arrays.asList(), heard.said);
    }

    @Test public void theVideoIsGivenUpAfterAMinuteWithTheFailureItLastHad() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        for (int asked = 1; asked <= 11; asked++) {
            thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
            assertEquals(asked, inner.loadedAgain);
            thread.pass(3_000);
            inner.reports.onError(FailureCause.UNREACHABLE, "attempt " + asked);
        }
        // 55 s into the wait.
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(4_999);
        assertEquals(Arrays.asList(), heard.said);
        thread.pass(1);
        assertEquals(Arrays.asList("error UNREACHABLE: attempt 11; without data for 60 s, "
                + "its network is waited for no longer"), heard.andForget());
        assertFalse(player.awaitsNetwork());

        // Whoever hears that releases the player; until then nothing more is ordered.
        thread.pass(60_000);
        assertEquals(12, inner.loadedAgain);
        assertEquals(Arrays.asList(), heard.said);
    }

    /** A player that is still at its last attempt when the minute is over is not waited for. */
    @Test public void theMinuteEndsTheWaitWhateverThePlayerIsDoing() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.LASTS_MS - 1);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(1);
        assertEquals(Arrays.asList("error UNREACHABLE: " + LOST
                + "; without data for 60 s, its network is waited for no longer"), heard.said);
    }

    /**
     * media3 asked for 18 s by itself for a stream in pieces before it reported the
     * failure, on the bench: the sender read "loading" from the first of them.
     */
    @Test public void theMinuteCountsFromTheMomentThePlayerRanOutOfData() {
        playFor(12_000);
        inner.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(18_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals("Player: its network is lost at 12.000 s, 18000 ms after it ran out of "
                + "data (" + LOST + "); it is waited for, 42 s more at the most",
                log.get(log.size() - 1));
        thread.pass(41_999);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(1);
        assertEquals(Arrays.asList("error UNREACHABLE: " + LOST
                + "; without data for 60 s, its network is waited for no longer"), heard.said);
    }

    /** A wait for data that ended is no part of the next loss. */
    @Test public void aWaitForDataThatEndedIsNotCountedInALaterLoss() {
        playFor(12_000);
        inner.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        thread.pass(30_000);
        inner.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        thread.pass(40_000);
        heard.andForget();
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.LASTS_MS - 1);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(1);
        assertEquals(1, heard.said.size());
    }

    /** Still for more than a minute already: its first failure is its last. */
    @Test public void aVideoWithoutDataForAMinuteAlreadyFailsWhenItsPlayerGivesUp() {
        playFor(12_000);
        inner.reports.onNews(PlayerNews.STALLED, "media3 buffers");
        thread.pass(75_000);
        heard.andForget();
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals(Arrays.asList("error UNREACHABLE: " + LOST
                + ", after 75000 ms without data"), heard.said);
        assertFalse(player.awaitsNetwork());
        thread.pass(NetworkWait.LASTS_MS);
        assertEquals(0, inner.loadedAgain);
    }

    @Test public void aFailureThatIsNotOfTheNetworkIsPassedBackAtOnce() {
        playFor(12_000);
        for (FailureCause cause : FailureCause.values()) {
            if (cause == FailureCause.UNREACHABLE) continue;
            inner.reports.onError(cause, "said");
            assertEquals(Arrays.asList("error " + cause + ": said"), heard.andForget());
            assertFalse(player.awaitsNetwork());
        }
        thread.pass(NetworkWait.LASTS_MS);
        assertEquals(0, inner.loadedAgain);
    }

    @Test public void aVideoThatWasNeverLoadedIsNotWaitedFor() {
        thread.pass(900);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals(Arrays.asList("error UNREACHABLE: " + LOST), heard.said);
        thread.pass(NetworkWait.LASTS_MS);
        assertEquals(0, inner.loadedAgain);
    }

    /** Its server is back and answers that the video is gone: a minute changes nothing. */
    @Test public void aFailureOfAnotherKindEndsTheWait() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        thread.pass(400);
        heard.andForget();
        inner.reports.onError(FailureCause.NOT_FOUND, "media3 error 2004");
        assertEquals(Arrays.asList("error NOT_FOUND: media3 error 2004, after 2400 ms "
                + "without data"), heard.andForget());
        assertFalse(player.awaitsNetwork());
        thread.pass(NetworkWait.LASTS_MS);
        assertEquals(1, inner.loadedAgain);
        assertEquals(Arrays.asList(), heard.said);
    }

    @Test public void theNextLossHasAMinuteOfItsOwn() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(50_000);
        inner.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        thread.pass(30_000);
        heard.andForget();

        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.LASTS_MS - 1);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        thread.pass(1);
        assertEquals(1, heard.said.size());
    }

    @Test public void aPlayerThatCannotLoadAgainGivesTheVideoUpWhenToldTo() {
        playFor(12_000);
        inner.loadsAgain = false;
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        assertEquals(Arrays.asList("STALLED", "error UNREACHABLE: " + LOST
                + "; its player cannot load again"), heard.said);
        assertFalse(player.awaitsNetwork());
    }

    @Test public void aPlayerThatIsReleasedWaitsForNothing() {
        playFor(12_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        heard.andForget();
        player.release();
        assertTrue(inner.released);
        assertFalse(player.awaitsNetwork());
        thread.pass(2 * NetworkWait.LASTS_MS);
        assertEquals(0, inner.loadedAgain);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        assertEquals(Arrays.asList(), heard.said);
    }

    @Test public void theVideoThatEndsWhileItWaitsIsOver() {
        playFor(44_000);
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        thread.pass(NetworkWait.ASKS_AGAIN_AFTER_MS);
        inner.reports.onNews(PlayerNews.RESUMED, "media3 has data again");
        inner.reports.onEnd();
        assertEquals(Arrays.asList("STALLED", "RESUMED", "end"), heard.andForget());
        thread.pass(2 * NetworkWait.LASTS_MS);
        assertEquals(Arrays.asList(), heard.said);
    }

    /** Orders reach the player while its network is waited for, as at any other time. */
    @Test public void ordersArePassedOnDuringTheWait() {
        playFor(12_000);
        player.start();
        inner.reports.onError(FailureCause.UNREACHABLE, LOST);
        player.pause();
        assertFalse(inner.running);
        player.seekTo(30_000);
        assertEquals(Arrays.asList(30_000L), inner.moves);
        assertEquals(30_000, player.positionMs());
        player.setVolume(0.5f);
        assertEquals(0.5f, inner.volume, 0f);
    }

    @Test public void aFailureOfTheRelayIsLeftToThePlayerWhenItIsOneOfTheNetwork() {
        assertFalse("not before the video is loaded",
                player.keepsThrough(FailureCause.UNREACHABLE, "the web did not answer"));
        playFor(12_000);
        assertTrue(player.keepsThrough(FailureCause.UNREACHABLE, "the web did not answer"));
        assertFalse(player.keepsThrough(FailureCause.PROTECTED, "its content is protected"));
        assertFalse(player.keepsThrough(FailureCause.OTHER, "its sender answered 500"));
        // Left to the player: nothing is said or ordered until the player itself fails.
        assertFalse(player.awaitsNetwork());
        assertEquals(Arrays.asList(), heard.said);
        thread.pass(NetworkWait.LASTS_MS);
        assertEquals(0, inner.loadedAgain);
    }
}
