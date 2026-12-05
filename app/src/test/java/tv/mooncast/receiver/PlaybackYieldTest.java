package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MainThread;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Main-thread teardown must not wait for the core's asynchronous session close. */
public class PlaybackYieldTest {
    private static final class Main implements MainThread {
        private record Task(long at, Runnable run) {}
        final List<Task> tasks = new ArrayList<>();
        long now;
        @Override public void post(Runnable task) { postDelayed(task, 0); }
        @Override public void postDelayed(Runnable task, long delay) {
            tasks.add(new Task(now + delay, task));
        }
        @Override public void removeCallbacks(Runnable task) {
            tasks.removeIf(next -> next.run == task);
        }
        @Override public long nowMs() { return now; }
        void pass(long amount) {
            long until = now + amount;
            while (true) {
                Task next = null;
                for (Task task : tasks) {
                    if (task.at <= until && (next == null || task.at < next.at)) next = task;
                }
                if (next == null) break;
                tasks.remove(next);
                now = next.at;
                next.run.run();
            }
            now = until;
        }
    }

    private static final class Fixture {
        final Main main = new Main();
        final List<String> opened = new ArrayList<>();
        int closed;
        int requests;
        final SharedFocus focus = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { requests++; return true; }
            @Override public void abandon() {}
        }, main);
        final SessionDesk.Cards cards = new SessionDesk.Cards() {
            @Override public void openMirror() { opened.add("mirror"); }
            @Override public void openMusic() { opened.add("music"); }
            @Override public NowPlaying.Screen layMusicCard() {
                opened.add("card");
                return music;
            }
        };
        final NowPlaying.Screen music = new NowPlaying.Screen() {
            @Override public void onTrackChanged() {}
            @Override public void onMusicEnded() {
                closed++;
                // The activity reports this to ReceiverService.musicScreenHidden as it closes.
                if (desk.musicLeftOverItsClip()) opened.add("clip still under the music");
            }
        };
        final ReceiverService.Screen mirror = new ReceiverService.Screen() {
            @Override public void onPictureSize(int width, int height) {}
            @Override public void onSessionEnded() { closed++; }
        };
        final SessionInfo session = TestSessions.of("Sender");
        final SessionDesk desk = new SessionDesk(main, ReceiverLog.NONE, () -> "",
                new KeptScreen.Holder() {
                    @Override public boolean holdsScreen() { return false; }
                    @Override public void giveKeptScreenBack(String why) {}
                }, () -> 0, new VolumeBoard(new WhileInFront.Timer() {
                    @Override public void after(long delay, Runnable task) {
                        main.postDelayed(task, delay);
                    }
                    @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
                }, main::nowMs, ReceiverLog.NONE), focus.part(), data -> null, () -> cards,
                new SessionDesk.Host() {
                    @Override public void onSession(boolean open) {}
                    @Override public void lookAtLifetime() {}
                    @Override public void picturesHidden(boolean hidden) {}
                    @Override public void soundSilenced(boolean silenced) {}
                    @Override public void endSession(SessionInfo target) {}
                });

        void covered(boolean pictures) {
            desk.onSessionOpened(session);
            desk.onSoundOpened();
            if (pictures) desk.onPictureSize(1280, 720);
            else desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            main.pass(NowPlaying.OPEN_DELAY_MS);
            if (pictures) assertTrue(desk.attachScreen(mirror));
            else assertTrue(desk.music().attach(music));
            desk.onSessionCovered(true, 1);
            main.pass(0);
            desk.onMediaShowing(true);
            if (pictures) assertTrue(desk.keepsScreenUnder(mirror));
            desk.onSoundClosed();
            main.pass(0);
            opened.clear();
        }
    }

    @Test public void yieldingBeforeTheCoreClosesCannotRestoreTheCoveredSession() {
        for (boolean pictures : new boolean[] {false, true}) {
            Fixture f = new Fixture();
            f.covered(pictures);
            f.desk.onMediaShowing(false);
            f.desk.onPlaybackTaken();
            assertEquals("the presentation closes on the main thread", 1, f.closed);
            // stopPlayback uncovers first; the main loop may run before closeActiveSession.
            f.desk.onSessionUncovered(1);
            f.main.pass(0);
            assertFalse("the asynchronous core close has not begun yet", f.session.over());
            assertTrue("no music or mirror screen returns", f.opened.isEmpty());
            assertFalse(f.desk.music().attach(f.music));
            assertFalse(f.desk.attachScreen(f.mirror));
            assertFalse(f.desk.soundAwaited());
            TestSessions.end(f.session);
            f.desk.onSessionClosed();
            f.main.pass(5_000);
            assertEquals("the core callback does not close the presentation twice", 1, f.closed);
            assertTrue(f.opened.isEmpty());
            assertFalse(f.desk.inSession());
        }
    }

    @Test public void anAlreadyPostedSoundCannotTakeFocusBackAfterPlaybackYielded() {
        Fixture f = new Fixture();
        f.covered(false);
        int before = f.requests;
        f.desk.onSoundOpened();
        f.desk.onPlaybackTaken();
        f.main.pass(0);
        assertEquals("the old session cannot take focus from the next app", before, f.requests);
        assertFalse(f.desk.soundAwaited());
        assertTrue(f.opened.isEmpty());
        TestSessions.end(f.session);
        f.desk.onSessionClosed();
        f.main.pass(0);
        f.desk.onSessionOpened(TestSessions.of("Next sender"));
        f.desk.onSoundOpened();
        f.main.pass(0);
        assertEquals("a new session may request its own focus", before + 1, f.requests);
    }
}
