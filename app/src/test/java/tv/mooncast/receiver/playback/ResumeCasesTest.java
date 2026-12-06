package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;

/**
 * The pauses the held music must not be heard after, or not all of it, on the real classes
 * with simulated time: what a listener hears is then what was heard without it.
 */
public class ResumeCasesTest {
    private static final long MS = PausedMusicRig.MS;
    private static final int RATE = PausedMusicRig.RATE;
    private static final int BEND = JoinRamp.framesAt(RATE) + 10;

    private interface Story {
        void tell(PausedMusicRig rig) throws Exception;
    }

    private static PausedMusicRig rig(boolean held) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.tellsPlaces = held;
        rig.playFor(4_000, true);
        return rig;
    }

    /** A pause of the viewer's, answered as YouTube Music does. */
    private static void pause(PausedMusicRig rig) {
        rig.ordered(MusicCommand.PAUSE);
        rig.in(10, rig::appPauses);
        rig.in(15, () -> rig.caps(false));
    }

    /** A resume of the viewer's, answered as YouTube Music does. */
    private static void play(PausedMusicRig rig) {
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(190);
        rig.in(15, () -> rig.caps(true));
        rig.in(25, rig::tellPlace);
    }

    /** A resume of the viewer's, "playing" told half a second after the music went on. */
    private static void playSaidLate(PausedMusicRig rig) {
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(130);
        rig.in(525, () -> rig.caps(true));
        rig.in(535, rig::tellPlace);
    }

    /**
     * What is heard of the story is what was heard when nothing was held: the silences fall
     * at the same instants, and the music after each goes on from the same place before it.
     */
    private static void asBefore(Story story) throws Exception {
        PausedMusicRig now = rig(true);
        long from = now.time.now;
        story.tell(now);
        PausedMusicRig was = rig(false);
        story.tell(was);
        List<long[]> heard = silences(now.heard(from, Long.MAX_VALUE), now.origin);
        List<long[]> before = silences(was.heard(from - now.origin + was.origin, Long.MAX_VALUE),
                was.origin);
        assertTrue("something is heard in the end: " + now.log, heard.size() > 0);
        assertEquals(now.log.toString(), before.size(), heard.size());
        // Sound held and given up waited for the output to tell its latency, and is placed by
        // it; frames played at once are placed on a guess first, made up within 2 ms.
        long[] last = heard.get(heard.size() - 1);
        assertEquals("samples heard", before.get(before.size() - 1)[0], last[0], RATE / 500);
        for (int i = 0; i < heard.size() - 1; i++) {
            String what = "silence " + i + " " + now.log;
            assertEquals(what, before.get(i)[0], heard.get(i)[0], 1);
            assertEquals(what, before.get(i)[1], heard.get(i)[1], 1);
            assertEquals(what, before.get(i)[2], heard.get(i)[2], 2);
        }
    }

    /**
     * Each silence of more than a tenth of a second: when it began and ended, in milliseconds,
     * and how far the music after it is from the music before it, in samples; then how many
     * samples were heard.
     */
    private static List<long[]> silences(List<SimulatedOutput.Heard> heard, long origin) {
        List<long[]> found = new java.util.ArrayList<>();
        for (int i = 1; i < heard.size(); i++) {
            SimulatedOutput.Heard before = heard.get(i - 1);
            SimulatedOutput.Heard after = heard.get(i);
            if (after.atNs - before.atNs < 100 * MS) continue;
            SimulatedOutput.Heard settled = heard.get(Math.min(heard.size() - 1, i + BEND));
            found.add(new long[] {(before.atNs - origin) / MS, (after.atNs - origin) / MS,
                    settled.place() - BEND - before.place()});
        }
        found.add(new long[] {heard.size()});
        return found;
    }

    private static List<SimulatedOutput.Heard> since(PausedMusicRig rig, long ns) {
        return rig.heard(ns, Long.MAX_VALUE);
    }

    /** Every sound since the start at {@code ns} goes on from the one before. */
    private static void goesOn(PausedMusicRig rig, long ns) {
        List<SimulatedOutput.Heard> heard = since(rig, ns);
        assertTrue("music is heard", heard.size() > RATE / 2);
        for (int i = BEND + 1; i < heard.size(); i++) {
            assertEquals("sample " + i + " of " + rig.log, heard.get(i - 1).place() + 1,
                    heard.get(i).place());
            assertTrue(heard.get(i).atNs - heard.get(i - 1).atNs < MS);
        }
    }

    // ---- Nothing after a pause but what goes on from it ----

    @Test public void aMoveAtTheTelephoneDuringThePauseIsHeardWithoutWhatCameBefore()
            throws Exception {
        asBefore(rig -> {
            rig.appPauses();
            rig.in(5, () -> rig.caps(false));
            rig.in(560, () -> rig.appMoves(rig.place + 1_149L * RATE));
            rig.in(570, rig::appPlays);
            rig.in(585, () -> rig.caps(true));
            rig.in(599, rig::tellPlace);
            rig.run(6_000);
        });
    }

    @Test public void aMoveToldDuringThePauseIsHeardWithoutWhatCameBefore() throws Exception {
        asBefore(rig -> {
            pause(rig);
            rig.run(1_000);
            rig.appMoves(rig.place + 60L * RATE);
            if (rig.tellsPlaces) rig.tell(rig.place * 1000 / RATE, rig.due());
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void theMusicOfAnotherTrackIsNeverHeardAfterTheTitleChanged() throws Exception {
        asBefore(rig -> {
            pause(rig);
            rig.run(1_000);
            rig.title("B");
            rig.appMoves(200L * RATE);
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void anotherTrackChosenDuringThePauseLetsNothingOutOnTheOrderToPlay()
            throws Exception {
        // Only its title is told before "playing", which comes late.
        asBefore(rig -> {
            pause(rig);
            rig.run(600);
            rig.title("C");
            rig.appMoves(300L * RATE);
            rig.run(900);
            playSaidLate(rig);
            rig.run(6_000);
        });
    }

    @Test public void theMusicOfAnotherTrackIsNeverHeardAfterAnOrderThatMovesIt()
            throws Exception {
        for (MusicCommand move : new MusicCommand[] {MusicCommand.NEXT, MusicCommand.PREVIOUS,
                MusicCommand.position(90_000)}) {
            asBefore(rig -> {
                pause(rig);
                rig.run(1_000);
                rig.ordered(move);
                rig.run(400);
                play(rig);
                rig.run(6_000);
            });
        }
    }

    @Test public void aPauseRightAfterAChangeOfTrackKeepsNothingOfTheTrackBefore()
            throws Exception {
        asBefore(rig -> {
            rig.ordered(MusicCommand.NEXT);
            rig.run(300);
            rig.title("B");
            rig.appMoves(200L * RATE);
            rig.run(900);
            pause(rig);
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void aBurstOfStatesWithoutASilenceIsNoPause() throws Exception {
        // Measured as a track changed at the telephone: "playing" 21 ms after "paused".
        asBefore(rig -> {
            rig.caps(false);
            rig.in(21, () -> rig.caps(true));
            rig.run(6_000);
        });
    }

    @Test public void aFlushDuringThePauseOrAtTheResumeLeavesNothingHeld() throws Exception {
        for (int when : new int[] {500, 1_010}) {
            asBefore(rig -> {
                pause(rig);
                rig.in(when, rig.sink::onAudioFlush);
                rig.run(1_000);
                play(rig);
                rig.run(6_000);
            });
        }
    }

    @Test public void picturesThatOpenLeaveNothingHeld() throws Exception {
        asBefore(rig -> {
            pause(rig);
            rig.run(1_000);
            rig.sink.onVideoOpened();
            rig.in(190, rig::appPlays);
            rig.run(6_000);
        });
    }

    @Test public void aSessionUnderAVideoHoldsNothingAndLosesWhatItHeld() throws Exception {
        asBefore(rig -> {
            rig.sink.onSessionCovered(rig.session, true, 1);
            rig.run(200);
            pause(rig);
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
        asBefore(rig -> {
            pause(rig);
            rig.run(500);
            rig.sink.onSessionCovered(rig.session, true, 1);
            rig.run(200);
            rig.sink.onSessionUncovered(rig.session, 1);
            rig.run(500);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void theUncoverOfAnOlderCoverLeavesTheSessionUnderTheNewOne() throws Exception {
        asBefore(rig -> {
            rig.sink.onSessionCovered(rig.session, true, 1);
            rig.sink.onSessionCovered(rig.session, true, 2);
            rig.sink.onSessionUncovered(rig.session, 1);
            rig.run(200);
            pause(rig);
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void halfAnHourOfPauseEndsWhatWasBegunBeforeIt() throws Exception {
        asBefore(rig -> {
            pause(rig);
            rig.run(1_000);
            rig.elapsedNs += 31L * 60 * 1_000 * MS;
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void shortSoundWaitingIsDroppedAsItAlwaysWas() throws Exception {
        // Paused right after the track was told elsewhere: too little has come since.
        asBefore(rig -> {
            rig.title("B");
            rig.appMoves(200L * RATE);
            rig.tellPlace();
            pause(rig);
            rig.run(1_000);
            play(rig);
            rig.run(6_000);
        });
    }

    @Test public void aPlaceThatNeverComesLeavesTheResumeAsItWas() throws Exception {
        asBefore(rig -> {
            rig.appPauses();
            rig.in(15, () -> rig.caps(false));
            rig.run(1_000);
            rig.tellsPlaces = false;
            rig.in(5, rig::appPlays);
            rig.in(10, () -> rig.caps(true));
            rig.run(6_000);
        });
    }

    // ---- A pause is a pause ----

    @Test public void nothingIsHeardDuringAPauseWhateverTheStreamCarries() throws Exception {
        PausedMusicRig rig = rig(true);
        pause(rig);
        rig.run(1_000);
        rig.otherApp(true);
        rig.run(4_000);
        rig.otherApp(false);
        rig.run(4_000);
        assertEquals(0, since(rig, rig.time.now - 8_500 * MS).size());
        long resumed = rig.time.now;
        play(rig);
        rig.run(4_000);
        goesOn(rig, resumed);
        assertTrue((since(rig, resumed).get(0).atNs - resumed) / MS < 350);
    }

    @Test public void aStateContradictedAtOnceLetsNothingOut() throws Exception {
        // Spotify: "paused" 0.33 s after the order, "playing" 15 to 84 ms after it.
        for (int contradiction : new int[] {15, 84}) {
            PausedMusicRig rig = rig(true);
            rig.ordered(MusicCommand.PAUSE);
            rig.in(330, rig::appPauses);
            rig.in(335, () -> rig.caps(false));
            rig.in(335 + contradiction, () -> rig.caps(true));
            rig.in(1_535, () -> rig.ordered(MusicCommand.PAUSE));
            rig.run(6_000);
            assertEquals(0, since(rig, rig.time.now - 5_400 * MS).size());
        }
    }

    @Test public void afterAContradictedStateTheMusicIsBackWithItsPlaceAlone() throws Exception {
        PausedMusicRig rig = rig(true);
        rig.ordered(MusicCommand.PAUSE);
        rig.in(330, rig::appPauses);
        rig.in(335, () -> rig.caps(false));
        rig.in(350, () -> rig.caps(true));
        rig.run(1_500);
        long resumed = rig.time.now;
        // "playing" again: no change of state, the place alone says the music goes on.
        rig.appPlaysIn(100);
        rig.in(110, () -> rig.caps(true));
        rig.in(120, rig::tellPlace);
        rig.run(4_000);
        goesOn(rig, resumed);
        assertTrue((since(rig, resumed).get(0).atNs - resumed) / MS < 800);
    }

    @Test public void anOrderToPauseTakenAfterTheOrderToPlayStopsTheMusicBeforeAnyState()
            throws Exception {
        // Measured: PAUSE taken, "playing" 55 ms after it, "paused" 586 ms after it.
        for (int gap : new int[] {120, 500}) {
            PausedMusicRig rig = rig(true);
            pause(rig);
            rig.run(1_500);
            rig.ordered(MusicCommand.PLAY);
            rig.appPlaysIn(130);
            rig.run(gap);
            rig.ordered(MusicCommand.PAUSE);
            long pausedNs = rig.time.now;
            rig.in(40, rig::appPauses);
            rig.in(55, () -> rig.caps(true));
            rig.in(62, rig::tellPlace);
            rig.in(586, () -> rig.caps(false));
            rig.run(2_000);
            assertEquals("after " + gap + " ms: " + rig.log, 0,
                    since(rig, pausedNs + 180 * MS).size());
            long resumed = rig.time.now;
            List<SimulatedOutput.Heard> before = rig.heard(0, resumed);
            play(rig);
            rig.run(4_000);
            goesOn(rig, resumed);
            long missing = since(rig, resumed).get(BEND).place() - BEND
                    - before.get(before.size() - 1).place();
            assertTrue("missing " + missing + " after " + gap, missing >= 0);
            long latency = (since(rig, resumed).get(0).atNs - resumed) / MS;
            assertTrue(gap + " ms: heard after " + latency + " ms", latency < 500);
        }
    }

    @Test public void anOrderThatTheSenderDoesNotFollowLetsNothingMoreOut() throws Exception {
        PausedMusicRig rig = rig(true);
        pause(rig);
        rig.run(1_500);
        rig.ordered(MusicCommand.PLAY);
        // Another app is heard instead, and the state stays "paused".
        rig.in(50, () -> rig.otherApp(true));
        rig.run(1_700);
        long later = rig.time.now;
        rig.run(4_000);
        assertEquals(0, since(rig, later + 100 * MS).size());
    }

    @Test public void whatPlaysIsTakenBackOnceThePlaceSaysOtherwise() throws Exception {
        PausedMusicRig rig = rig(true);
        pause(rig);
        rig.run(1_500);
        rig.ordered(MusicCommand.PLAY);
        rig.in(80, () -> rig.appMoves(rig.place + 100L * RATE));
        rig.appPlaysIn(100);
        rig.in(525, () -> rig.caps(true));
        rig.in(535, rig::tellPlace);
        long told = rig.time.now + 535 * MS;
        long elsewhere = rig.place + 50L * RATE;
        rig.run(5_000);
        List<SimulatedOutput.Heard> heard = since(rig, told + 180 * MS);
        for (int i = BEND; i < heard.size(); i++) {
            assertTrue("sample " + i + " of the old place", heard.get(i).place() > elsewhere);
        }
        assertEquals("the new music begins when it is due", 1_850, (heard.get(0).atNs
                - (told - 535 * MS)) / (double) MS, 5);
    }

    // ---- The music goes on into the next track ----

    /** The last music heard, once {@link PausedMusicRig#playFor} is over. */
    private static final long LAST_HEARD_MS = 67_923;

    /** A rig whose first track ends that long after the music last heard before the pause. */
    private static PausedMusicRig endingIn(long ms) throws Exception {
        PausedMusicRig rig = new PausedMusicRig();
        rig.trackEnds = (LAST_HEARD_MS + ms) * RATE / 1000;
        rig.playFor(4_000, true);
        return rig;
    }

    private static long lastHeard(PausedMusicRig rig) {
        List<SimulatedOutput.Heard> heard = rig.heard();
        return heard.get(heard.size() - 1).place();
    }

    @Test public void theNextTrackBegunInTheMusicHeldPlaysOnWhenItIsToldAfterTheResume()
            throws Exception {
        // The pause comes a second before the end of the track: the held music ends 0.75 s
        // into the next one, whose title and place come while it plays again.
        PausedMusicRig rig = endingIn(1_000);
        long last = lastHeard(rig);
        assertEquals(LAST_HEARD_MS, last * 1000 / RATE, 1);
        pause(rig);
        rig.run(1_000);
        long resumed = rig.time.now;
        play(rig);
        rig.run(4_000);
        assertTrue("told after the resume", rig.nextTrackToldNs > resumed);
        goesOnFrom(rig, resumed, last);
        goesOn(rig, resumed);
    }

    @Test public void aPauseEarlyInTheNextTrackHoldsItsBeginning() throws Exception {
        // The next track was told 0.22 s after it began to be heard, then the pause.
        for (long into : new long[] {300, 800, 2_000}) {
            PausedMusicRig rig = endingIn(-into);
            long last = lastHeard(rig);
            assertTrue("told before the pause", rig.nextTrackToldNs != Long.MIN_VALUE);
            pause(rig);
            rig.run(1_000);
            long resumed = rig.time.now;
            play(rig);
            rig.run(4_000);
            goesOnFrom(rig, resumed, last);
            goesOn(rig, resumed);
        }
    }

    @Test public void aMoveTakenOnceTheHeldMusicPlaysLetsItPlayOn() throws Exception {
        // The sender sends no FLUSH: what it sent before the move plays all the same.
        PausedMusicRig rig = rig(true);
        long last = lastHeard(rig);
        pause(rig);
        rig.run(1_000);
        long resumed = rig.time.now;
        play(rig);
        rig.in(300, () -> rig.ordered(MusicCommand.NEXT));
        rig.in(900, () -> {
            rig.title("B");
            rig.appMoves(200L * RATE);
        });
        rig.in(1_000, rig::tellPlace);
        rig.run(6_000);
        goesOnFrom(rig, resumed, last);
        List<SimulatedOutput.Heard> heard = since(rig, resumed);
        boolean moved = false;
        for (int i = BEND + 1; i < heard.size(); i++) {
            assertTrue("no silence at " + (heard.get(i).atNs - resumed) / MS + " ms: " + rig.log,
                    heard.get(i).atNs - heard.get(i - 1).atNs < MS);
            boolean into = heard.get(i).place() >= 200L * RATE
                    && heard.get(i - 1).place() < 200L * RATE;
            moved |= into;
            if (!into) {
                assertEquals("sample " + i, heard.get(i - 1).place() + 1, heard.get(i).place());
            }
        }
        assertTrue("the new track is heard", moved);
    }

    // ---- One pause after another ----

    @Test public void quickPausesAndResumesLoseNothing() throws Exception {
        PausedMusicRig rig = rig(true);
        for (int i = 0; i < 4; i++) {
            List<SimulatedOutput.Heard> before = rig.heard();
            long last = before.get(before.size() - 1).place();
            pause(rig);
            rig.run(650);
            long resumed = rig.time.now;
            List<SimulatedOutput.Heard> cut = rig.heard();
            last = Math.max(last, cut.get(cut.size() - 1).place());
            play(rig);
            rig.run(800);
            goesOnFrom(rig, resumed, last);
        }
    }

    private static void goesOnFrom(PausedMusicRig rig, long resumed, long last) {
        List<SimulatedOutput.Heard> heard = since(rig, resumed);
        assertTrue("heard within a third of a second: " + rig.log,
                (heard.get(0).atNs - resumed) / MS < 350);
        long missing = heard.get(BEND).place() - BEND - last - 1;
        assertTrue("missing " + missing * 1000 / RATE + " ms",
                missing > -2 && missing < 60L * RATE / 1000);
    }

    @Test public void theFocusAndTheMuteHoldOverTheMusicPlayedAgain() throws Exception {
        PausedMusicRig rig = rig(true);
        rig.sink.onVolume(-12);
        rig.renderer.setFocusAudible(rig.session.clock, true);
        assertEquals(VolumeGain.fromDecibels(-12), rig.outputs.get(0).gain, 0f);
        pause(rig);
        rig.run(500);
        rig.renderer.setSilenced(true);
        rig.renderer.setFocusAudible(rig.session.clock, false);
        rig.run(500);
        play(rig);
        rig.run(1_000);
        assertEquals(0f, rig.outputs.get(0).gain, 0f);
        rig.renderer.setSilenced(false);
        rig.run(100);
        assertEquals("unmuting cannot restore the focus", 0f, rig.outputs.get(0).gain, 0f);
        rig.renderer.setFocusAudible(rig.session.clock, true);
        assertEquals(VolumeGain.fromDecibels(-12), rig.outputs.get(0).gain, 0f);
    }

    @Test public void theStateTheSenderSaysStaysWhatItIs() throws Exception {
        PausedMusicRig rig = rig(true);
        pause(rig);
        rig.run(1_500);
        assertTrue(rig.renderer.trackPaused());
        rig.ordered(MusicCommand.PLAY);
        rig.appPlaysIn(130);
        rig.run(400);
        assertTrue("sound is out and the state not said", rig.renderer.trackPaused());
        rig.caps(true);
        assertEquals(false, rig.renderer.trackPaused());
    }
}
