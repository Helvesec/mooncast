package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import tv.mooncast.receiver.airplay.MusicCommand;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.HandRunThread;

/** The card left by Home agrees with its play key while a post-advert stream is absent. */
public class AdvertHomeCommandsTest {
    @Test public void thePausedCardAsksToPlayBeforeAndAfterItsClosedStreamDeadline() {
        for (boolean attached : new boolean[] {false, true}) {
            for (long afterHome : new long[] {2_001, 3_001, 10_001, 60_000}) {
                for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY}) {
                    try (Rig rig = new Rig()) {
                        rig.returnWithoutSound(attached);
                        rig.main.pass(1_000);
                        if (attached) {
                            assertTrue(rig.music.onScreenHidden(rig.screen, false, true));
                        } else {
                            // The lifecycle test supplies this departure through MusicActivity.
                            rig.music.onViewerWentElsewhere(true);
                        }
                        rig.main.pass(afterHome);

                        assertEquals(1, rig.cards.size());
                        assertEquals(0, rig.cards.get(0).ended);
                        assertFalse(rig.playing());
                        assertEquals(MusicFace.State.PAUSED, rig.face().state);
                        assertEquals(MusicFace.Sign.PLAY, rig.face().sign);
                        assertEquals(afterHome >= 3_000, rig.music.knownPaused());
                        rig.music.onViewerKey(key);
                        assertEquals(List.of(MusicCommand.PLAY), rig.commands);
                    }
                }
            }
        }
    }

    private static final class Screen implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() { }
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Rig implements MusicHost, NowPlaying.Holder, AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final AwaitedSound awaited = new AwaitedSound(main::postDelayed);
        final NowPlaying<String> music = new NowPlaying<>(this, this);
        final Screen screen = new Screen();
        final List<Screen> cards = new ArrayList<>();
        final List<MusicCommand> commands = new ArrayList<>();
        boolean held;

        @Override public boolean holdsScreen() { return held; }
        @Override public boolean awaitsSong() { return true; }
        @Override public boolean returnsClosedMusic() { return false; }
        @Override public void openMusicScreen() { }
        @Override public NowPlaying.Screen layMusicCard() {
            Screen card = new Screen();
            cards.add(card);
            return card;
        }
        @Override public long nanoTime() { return main.nowMs() * 1_000_000L; }
        @Override public void later(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }
        @Override public void onViewerSilenced(boolean silenced) { }
        @Override public void musicCommand(MusicCommand command,
                Consumer<MusicCommand.Result> completed) {
            commands.add(command);
            completed.accept(MusicCommand.Result.ACCEPTED);
        }
        @Override public void close() { music.onSessionClosed(); }

        void returnWithoutSound(boolean attached) {
            music.onSessionOpened("sender");
            music.onTrackInfo(new TrackInfo("identified", "", ""), nanoTime());
            music.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
            assertTrue(music.attach(screen));
            music.onPlaybackState(TrackPlaybackState.PLAYING, nanoTime());
            if (!attached) assertTrue(music.onScreenHidden(screen, false, true));
            held = true;
            music.onScreenLent();
            music.onMediaShowing(true);
            music.onMediaSeen(true);
            awaited.onScreenLent();
            music.onSoundClosed();
            held = false;
            music.onScreenReturned();
            music.onMediaShowing(false);
            awaited.onScreenReturned(false);
            // Discard the earlier card which the advert covered before its natural end.
            cards.clear();
        }

        boolean playing() {
            return SoundPlaying.of(false, false, awaited.awaited(music.knownPaused()),
                    music.soundOpen(), music.knownPaused());
        }

        MusicFace face() {
            return MusicFace.of(music.track(), music.senderName(), playing(), music.silenced(),
                    music.restored(), music.positionMs(), music.durationMs());
        }
    }
}
