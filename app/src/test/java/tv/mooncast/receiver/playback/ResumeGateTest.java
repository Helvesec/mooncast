package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** Whether the held music goes with what follows, by what was measured of three senders. */
public class ResumeGateTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private static final long TRACK_MS = 240_000;

    private long now = 1_000_000 * MS;
    private final ResumeGate gate = new ResumeGate(() -> now);
    /** The sample due now, and where the track was then. */
    private long stream = 1_000_000;
    /** The length of the track played first. */
    private long length = TRACK_MS;

    private static long samples(double seconds) { return Math.round(seconds * RATE); }

    private void pass(long ms) {
        now += ms * MS;
        stream += ms * RATE / 1000;
        gate.received(stream + samples(1.75));
    }

    private TrackProgress place(double seconds, long at) {
        return new TrackProgress(Math.round(seconds * 1000), length, now, at & 0xffffffffL,
                RATE);
    }

    /** A place in the track that follows, which is longer. */
    private TrackProgress next(double seconds, long at) {
        return new TrackProgress(Math.round(seconds * 1000), TRACK_MS + 60_000, now,
                at & 0xffffffffL, RATE);
    }

    /** A track at that place, known since a while, in a stream that a pause put right. */
    private void playing(double seconds, boolean settled) {
        gate.streamOpened(false, false);
        gate.title("A");
        gate.state(false);
        pass(3_000);
        gate.progress(place(seconds, stream));
        if (settled) {
            gate.state(true);
            pass(1_000);
            gate.state(false);
            gate.progress(place(seconds, stream));
        }
        pass(5_000);
    }

    /**
     * A pause of {@code lasted} seconds of the stream after which the sender's places put the
     * beginning of the track {@code moved} seconds later.
     */
    private ResumeGate.Answer resume(boolean settled, double lasted, double moved) {
        playing(60, settled);
        double atCut = 65;
        long cut = stream;
        gate.state(true);
        gate.holds(cut);
        long end = cut + samples(1.75);
        pass(Math.round(lasted * 1000));
        gate.state(false);
        long beginning = end + samples(lasted);
        assertEquals("nothing is told yet", ResumeGate.Answer.WAIT, gate.ask(end, beginning));
        pass(10);
        // The place of the sample due at the cut, as the moved beginning gives it.
        gate.progress(place(atCut - moved + (stream - cut) / (double) RATE, stream));
        return gate.ask(end, beginning);
    }

    @Test public void everyResumeMeasuredWithoutAMoveIsTheSamePlace() {
        // Seconds of the stream between "paused" and the next place, seconds the beginning of
        // the track moved, and whether a pause had put the places right before.
        double[][] measured = {
                {1.21, 2.998, 0}, {0.84, 1.003, 1}, {1.02, 1.178, 1}, {1.02, 0.617, 1},
                {1.02, 1.174, 1}, {1.30, 1.485, 1}, {2.95, 3.546, 0}, {1.95, 1.982, 1},
                {1.88, 1.902, 1}, {0.33, 0.500, 0}, {0.93, 0.812, 1}, {0.69, 1.464, 1},
                {2.04, 2.835, 1}, {0.79, 1.296, 0}, {0.72, 2.287, 0}, {0.79, 0.844, 1},
        };
        for (double[] one : measured) {
            assertEquals(one[0] + " s", ResumeGate.Answer.PLAY,
                    new ResumeGateTest().resume(one[2] == 1, one[0], one[1]));
        }
    }

    @Test public void theTwoMovesMeasuredAtThePhoneAreNot() {
        assertEquals(ResumeGate.Answer.REFUSE,
                new ResumeGateTest().resume(true, 0.58, 0.58 - 60));
        assertEquals(ResumeGate.Answer.REFUSE,
                new ResumeGateTest().resume(true, 0.02, 0.02 + 60));
    }

    @Test public void aMoveShorterThanThePlacesAreSureOfIsRefusedOnceTheyAreSettled() {
        assertEquals(ResumeGate.Answer.REFUSE, new ResumeGateTest().resume(true, 1, 1 + 1.2));
        assertEquals(ResumeGate.Answer.REFUSE, new ResumeGateTest().resume(true, 1, 1 - 1.2));
        assertEquals(ResumeGate.Answer.REFUSE, new ResumeGateTest().resume(false, 1, 1 - 1.2));
        assertEquals(ResumeGate.Answer.REFUSE, new ResumeGateTest().resume(false, 1, 1 + 2.5));
    }

    @Test public void aTrackThatMovedIsAsUnsureAsANewOne() {
        playing(60, true);
        gate.progress(place(100, stream));
        pass(4_000);
        gate.state(true);
        long cut = stream;
        gate.holds(cut);
        pass(1_000);
        gate.state(false);
        // The clock of the sender's player lagged 1.55 s behind what it gave.
        gate.progress(place(104 - 1.55, stream));
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(cut + samples(1.75),
                stream + samples(1.75)));
    }

    private long end;

    /** A pause on a settled track, held; the new music begins a second after. */
    private void held() {
        playing(60, true);
        gate.state(true);
        gate.holds(stream);
        end = stream + samples(1.75);
        pass(1_000);
    }

    private ResumeGate.Answer ask() { return gate.ask(end, end + samples(1)); }

    private void tellTheSamePlace() { gate.progress(place(65 + 1, stream + samples(1))); }

    @Test public void nothingPlaysWhilePausedWithoutAnOrder() {
        held();
        assertEquals(ResumeGate.Answer.WAIT, ask());
        assertFalse(gate.opening());
        assertFalse(gate.resumed());
        pass(60_000);
        assertEquals(ResumeGate.Answer.WAIT, ask());
    }

    @Test public void anOrderToPlayOpensBeforeTheStateAndOnlyForAWhile() {
        held();
        gate.ordered(MusicCommand.PLAY);
        assertTrue(gate.opening());
        assertTrue(gate.resumed());
        assertEquals(ResumeGate.Answer.PLAY, ask());
        pass(1_600);
        assertFalse("no \"playing\" came", gate.opening());
        assertEquals(ResumeGate.Answer.WAIT, ask());
    }

    @Test public void aToggleCountsOnlyWhenTheStateIsSteady() {
        held();
        gate.ordered(MusicCommand.PLAY_PAUSE);
        assertTrue("paused for a second", gate.opening());
        ResumeGateTest quick = new ResumeGateTest();
        quick.playing(60, true);
        quick.gate.state(true);
        quick.gate.holds(quick.stream);
        quick.pass(100);
        quick.gate.ordered(MusicCommand.PLAY_PAUSE);
        assertFalse("the answer of the pause may have come first", quick.gate.opening());
    }

    @Test public void anOrderToPauseTakenSinceKeepsTheMusicHeld() {
        held();
        gate.ordered(MusicCommand.PLAY);
        pass(100);
        gate.ordered(MusicCommand.PAUSE);
        assertFalse(gate.opening());
        gate.state(false);
        tellTheSamePlace();
        assertEquals("the \"paused\" of it is on its way", ResumeGate.Answer.WAIT, ask());
        pass(200);
        gate.state(true);
        assertEquals(ResumeGate.Answer.WAIT, ask());
        gate.ordered(MusicCommand.PLAY);
        gate.state(false);
        tellTheSamePlace();
        assertEquals(ResumeGate.Answer.PLAY, ask());
    }

    @Test public void theOrderThatMadeThePauseDoesNotKeepAPhoneFromResuming() {
        playing(60, true);
        gate.ordered(MusicCommand.PAUSE);
        pass(15);
        gate.state(true);
        gate.holds(stream);
        end = stream + samples(1.75);
        pass(300);
        gate.state(false);
        gate.progress(place(65.015, stream));
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, end + samples(0.3)));
    }

    @Test public void movesOfTheTrackMakeTheHeldMusicUseless() {
        for (MusicCommand move : new MusicCommand[] {MusicCommand.NEXT, MusicCommand.PREVIOUS,
                MusicCommand.position(1_000)}) {
            ResumeGateTest one = new ResumeGateTest();
            one.held();
            one.gate.ordered(move);
            one.gate.ordered(MusicCommand.PLAY);
            assertEquals(ResumeGate.Answer.REFUSE, one.ask());
            assertFalse(one.gate.opening());
        }
        held();
        gate.title("B");
        assertNull("a title alone says nothing", gate.refusal());
        gate.state(false);
        tellTheSamePlace();
        assertEquals("a place of another title is of another track, wherever it is",
                ResumeGate.Answer.REFUSE, ask());
    }

    @Test public void theTrackThatBeginsWhereTheHeldOneEndsGoesOnFromIt() {
        // The track ends 66 s in: the held music, 65 to 66.75 s, runs into the next one.
        length = 66_000;
        held();
        gate.title("B");
        gate.state(false);
        // A pause of a second later, the sample a second and a half on is 0.5 s into it.
        gate.progress(next(0.5, stream + samples(1.5)));
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.released();
        gate.progress(next(1.5, stream + samples(2.5)));
        assertFalse(gate.contrary());

        ResumeGateTest elsewhere = new ResumeGateTest();
        elsewhere.length = 66_000;
        elsewhere.held();
        elsewhere.gate.title("B");
        elsewhere.gate.state(false);
        elsewhere.gate.progress(elsewhere.next(3, elsewhere.stream + samples(1.5)));
        assertEquals("not where the track before ends", ResumeGate.Answer.REFUSE,
                elsewhere.ask());
    }

    @Test public void theTrackThatFollowsOnceTheHeldMusicPlaysTakesNothingBack() {
        length = 66_000;
        held();
        gate.state(false);
        tellTheSamePlace();
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.released();
        pass(1_000);
        gate.title("B");
        gate.progress(next(1.5, stream + samples(1.5)));
        assertFalse(gate.contrary());
        assertNull(gate.refusal());
    }

    @Test public void aPlaceToldDuringThePauseMustBeWhereTheMusicWasCut() {
        held();
        gate.progress(place(65.3, stream));
        assertNull(gate.refusal());
        gate.progress(place(90, stream));
        assertEquals(ResumeGate.Answer.REFUSE, ask());
        assertNotNull(gate.refusal());
    }

    @Test public void aPlaceToldBeforeTheMusicIsHeldCountsToo() {
        playing(60, true);
        gate.state(true);
        gate.progress(place(90, stream));
        gate.holds(stream);
        assertNotNull(gate.refusal());
    }

    @Test public void whatIsSaidOnceTheMusicPlaysTakesItBackWhenItIsContrary() {
        for (int how = 0; how < 2; how++) {
            ResumeGateTest one = new ResumeGateTest();
            one.held();
            one.gate.ordered(MusicCommand.PLAY);
            assertEquals(ResumeGate.Answer.PLAY, one.ask());
            one.gate.released();
            assertFalse(one.gate.contrary());
            one.gate.state(false);
            if (how == 0) one.gate.progress(one.place(120, one.stream));
            if (how == 1) {
                one.gate.title("B");
                one.tellTheSamePlace();
            }
            assertTrue(one.gate.contrary());
        }
        held();
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.released();
        gate.state(false);
        tellTheSamePlace();
        assertFalse(gate.contrary());
    }

    @Test public void aMoveTakenOnceTheHeldMusicPlaysTakesNothingBack() {
        for (MusicCommand move : new MusicCommand[] {MusicCommand.NEXT, MusicCommand.PREVIOUS,
                MusicCommand.position(1_000)}) {
            ResumeGateTest one = new ResumeGateTest();
            one.held();
            one.gate.state(false);
            one.tellTheSamePlace();
            assertEquals(ResumeGate.Answer.PLAY, one.ask());
            one.gate.released();
            one.gate.ordered(move);
            one.pass(600);
            one.gate.title("B");
            one.gate.progress(one.next(0, one.stream));
            assertFalse(move + " takes nothing back", one.gate.contrary());
            assertNull(one.gate.refusal());
        }
        // While the sender still says "paused", what the order to play let out is taken back.
        held();
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, ask());
        gate.released();
        gate.ordered(MusicCommand.NEXT);
        assertTrue(gate.contrary());
    }

    @Test public void nothingFromBeforeAChangeOfTrackOrOfPlaceIsHeld() {
        playing(60, true);
        gate.state(true);
        assertEquals("settled and unchanged", Long.MIN_VALUE, gate.holdFrom());
        gate.state(false);
        gate.progress(place(65, stream));
        pass(500);
        long head = stream + samples(1.75);
        gate.ordered(MusicCommand.NEXT);
        gate.state(true);
        assertEquals(head + samples(0.7), gate.holdFrom());

        ResumeGateTest jumped = new ResumeGateTest();
        jumped.playing(60, true);
        jumped.gate.progress(jumped.place(100, jumped.stream));
        jumped.gate.state(true);
        assertEquals(jumped.stream + samples(1.75) + samples(0.7), jumped.gate.holdFrom());

        ResumeGateTest titled = new ResumeGateTest();
        titled.playing(60, true);
        titled.gate.title("B");
        titled.gate.state(true);
        assertEquals("a title alone", Long.MIN_VALUE, titled.gate.holdFrom());
        titled.gate.state(false);
        titled.gate.progress(titled.place(65, titled.stream));
        titled.gate.state(true);
        assertEquals("its place, where the other track was", titled.stream + samples(1.75)
                + samples(0.7), titled.gate.holdFrom());

        ResumeGateTest followed = new ResumeGateTest();
        followed.length = 66_000;
        followed.playing(60, true);
        followed.pass(1_000);
        followed.gate.title("B");
        followed.gate.progress(followed.next(0, followed.stream));
        followed.gate.state(true);
        assertEquals("the track that follows", Long.MIN_VALUE, followed.gate.holdFrom());
    }

    @Test public void aTrackWithoutAPlaceIsNeverHeld() {
        gate.streamOpened(false, false);
        assertFalse(gate.mayHold());
        gate.progress(new TrackProgress(1_000, TRACK_MS, now));
        assertFalse("no sample goes with it", gate.mayHold());
        gate.progress(place(1, stream));
        assertTrue(gate.mayHold());
        gate.covered(true);
        assertFalse(gate.mayHold());
        gate.covered(false);
        assertTrue(gate.mayHold());
    }

    @Test public void whatIsHeldWithoutAPauseToldIsRefusedWithItsReason() {
        gate.streamOpened(false, false);
        gate.title("A");
        gate.progress(place(60, stream));
        gate.holds(stream);
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(stream, stream + samples(1)));
        assertNotNull(gate.refusal());
        gate.over();
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(stream, stream + samples(1)));
        assertNotNull(gate.refusal());
    }

    @Test public void aCoverThatComesWhileTheMusicIsHeldMakesItUseless() {
        held();
        gate.covered(true);
        assertNotNull(gate.refusal());
    }

    @Test public void aNewStreamWaitsForItsPlaceAndItsState() {
        held();
        gate.streamOpened(false, true);
        long from = 5_000_000;
        assertEquals("nothing accepted or told", ResumeGate.Answer.WAIT, gate.ask(end, from));
        gate.progress(place(66.75, from));
        assertEquals("the stream may still be paused", ResumeGate.Answer.WAIT,
                gate.ask(end, from));
        now += 15 * MS;
        gate.state(false);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from));
    }

    @Test public void acceptedPlayAuthorizesTheNewMusicBeforeItsPlaceAndState() {
        held();
        gate.ordered(MusicCommand.PLAY);
        pass(1500);
        gate.streamOpened(false, true);
        // ask is called only after SoundResume has decoded new music with a deadline.
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, 5_000_000));
    }

    @Test public void aPlaceKnownBeforePlayStillDecidesWhetherTheMusicGoesTogether() {
        held();
        gate.streamOpened(false, true);
        gate.progress(place(66.75, 5_000_000));
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, 5_000_000));
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, 5_000_000));
        gate.progress(place(166.75, 5_000_000));
        assertEquals("the known place is contrary even before caps", ResumeGate.Answer.REFUSE,
                gate.ask(end, 5_000_000));
    }

    @Test public void aNewerPauseStillCancelsPlayWhenSetupArrivesLate() {
        held();
        gate.ordered(MusicCommand.PLAY);
        pass(100);
        gate.ordered(MusicCommand.PAUSE);
        pass(1400);
        gate.streamOpened(false, true);
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, 5_000_000));
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, 5_000_000));
    }

    @Test public void openingAStreamDoesNotRefreshAnExpiredPlayOrder() {
        held();
        gate.ordered(MusicCommand.PLAY);
        pass(1500);
        gate.streamOpened(false, true);
        now += 3000 * MS - 1500 * MS - 1;
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, 5_000_000));
        now++;
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, 5_000_000));
        now++;
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, 5_000_000));
        gate.progress(place(66.75, 5_000_000));
        gate.state(false);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, 5_000_000));
    }

    @Test public void aNewStreamThatOpensPausedGivesItsPlaceAgainAtTheResume() {
        held();
        gate.streamOpened(false, true);
        long from = 5_000_000;
        gate.progress(place(66.75, from));
        now += 12 * MS;
        gate.state(true);
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, from));
        now += 500 * MS;
        gate.progress(place(66.75, from + samples(0.5)));
        now += 800 * MS;
        gate.state(false);
        assertEquals("what was told of the pause is no use", ResumeGate.Answer.WAIT,
                gate.ask(end, from + samples(1)));
        gate.progress(place(66.75, from + samples(1)));
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from + samples(1)));
    }

    @Test public void aNewStreamSomewhereElseIsRefused() {
        held();
        gate.streamOpened(false, true);
        gate.progress(place(165, 5_000_000));
        gate.state(false);
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(end, 5_000_000));
    }

    @Test public void afterAnEarlyStartTheNextPauseCountsFromTheNewPlace() {
        held();
        gate.ordered(MusicCommand.PLAY);
        ask();
        gate.released();
        // Paused again before any place was told.
        gate.ordered(MusicCommand.PAUSE);
        gate.pausedAgain();
        gate.holds(stream + samples(0.2));
        long second = end + samples(1);
        pass(1_000);
        gate.ordered(MusicCommand.PLAY);
        gate.state(false);
        // The first pause lasted a second, so did the second.
        gate.progress(place(65 + 1, stream + samples(1)));
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(second, second + samples(1)));
    }
    @Test public void aFreshPlaceWhileTheReopenedStreamIsPausedStillRefusesAMove() {
        held();
        gate.streamOpened(false, true);
        pass(50);
        gate.state(true);
        pass(990);
        long from = 5_000_000;
        gate.progress(place(166.75, from));
        pass(8);
        gate.title("A");
        pass(52);
        gate.ordered(MusicCommand.PLAY);
        assertEquals("a known new-stream move precedes the accepted PLAY",
                ResumeGate.Answer.REFUSE, gate.ask(end, from));
    }

    @Test public void aCompatiblePlaceOnThePausedNewStreamStillNeedsAcceptedPlay() {
        held();
        gate.streamOpened(false, true);
        pass(50);
        gate.state(true);
        pass(990);
        long from = 5_000_000;
        gate.progress(place(66.75, from));
        pass(8);
        gate.title("A");
        assertEquals("a place does not unpause the new stream", ResumeGate.Answer.WAIT,
                gate.ask(end, from));
        pass(52);
        gate.ordered(MusicCommand.PLAY);
        assertEquals("the compatible sound can answer PLAY before caps1",
                ResumeGate.Answer.PLAY, gate.ask(end, from));
    }

    @Test public void anOldPlaceOnAPausedReopenedStreamWaitsForFreshEvidence() {
        held();
        gate.streamOpened(false, true);
        gate.state(true);
        long from = 5_000_000;
        gate.progress(place(66.75, from));
        gate.title("A");
        pass(1000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, from + 44100));
        gate.state(false);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from + 44100));
    }

}
