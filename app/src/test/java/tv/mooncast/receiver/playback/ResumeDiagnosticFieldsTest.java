package tv.mooncast.receiver.playback;

import static org.junit.Assert.*;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** The resume line describes the current accepted pause and the two numeric track clocks. */
public class ResumeDiagnosticFieldsTest {
    @Test public void acceptedPauseReportsItsTailPositionsAndOutputCounter() throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        pause(rig, true);
        String line = resume(rig);
        long tail = number(line, "sound after pause order (-?\\d+) ms");
        assertTrue(line, tail >= 257 && tail <= 284);
        assertTrue(line, number(line, "held position (-?\\d+) ms") >= 0);
        assertEquals(line, -1, number(line, "new position (-?\\d+) ms"));
        assertEquals(line, 0, number(line, "underruns (\\d+)"));
    }

    @Test public void aFollowingPhonePauseDoesNotReportThePreviousTelevisionOrder()
            throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.playFor(4000, true);
        pause(rig, true);
        resume(rig);
        pause(rig, false);
        String line = resume(rig);
        assertEquals(line, -1, number(line, "sound after pause order (-?\\d+) ms"));
        assertTrue(line, number(line, "held position (-?\\d+) ms") >= 0);
        assertEquals(line, 0, number(line, "underruns (\\d+)"));
    }

    private static void pause(PausedMusicRig rig, boolean ordered) throws Exception {
        if (ordered) rig.ordered(MusicCommand.PAUSE);
        rig.in(260, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(359, () -> rig.caps(true));
        rig.run(1700);
    }

    private static String resume(PausedMusicRig rig) throws Exception {
        rig.log.clear();
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(50);
        rig.in(65, () -> rig.caps(true));
        rig.in(75, rig::tellPlace);
        rig.run(4000);
        return rig.log.stream().filter(s -> s.contains("Music resumed:")).findFirst()
                .orElseThrow(() -> new AssertionError(rig.log.toString()));
    }

    private static long number(String line, String expression) {
        Matcher match = Pattern.compile(expression).matcher(line);
        assertTrue(line, match.find());
        return Long.parseLong(match.group(1));
    }
}
