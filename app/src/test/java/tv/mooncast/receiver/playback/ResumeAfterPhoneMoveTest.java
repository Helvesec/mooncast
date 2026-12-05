package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A place after a phone seek must not calibrate the following pause as an ordinary one. */
public class ResumeAfterPhoneMoveTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private long now = 1_000 * MS;
    private long stream = 1_000_000;
    private long lastStream;
    private long lastPosition;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private void pass(long ms) {
        now += ms * MS;
        stream += ms * RATE / 1000;
        gate.received(stream + samples(1_750));
    }

    private static long samples(long ms) { return ms * RATE / 1000; }

    private void tell(long position) {
        gate.progress(new TrackProgress(position, 4_590_500, now, stream, RATE));
        lastStream = stream;
        lastPosition = position;
    }

    private void shift(long ms) {
        tell(lastPosition + (stream - lastStream) * 1000 / RATE - ms);
    }

    private void opened() {
        gate.streamOpened(false, false);
        pass(1_048);
        tell(1_200_000);
        pass(14);
        gate.title("A");
        gate.state(false);
    }

    private ResumeGate.Answer resume(long pauseMs, long shiftMs) {
        gate.state(true);
        gate.holds(stream);
        long end = stream + samples(1_750);
        pass(pauseMs);
        gate.state(false);
        pass(9);
        shift(shiftMs);
        return gate.ask(end, end + samples(pauseMs));
    }

    @Test public void seekDuringPhonePauseLeavesTheNextResumeUnsettled() {
        opened();
        pass(3_400);
        gate.state(true);
        pass(584);
        gate.state(false);
        pass(14);
        // The same track goes back about 1 145 s during the phone's pause.
        shift(584 + 1_145_000);
        pass(9_594);
        // Its next place shifts the origin by 2.287 s for a pause of 0.740 s.
        assertEquals(ResumeGate.Answer.PLAY, resume(740, 2_287));
    }

    @Test public void anOrdinaryLongPhonePauseStillSettlesTheFollowingPlaces() {
        opened();
        pass(3_400);
        gate.state(true);
        pass(30_000);
        gate.state(false);
        pass(14);
        shift(30_000);
        pass(5_000);
        assertEquals(ResumeGate.Answer.REFUSE, resume(740, 740 + 1_200));
    }

    @Test public void pausesWithoutAnIntermediatePlaceAreCountedTogether() {
        opened();
        pass(3_400);
        gate.state(true);
        pass(3_000);
        gate.state(false);
        pass(5_000);
        gate.state(true);
        pass(3_000);
        gate.state(false);
        pass(14);
        shift(6_000);
        pass(5_000);
        assertEquals(ResumeGate.Answer.REFUSE, resume(740, 740 + 1_200));
    }

    @Test public void anEarlyReleaseAlreadyIncludesItsPauseInTheProvisionalPlace() {
        for (boolean stateBeforeRelease : new boolean[] {false, true}) {
            ResumeAfterPhoneMoveTest one = new ResumeAfterPhoneMoveTest();
            one.opened();
            one.pass(3_400);
            one.gate.state(true);
            one.gate.holds(one.stream);
            long end = one.stream + samples(1_750);
            one.pass(5_000);
            one.gate.ordered(MusicCommand.PLAY);
            if (stateBeforeRelease) one.gate.state(false);
            assertEquals(ResumeGate.Answer.PLAY, one.gate.ask(end, end + samples(5_000)));
            one.gate.released();
            one.pass(15);
            if (!stateBeforeRelease) one.gate.state(false);
            one.pass(9);
            one.shift(5_000);
            one.gate.over();
            one.pass(5_000);
            one.gate.state(true);
            assertEquals("no seek follows the provisional place", Long.MIN_VALUE,
                    one.gate.holdFrom());
            assertEquals("the concordant place calibrates the next pause",
                    ResumeGate.Answer.REFUSE, one.resume(740, 740 + 1_200));
        }
    }

    @Test public void aPauseOfAnEarlyReleaseCountsFromTheProvisionalPlace() {
        opened();
        pass(3_400);
        gate.state(true);
        gate.holds(stream);
        long end = stream + samples(1_750);
        pass(1_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, end + samples(1_000)));
        gate.released();
        gate.ordered(MusicCommand.PAUSE);
        // The sender has not said playing between the two viewer orders.
        gate.pausedAgain();
        gate.holds(stream);
        long secondEnd = stream + samples(1_750);
        pass(5_000);
        gate.ordered(MusicCommand.PLAY);
        gate.state(false);
        pass(9);
        shift(6_000);
        assertEquals(ResumeGate.Answer.PLAY,
                gate.ask(secondEnd, secondEnd + samples(5_000)));
        gate.over();
        pass(5_000);
        gate.state(true);
        assertEquals("the second pause has its own beginning", Long.MIN_VALUE,
                gate.holdFrom());
        assertEquals(ResumeGate.Answer.REFUSE, resume(740, 740 + 1_200));
    }
}
