package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/** Pauses as they were measured, replayed on the real classes with simulated time. */
public class ResumeReplayTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;
    /** What a start is bent over, and a little more. */
    private static final int BEND = JoinRamp.framesAt(RATE) + 10;

    /**
     * One pause: how long after the order the app stopped and "paused" came, when the order
     * to play was taken, how long after it the music went on, "playing" came and the place
     * was told, and how far the sender's place moved besides the pause.
     */
    private static final class Pause {
        final double stops;
        final double paused;
        final double played;
        final double music;
        final double playing;
        final double place;
        final double moved;
        final boolean settled;

        Pause(double stops, double paused, double played, double music, double playing,
                double place, double moved, boolean settled) {
            this.stops = stops;
            this.paused = paused;
            this.played = played;
            this.music = music;
            this.playing = playing;
            this.place = place;
            this.moved = moved;
            this.settled = settled;
        }

        /** A line of the measures, in milliseconds: the stream ran {@code lasted} s. */
        static Pause measured(double paused, double playing, double place, double lasted,
                double moved, double music, boolean settled) {
            return new Pause(Math.min(10, paused - 1), paused,
                    lasted * 1000 + paused - playing - place, music, playing, place, moved,
                    settled);
        }
    }

    private static final Pause EXAMPLE = Pause.measured(15, 15, 8, 0.79, 0.03, 190, true);

    /** What a listener heard of a pause and its resume. */
    private static final class Heard {
        PausedMusicRig rig;
        long orderedNs;
        /** From the order taken to the first sound of the music. */
        double latencyMs;
        /** Music between what was heard last before and first after, in milliseconds. */
        double missingMs;
        /** The longest silence after the first sound. */
        double gapMs;
    }

    private static Heard replay(Pause pause, boolean held) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.tellsPlaces = held;
        rig.playFor(3_000, pause.settled);
        return replay(rig, pause);
    }

    private static Heard replay(PausedMusicRig rig, Pause pause) throws Exception {
        rig.ordered(MusicCommand.PAUSE);
        rig.in(pause.stops, rig::appPauses);
        rig.in(pause.paused, () -> rig.caps(false));
        rig.in(pause.played, () -> rig.ordered(MusicCommand.PLAY));
        rig.appPlaysIn(Math.max(pause.stops + 1, pause.played + pause.music));
        rig.in(pause.played + pause.playing, () -> rig.caps(true));
        rig.in(pause.played + pause.playing + pause.place, () -> {
            rig.placeOffMs -= Math.round(pause.moved * 1000);
            rig.tellPlace();
        });
        long cutNs = rig.time.now;
        rig.run(pause.paused + 100);
        long quietNs = rig.time.now;
        rig.run(Math.max(0, pause.played - pause.paused - 100) + 4_500);
        return heard(rig, cutNs, quietNs, cutNs + Math.round(pause.played * 1e6));
    }

    /** Checks that every sound came once, in order and at the instant its sender gives it. */
    private static Heard heard(PausedMusicRig rig, long cutNs, long quietNs, long orderedNs) {
        Heard told = new Heard();
        told.rig = rig;
        told.orderedNs = orderedNs;
        List<SimulatedOutput.Heard> before = rig.heard(0, quietNs);
        List<SimulatedOutput.Heard> after = rig.heard(quietNs, Long.MAX_VALUE);
        assertTrue("music goes on", after.size() > 2 * RATE);
        told.latencyMs = (after.get(0).atNs - orderedNs) / 1e6;
        long last = before.get(before.size() - 1).place();
        SimulatedOutput.Heard first = after.get(BEND);
        told.missingMs = (first.place() - BEND - last - 1) * 1000.0 / RATE;
        for (int i = BEND + 1; i < after.size(); i++) {
            SimulatedOutput.Heard one = after.get(i);
            SimulatedOutput.Heard previous = after.get(i - 1);
            told.gapMs = Math.max(told.gapMs, (one.atNs - previous.atNs) / 1e6);
            if (one.atNs - previous.atNs < MS) {
                assertEquals("sample " + i, previous.place() + 1, one.place());
            }
        }
        // The last second is music sent after the resume: it says when each place is due.
        long end = after.size() - RATE / 2;
        SimulatedOutput.Heard sent = after.get((int) end);
        for (int i = BEND; i < end; i += 100) {
            SimulatedOutput.Heard one = after.get(i);
            long due = sent.atNs - (sent.place() - one.place()) * 1_000_000_000L / RATE;
            assertTrue("heard " + (due - one.atNs) / 1000 + " us before it is due",
                    one.atNs >= due - 3 * MS);
        }
        return told;
    }

    private static boolean logged(PausedMusicRig rig, String start) {
        for (String line : rig.log) if (line.contains(start)) return true;
        return false;
    }

    @Test public void theMusicIsBackWithinThreeTenthsOfASecondAndNothingIsLost()
            throws Exception {
        Heard now = replay(EXAMPLE, true);
        assertTrue("heard " + now.latencyMs + " ms after the order", now.latencyMs < 350);
        assertTrue("missing " + now.missingMs, now.missingMs >= -1 && now.missingMs < 60);
        assertTrue("silence within the music: " + now.gapMs, now.gapMs < 1);
        assertTrue(logged(now.rig, "Music resumed: "));
    }

    @Test public void withoutAPlaceOfItsTrackTheResumeIsWhatItWas() throws Exception {
        Heard before = replay(EXAMPLE, false);
        assertTrue("heard " + before.latencyMs, before.latencyMs > 1_900);
        assertTrue("missing " + before.missingMs, before.missingMs > 1_500);
        assertFalse(logged(before.rig, "Music"));
    }

    /** The lines of the sixteen resumes measured on an open stream without a move. */
    static final Pause[] MEASURED = {
        Pause.measured(15, 16, 9, 1.21, 1.79, 190, false),
        Pause.measured(9, 16, 20, 0.84, 0.17, 190, true),
        Pause.measured(17, 525, 10, 1.02, 0.16, 130, true),
        Pause.measured(11, 20, 14, 1.02, -0.41, 190, true),
        Pause.measured(21, 22, 23, 1.02, 0.15, 230, true),
        Pause.measured(14, 514, 17, 1.30, 0.18, 130, true),
        Pause.measured(563, 546, 10, 2.95, 0.60, 190, false),
        Pause.measured(567, 37, 8, 1.95, 0.03, 190, true),
        Pause.measured(47, 32, 9, 1.88, 0.03, 190, true),
        Pause.measured(228, 98, 10, 0.33, 0.17, 190, false),
        Pause.measured(584, 40, 7, 0.93, -0.12, 190, true),
        Pause.measured(585, 553, 7, 0.69, 0.77, 190, true),
        Pause.measured(597, 539, 7, 2.04, 0.79, 190, true),
        Pause.measured(595, 536, 11, 0.79, 0.51, 190, false),
        Pause.measured(16, 13, 9, 0.72, 1.55, 50, false),
        Pause.measured(15, 15, 8, 0.79, 0.03, 190, true),
    };

    @Test public void everyPauseMeasuredOnAnOpenStreamGoesOnWhereItWasCut() throws Exception {
        for (int i = 0; i < MEASURED.length; i++) {
            Pause pause = MEASURED[i];
            Heard now = replay(pause, true);
            Heard was = replay(pause, false);
            // What was heard on while the sender had not said "paused" yet is not held.
            double late = Math.max(0, pause.paused - pause.stops);
            String line = String.format(java.util.Locale.ROOT,
                    "line %d: %.0f ms after the order, was %.0f; missing %.0f, was %.0f; gap %.1f",
                    i, now.latencyMs, was.latencyMs, now.missingMs, was.missingMs, now.gapMs);
            assertTrue(line, now.latencyMs < pause.music + late + 160);
            assertTrue(line, now.missingMs >= -1 && now.missingMs < 60);
            assertTrue(line, now.gapMs < 1);
        }
    }
}
