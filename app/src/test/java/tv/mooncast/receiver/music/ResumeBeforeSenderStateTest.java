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

/** Reopened output can already play while the sender has not confirmed its state. */
public final class ResumeBeforeSenderStateTest {
    private static final long MS = 1_000_000L;
    private static final int RATE = 44_100;
    private static final long PLAY_MS = 5_000;
    private static final long NEW_POSITION = 3_000_000_000L;
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");

    @Test public void actualOutputShowsPlayingBeforeTheSendersLatePlayingState() {
        for (long setupDelayMs : new long[] {38, 500}) {
            Fixture one = new Fixture(setupDelayMs);
            one.at(one.setupMs + 400);
            assertFalse("SETUP and arriving frames have not produced sound", one.playing());

            one.heardAt(one.setupMs + 450);
            assertFalse("the first played sample ends the accepted resume", one.track.knownPaused());
            assertTrue("sound is playing before any new progress or state", one.playing());
            one.heardAt(one.setupMs + 550);
            assertTrue("an advancing output keeps playing", one.playing());

            one.firstPlaceAndTitle();
            one.heardAt(one.setupMs + 1_501);
            assertTrue("passing the accepted order's window does not hide played sound",
                    one.playing());
            one.heardAt(one.setupMs + 2_099);
            assertTrue("playing does not depend on first-frame grace or sender confirmation",
                    one.playing());
            one.playingState();
            assertTrue("the state confirms sound that was already heard", one.playing());
        }
    }

    @Test public void evenTheLatePlayingStateWaitsForOutputWhenNoSampleWasHeard() {
        Fixture one = new Fixture(38);
        one.firstPlaceAndTitle();
        assertFalse("progress and title cannot predict output", one.playing());
        one.at(one.setupMs + 2_099);
        assertFalse("an open silent stream remains paused after the first-frame grace",
                one.playing());
        one.playingState();
        assertFalse("sender PLAYING is still not an output observation", one.playing());
        one.heardAt(one.setupMs + 2_130);
        assertTrue("the first actual output now completes the same resume", one.playing());
    }

    @Test public void aSecondOkBeforeAnyOutputRepeatsPlayAfterSetup() {
        Fixture one = new Fixture(38);
        one.at(PLAY_MS + 197);
        assertEquals("second OK before sound repeats PLAY", MusicCommand.PLAY,
                one.track.toggle(false, one.nowNs));
    }

    private static final class Fixture {
        final long setupMs;
        final Object generation = new Object();
        AudioPosition.Snapshot output;
        long nowNs;
        long graceEndsNs;
        Runnable graceEnds;
        final SaidTrack<String> track = new SaidTrack<>((task, delay) -> { }, () -> { },
                () -> output, () -> nowNs);
        final AwaitedSound awaited = new AwaitedSound((task, delay) -> {
            graceEnds = task;
            graceEndsNs = nowNs + delay * MS;
        });

        Fixture(long setupDelayMs) {
            setupMs = PLAY_MS + setupDelayMs;
            track.track(TRACK, 0);
            track.soundOpened();
            track.state(TrackPlaybackState.PLAYING, 0, true);
            output = new AudioPosition.Snapshot(40_000_000, RATE, 0, new Object());
            at(25);
            track.accepted(MusicCommand.PAUSE, nowNs);
            at(350);
            track.state(TrackPlaybackState.PAUSED, nowNs, true);
            at(374);
            track.state(TrackPlaybackState.PLAYING, nowNs, true);
            at(350 + 2_050);
            track.soundClosed();
            output = null;
            at(PLAY_MS);
            track.accepted(MusicCommand.PLAY, nowNs);
            at(setupMs);
            track.soundOpened();
            awaited.onSoundOpened();
            // SETUP supplies no playback state; the new reader itself is not paused.
        }

        void at(long ms) {
            nowNs = ms * MS;
            if (graceEnds != null && nowNs >= graceEndsNs) {
                Runnable task = graceEnds;
                graceEnds = null;
                task.run();
            }
            track.tick(nowNs, true);
        }

        void heardAt(long ms) {
            output = new AudioPosition.Snapshot(NEW_POSITION + (ms - setupMs) * RATE / 1000,
                    RATE, ms * MS, generation);
            at(ms);
        }

        void firstPlaceAndTitle() {
            at(setupMs + 1_040);
            track.progress(new TrackProgress(30_000, 180_000, nowNs, NEW_POSITION, RATE), nowNs);
            at(setupMs + 1_048);
            track.track(TRACK, nowNs);
        }

        void playingState() {
            at(setupMs + 2_100);
            track.state(TrackPlaybackState.PLAYING, nowNs, true);
        }

        boolean playing() {
            boolean paused = track.knownPaused();
            return SoundPlaying.of(false, false, awaited.awaited(paused), true, paused);
        }
    }
}
