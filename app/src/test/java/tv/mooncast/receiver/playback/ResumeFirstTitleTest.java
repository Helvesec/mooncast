package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackProgress;

/** A stream's first place can arrive before the metadata that identifies its track. */
public class ResumeFirstTitleTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private long now = 1_000 * MS;
    private long stream = 1_000_000;
    private final ResumeGate gate = new ResumeGate(() -> now);

    private void pass(long ms) {
        now += ms * MS;
        stream += ms * RATE / 1000;
    }

    private TrackProgress place(long positionMs, long sample) {
        return new TrackProgress(positionMs, 240_000, now, sample, RATE);
    }

    private long pause() {
        pass(5_000);
        gate.state(true);
        gate.holds(stream);
        return stream + 1_750L * RATE / 1000;
    }

    @Test public void firstPlaceUsesTheTitleThatFollowsItAtTheMeasuredDelay() {
        for (long titleDelay : new long[] {8, 22}) {
            for (boolean previousTitle : new boolean[] {false, true}) {
                ResumeFirstTitleTest one = new ResumeFirstTitleTest();
                if (previousTitle) one.gate.title("B");
                one.gate.streamOpened(false, false);
                one.pass(1_070);
                one.gate.progress(one.place(60_000, one.stream));
                one.pass(titleDelay);
                one.gate.title("A");
                one.gate.state(false);
                long end = one.pause();
                one.pass(1_000);
                one.gate.ordered(MusicCommand.PLAY);
                assertEquals("first title after " + titleDelay + " ms, inherited="
                        + previousTitle, ResumeGate.Answer.PLAY,
                        one.gate.ask(end, end + RATE));
            }
        }
    }

    @Test public void titleBeforeFirstPlaceAndLaterTrackChangesKeepTheirOrder() {
        gate.streamOpened(false, false);
        gate.title("A");
        pass(1_070);
        gate.progress(place(60_000, stream));
        long end = pause();
        pass(1_000);
        gate.title("B");
        gate.ordered(MusicCommand.PLAY);
        assertEquals(ResumeGate.Answer.WAIT, gate.ask(end, end + RATE));
        gate.state(false);
        gate.progress(place(66_000, stream));
        assertEquals(ResumeGate.Answer.REFUSE, gate.ask(end, end + RATE));
    }

    @Test public void firstTitleAlsoLabelsThePlaceUsedToCheckAReopenedStream() {
        gate.streamOpened(false, false);
        gate.title("A");
        gate.progress(place(60_000, stream));
        long end = pause();
        pass(2_050);
        // The metadata inherited while the stream was closed does not label its new place.
        gate.title("B");
        gate.streamOpened(false, true);
        pass(1_070);
        long from = 5_000_000;
        gate.progress(place(66_750, from));
        pass(12);
        gate.title("A");
        gate.state(false);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from));
    }

    @Test public void firstTitleCanStillContradictAReopenedPlaceAlreadyReleased() {
        gate.streamOpened(false, false);
        gate.title("A");
        gate.progress(place(60_000, stream));
        long end = pause();
        pass(2_050);
        gate.streamOpened(false, true);
        pass(1_070);
        long from = 5_000_000;
        gate.progress(place(66_750, from));
        gate.state(false);
        assertEquals(ResumeGate.Answer.PLAY, gate.ask(end, from));
        gate.released();
        assertFalse(gate.contrary());
        pass(12);
        gate.title("B");
        assertTrue(gate.contrary());
    }
}
