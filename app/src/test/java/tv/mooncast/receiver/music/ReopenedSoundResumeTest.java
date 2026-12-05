package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

/** Closed-stream resumes use the measured pause, SETUP and first-place ordering. */
public final class ReopenedSoundResumeTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");
    private AudioPosition.Snapshot output;
    private long nowNs;
    private final Object oldGeneration = new Object();
    private final SaidTrack<String> track = new SaidTrack<>((task, delay) -> { }, () -> { },
            () -> output, () -> nowNs);
    private final AwaitedSound awaited = new AwaitedSound((task, delay) -> { });

    private void pauseAndClose(long closureAfterPauseMs) {
        track.track(TRACK, 0);
        track.soundOpened();
        track.state(TrackPlaybackState.PLAYING, 0, true);
        output = new AudioPosition.Snapshot(100_000, RATE, 0, oldGeneration);
        track.accepted(MusicCommand.PAUSE, 25 * MS);
        track.state(TrackPlaybackState.PAUSED, 350 * MS, true);
        track.state(TrackPlaybackState.PLAYING, 374 * MS, true);
        assertTrue(track.knownPaused());
        nowNs = (350 + closureAfterPauseMs) * MS;
        track.soundClosed();
        assertTrue(track.knownPaused());
        assertEquals(MusicCommand.PLAY, track.toggle(true, nowNs));
    }

    private void openAt(long ms) {
        track.soundOpened();
        awaited.onSoundOpened();
        track.state(TrackPlaybackState.PLAYING, ms * MS, true);
    }

    private boolean playing() {
        boolean paused = track.knownPaused();
        return SoundPlaying.of(false, false, awaited.awaited(paused), true, paused);
    }

    @Test public void setupAndSenderPlayingDoNotEndTheWaitForHeardSound() {
        for (long setupToPlace : new long[] {1_040, 1_120}) {
            track.forget();
            pauseAndClose(2_050);
            track.accepted(MusicCommand.PLAY, 5_000 * MS);
            openAt(5_038);
            assertTrue("the accepted resume survives SETUP", track.knownPaused());
            assertFalse("neither SETUP nor arriving frames mean heard sound", playing());
            assertEquals("second OK during the wait repeats PLAY", MusicCommand.PLAY,
                    track.toggle(false, 5_197 * MS));
            track.accepted(MusicCommand.PLAY, 5_207 * MS);
            assertEquals(MusicCommand.PLAY, track.toggle(false, 5_800 * MS));
            long placeMs = 5_038 + setupToPlace;
            track.progress(new TrackProgress(30_000, 180_000, placeMs * MS,
                    200_000, RATE), placeMs * MS);
            track.track(TRACK, (placeMs + 19) * MS);
            assertFalse("the first place and its title do not predict output", playing());
            output = new AudioPosition.Snapshot(100_000, RATE, (placeMs + 20) * MS,
                    oldGeneration);
            assertTrue("an unchanged output position is still paused", track.knownPaused());
            output = new AudioPosition.Snapshot(200_001, RATE, (placeMs + 30) * MS,
                    new Object());
            track.tick((placeMs + 30) * MS, true);
            assertFalse(track.knownPaused());
            assertTrue(playing());
            assertEquals("once sound plays, the next OK pauses", MusicCommand.PAUSE,
                    track.toggle(false, (placeMs + 40) * MS));
        }
    }

    @Test public void retainedSoundCanCompleteTheResumeBeforeTheNewPlace() {
        pauseAndClose(2_100);
        track.accepted(MusicCommand.PLAY, 5_000 * MS);
        openAt(5_038);
        output = new AudioPosition.Snapshot(100_001, RATE, 5_120 * MS, new Object());
        track.tick(5_120 * MS, true);
        assertFalse(track.knownPaused());
        assertTrue(playing());
        assertEquals(MusicCommand.PAUSE, track.toggle(false, 5_197 * MS));
    }

    @Test public void aPhoneResumeWithoutAnAcceptedOrderKeepsItsOwnState() {
        pauseAndClose(2_000);
        openAt(5_038);
        assertFalse(track.knownPaused());
        assertEquals(MusicCommand.PAUSE, track.toggle(false, 5_197 * MS));
    }

    @Test public void aStreamClosingJustAfterPlayKeepsItsUnheardResume() {
        for (boolean heardBeforeClosure : new boolean[] {false, true}) {
            track.forget();
            track.track(TRACK, 0);
            track.soundOpened();
            track.state(TrackPlaybackState.PLAYING, 0, true);
            output = new AudioPosition.Snapshot(100_000, RATE, 0, oldGeneration);
            track.accepted(MusicCommand.PAUSE, 25 * MS);
            track.state(TrackPlaybackState.PAUSED, 350 * MS, true);
            track.accepted(MusicCommand.PLAY, 2_100 * MS);
            assertEquals("an open stream keeps its ordinary toggle", MusicCommand.PAUSE,
                    track.toggle(false, 2_297 * MS));
            if (heardBeforeClosure) {
                output = new AudioPosition.Snapshot(100_001, RATE, 2_300 * MS,
                        new Object());
                track.tick(2_300 * MS, true);
            }
            nowNs = 2_400 * MS;
            track.soundClosed();
            openAt(2_438);
            assertEquals(!heardBeforeClosure, track.knownPaused());
            assertEquals(heardBeforeClosure ? MusicCommand.PAUSE : MusicCommand.PLAY,
                    track.toggle(false, 2_500 * MS));
        }
    }

    @Test public void anExplicitPauseKeepsSilenceAndSessionEndForgetsThePendingResume() {
        pauseAndClose(2_050);
        track.accepted(MusicCommand.PLAY, 5_000 * MS);
        openAt(5_038);
        track.accepted(MusicCommand.PAUSE, 5_100 * MS);
        assertTrue("a pause cannot make a silent stream appear playing", track.knownPaused());
        assertEquals(MusicCommand.PLAY, track.toggle(false, 5_300 * MS));
        track.forget();
        track.track(TRACK, 6_000 * MS);
        track.soundOpened();
        assertFalse(track.knownPaused());
        assertEquals(MusicCommand.PLAY_PAUSE, track.toggle(false, 6_100 * MS));
    }
}
