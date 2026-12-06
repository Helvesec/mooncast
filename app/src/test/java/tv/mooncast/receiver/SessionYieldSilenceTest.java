package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.ReceiverLog;
import tv.mooncast.receiver.airplay.SessionInfo;
import tv.mooncast.receiver.airplay.TestSessions;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.media.FailureNoticeBridge;
import tv.mooncast.receiver.media.HandRunThread;
import tv.mooncast.receiver.media.KeptScreen;
import tv.mooncast.receiver.media.MediaPresenter;
import tv.mooncast.receiver.music.NowPlaying;
import tv.mooncast.receiver.music.SharedFocus;
import tv.mooncast.receiver.music.SoundFocus;

/** Yielding the UI must not unmute the stream that the core has yet to close. */
public class SessionYieldSilenceTest {
    private enum Cause { FOCUS, DIRECT, RECLAIMED_DECODER }

    private static final class Fixture implements AutoCloseable {
        final HandRunThread main = new HandRunThread();
        final List<Boolean> soundChanges = new ArrayList<>();
        final List<Boolean> focusAtAbandon = new ArrayList<>();
        final SharedFocus shared = new SharedFocus(new SoundFocus.Platform() {
            @Override public boolean request() { requests++; return true; }
            @Override public void abandon() {
                abandoned++;
                focusAtAbandon.add(focusAudible);
                // A platform callback during abandonment must not reach the departing share.
                shared.onRegained();
            }
        }, main);
        final SessionDesk desk;
        final FailureNoticeBridge media;
        int requests;
        int abandoned;
        int yielded;
        int closedScreens;
        boolean silenced;
        boolean focusAudible;
        boolean outputOpen;

        Fixture(boolean pictures, boolean covered) {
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
                @Override public NowPlaying.Screen layMusicCard() { return null; }
            }, new SessionDesk.Host() {
                @Override public void onSession(boolean open) {}
                @Override public void lookAtLifetime() {}
                @Override public void picturesHidden(boolean hidden) {}
                @Override public void soundSilenced(boolean value) {
                    silenced = value;
                    // This is the service binding to AudioRenderer.setSilenced.
                    if (outputOpen) soundChanges.add(value);
                }
                @Override public void soundFocusChanged(SessionInfo target, boolean audible) {
                    focusAudible = audible;
                }
                @Override public void endSession(SessionInfo target) {
                    fail("playback must yield through its host");
                }
                @Override public void onPlaybackTaken(SessionInfo target) { yieldFromFocus(); }
            });
            media = new FailureNoticeBridge(main, new MediaPresenter.Host() {
                @Override public void openMediaScreen() {}
                @Override public void onViewerLeft() { fail("this is not a viewer departure"); }
                @Override public void onPlaybackTaken() {
                    yielded++;
                    desk.onPlaybackTaken();
                    // The core's executor has not closed the actual output yet.
                    assertTrue(outputOpen);
                }
                @Override public void onShowing(boolean showing) {
                    desk.onMediaShowing(showing);
                }
            });
            desk.onSessionOpened(TestSessions.of("Sender"));
            main.pass(0);
            outputOpen = true;
            desk.onSoundOpened();
            if (pictures) desk.onPictureSize(1280, 720);
            else desk.onTrackInfo(new TrackInfo("Track", "Artist", "Album"));
            main.pass(NowPlaying.OPEN_DELAY_MS);
            if (pictures) {
                assertTrue(desk.attachScreen(new ReceiverService.Screen() {
                    @Override public void onPictureSize(int width, int height) {}
                    @Override public void onSessionEnded() { closedScreens++; }
                }));
            } else {
                assertTrue(desk.music().attach(new NowPlaying.Screen() {
                    @Override public void onTrackChanged() {}
                    @Override public void onMusicEnded() { closedScreens++; }
                }));
            }
            shared.screenInFront(true);
            assertFalse(silenced);
            if (covered) {
                desk.onSessionCovered(true, 1);
                main.pass(0);
                desk.onMediaShowing(true);
                assertTrue(silenced);
            }
            soundChanges.clear();
        }

        private void yieldFromFocus() { media.presenter.yieldPlayback(); }

        void yield(Cause cause) {
            if (cause == Cause.FOCUS) shared.onLost();
            else if (cause == Cause.DIRECT) media.presenter.yieldPlayback();
            else media.failAddress(4006);
            assertEquals(1, yielded);
            assertEquals(1, closedScreens);
            assertFalse(desk.inSession());
            assertTrue("the old audio output is still open", outputOpen);
            assertTrue("the whole UI cleanup keeps it silent", silenced);
            assertFalse("no transient unmute during cleanup", soundChanges.contains(false));
            assertEquals(cause == Cause.FOCUS ? 0 : 1, abandoned);
            shared.onRegained();
            main.pass(5_000);
            assertTrue("waiting for the asynchronous core close stays silent", silenced);
            assertFalse(soundChanges.contains(false));
            assertEquals("yielding never asks for focus again", 1, requests);
        }

        void coreCloses(boolean wholeSession) {
            // PlaybackSink closes AudioRenderer before forwarding either callback.
            outputOpen = false;
            if (wholeSession) desk.onSessionClosed();
            else desk.onSoundClosed();
            main.pass(0);
            assertFalse("only the real close can forget the silence", silenced);
            if (!wholeSession) {
                desk.onSessionClosed();
                main.pass(0);
            }
            desk.onSessionOpened(TestSessions.of("Next sender"));
            main.pass(0);
            outputOpen = true;
            desk.onSoundOpened();
            main.pass(0);
            assertFalse("the next session is audible", silenced);
            assertEquals(2, requests);
        }

        @Override public void close() {
            outputOpen = false;
            desk.onSessionClosed();
            main.pass(0);
            desk.ending();
            media.close();
        }
    }

    @Test public void permanentFocusLossKeepsMusicAndMirrorSilentUntilTheirCoreCloses() {
        exercise(Cause.FOCUS);
    }

    @Test public void directYieldKeepsMusicAndMirrorSilentUntilTheirCoreCloses() {
        exercise(Cause.DIRECT);
    }

    @Test public void decoderReclamationKeepsMusicAndMirrorSilentUntilTheirCoreCloses() {
        exercise(Cause.RECLAIMED_DECODER);
    }

    @Test public void closingADeskStreamMutesBeforeReturningFocusEvenWithAQueuedReopen() {
        try (Fixture f = new Fixture(true, false)) {
            assertTrue(f.focusAudible);
            f.desk.onSoundClosed();
            f.desk.onSoundOpened();
            f.main.pass(0);
            assertEquals(List.of(false), f.focusAtAbandon);
            assertEquals(2, f.requests);
            assertTrue(f.focusAudible);
        }
    }

    private static void exercise(Cause cause) {
        for (boolean pictures : new boolean[] {false, true}) {
            for (boolean covered : new boolean[] {false, true}) {
                for (boolean wholeSession : new boolean[] {false, true}) {
                    try (Fixture f = new Fixture(pictures, covered)) {
                        f.yield(cause);
                        f.coreCloses(wholeSession);
                    }
                }
            }
        }
    }

    @Test public void abandoningFocusCannotReenterAndUnmuteTheDepartingSound() {
        List<Boolean> silence = new ArrayList<>();
        SoundFocus[] current = new SoundFocus[1];
        current[0] = new SoundFocus(new SoundFocus.Platform() {
            @Override public boolean request() { return true; }
            @Override public void abandon() {
                assertFalse("the share is retired before the platform call", current[0].held());
                current[0].onRegained();
                current[0].onLost();
            }
        }, new SoundFocus.Sound() {
            @Override public void silence(boolean value) { silence.add(value); }
            @Override public void end() { fail("an already yielded stream cannot yield again"); }
        });
        current[0].onSoundOpened();
        current[0].onPlaybackTaken();
        assertEquals(List.of(true), silence);
        current[0].onSoundClosed();
        assertEquals(List.of(true, false), silence);
        current[0].onSoundOpened();
        assertTrue(current[0].held());
    }
}
