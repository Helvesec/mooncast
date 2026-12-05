package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.SenderClock;
import tv.mooncast.receiver.airplay.TestSessions;

/**
 * Pauses through which the sender closes its stream and opens another, as measured, on the
 * real classes with simulated time.
 */
public class ResumeAcrossStreamsTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;
    private static final int BEND = JoinRamp.framesAt(RATE) + 10;

    private static PausedMusicRig rig(boolean held) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.tellsPlaces = held;
        rig.playFor(4_000, true);
        return rig;
    }

    /** What was heard after the resume, and how much music is missing before it. */
    private static long[] resumed(PausedMusicRig rig, long lastBefore, long sinceNs) {
        return resumed(rig, lastBefore, sinceNs, 0);
    }

    /** As above, the sender having gone on {@code jump} samples away from where it stopped. */
    private static long[] resumed(PausedMusicRig rig, long lastBefore, long sinceNs,
            long jump) {
        List<SimulatedOutput.Heard> heard = rig.heard(sinceNs, Long.MAX_VALUE);
        assertTrue("music is heard: " + rig.log, heard.size() > RATE);
        // A join that jumps is bent over a few milliseconds: its samples are of neither side.
        int join = -1;
        for (int i = BEND + 1; i < heard.size(); i++) {
            if (heard.get(i).place() == heard.get(i - 1).place() + 1) continue;
            if (join < 0) join = i;
            assertTrue("sample " + i + " of " + rig.log, jump != 0 && i < join + BEND);
        }
        int last = heard.size() - 1;
        assertEquals(rig.log.toString(), jump,
                heard.get(last).place() - heard.get(BEND).place() - (last - BEND));
        return new long[] {(heard.get(0).atNs - sinceNs) / MS,
                (heard.get(BEND).place() - BEND - lastBefore - 1) * 1000 / RATE};
    }

    private static long lastHeard(PausedMusicRig rig) {
        List<SimulatedOutput.Heard> heard = rig.heard();
        return heard.get(heard.size() - 1).place();
    }

    /**
     * Spotify: "paused" 0.33 s after the order and "playing" 15 ms after it, the stream closed
     * 2 s later and opened again when the music is resumed, its place told 1.07 s after.
     */
    private static long[] spotify(boolean held, double flushedAheadMs) throws Exception {
        return spotify(held, flushedAheadMs, false);
    }

    private static long[] spotify(boolean held, double flushedAheadMs, boolean beep)
            throws Exception {
        PausedMusicRig rig = rig(held);
        if (beep) {
            // A notification of another app, heard in the stream of the paused one.
            rig.in(800, () -> rig.otherApp(true));
            rig.in(1_000, () -> rig.otherApp(false));
        }
        rig.ordered(MusicCommand.PAUSE);
        rig.in(330, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(350, () -> rig.caps(true));
        rig.in(2_385, rig::closeStream);
        rig.run(7_000);
        long last = lastHeard(rig);
        long resumed = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.place += Math.round(flushedAheadMs * RATE / 1000);
        rig.openStream(3_000_000_000L, true);
        // The FLUSH an iPhone opens its stream with.
        rig.sink.onAudioFlush();
        rig.in(1_070, rig::tellPlace);
        rig.in(1_080, () -> rig.caps(true));
        rig.run(5_000);
        return resumed(rig, last, resumed,
                held ? Math.max(0, Math.round(flushedAheadMs * RATE / 1000)) : 0);
    }

    @Test public void spotifyIsHeardAgainBeforeItsNewStreamSaysWhereItIs() throws Exception {
        long[] now = spotify(true, -60);
        long[] was = spotify(false, -60);
        assertTrue("now " + now[0] + " ms, was " + was[0] , now[0] < 300 && was[0] > 1_700);
        assertTrue("missing " + now[1] + " ms, was " + was[1], now[1] < was[1]);
        // The sender repeats 60 ms: the decoded overlap is removed before it is heard.
        assertTrue("missing " + now[1], now[1] > -80);
    }

    @Test public void aSoundOfAnotherAppBeforeTheStreamClosesLeavesTheMusicHeld()
            throws Exception {
        long[] now = spotify(true, 0, true);
        assertTrue("now " + now[0] + " ms", now[0] < 1_200);
    }

    @Test public void aNewStreamThatGoesOnPausedPlaysNothing() throws Exception {
        PausedMusicRig rig = rig(true);
        rig.ordered(MusicCommand.PAUSE);
        rig.in(10, rig::appPauses);
        rig.in(15, () -> rig.caps(false));
        rig.in(2_015, rig::closeStream);
        rig.run(3_000);
        rig.openStream(3_000_000_000L, true);
        // Measured 12 ms apart; here long enough for sound to be heard if it went out.
        rig.in(1_040, rig::tellPlace);
        rig.in(1_190, () -> rig.caps(false));
        rig.in(1_200, rig::appPauses);
        rig.run(4_000);
        assertEquals(rig.log.toString(), 0,
                rig.heard(rig.time.now - 4_000 * MS, Long.MAX_VALUE).size());
    }

    @Test public void aNewStreamThatGoesOnFurtherIsHeardFromWhereItGoesOn() throws Exception {
        long[] now = spotify(true, 500);
        assertTrue("now " + now[0] + " ms", now[0] < 1_200);
    }

    @Test public void aNewStreamThatOpensPausedPlaysNothingUntilItIsResumed() throws Exception {
        // YouTube Music, measured: the stream closed 6.9 s into the pause and opened again
        // 43 s after it, paused, its place told 12 ms before "paused".
        PausedMusicRig rig = rig(true);
        rig.ordered(MusicCommand.PAUSE);
        rig.in(10, rig::appPauses);
        rig.in(15, () -> rig.caps(false));
        rig.in(6_915, rig::closeStream);
        rig.run(10_000);
        long last = lastHeard(rig);
        rig.openStream(3_000_000_000L, false);
        rig.in(1_040, () -> rig.tell(rig.place * 1000 / RATE, rig.due()));
        rig.in(1_052, () -> rig.caps(false));
        rig.run(3_000);
        assertEquals(0, rig.heard(rig.time.now - 3_000 * MS, Long.MAX_VALUE).size());
        long resumed = rig.time.now;
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(850);
        rig.in(15, () -> rig.caps(true));
        rig.in(25, rig::tellPlace);
        rig.run(4_000);
        long[] now = resumed(rig, last, resumed);
        assertTrue("now " + now[0] + " ms", now[0] < 1_000);
        assertTrue("missing " + now[1] + " ms", now[1] >= 0 && now[1] < 60);
    }

    @Test public void aNewStreamElsewhereInTheTrackPlaysAsItDidBefore() throws Exception {
        for (boolean held : new boolean[] {true, false}) {
            PausedMusicRig rig = rig(held);
            rig.ordered(MusicCommand.PAUSE);
            rig.in(10, rig::appPauses);
            rig.in(15, () -> rig.caps(false));
            rig.in(2_015, rig::closeStream);
            rig.run(3_000);
            long resumed = rig.time.now;
            rig.place += 98L * RATE;
            rig.openStream(3_000_000_000L, true);
            rig.in(1_050, rig::tellPlace);
            rig.in(1_060, () -> rig.caps(true));
            rig.run(4_000);
            long first = rig.heard(resumed, Long.MAX_VALUE).get(0).atNs;
            assertTrue(held + ": " + (first - resumed) / MS, (first - resumed) / MS > 1_700);
        }
    }

    @Test public void anotherSessionDoesNotGoOnWithWhatTheOneBeforeHeld() throws Exception {
        PausedMusicRig rig = rig(true);
        rig.ordered(MusicCommand.PAUSE);
        rig.in(10, rig::appPauses);
        rig.in(15, () -> rig.caps(false));
        rig.run(3_000);
        SenderClock another = new SenderClock();
        another.onExchange(rig.time.now, rig.time.now, rig.time.now, rig.time.now);
        rig.sink.onSessionOpened(TestSessions.of("Phone", another));
        // The stream of the first session is told closed after the second opened.
        rig.closeStream();
        long resumed = rig.time.now;
        rig.openStream(3_000_000_000L, true);
        rig.in(1_050, rig::tellPlace);
        rig.in(1_060, () -> rig.caps(true));
        rig.run(4_000);
        long first = rig.heard(resumed, Long.MAX_VALUE).get(0).atNs;
        assertTrue((first - resumed) / MS + " ms", (first - resumed) / MS > 1_700);
    }

    @Test public void aPauseNotHeldOnANewStreamLetsNothingOutAheadOfItsDeadline()
            throws Exception {
        PausedMusicRig rig = rig(true);
        rig.notesDues();
        rig.ordered(MusicCommand.PAUSE);
        rig.in(330, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(350, () -> rig.caps(true));
        rig.in(2_385, rig::closeStream);
        rig.run(5_000);
        // The new stream goes on with the music held, but its place comes too late for it:
        // the stream plays from its own deadlines.
        rig.ordered(MusicCommand.PLAY);
        rig.tellsPlaces = false;
        rig.openStream(3_000_000_000L, true);
        rig.sink.onAudioFlush();
        rig.in(1_080, () -> rig.caps(true));
        rig.run(1_800);
        // Paused again, Spotify's way, with no place known on this stream: not held.
        rig.ordered(MusicCommand.PAUSE);
        rig.in(10, rig::appPauses);
        rig.in(15, () -> rig.caps(false));
        rig.in(30, () -> rig.caps(true));
        long paused = rig.time.now;
        rig.run(4_000);
        long ahead = rig.mostAhead(paused);
        assertTrue("heard " + ahead / MS + " ms ahead of its deadline: " + rig.log,
                ahead < 12 * MS);
    }
}
