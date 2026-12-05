package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** Initial clock bias remains uncertain until a pause has calibrated the sender's places. */
public class ResumeInitialPlaceTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private long now = 1_000 * MS;
    private long stream = 1_000_000;
    private long lastStream;
    private long lastPosition;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private static long samples(long millis) { return millis * RATE / 1000; }

    private void pass(long millis) {
        now += millis * MS;
        stream += samples(millis);
        gate.received(stream + samples(1_750));
    }

    private void tell(long position) {
        gate.progress(new TrackProgress(position, 4_590_500, now, stream, RATE));
        lastStream = stream;
        lastPosition = position;
    }

    private void open(boolean settled) {
        gate.streamOpened(false, false);
        gate.title("A");
        pass(1_048);
        tell(1_200_000);
        if (settled) {
            gate.state(true);
            pass(1_000);
            gate.state(false);
            tell(lastPosition);
        }
        pass(600_000);
    }

    private void pauseWithPlace(long drift) {
        gate.ordered(MusicCommand.PAUSE);
        pass(40);
        gate.state(false);
        tell(lastPosition + (stream - lastStream) * 1000 / RATE - drift);
        pass(513);
        gate.state(true);
    }

    @Test public void initialBiasReportedBeforePausedStateDoesNotThrowAwayTheCut() {
        open(false);
        pauseWithPlace(1_876);
        assertEquals("the new place corrects an initial clock bias", Long.MIN_VALUE,
                gate.holdFrom());
        gate.holds(stream);
        long end = stream + samples(1_750);
        pass(1_000);
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, end + samples(1_000)));
    }

    @Test public void forwardMovementBeyondNineHundredMillisStillInvalidatesTheCut() {
        open(false);
        pauseWithPlace(-1_000);
        assertNotEquals(Long.MIN_VALUE, gate.holdFrom());
    }

    @Test public void backwardMovementBeyondTheInitialBiasStillInvalidatesTheCut() {
        open(false);
        pauseWithPlace(2_500);
        assertNotEquals(Long.MIN_VALUE, gate.holdFrom());
    }

    @Test public void theInitialBackwardBiasIsAcceptedAtExactlyTwentyTwoHundredMillis() {
        open(false);
        pauseWithPlace(2_200);
        assertEquals("the inclusive initial clock boundary keeps the cut", Long.MIN_VALUE,
                gate.holdFrom());
    }

    @Test public void oneMoreMillisecondThanTheInitialBiasIsARealMove() {
        open(false);
        pauseWithPlace(2_201);
        assertNotEquals("the initial clock boundary is finite", Long.MIN_VALUE,
                gate.holdFrom());
    }

    @Test public void aSettledPlaceHasOnlyTheOrdinaryUncertainty() {
        open(true);
        pauseWithPlace(1_000);
        assertNotEquals(Long.MIN_VALUE, gate.holdFrom());
    }
}
