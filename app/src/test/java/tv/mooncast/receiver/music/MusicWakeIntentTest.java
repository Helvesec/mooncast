package tv.mooncast.receiver.music;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.HandRunThread;

/** Wake permission describes an opening, never the lifetime of a playing session. */
public class MusicWakeIntentTest {
    @Test public void onlyTheFirstOpeningOfANewSessionRequestsWake() {
        Rig rig = new Rig();
        rig.start();
        assertEquals(List.of(true), rig.requests);
        assertFalse(rig.music.screenWakeRequested());
        rig.music.onSoundClosed();
        rig.main.pass(3_000);
        rig.music.onSoundOpened();
        rig.main.pass(1_000);
        assertEquals(List.of(true, false), rig.requests);
        rig.music.onSessionOpened("next");
        rig.music.onSoundOpened();
        rig.main.pass(1_000);
        assertEquals(List.of(true, false, true), rig.requests);
    }

    @Test public void everyVideoReturnIsAutomaticWithOrWithoutSoundOrAnAttachedScreen() {
        for (boolean sound : new boolean[] {false, true}) {
            for (boolean attached : new boolean[] {false, true}) {
                Rig rig = new Rig();
                rig.start();
                Screen screen = new Screen();
                assertTrue(rig.music.attach(screen));
                if (!attached) assertTrue(rig.music.onScreenHidden(screen, false, true));
                rig.lend();
                if (attached) assertFalse(rig.music.onScreenHidden(screen, false, false));
                if (!sound) rig.music.onSoundClosed();
                rig.giveBack();
                assertEquals(List.of(true, false), rig.requests);
                assertFalse(rig.music.screenWakeRequested());
            }
        }
    }

    @Test public void aVideoBeforeTheFirstMusicScreenCannotBorrowTheSessionWakeRequest() {
        Rig rig = new Rig();
        rig.music.onSessionOpened("sender");
        rig.music.onSoundOpened();
        rig.lend();
        rig.main.pass(1_000);
        assertTrue(rig.requests.isEmpty());
        rig.giveBack();
        assertEquals(List.of(false), rig.requests);
    }

    @Test public void theAppDistinguishesARequestFromReconstructionOrRebinding() {
        for (boolean requested : new boolean[] {false, true}) {
            Rig rig = new Rig();
            rig.start();
            Screen screen = new Screen();
            assertTrue(rig.music.attach(screen));
            assertTrue(rig.music.onScreenHidden(screen, false, true));
            assertTrue(rig.music.onAppOpened(requested));
            assertEquals(List.of(true, requested), rig.requests);
            assertFalse(rig.music.screenWakeRequested());
        }
    }

    @Test public void anExplicitAppOpeningCanAccompanyAnAlreadyArrivingSound() {
        for (boolean requested : new boolean[] {false, true}) {
            Rig rig = new Rig();
            rig.start();
            rig.music.onSoundClosed();
            rig.main.pass(3_000);
            rig.music.onSoundOpened();
            assertFalse(rig.music.onAppOpened(requested));
            rig.main.pass(1_000);
            assertEquals(List.of(true, requested), rig.requests);
        }
    }

    @Test public void sleepCancelsAnUnconsumedRequestRatherThanReplayingIt() {
        Rig rig = new Rig();
        rig.music.onSessionOpened("sender");
        rig.music.onSoundOpened();
        rig.music.onDeviceAsleep();
        rig.main.pass(1_000);
        assertTrue(rig.requests.isEmpty());
        assertFalse(rig.music.screenWakeRequested());
        assertTrue(rig.music.onAppOpened(true));
        assertEquals(List.of(true), rig.requests);
    }

    @Test public void wakePermissionIsClearedEvenWhenTheHostThrows() {
        Rig rig = new Rig();
        rig.refuse = true;
        assertThrows(IllegalStateException.class, rig::start);
        assertFalse(rig.music.screenWakeRequested());
    }

    @Test public void rebuildingAnAttachedScreenDuringSleepKeepsItsPresentation() {
        Rig rig = new Rig();
        rig.start();
        Screen screen = new Screen();
        assertTrue(rig.music.attach(screen));
        rig.music.recreating(screen, false);
        rig.music.onDeviceAsleep();
        assertTrue(rig.music.attach(new Screen()));
        assertEquals(List.of(true), rig.requests);
    }

    private static final class Screen implements NowPlaying.Screen {
        @Override public void onTrackChanged() { }
        @Override public void onMusicEnded() { }
    }

    private static final class Rig implements MusicHost, NowPlaying.Holder {
        final HandRunThread main = new HandRunThread();
        final NowPlaying<String> music = new NowPlaying<>(this, this);
        final List<Boolean> requests = new ArrayList<>();
        boolean held;
        boolean refuse;
        @Override public boolean holdsScreen() { return held; }
        @Override public boolean awaitsSong() { return true; }
        @Override public boolean returnsClosedMusic() { return true; }
        @Override public void openMusicScreen() {
            requests.add(music.screenWakeRequested());
            if (refuse) throw new IllegalStateException("refused by fixture");
        }
        @Override public void later(Runnable task, long delayMs) {
            main.postDelayed(task, delayMs);
        }
        @Override public void onViewerSilenced(boolean silenced) { }
        void start() {
            music.onSessionOpened("sender");
            music.onSoundOpened();
            main.pass(1_000);
        }
        void lend() {
            held = true;
            music.onScreenLent();
            music.onMediaShowing(true);
            music.onMediaSeen(true);
        }
        void giveBack() {
            held = false;
            music.onScreenReturned();
            music.onMediaShowing(false);
        }
    }
}
