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
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** A closed first stream still delivers its retained loss before any later presentation. */
public class AbandonedSessionLossTest {
    private static final class Face implements NowPlaying.Screen {
        int ended;
        @Override public void onTrackChanged() {}
        @Override public void onMusicEnded() { ended++; }
    }

    private static final class Fixture implements AutoCloseable, SoundFocus.Platform {
        final HandRunThread main = new HandRunThread();
        final SharedFocus shared = new SharedFocus(this, main);
        final List<String> focus = new ArrayList<>();
        final SessionDesk desk;
        int ended;

        Fixture() {
            VolumeBoard volumes = new VolumeBoard(new WhileInFront.Timer() {
                @Override public void after(long delay, Runnable task) {
                    main.postDelayed(task, delay);
                }
                @Override public void cancel(Runnable task) { main.removeCallbacks(task); }
            }, main::nowMs, ReceiverLog.NONE);
            desk = new SessionDesk(main, ReceiverLog.NONE, () -> "", new KeptScreen.Holder() {
                @Override public boolean holdsScreen() { return false; }
            }, () -> 0, volumes, shared.part(), image -> null, () -> new SessionDesk.Cards() {
                @Override public void openMirror() {}
                @Override public void openMusic() {}
                @Override public NowPlaying.Screen layMusicCard() { return new Face(); }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean silent) {}
                @Override public void endSession(SessionInfo target) { ended++; }
                @Override public void onPlaybackTaken(SessionInfo target) {
                    ended++;
                    desk.onPlaybackTaken();
                }
            });
            desk.onSessionOpened(TestSessions.of("Sender"));
            desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            desk.onSoundOpened();
            main.pass(NowPlaying.OPEN_DELAY_MS);
        }

        @Override public boolean request() { focus.add("request@" + main.nowMs()); return true; }
        @Override public void abandon() { focus.add("abandon@" + main.nowMs()); }
        @Override public void close() { desk.onSessionClosed(); main.pass(0); desk.ending(); }

        Face attach() {
            Face screen = new Face();
            assertTrue(desk.music().attach(screen));
            shared.screenInFront(true);
            main.pass(0);
            return screen;
        }
    }

    /**
     * Control for path A: the same screen attached before the unpaused close holds its share
     * through the three-second grace. An identified track is then paused and keeps it; an
     * unidentified one gives it back when the screen closes. A late screen ends in the same
     * state, with a gap between the close and the late attach.
     */
    @Test public void anEarlyScreenHoldsItsShareThroughAnUnpausedClose() {
        for (boolean identified : new boolean[] {false, true}) {
            try (Fixture f = new Fixture()) {
                if (!identified) f.desk.onTrackInfo(new TrackInfo("", "", ""));
                Face screen = f.attach();
                f.main.pass(500);
                f.desk.onSoundClosed();
                f.main.pass(0);
                assertEquals(List.of("request@0"), f.focus);
                f.main.pass(NowPlaying.CLOSE_DELAY_MS);
                if (identified) {
                    assertTrue("paused once nothing followed its stream",
                            f.desk.music().knownPaused());
                    assertEquals(0, screen.ended);
                    assertEquals(List.of("request@0"), f.focus);
                } else {
                    assertEquals(1, screen.ended);
                    assertEquals(List.of("request@0", "abandon@4500"), f.focus);
                }
            }
        }
    }

    /**
     * The sender declares its pause while no stream is open (SaidTrack takes
     * a state then): the grace screen becomes a retained pause. Its share was taken at the
     * attach, so a later permanent loss still ends the session and the screen. A request
     * limited to an already retained pause would leave this pause shown without a share.
     */
    @Test public void aPauseDeclaredAfterTheCloseKeepsTheGraceScreenWithItsShare() {
        try (Fixture f = new Fixture()) {
            f.main.pass(500);
            f.desk.onSoundClosed();
            f.main.pass(300);
            Face screen = f.attach();
            assertEquals(List.of("request@0", "abandon@1500", "request@1800"), f.focus);
            f.main.pass(200);
            f.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            f.main.pass(0);
            f.main.pass(60_000);
            assertTrue("a retained pause", f.desk.music().knownPaused());
            assertEquals("the retained pause stays", 0, screen.ended);
            assertEquals(List.of("request@0", "abandon@1500", "request@1800"), f.focus);
            f.shared.onLost();
            assertEquals("another app takes the sound: the session ends", 1, f.ended);
            assertEquals("and the screen goes", 1, screen.ended);
        }
    }

    @Test public void anUnpausedCloseDeliversTheLossBeforeALateScreenCanTakeFocusBack() {
        try (Fixture f = new Fixture()) {
            f.shared.onLost();
            assertEquals("held by the first sound's arrival", 0, f.ended);
            f.main.pass(500);
            f.desk.onSoundClosed();
            f.main.pass(0);
            assertEquals("closing the last share delivers the loss", 1, f.ended);
            assertFalse(f.desk.inSession());
            f.main.pass(2_000);
            assertFalse("the late screen cannot present the ended session",
                    f.desk.music().attach(new Face()));
            assertEquals(List.of("request@0"), f.focus);
            f.main.pass(60_000);
            assertEquals(1, f.ended);
            assertEquals(List.of("request@0"), f.focus);
        }
    }

    @Test public void closingTheWholeSessionDoesNotYieldAgain() {
        try (Fixture f = new Fixture()) {
            f.shared.onLost();
            f.desk.onSessionClosed();
            f.main.pass(0);
            assertEquals(0, f.ended);
            assertFalse(f.desk.inSession());
            f.main.pass(60_000);
            assertEquals(List.of("request@0"), f.focus);
        }
    }

    @Test public void aNewSenderDoesNotReceiveTheOldSessionsRetainedLoss() {
        try (Fixture f = new Fixture()) {
            f.shared.onLost();
            f.desk.onSessionOpened(TestSessions.of("Next sender"));
            f.desk.onSoundOpened();
            f.main.pass(0);
            assertEquals("the retiring session cannot yield its replacement", 0, f.ended);
            assertTrue(f.desk.inSession());
            f.main.pass(560);
            f.shared.onLost();
            assertEquals(0, f.ended);
            f.main.pass(2_440);
            assertEquals("the replacement keeps its own first-sound deadline", 1, f.ended);
            assertFalse(f.desk.inSession());
        }
    }

    /** Control: the same loss with a declared pause keeps a share, and the deadline yields. */
    @Test public void controlWithADeclaredPauseTheDeadlineDeliversTheLoss() {
        try (Fixture f = new Fixture()) {
            f.shared.onLost();
            f.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            f.main.pass(500);
            f.desk.onSoundClosed();
            f.main.pass(0);
            assertEquals(0, f.ended);
            f.main.pass(1_499);
            assertEquals("still protected", 0, f.ended);
            f.main.pass(1);
            assertEquals("the deadline delivers the loss", 1, f.ended);
        }
    }
}
