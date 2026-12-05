package tv.mooncast.receiver.media;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.PlayerCourse.State;

/**
 * What a media3 player is heard to say, from the states it goes through: the reports the
 * rules of a video played from its address were written for.
 */
public class PlayerCourseTest {
    /** Notes every report in order, and may answer one as the video does. */
    private static final class Heard implements PlatformPlayer.Reports {
        final List<String> said = new ArrayList<>();
        /** What the video does when it hears that it is loaded, or that it moved. */
        Runnable onLoaded = () -> {};
        Runnable onMoved = () -> {};

        @Override public void onLoaded(long durationMs, int width, int height) {
            said.add("loaded " + durationMs + " " + width + "x" + height);
            onLoaded.run();
        }

        @Override public void onMoved() {
            said.add("moved");
            onMoved.run();
        }

        @Override public void onNews(PlayerNews news, String how) { said.add(news.name()); }

        @Override public void onBuffered(int percent) { said.add("buffered " + percent); }

        @Override public void onPictureSize(int width, int height) {
            said.add("size " + width + "x" + height);
        }

        @Override public void onTitle(String title) { said.add("title " + title); }

        @Override public void onTracks(HudTracks played) {}

        @Override public void onEnd() { said.add("end"); }

        @Override public void onError(FailureCause cause, String how) {
            said.add("error " + how);
        }

        List<String> andForget() {
            List<String> before = new ArrayList<>(said);
            said.clear();
            return before;
        }
    }

    private final Heard heard = new Heard();
    private final PlayerCourse course = new PlayerCourse(heard);

    private void state(State now) {
        course.state(now, 45_000, 1280, 720);
    }

    @Test public void aVideoIsLoadedTheFirstTimeItsPlayerIsReadyAndOnlyThen() {
        state(State.BUFFERING);
        assertEquals("a video that loads is not one that waits for data",
                Arrays.asList(), heard.said);
        assertFalse(course.isLoaded());

        state(State.READY);
        assertEquals(Arrays.asList("loaded 45000 1280x720"), heard.andForget());
        assertTrue(course.isLoaded());

        // Ready again after a wait: it has data again, it is not loaded a second time.
        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("STALLED", "RESUMED"), heard.said);
    }

    @Test public void aPlayerThatBuffersOnceLoadedWaitsForDataAndSaysSoOnce() {
        state(State.READY);
        heard.andForget();
        state(State.BUFFERING);
        state(State.BUFFERING);
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        state(State.READY);
        state(State.READY);
        assertEquals(Arrays.asList("RESUMED"), heard.said);
    }

    /**
     * media3 stands idle after an error, which is no state the course hears of. Told to
     * load again it buffers and then is ready: the video has data again, and whoever
     * waited for that must hear it whatever the player was doing when it gave up.
     */
    @Test public void aPlayerThatLoadsAgainWaitsForDataUntilItIsReady() {
        state(State.READY);
        heard.andForget();

        // It gave up while it played, without ever saying that it waited.
        state(State.IDLE);
        course.loadsAgain();
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        state(State.BUFFERING);
        assertEquals(Arrays.asList(), heard.said);
        state(State.READY);
        assertEquals(Arrays.asList("RESUMED"), heard.andForget());

        // It gave up while it waited for data: it is not said to wait a second time.
        state(State.BUFFERING);
        state(State.IDLE);
        heard.andForget();
        course.loadsAgain();
        assertEquals(Arrays.asList(), heard.said);
        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("RESUMED"), heard.said);
    }

    /** A move asked for while the video was given up is done when it has data again. */
    @Test public void aPlayerThatLoadsAgainAfterAMoveSaysBothThatItHasDataAndThatItMoved() {
        state(State.READY);
        heard.andForget();
        state(State.IDLE);
        course.moveAsked();
        course.moveTakesLong();
        assertEquals(Arrays.asList(), heard.said);

        course.loadsAgain();
        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("STALLED", "RESUMED", "moved"), heard.said);
    }

    @Test public void aVideoThatWasNeverLoadedDoesNotLoadAgain() {
        state(State.BUFFERING);
        course.loadsAgain();
        assertEquals(Arrays.asList(), heard.said);
        state(State.READY);
        assertEquals(Arrays.asList("loaded 45000 1280x720"), heard.said);
    }

    /**
     * media3 says "moved" the instant it is asked, with nothing to show yet, and buffers
     * for every move. The move is done when the player is ready again; a video that
     * plays is not said to wait for the few milliseconds that takes, as it was not when
     * the player of the platform moved it.
     */
    @Test public void aMoveIsDoneWhenThePlayerIsReadyAgainAndIsNoWaitForData() {
        state(State.READY);
        heard.andForget();

        course.moveAsked();
        assertEquals(Arrays.asList(), heard.said);
        state(State.BUFFERING);
        assertEquals(Arrays.asList(), heard.said);
        state(State.READY);
        assertEquals(Arrays.asList("moved"), heard.andForget());

        // The time a move may take passes after it is done: nothing to say.
        course.moveTakesLong();
        assertEquals(Arrays.asList(), heard.said);

        // Buffering without a move asked is a wait for data, said at once.
        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("STALLED", "RESUMED"), heard.said);
    }

    /** What it moves to is not loaded: after half a second the video waits for data. */
    @Test public void aMoveThatTakesLongIsAWaitForData() {
        assertEquals(500, PlayerCourse.MOVE_IN_SILENCE_MS);
        state(State.READY);
        heard.andForget();

        course.moveAsked();
        state(State.BUFFERING);
        course.moveTakesLong();
        assertEquals(Arrays.asList("STALLED"), heard.andForget());
        course.moveTakesLong();
        state(State.READY);
        assertEquals(Arrays.asList("RESUMED", "moved"), heard.said);
    }

    /** A move asked of a video that already waits for data changes nothing of that. */
    @Test public void aMoveWhileWaitingForDataKeepsWaiting() {
        state(State.READY);
        state(State.BUFFERING);
        assertEquals(Arrays.asList("loaded 45000 1280x720", "STALLED"), heard.andForget());
        course.moveAsked();
        course.moveTakesLong();
        state(State.READY);
        assertEquals(Arrays.asList("RESUMED", "moved"), heard.said);
    }

    /**
     * The video is told where to start as it hears that it is loaded. That move is not
     * done by the state that said "loaded": it is the next "ready" that tells.
     */
    @Test public void theMoveToTheStartAskedOnLoadingIsDoneByTheNextReady() {
        heard.onLoaded = course::moveAsked;
        state(State.READY);
        assertEquals(Arrays.asList("loaded 45000 1280x720"), heard.andForget());

        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("moved"), heard.said);
    }

    @Test public void twoMovesAskedBeforeThePlayerIsReadyAreOneMoveDone() {
        state(State.READY);
        heard.andForget();
        course.moveAsked();
        state(State.BUFFERING);
        course.moveAsked();
        state(State.READY);
        assertEquals(Arrays.asList("moved"), heard.said);
    }

    @Test public void theEndIsToldAfterWhatLedToIt() {
        state(State.READY);
        heard.andForget();
        state(State.ENDED);
        assertEquals(Arrays.asList("end"), heard.andForget());

        // A move to the very end: done, then the end.
        course.moveAsked();
        state(State.BUFFERING);
        state(State.ENDED);
        assertEquals(Arrays.asList("moved", "end"), heard.said);
    }

    /** A video so short that its player is never "ready" is loaded, then ended. */
    @Test public void aVideoThatEndsBeforeItWasReadyIsLoadedThenEnded() {
        state(State.BUFFERING);
        state(State.ENDED);
        assertEquals(Arrays.asList("loaded 45000 1280x720", "end"), heard.andForget());
    }

    /** Unless it is told to move as it hears "loaded": then it has not ended. */
    @Test public void aVideoMovedAsItLoadsHasNotEndedYet() {
        heard.onLoaded = course::moveAsked;
        state(State.ENDED);
        assertEquals(Arrays.asList("loaded 45000 1280x720"), heard.andForget());
        state(State.BUFFERING);
        state(State.READY);
        assertEquals(Arrays.asList("moved"), heard.said);
    }

    @Test public void theFirstPictureIsToldOnce() {
        course.pictureDrawn();
        course.pictureDrawn();
        assertEquals(Arrays.asList("FIRST_PICTURE"), heard.said);
    }

    /**
     * media3 leaves out a track no decoder takes and plays the rest without a word.
     * Either is the news that ends the video: pictures left out are a sound over a black
     * screen, a sound left out is a video that plays to its end without a sound, and its
     * sender believes it plays.
     */
    @Test public void picturesOrASoundLeftOutAreToldOnceEach() {
        course.chosen(null, null);
        assertEquals(Arrays.asList(), heard.said);

        course.chosen(null, "its sound, audio/ac4");
        course.chosen(null, "its sound, audio/ac4");
        assertEquals(Arrays.asList("NO_SOUND"), heard.andForget());
        assertTrue(PlayerNews.NO_SOUND.endsTheVideo());

        course.chosen("its pictures, video/dolby-vision 853x480", "its sound, audio/ac4");
        course.chosen("its pictures, video/dolby-vision 853x480", null);
        assertEquals(Arrays.asList("NO_PICTURE"), heard.said);
        assertTrue(PlayerNews.NO_PICTURE.endsTheVideo());
    }

    /**
     * media3 names the tracks it read and plays none of. A track it has no reader for it
     * does not name at all: that one is known by the index of the file, when the file
     * describes pictures, or a sound, and media3 read none.
     */
    @Test public void aTrackTheFileDescribesAndMedia3DidNotReadIsLeftOut() {
        assertEquals("its sound, a track its file describes as ima4 and media3 has no "
                + "reader for", PlayerCourse.leftOut("its sound", null, false, "ima4"));
        assertEquals("its pictures, a track its file describes as jpeg and media3 has no "
                + "reader for", PlayerCourse.leftOut("its pictures", null, false, "jpeg"));
        // media3 read a track of that kind and plays it: nothing is left out.
        assertNull(PlayerCourse.leftOut("its sound", null, true, "mp4a"));
        // A sound alone, a playlist, a file without such an index: nothing to compare.
        assertNull(PlayerCourse.leftOut("its pictures", null, false, null));
        // What media3 says itself of a track it read and does not play stays as it was.
        assertEquals("its sound, audio/ac3", PlayerCourse.leftOut("its sound",
                "its sound, audio/ac3", true, "ac-3"));
    }

    /** The video released its player as it heard a report: nothing follows. */
    @Test public void aPlayerReleasedDuringAReportSaysNothingMore() {
        state(State.READY);
        course.moveAsked();
        state(State.BUFFERING);
        heard.andForget();
        heard.onMoved = course::close;
        state(State.ENDED);
        assertEquals(Arrays.asList("moved"), heard.andForget());

        state(State.READY);
        course.moveTakesLong();
        course.quality("416x234");
        course.quality("1280x720");
        course.pictureDrawn();
        course.chosen("its pictures, video/avc", "its sound, audio/mp4a-latm");
        assertEquals(Arrays.asList(), heard.said);
    }

    @Test public void aPlayerThatGaveUpSaysNothingByItsState() {
        state(State.IDLE);
        assertEquals(Arrays.asList(), heard.said);
        assertFalse(course.isLoaded());
    }

    /** What the video starts with is no change; each quality after it is one, told once. */
    @Test public void aChangeOfQualityIsToldAndTheFirstQualityIsNot() {
        course.quality("854x480 at 1468 kbit/s");
        course.quality("854x480 at 1468 kbit/s");
        assertEquals(Arrays.asList(), heard.said);
        course.quality("416x234 at 480 kbit/s");
        course.quality("416x234 at 480 kbit/s");
        course.quality("1280x720 at 40000 kbit/s");
        assertEquals(Arrays.asList("QUALITY", "QUALITY"), heard.said);
        assertFalse(PlayerNews.QUALITY.endsTheVideo());
    }

    /**
     * The decoder of the emulator went on from 1280x720 to 416x234 as if nothing had
     * changed; every other is left to do what it says it does.
     */
    @Test public void theDecoderOfTheEmulatorIsSetUpAnewWhenTheSizeChanges() {
        assertFalse(PlayerCourse.decoderGoesOn("c2.goldfish.h264.decoder", 1280, 720, 416, 234));
        assertFalse(PlayerCourse.decoderGoesOn("c2.goldfish.h264.decoder", 1280, 720, 1280, 544));
        assertFalse(PlayerCourse.decoderGoesOn("OMX.android.goldfish.h264.decoder",
                854, 480, 1280, 720));
        assertTrue(PlayerCourse.decoderGoesOn("c2.goldfish.h264.decoder", 1280, 720, 1280, 720));
        assertTrue(PlayerCourse.decoderGoesOn("c2.android.avc.decoder", 1280, 720, 416, 234));
        assertTrue(PlayerCourse.decoderGoesOn("c2.mtk.avc.decoder", 1280, 720, 416, 234));
    }

    /** The video an iPhone handed over said 853x480 for pictures coded 854 wide. */
    @Test public void aDecoderIsNeverToldAnOddSize() {
        assertEquals(854, PlayerCourse.forDecoder(853));
        assertEquals(480, PlayerCourse.forDecoder(480));
        assertEquals(1280, PlayerCourse.forDecoder(1280));
        assertEquals(2, PlayerCourse.forDecoder(1));
        // What is no size stays what it was.
        assertEquals(0, PlayerCourse.forDecoder(0));
        assertEquals(-1, PlayerCourse.forDecoder(-1));
    }

    @Test public void picturesAreSizedAsTheyAreShown() {
        assertArrayEquals(new int[] {1280, 720}, PlayerCourse.shown(1280, 720, 1f, 0));
        assertArrayEquals(new int[] {1280, 720}, PlayerCourse.shown(1280, 720, 1f, 180));
        // Coded on its side, as a telephone held upright films.
        assertArrayEquals(new int[] {1080, 1920}, PlayerCourse.shown(1920, 1080, 1f, 90));
        assertArrayEquals(new int[] {1080, 1920}, PlayerCourse.shown(1920, 1080, 1f, 270));
        // Points that are not square: 720x576 shown 16:9.
        assertArrayEquals(new int[] {1024, 576}, PlayerCourse.shown(720, 576, 64f / 45, 0));
        // A sound has no picture, and a player that knows no size says a negative one.
        assertArrayEquals(new int[] {0, 0}, PlayerCourse.shown(-1, -1, 1f, 0));
        assertArrayEquals(new int[] {0, 0}, PlayerCourse.shown(0, 0, 1f, 0));
        // A shape that means nothing is left out.
        assertArrayEquals(new int[] {853, 480}, PlayerCourse.shown(853, 480, 0f, 0));
    }
}
