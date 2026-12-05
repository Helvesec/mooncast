package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** The output advances independently of when the next progress report arrives. */
public final class TrackFutureAnchorTest {
    private Object generation = new Object();
    private AudioPosition.Snapshot heard;
    private final TrackClock clock = new TrackClock(() -> heard);

    @Test public void aFutureAnchorKeepsFollowingTheSoundAlreadyPlaying() {
        start();
        tell(7000, 3000);
        play(1500);
        assertEquals(5500, clock.positionMs());
    }

    @Test public void repeatedCoherentAnchorsAheadOfOutputCannotStarveTheBar() {
        start();
        for (int second = 2; second <= 10; second++) {
            hear(second * 1000L);
            tell(4000 + second * 1000L + 1750, second * 1000L + 1750);
            assertEquals(4000 + second * 1000L, clock.positionMs());
        }
        assertEquals(14000, clock.positionMs());
    }

    @Test public void aFutureSeekChangesPositionOnlyWhenItsSoundPlays() {
        start();
        tell(30000, 3000);
        play(1500);
        assertEquals(5500, clock.positionMs());
        play(3000);
        assertEquals(30000, clock.positionMs());
        tell(2000, 5000);
        play(4000);
        assertEquals(31000, clock.positionMs());
        play(5100);
        assertEquals(2100, clock.positionMs());
    }

    @Test public void repeatedReportsOfASeekKeepItsFirstPendingAnchor() {
        start();
        tell(30000, 3000);
        hear(2000);
        tell(31000, 4000);
        assertEquals(6000, clock.positionMs());
        hear(3000);
        tell(32000, 5000);
        assertEquals(30000, clock.positionMs());
        play(3500);
        assertEquals(30500, clock.positionMs());
    }

    @Test public void anotherSeekReplacesAnIncoherentPendingAnchor() {
        start();
        tell(30000, 3000);
        tell(10000, 4000);
        play(3000);
        assertEquals(7000, clock.positionMs());
        play(4000);
        assertEquals(10000, clock.positionMs());
    }

    @Test public void aReplacementOutputCannotUseTheOldRelationWhileAwaitingItsAnchor() {
        start();
        tell(10000, 10000);
        generation = new Object();
        play(4000);
        play(5000);
        assertEquals(5000, clock.positionMs());
        play(10000);
        assertEquals(10000, clock.positionMs());
        play(11000);
        assertEquals(11000, clock.positionMs());
    }

    @Test public void coherentFutureReportsCrossTheRtpWrap() {
        hear(0xfffffe0cL);
        tell(5000, 0xfffffe0cL);
        tell(7000, 1500);
        play(0x100000000L);
        assertEquals(5500, clock.positionMs());
        hear(0x100000000L + 1500);
        tell(8000, 2500);
        assertEquals(7000, clock.positionMs());
    }

    private void start() { hear(1000); tell(5000, 1000); }
    private void tell(long position, long sample) {
        clock.told(new TrackProgress(position, 60000, 0, sample, 1000), 0);
    }
    private void hear(long sample) {
        heard = new AudioPosition.Snapshot(sample, 1000, sample * 1_000_000L, generation);
    }
    private void play(long sample) { hear(sample); clock.tick(0, true); }
}
