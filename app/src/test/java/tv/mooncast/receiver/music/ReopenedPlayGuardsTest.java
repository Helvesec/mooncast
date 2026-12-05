package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.playback.AudioPosition;

/** Adjacent output observations distinguish an unheard SETUP from already played sound. */
public final class ReopenedPlayGuardsTest {
    private static final long MS = 1_000_000L;

    @Test public void outputHeardBeforeTheResponseCannotBecomePendingWhenObservationDisappears()
            throws Exception {
        Rig rig = new Rig();
        rig.setupAt(5_038);
        rig.observe(5_040, 5_040, 100_001, rig.generation);
        java.lang.reflect.Field owner = SaidTrack.class.getDeclaredField("resuming");
        owner.setAccessible(true);
        ResumingSound resume = (ResumingSound) owner.get(rig.track);
        // Exercise the output observer itself, before SaidTrack's next pause/clock read.
        resume.accepted(MusicCommand.PLAY, 5_050 * MS, false, true);
        rig.output = null;
        assertFalse(resume.waiting());
    }

    @Test public void soundObservedLateButPlayedBeforeTheResponseEndsTheWait() {
        Rig rig = new Rig();
        rig.setupAt(5_038);
        rig.acceptAt(5_050);
        assertTrue(rig.track.knownPaused());
        rig.observe(5_060, 5_040, 100_001, rig.generation);
        assertFalse(rig.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, rig.track.toggle(false, 5_550 * MS));
    }

    @Test public void anObservationOlderThanSetupCannotCompleteTheResume() {
        Rig rig = new Rig();
        rig.setupAt(5_038);
        rig.observe(5_045, 4_900, 100_001, rig.generation);
        rig.acceptAt(5_050);
        assertTrue(rig.track.knownPaused());
        assertEquals(MusicCommand.PLAY, rig.track.toggle(false, 5_550 * MS));
    }

    @Test public void aNewOutputGenerationAtTheSameSampleCompletesTheResume() {
        Rig rig = new Rig();
        rig.setupAt(5_038);
        rig.acceptAt(5_050);
        rig.observe(5_100, 5_100, 100_000, new Object());
        assertFalse(rig.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, rig.track.toggle(false, 5_550 * MS));
    }

    @Test public void theFirstOpeningCanAlsoFollowADeclaredPause() {
        Rig rig = new Rig(false);
        assertEquals(MusicCommand.PLAY, rig.track.toggle(true, 5_000 * MS));
        rig.setupAt(5_038);
        rig.acceptAt(5_050);
        assertTrue(rig.track.knownPaused());
        assertEquals(MusicCommand.PLAY, rig.track.toggle(false, 5_550 * MS));
    }

    @Test public void aSessionEndingWhileClosedCannotMarkTheNextOpeningAsAResume() {
        Rig rig = new Rig();
        rig.track.forget();
        rig.track.track(new TrackInfo("\u25a1", "", ""), 6_000 * MS);
        rig.setupAt(6_100);
        rig.acceptAt(6_200);
        assertFalse(rig.track.knownPaused());
        assertEquals(MusicCommand.PAUSE, rig.track.toggle(false, 6_700 * MS));
    }

    private static final class Rig {
        final Object generation = new Object();
        long nowNs;
        AudioPosition.Snapshot output;
        final SaidTrack<String> track = new SaidTrack<>((task, delay) -> {}, () -> {},
                () -> output, () -> nowNs);
        Rig() { this(true); }
        Rig(boolean previousStream) {
            track.track(new TrackInfo("\u25a1", "", ""), 0);
            if (previousStream) {
                track.soundOpened();
                track.state(TrackPlaybackState.PLAYING, 0, true);
                output = new AudioPosition.Snapshot(100_000, 44_100, 1_000 * MS, generation);
                track.accepted(MusicCommand.PAUSE, 1_100 * MS);
            }
            nowNs = 1_450 * MS;
            track.state(TrackPlaybackState.PAUSED, nowNs, previousStream);
            if (previousStream) {
                nowNs = 3_500 * MS;
                track.soundClosed();
            }
            assertTrue(track.knownPaused());
        }
        void setupAt(long ms) {
            nowNs = ms * MS;
            track.soundOpened();
            track.state(TrackPlaybackState.PLAYING, nowNs, true);
        }
        void acceptAt(long ms) {
            nowNs = ms * MS;
            track.accepted(MusicCommand.PLAY, nowNs);
        }
        void observe(long deliveredMs, long playedMs, long sample, Object outputGeneration) {
            nowNs = deliveredMs * MS;
            output = new AudioPosition.Snapshot(sample, 44_100, playedMs * MS, outputGeneration);
            track.tick(nowNs, true);
        }
    }
}
