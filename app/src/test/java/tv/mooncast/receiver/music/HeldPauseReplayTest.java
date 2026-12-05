package tv.mooncast.receiver.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.airplay.TrackProgress;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.playback.AudioPosition;

/**
 * The orders and answers of an iPhone, replayed at their measured pace (milliseconds after
 * the viewer's key): a pause the viewer made keeps the music, on its screen or in its card,
 * and the next key resumes it.
 */
public class HeldPauseReplayTest {
    private static final TrackInfo TRACK = new TrackInfo("Track", "Artist", "Album");

    private static final class Shown implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() { }
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Rig implements MusicHost, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
        final List<MusicCommand> commands = new ArrayList<>();
        final List<Shown> cards = new ArrayList<>();
        Consumer<MusicCommand.Result> completion;
        Shown screen;
        int opens;
        AudioPosition.Snapshot output;

        @Override public void openMusicScreen() { opens++; }
        @Override public NowPlaying.Screen layMusicCard() {
            Shown card = new Shown();
            cards.add(card);
            return card;
        }
        @Override public long nanoTime() { return main.nowMs() * 1_000_000L; }
        @Override public AudioPosition.Snapshot audioPosition() { return output; }
        @Override public void later(Runnable task, long delayMs) { main.postDelayed(task, delayMs); }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            completion = completed;
        }
        @Override public void close() { music.onSessionClosed(); }

        /** The music plays on its screen, or in its card once the viewer left that screen. */
        Shown playing(boolean inCard) {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            music.onTrackInfo(TRACK, nanoTime());
            music.onArtwork("cover");
            state(TrackPlaybackState.PLAYING);
            music.onProgress(new TrackProgress(5_000, 180_000, nanoTime(), -1, 0), nanoTime());
            main.pass(NowPlaying.OPEN_DELAY_MS);
            assertEquals(1, opens);
            screen = new Shown();
            assertTrue(music.attach(screen));
            if (!inCard) return screen;
            assertTrue(music.onScreenHidden(screen, false, true));
            assertEquals(1, cards.size());
            return cards.get(0);
        }

        /** Passes until {@code atMs} after the key pressed at {@code keyMs}. */
        void at(long keyMs, long atMs) { main.pass(keyMs + atMs - main.nowMs()); }
        void state(TrackPlaybackState state) { music.onPlaybackState(state, nanoTime()); }
        void key(int code) { music.onViewerKey(code); }
        void accepted() { completion.accept(MusicCommand.Result.ACCEPTED); }
    }

    /**
     * Spotify: OK sent PAUSE, accepted at 49 ms; "paused" at 375 ms, no cover at 387 ms,
     * "playing" at 399 ms, the cover again at 437 ms; the stream closed at 2 429 ms. The screen
     * closed three seconds later, and the next OK, 13 s after the first, met the launcher.
     */
    @Test public void spotifyPauseKeepsTheMusicAndTheNextOkResumesIt() {
        for (boolean inCard : new boolean[] {false, true}) {
            try (Rig rig = new Rig()) {
                Shown shown = rig.playing(inCard);
                long key = rig.main.nowMs();
                rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(List.of(MusicCommand.PAUSE), rig.commands);
                rig.at(key, 49);
                rig.accepted();
                rig.at(key, 375);
                rig.state(TrackPlaybackState.PAUSED);
                rig.at(key, 387);
                rig.music.onArtwork(null);
                rig.at(key, 399);
                rig.state(TrackPlaybackState.PLAYING);
                assertTrue("the answer's contradiction is not a resume", rig.music.knownPaused());
                rig.at(key, 437);
                rig.music.onArtwork("cover");
                rig.at(key, 2_429);
                rig.music.onSoundClosed();
                rig.at(key, 13_076);
                assertEquals("the music stays while the phone is connected", 0, shown.ended);
                assertTrue(rig.music.knownPaused());
                assertEquals(TRACK, rig.music.track());
                MusicFace face = MusicFace.of(rig.music.track(), rig.music.senderName(), false,
                        rig.music.silenced(), rig.music.restored(), rig.music.positionMs(),
                        rig.music.durationMs());
                assertEquals(MusicFace.State.PAUSED, face.state);
                assertEquals(1, rig.opens);
                assertEquals(inCard ? 1 : 0, rig.cards.size());

                long next = rig.main.nowMs();
                rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
                assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PLAY), rig.commands);
                rig.at(next, 49);
                rig.accepted();
                rig.at(next, 1_100);
                rig.music.onSoundOpened();
                rig.state(TrackPlaybackState.PLAYING);
                assertTrue("a new stream has not yet played", rig.music.knownPaused());
                rig.at(next, 1_220);
                rig.output = new AudioPosition.Snapshot(100_001, 44_100, rig.nanoTime(),
                        new Object());
                rig.music.tick(rig.nanoTime(), true);
                assertFalse(rig.music.knownPaused());
                rig.main.pass(10_000);
                assertEquals("the new stream plays on the same music", 0, shown.ended);
                assertEquals(1, rig.opens);
            }
        }
    }

    /**
     * YouTube Music: OK and the play key alternate PAUSE and PLAY; each answer comes alone,
     * 9 to 21 ms after its acceptance, or 525 ms after for the third play.
     */
    @Test public void youTubeMusicStillAlternatesPauseAndPlay() {
        long[][] presses = {
            {0, 9, 25}, {1_209, 1_217, 1_233}, {5_483, 5_495, 5_505},
            {6_375, 6_385, 6_402}, {15_996, 16_005, 16_022}, {16_484, 16_494, 17_019},
        };
        try (Rig rig = new Rig()) {
            Shown screen = rig.playing(false);
            long start = rig.main.nowMs();
            for (int i = 0; i < presses.length; i++) {
                boolean pausing = i % 2 == 0;
                rig.at(start, presses[i][0]);
                rig.key(i % 4 < 2 ? KeyEvent.KEYCODE_DPAD_CENTER : KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals(pausing ? MusicCommand.PAUSE : MusicCommand.PLAY,
                        rig.commands.get(i));
                rig.at(start, presses[i][1]);
                rig.accepted();
                rig.at(start, presses[i][2]);
                rig.state(pausing ? TrackPlaybackState.PAUSED : TrackPlaybackState.PLAYING);
                assertEquals(pausing, rig.music.knownPaused());
            }
            assertEquals(0, screen.ended);
        }
    }

    /** Resumed on the phone itself over the open stream, the music is no longer held paused. */
    @Test public void aResumeOnThePhoneOverTheOpenStreamIsTaken() {
        try (Rig rig = new Rig()) {
            rig.playing(false);
            long key = rig.main.nowMs();
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            rig.at(key, 9);
            rig.accepted();
            rig.at(key, 25);
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(key, 5_000);
            rig.state(TrackPlaybackState.PLAYING);
            assertFalse(rig.music.knownPaused());
            rig.key(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(List.of(MusicCommand.PAUSE, MusicCommand.PAUSE), rig.commands);
        }
    }

    /**
     * Without an accepted order, the same burst is the phone's own: an iPhone that went from
     * its music to a video said "paused", then "playing" 67 ms later, and closed its stream
     * 1.97 s after. Its "playing" is taken; only a stream that nothing follows makes a pause
     * of it ({@link ClosedStreamPauseReplayTest}).
     */
    @Test public void aBurstWithoutAnAcceptedPauseStaysTheSenders() {
        try (Rig rig = new Rig()) {
            Shown screen = rig.playing(false);
            long start = rig.main.nowMs();
            rig.state(TrackPlaybackState.PAUSED);
            rig.at(start, 67);
            rig.state(TrackPlaybackState.PLAYING);
            assertFalse(rig.music.knownPaused());
            rig.at(start, 1_970);
            rig.music.onSoundClosed();
            rig.at(start, 1_970 + NowPlaying.CLOSE_DELAY_MS - 1);
            assertFalse(rig.music.knownPaused());
            assertEquals(0, screen.ended);
        }
    }
}
