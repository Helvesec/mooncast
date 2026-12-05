package tv.mooncast.receiver.music;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;

/** A rebuilt Activity takes the same presentation, including a pause whose stream is closed. */
public final class MusicScreenRecreationTest implements MusicHost {
    private final NowPlaying<String> music = new NowPlaying<>(this, () -> false);
    private final List<Boolean> kept = new ArrayList<>();
    private int requests, cards;
    private Runnable opening;

    @Test public void playingAndKeptPauseKeepTheirSeatWithoutAnotherWindowOrFocusArrival() {
        for (boolean pause : new boolean[] {false, true}) {
            music.onSessionOpened("Sender");
            music.onSoundOpened();
            opening.run();
            music.onTrackInfo(new TrackInfo("Track", "Artist", "Album"), 0);
            Screen old = new Screen();
            assertTrue(music.attach(old));
            if (pause) {
                music.onPlaybackState(TrackPlaybackState.PAUSED, 1);
                music.onSoundClosed();
            }
            kept.clear();
            int before = requests;
            assertFalse(music.onScreenHidden(old, false, false));
            music.recreating(old, false);
            assertTrue(music.keepsPresentation());
            Screen replacement = new Screen();
            assertTrue(music.attach(replacement));
            assertEquals(before, requests);
            assertEquals(0, cards);
            assertFalse(kept.contains(false));
            int oldChanges = old.changes;
            music.onTrackInfo(new TrackInfo("Track", "Artist", "New album"), 2);
            assertEquals(oldChanges, old.changes);
            assertEquals(1, replacement.changes);
            music.detach(old, false);
            music.recreating(old, false);
            assertFalse("a stale instance cannot offer the new seat twice", music.attach(old));
            assertTrue(music.keepsPresentation());
        }
    }

    @Test public void endingTheSessionDuringRecreationRejectsTheLateReplacement() {
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        opening.run();
        Screen old = new Screen();
        assertTrue(music.attach(old));
        music.recreating(old, false);
        music.onSessionClosed();
        assertFalse(music.attach(new Screen()));
        assertFalse(music.keepsPresentation());
    }

    @Test public void aHintFromTheSettingsPanelSurvivesRecreationUntilHomeStopsItsReplacement() {
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        opening.run();
        Screen old = new Screen();
        assertTrue(music.attach(old));
        old.viewer.onLeaveHint();
        assertFalse(music.onScreenHidden(old, false, false));
        music.recreating(old, old.viewer.wentElsewhere());
        Screen replacement = new Screen();
        replacement.viewer.onBeforeViewer(); // Android's brief onStart/onResume before binding.
        assertTrue(music.attach(replacement));
        assertTrue(replacement.viewer.wentElsewhere());
        assertTrue(music.onScreenHidden(replacement, false,
                replacement.viewer.wentElsewhere()));
        assertEquals(1, cards);
        assertTrue(music.keepsPresentation());
    }

    @Test public void aRealReturnClearsTheRestoredHintBeforeTheTelevisionSleeps() {
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        opening.run();
        Screen old = new Screen();
        assertTrue(music.attach(old));
        music.recreating(old, true);
        Screen replacement = new Screen();
        assertTrue(music.attach(replacement));
        replacement.viewer.onBeforeViewer(); // Back from the settings panel.
        assertFalse(music.onScreenHidden(replacement, false,
                replacement.viewer.wentElsewhere()));
        assertEquals(0, cards);
    }

    @Test public void aHintCannotPassThroughTheEndOfItsSessionOrAStaleInstance() {
        music.onSessionOpened("Sender");
        music.onSoundOpened();
        opening.run();
        Screen old = new Screen();
        assertTrue(music.attach(old));
        music.recreating(old, true);
        music.onSessionClosed();
        music.onSessionOpened("Another sender");
        music.onSoundOpened();
        opening.run();
        Screen replacement = new Screen();
        assertTrue(music.attach(replacement));
        assertFalse(replacement.viewer.wentElsewhere());
        music.recreating(old, true);
        assertFalse(music.attach(old));
        assertFalse(replacement.viewer.wentElsewhere());
    }

    @Override public void openMusicScreen() { requests++; }
    @Override public void later(Runnable task, long delayMs) {
        if (delayMs == NowPlaying.OPEN_DELAY_MS) opening = task;
    }
    @Override public void onViewerSilenced(boolean silenced) { }
    @Override public void onMusicPresentationKept(boolean value) { kept.add(value); }
    @Override public NowPlaying.Screen layMusicCard() { cards++; return new Screen(); }

    private static final class Screen implements NowPlaying.Screen {
        int changes;
        final ViewerElsewhere viewer = new ViewerElsewhere();
        @Override public void onPendingLeaveHint() { viewer.onLeaveHint(); }
        @Override public void onTrackChanged() { changes++; }
        @Override public void onMusicEnded() { }
    }
}
