package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * A video whose sound, or whose pictures, no decoder of the device takes is given up
 * whichever player says so, and in the words that player said it in: the player of the
 * platform by a number, media3 by the track it left out. Run with the presenter of the
 * app, a player that only notes what it is told and, for media3, the rule that turns
 * what media3 chose to play into reports ({@link PlayerCourse}).
 */
public class LeftOutTrackTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlatformPlayer.Reports> heardBy = new ArrayList<>();
    private final List<String> told = new ArrayList<>();
    private final List<String> logged = new ArrayList<>();
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        heardBy.add(reports);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() {}

        @Override public void onViewerLeft() {}
    }, new ReceiverLog() {
        @Override public void info(String message) { logged.add(message); }

        @Override public void warn(String message, Throwable cause) { logged.add(message); }
    }, 1920, 1080);

    /** A video that was asked for and still loads: its sender was told "loading". */
    private NotingPlayer loading() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/film.mp4", 0, 0, 1,
                Collections.emptyMap()), status -> told.add(status.toString()));
        thread.pass(0);
        assertEquals(Arrays.asList("LOADING"), told);
        return players.get(0);
    }

    private List<String> refusals() {
        List<String> lines = new ArrayList<>();
        for (String line : logged) {
            int at = line.indexOf(" cannot be played: ");
            if (at >= 0) lines.add(line.substring(at + " cannot be played: ".length()));
        }
        return lines;
    }

    /**
     * media3 has no number for it: it leaves the sound out and plays the pictures. The
     * video is given up before its sender was ever told that it plays.
     */
    @Test public void aSoundMedia3LeavesOutGivesTheVideoUp() {
        NotingPlayer player = loading();
        PlayerCourse course = new PlayerCourse(heardBy.get(0));

        course.chosen(null, "its sound, audio/ac3 ac-3");
        thread.pass(0);

        assertEquals(Arrays.asList("its sound cannot be decoded "
                + "(media3 plays none of its sound, audio/ac3 ac-3)"), refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(player.released);
        assertFalse(player.running);
    }

    /** The same for pictures, which media3 leaves out to play the sound alone. */
    @Test public void picturesMedia3LeavesOutGiveTheVideoUp() {
        NotingPlayer player = loading();
        PlayerCourse course = new PlayerCourse(heardBy.get(0));

        course.chosen("its pictures, video/hevc hvc1.2.4.L123.B0 1920x1080", null);
        thread.pass(0);

        assertEquals(Arrays.asList("its pictures cannot be decoded (media3 plays none of "
                + "its pictures, video/hevc hvc1.2.4.L123.B0 1920x1080)"), refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(player.released);
    }

    /**
     * A sound media3 has no reader for is one it does not name: the index of the file
     * does. Measured on the bench before this rule with H.264 pictures and a sound coded
     * "ima4" in a MOV file: the pictures played to their end without a sound and the
     * sender was told "playing". The same for pictures coded "jpeg" over an AAC sound,
     * which played as a sound alone.
     */
    @Test public void aTrackMedia3HasNoReaderForGivesTheVideoUp() {
        NotingPlayer player = loading();
        PlayerCourse course = new PlayerCourse(heardBy.get(0));

        course.chosen(PlayerCourse.leftOut("its pictures", null, true, "avc1"),
                PlayerCourse.leftOut("its sound", null, false, "ima4"));
        thread.pass(0);

        assertEquals(Arrays.asList("its sound cannot be decoded (media3 plays none of its "
                + "sound, a track its file describes as ima4 and media3 has no reader for)"),
                refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(player.released);

        told.clear();
        logged.clear();
        players.clear();
        heardBy.clear();
        NotingPlayer next = loading();
        new PlayerCourse(heardBy.get(0)).chosen(
                PlayerCourse.leftOut("its pictures", null, false, "jpeg"),
                PlayerCourse.leftOut("its sound", null, true, "mp4a"));
        thread.pass(0);
        assertEquals(Arrays.asList("its pictures cannot be decoded (media3 plays none of "
                + "its pictures, a track its file describes as jpeg and media3 has no reader "
                + "for)"), refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(next.released);
    }

    /**
     * A video with neither is given up once, for its sound, which media3 is asked about
     * first: the sender is told one failure, and the log has one line.
     */
    @Test public void aVideoMedia3PlaysNothingOfIsGivenUpOnce() {
        loading();
        PlayerCourse course = new PlayerCourse(heardBy.get(0));

        course.chosen("its pictures, video/dolby-vision 3840x2160", "its sound, audio/ac4");
        thread.pass(0);

        assertEquals(Arrays.asList("its sound cannot be decoded "
                + "(media3 plays none of its sound, audio/ac4)"), refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
    }

    /**
     * The player of the platform says the same by its numbers, 804 for the sound and 805
     * for the pictures, and the line of the log keeps them as it wrote them before the
     * players reported in words.
     */
    @Test public void thePlayerOfThePlatformSaysItByItsNumbers() {
        NotingPlayer player = loading();
        player.reports.onNews(PlayerNews.of(804), "player info 804, -2147483648");
        thread.pass(0);
        assertEquals(Arrays.asList("its sound cannot be decoded "
                + "(player info 804, -2147483648)"), refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(player.released);

        told.clear();
        logged.clear();
        players.clear();
        NotingPlayer next = loading();
        next.reports.onNews(PlayerNews.of(805), "player info 805, -38");
        thread.pass(0);
        assertEquals(Arrays.asList("its pictures cannot be decoded (player info 805, -38)"),
                refusals());
        assertEquals(Arrays.asList("LOADING", "FAILED"), told);
        assertTrue(next.released);
    }
}
