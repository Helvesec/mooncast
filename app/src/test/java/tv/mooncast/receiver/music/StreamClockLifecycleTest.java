package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.playback.AudioPosition;

public final class StreamClockLifecycleTest implements MusicHost {
    private AudioPosition.Snapshot heard;
    private Object generation = new Object();
    private final NowPlaying<String> music = new NowPlaying<>(this, () -> false);

    @Override public AudioPosition.Snapshot audioPosition() { return heard; }
    @Override public void openMusicScreen() {}
    @Override public void later(Runnable action, long delayMs) {}
    @Override public void onViewerSilenced(boolean value) {}

    @Test public void reopeningWithoutCapsFollowsTheNewOutputAfterEitherOldState() {
        for (TrackPlaybackState old : TrackPlaybackState.values()) {
            start();
            music.onPlaybackState(old, 0);
            close();
            music.onSoundOpened();
            newProgress();
            play(10000);
            play(11000);
            assertEquals(21000, music.positionMs());
        }
    }

    @Test public void replacementWithoutAClosingEventAlsoForgetsTheOldPause() {
        start();
        music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
        heard = null;
        generation = new Object();
        music.onSoundOpened();
        newProgress();
        play(10000);
        play(11000);
        assertEquals(21000, music.positionMs());
    }

    @Test public void theNewStreamsPauseAppliesBeforeOrAfterOpening() {
        for (TrackPlaybackState pause : new TrackPlaybackState[] {
                TrackPlaybackState.PAUSED, TrackPlaybackState.STOPPED}) {
            for (boolean before : new boolean[] {true, false}) {
                start();
                music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
                close();
                if (before) music.onPlaybackState(pause, 0);
                music.onSoundOpened();
                if (!before) music.onPlaybackState(pause, 0);
                newProgress();
                play(10000);
                play(11000);
                assertEquals(5000, music.positionMs());
                music.onPlaybackState(TrackPlaybackState.PLAYING, 0);
                music.tick(0, true);
                assertEquals(5000, music.positionMs());
                play(11100);
                assertEquals(21100, music.positionMs());
            }
        }
    }

    @Test public void aPauseBeforeTheFirstOutputStillAppliesToThatOutput() {
        music.onSessionOpened("Sender");
        music.onPlaybackState(TrackPlaybackState.PAUSED, 0);
        music.onSoundOpened();
        newProgress();
        play(10000);
        play(11000);
        assertEquals(20000, music.positionMs());
        music.onPlaybackState(TrackPlaybackState.PLAYING, 0);
        play(11100);
        assertEquals(21100, music.positionMs());
    }

    @Test public void reopeningDiscardsAnAnchorFromTheClosedOutput() {
        start();
        music.onProgress(new TrackProgress(30000, 60000, 0, 10000, 1000), 0);
        close();
        music.onSoundOpened();
        play(10000);
        assertEquals(5000, music.positionMs());
        play(11000);
        assertEquals(6000, music.positionMs());
    }

    private void start() {
        heard = null;
        generation = new Object();
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        play(1000);
        music.onProgress(new TrackProgress(5000, 60000, 0, 1000, 1000), 0);
    }
    private void close() {
        music.onSoundClosed();
        heard = null;
        generation = new Object();
    }
    private void newProgress() {
        music.onProgress(new TrackProgress(20000, 60000, 0, 10000, 1000), 0);
    }
    private void play(long sample) {
        heard = new AudioPosition.Snapshot(sample, 1000, sample * 1_000_000, generation);
        music.tick(0, true);
    }
}
