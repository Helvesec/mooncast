package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

public final class TrackOutputClockTest {
    private static final long SECOND = 1_000_000_000L;
    private final Object generation = new Object();
    private AudioPosition.Snapshot heard;
    private final TrackClock clock = new TrackClock(() -> heard);

    @Test public void arrivingAudioAndElapsedTimeCannotStartTheBarBeforeTheSoundComesOut() {
        clock.told(progress(5000, 1000), 10 * SECOND);
        clock.tick(12 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        plays(900, 12);
        clock.tick(13 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        plays(1200, 13);
        clock.tick(40 * SECOND, false);
        assertEquals(5200, clock.positionMs());
        clock.tick(80 * SECOND, true);
        assertEquals(5200, clock.positionMs());
    }

    @Test public void progressWhilePausedStaysPendingUntilPlayingAndTheAnchoredSound() {
        plays(1000, 10);
        clock.told(progress(5000, 1000), 10 * SECOND);
        clock.state(TrackPlaybackState.PAUSED, 11 * SECOND, true);
        clock.told(progress(20000, 5000), 30 * SECOND);
        plays(5200, 31);
        clock.tick(31 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        clock.state(TrackPlaybackState.PLAYING, 32 * SECOND, true);
        clock.tick(33 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        plays(5300, 33);
        clock.tick(34 * SECOND, true);
        assertEquals(20300, clock.positionMs());
    }

    @Test public void playingAloneResumesFromActualSamplesWithoutChargingThePauseGap() {
        plays(1000, 10);
        clock.told(progress(5000, 1000), 10 * SECOND);
        plays(2000, 11);
        clock.state(TrackPlaybackState.STOPPED, 11 * SECOND, true);
        plays(25000, 34);
        clock.state(TrackPlaybackState.PLAYING, 34 * SECOND, true);
        assertEquals(6000, clock.positionMs());
        clock.tick(99 * SECOND, true);
        assertEquals(6000, clock.positionMs());
        plays(25100, 35);
        clock.tick(100 * SECOND, true);
        assertEquals(6100, clock.positionMs());
        clock.told(progress(42000, 25200), 100 * SECOND + 20_000_000);
        assertEquals(6100, clock.positionMs());
        plays(25300, 36);
        clock.tick(101 * SECOND, true);
        assertEquals(42100, clock.positionMs());
    }

    @Test public void aSenderWithoutRtpInfoRunsFromTheActualOutputInsteadOfTheNetworkClock() {
        clock.told(progress(7000, -1), 10 * SECOND);
        clock.tick(100 * SECOND, true);
        assertEquals(7000, clock.positionMs());
        plays(9000, 100);
        clock.tick(101 * SECOND, true);
        assertEquals(7000, clock.positionMs());
        plays(9250, 101);
        clock.tick(900 * SECOND, false);
        assertEquals(7250, clock.positionMs());
    }

    @Test public void anAnchorAcrossTheRtpWrapUsesTheStreamRateAndStopsAtTheTrackEnd() {
        for (long sample : new long[] {47984, 0x100000000L + 47984, 0x500000000L + 47984}) {
            clock.forget();
            heard = null;
            clock.told(new TrackProgress(59000, 60000, 0, 0xfffffff0L, 48000), 0);
            heard = new AudioPosition.Snapshot(sample, 48000, SECOND, generation);
            clock.tick(SECOND, true);
            assertEquals(60000, clock.positionMs());
            assertEquals(60000, clock.durationMs());
        }
        clock.forget();
        assertEquals(-1, clock.positionMs());
        assertEquals(0, clock.durationMs());
    }

    @Test public void aNewOutputCannotChargeTheOldOutputsSampleCountToTheTrack() {
        plays(1000, 10);
        clock.told(progress(5000, 1000), 10 * SECOND);
        heard = new AudioPosition.Snapshot(90000, 1000, 12 * SECOND, new Object());
        clock.tick(12 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        Object next = heard.generation;
        heard = new AudioPosition.Snapshot(90100, 1000, 13 * SECOND, next);
        clock.tick(13 * SECOND, true);
        assertEquals(5100, clock.positionMs());
    }

    @Test public void aPauseBeforeTheAnchorPlaysKeepsItsBaseAcrossAnOutputReplacement() {
        clock.told(progress(5000, 1000), 10 * SECOND);
        clock.state(TrackPlaybackState.PAUSED, 11 * SECOND, true);
        plays(20000, 30);
        clock.tick(30 * SECOND, true);
        heard = null;
        clock.state(TrackPlaybackState.PLAYING, 31 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        Object replacement = new Object();
        heard = new AudioPosition.Snapshot(30000, 1000, 32 * SECOND, replacement);
        clock.tick(32 * SECOND, true);
        assertEquals(5000, clock.positionMs());
        heard = new AudioPosition.Snapshot(30100, 1000, 33 * SECOND, replacement);
        clock.tick(33 * SECOND, true);
        assertEquals(5100, clock.positionMs());
    }

    @Test public void aNewStreamRateCannotReinterpretTheSamplesAlreadyPlayed() {
        plays(1000, 10);
        clock.told(progress(5000, 1000), 10 * SECOND);
        plays(4000, 13);
        clock.tick(13 * SECOND, true);
        clock.told(new TrackProgress(10000, 60000, 0, 10000, 2000), 14 * SECOND);
        assertEquals(8000, clock.positionMs());
        Object replacement = new Object();
        heard = new AudioPosition.Snapshot(10000, 2000, 15 * SECOND, replacement);
        clock.tick(15 * SECOND, true);
        assertEquals(10000, clock.positionMs());
        heard = new AudioPosition.Snapshot(12000, 2000, 16 * SECOND, replacement);
        clock.tick(16 * SECOND, true);
        assertEquals(11000, clock.positionMs());
    }

    @Test public void aLocalPlayersClockUsesItsOwnPlayStateAndKeepsTheStreamsPause() {
        plays(1000, 10);
        clock.told(progress(5000, 1000), 10 * SECOND);
        clock.state(TrackPlaybackState.PAUSED, 10 * SECOND, true);
        clock.told(new TrackProgress(20000, 90000, 20 * SECOND), 20 * SECOND);
        assertEquals(20000, clock.positionMs());
        clock.tick(21 * SECOND, true);
        assertEquals(21000, clock.positionMs());
        clock.tick(22 * SECOND, false);
        assertEquals(21000, clock.positionMs());
        clock.state(TrackPlaybackState.PAUSED, 23 * SECOND, true);
        assertEquals("stream metadata does not say whether the local player plays", 21000,
                clock.positionMs());
        clock.told(new TrackProgress(22000, 90000, 24 * SECOND), 24 * SECOND);
        assertEquals(22000, clock.positionMs());
        plays(9000, 25);
        clock.told(progress(30000, 9000), 25 * SECOND);
        plays(10000, 26);
        clock.tick(26 * SECOND, true);
        assertEquals(22000, clock.positionMs());
    }

    private TrackProgress progress(long position, long timestamp) {
        return new TrackProgress(position, 60000, 0, timestamp, 1000);
    }
    private void plays(long position, long seconds) {
        heard = new AudioPosition.Snapshot(position, 1000, seconds * SECOND, generation);
    }
}
