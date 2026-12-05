package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Which readings of a video's state the log keeps, and what it says of each. */
public final class StateReadsTest {
    private static final long SECOND = 1_000_000_000L;

    private final StateReads reads = new StateReads();

    private static PlaybackState loading(double position) {
        return PlaybackState.builder().position(position).build();
    }

    private static PlaybackState playing(double position) {
        return PlaybackState.builder().duration(45).position(position).rate(1)
                .readyToPlay(true).buffer(false, false, true).loaded(0, 31.5).build();
    }

    /**
     * A sender that reads once a second, as the trial with an iPhone gave reason to think:
     * right after it asked, while the video loads, then while it plays, then after its end.
     */
    @Test public void onlyTheReadingsThatTellSomethingNewGetALine() {
        assertEquals("loading, at 11.317 s (reading 1)", reads.line(loading(11.317), 0));
        assertNull(reads.line(loading(11.317), SECOND));
        assertEquals("ready, rate 1.0, at 12.250 s of 45.000, loaded to 31.500 s (reading 3,"
                + " 1003 ms after the one before)",
                reads.line(playing(12.25), 2 * SECOND + 3_000_000));
        for (int second = 3; second < 30; second++) {
            assertNull(reads.line(playing(10 + second), second * SECOND));
        }
        assertEquals("no video (reading 31, 1000 ms after the one before)",
                reads.line(null, 30 * SECOND));
        assertNull(reads.line(null, 31 * SECOND));
    }

    /** What a sender reads right after it asked for a move is what it keeps: always a line. */
    @Test public void theFirstReadingAfterAnotherRequestGetsALine() {
        reads.line(playing(3), 0);
        assertNull(reads.line(playing(4), SECOND));
        reads.otherRequest();
        assertEquals("ready, rate 1.0, at 30.000 s of 45.000, loaded to 31.500 s (reading 3,"
                + " 2 ms after the one before)", reads.line(playing(30), SECOND + 2_000_000));
        assertNull(reads.line(playing(31), 2 * SECOND));
    }

    @Test public void aPauseAndAStallAreToldApartFromPlaying() {
        reads.line(playing(3), 0);
        PlaybackState paused = PlaybackState.builder().duration(45).position(4).rate(0)
                .readyToPlay(true).buffer(false, false, true).build();
        assertEquals("ready, rate 0.0, at 4.000 s of 45.000, loaded to 0.000 s (reading 2,"
                + " 1000 ms after the one before)", reads.line(paused, SECOND));
        PlaybackState stalled = PlaybackState.builder().duration(45).position(4).rate(0)
                .readyToPlay(true).buffer(true, false, false).build();
        assertEquals("ready, rate 0.0, buffer empty, at 4.000 s of 45.000, loaded to 0.000 s"
                + " (reading 3, 1000 ms after the one before)", reads.line(stalled, 2 * SECOND));
        // Loaded, and on its way to the position it starts at.
        PlaybackState moving = PlaybackState.builder().duration(45).position(20).build();
        assertEquals("not ready, rate 0.0, at 20.000 s (reading 4, 1000 ms after the one"
                + " before)", reads.line(moving, 3 * SECOND));
    }
}
