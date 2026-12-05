package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;

public class AudioIncidentsTest {
    private static final int RATE = 48000;
    /** Frames of 10 ms. */
    private static final int TEN_MS = 480;

    private final PlaybackStats stats = new PlaybackStats(false);
    private final List<String> lines = new ArrayList<>();
    private final AudioIncidents incidents = new AudioIncidents(stats, new ReceiverLog() {
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message, Throwable cause) { lines.add(message); }
    }, RATE, TEN_MS);

    private long counted(String name) {
        String line = stats.report(0);
        Matcher field = Pattern.compile(" " + name + "=(\\d+)").matcher(line);
        assertTrue(line, field.find());
        return Long.parseLong(field.group(1));
    }

    @Test public void theFirstPlacementIsTheStartOfTheSoundAndNotARealignment() {
        // 1.7 s of silence before the first sound, then sound left out at its start.
        incidents.measured(false, false, true, 170 * TEN_MS);
        incidents.leftOutByPlacement(TEN_MS);
        incidents.measured(true, false, true, 0);
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("added_ms"));
        // The sound it left out is not heard, start or not.
        assertEquals(10, counted("cut_ms"));
    }

    @Test public void soundPlacedAgainCountsWhatItCutAndWhatItAdded() {
        incidents.measured(false, false, true, 5 * TEN_MS);
        // 150 ms late: left out over the frames that follow.
        incidents.measured(true, true, true, 0);
        incidents.leftOutByPlacement(TEN_MS);
        incidents.leftOutByPlacement(14 * TEN_MS);
        // Placed afresh after a jump, 30 ms early.
        incidents.measured(false, false, true, 3 * TEN_MS);
        assertEquals(2, counted("realigned"));
        assertEquals(150, counted("cut_ms"));
        assertEquals(30, counted("added_ms"));
    }

    @Test public void aPlacementInSeveralStretchesIsOneRealignment() {
        incidents.measured(false, false, true, 0);
        // Half a second early: 200 ms of silence at a time, measured again in between.
        incidents.measured(true, true, false, 20 * TEN_MS);
        incidents.measured(false, false, false, 20 * TEN_MS);
        incidents.measured(false, false, true, 10 * TEN_MS);
        assertEquals(1, counted("realigned"));
        assertEquals(500, counted("added_ms"));
    }

    @Test public void soundLeftOutLateWhileARealignmentCutsItIsThatRealignmentStill() {
        incidents.measured(false, false, true, 0);
        // 150 ms late: placed again, then the frames that waited are left out for being late,
        // and what follows them is placed afresh.
        incidents.measured(true, true, true, 0);
        incidents.leftOutLate(90 * 1_000_000L, 0);
        incidents.measured(false, false, true, 0);
        assertEquals(1, counted("realigned"));
        // A measurement finds the sound on time: what comes next is another incident.
        incidents.measured(true, false, true, 0);
        incidents.leftOutLate(90 * 1_000_000L, 0);
        incidents.measured(false, false, true, 0);
        assertEquals(2, counted("realigned"));
    }

    @Test public void soundPlacedAgainAfterLateSoundWasLeftOutIsARealignmentOfItsOwn() {
        incidents.measured(false, false, true, 0);
        incidents.measured(true, true, true, 0);
        incidents.leftOutLate(90 * 1_000_000L, 0);
        // Placed afresh after that sound, and found off its deadline again at the next look.
        incidents.measured(false, false, true, 0);
        incidents.measured(true, true, true, 0);
        assertEquals(2, counted("realigned"));
    }

    @Test public void soundLeftOutForBeingLateIsCountedWithWhatWasCut() {
        for (int i = 0; i < 13; i++) incidents.leftOutLate(90 * 1_000_000L, 0);
        assertEquals(13, counted("left_out"));
        assertEquals(130, counted("cut_ms"));
    }

    @Test public void soundDiscardedByTheSenderStartsAgainWithoutARealignment() {
        incidents.measured(false, false, true, 0);
        incidents.discarded();
        incidents.measured(false, false, true, 50 * TEN_MS);
        assertEquals(0, counted("realigned"));
        assertEquals(0, counted("added_ms"));
    }

    @Test public void underrunsAreAddedOutputAfterOutput() {
        incidents.underruns(2);
        incidents.underruns(3);
        incidents.outputReopened();
        incidents.underruns(1);
        assertEquals(4, counted("underruns"));
        assertEquals(1, counted("reopened"));
    }
}
