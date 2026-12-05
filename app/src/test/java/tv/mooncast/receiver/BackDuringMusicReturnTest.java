package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.media.SessionMediaBridge;
import tv.mooncast.receiver.media.ViewerCommand;

/** Back already delivered to a closing media window still belongs to the music it returns. */
public class BackDuringMusicReturnTest {
    private static final String ENDS = "core ends Sender";
    private SessionScreensRig rig;
    private SessionScreensRig.Media video;

    private void videoOverMusic(boolean musicApp) throws Exception {
        rig = new SessionScreensRig();
        SessionScreensRig.Music music = rig.musicPlays("Sender");
        rig.desk.onSessionCovered(true, 1);
        rig.media.pass(0);
        video = rig.video(musicApp);
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        music.call("onPause");
        music.call("onStop");
        rig.media.hudGone();
        rig.homeOpen = true;
        rig.happened.clear();
        rig.lifecycle.clear();
    }

    private void returnMusic() throws Exception {
        rig.media.takenBack();
        rig.desk.onSessionUncovered(1);
        rig.desk.onSoundOpened();
        rig.media.pass(0);
        assertTrue("the old window is closing", video.finishing());
        assertFalse("the old window already let go", video.attached());
        assertEquals("the music screen was really requested", 1, rig.count("music asked"));
    }

    private void assertExited() throws Exception {
        assertEquals(1, rig.count(ENDS));
        assertEquals(1, rig.count("home screen closed"));
        assertFalse(rig.desk.inSession());
        assertTrue("the sound is silenced before the core closes", rig.silenced);
        assertEquals(0, rig.focusHeld);
        rig.happened.clear();
        video.stopped();
        rig.media.pass(60_000);
        assertTrue("nothing comes back after Back: " + rig.happened, rig.happened.isEmpty());
    }

    @Test public void queuedBackOnTheClosingWindowEndsItsReturningMusic() throws Exception {
        for (boolean musicApp : new boolean[] {false, true}) {
            videoOverMusic(musicApp);
            returnMusic();
            assertTrue(rig.desk.inSession());

            video.back();

            assertExited();
        }
    }

    @Test public void backHeldAcrossTheReturnSurvivesItsCancelledRelease() throws Exception {
        videoOverMusic(true);
        video.backKey(true, false);
        assertEquals("a normal Back still waits for release", 0, rig.count(ENDS));
        rig.media.takenBack();
        rig.desk.onSessionUncovered(1);
        rig.desk.onSoundOpened();
        // The framework cancels the tracked key when finish changes its window. This is
        // delivered before the view's posted action, after the media-end callback.
        rig.media.main.post(() -> {
            try { video.backKey(false, true); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        rig.media.pass(0);

        assertExited();
        assertEquals(List.of("music start", "view post", "media pause", "view run"),
                rig.lifecycle);
    }

    @Test public void backGoingDownOnTheClosingWindowDoesNotNeedItsRelease() throws Exception {
        videoOverMusic(true);
        returnMusic();

        video.backKey(true, false);

        assertExited();
    }

    @Test public void aCancelledBackBeforeTheReturnHasNoPendingExit() throws Exception {
        videoOverMusic(true);
        video.backKey(true, false);
        video.backKey(false, true);

        returnMusic();

        assertTrue(rig.desk.inSession());
        assertEquals(0, rig.count(ENDS));
    }

    @Test public void backThatBelongedToTheHudDoesNotEndTheReturningMusic() throws Exception {
        for (boolean cancelled : new boolean[] {false, true}) {
            videoOverMusic(true);
            rig.media.presenter.onViewer(ViewerCommand.SHOW_HUD);
            video.backKey(true, false);

            returnMusic();
            video.backKey(false, cancelled);

            assertTrue("cancelled=" + cancelled, rig.desk.inSession());
            assertEquals(0, rig.count(ENDS));
        }
    }

    @Test public void backBelongsToAnOpenPanelEvenBeforeItsHudFrame() throws Exception {
        for (boolean cancelled : new boolean[] {false, true}) {
            videoOverMusic(true);
            video.choicesOpen(true);
            video.backKey(true, false);

            returnMusic();
            video.backKey(false, cancelled);

            assertTrue("cancelled=" + cancelled, rig.desk.inSession());
            assertEquals(0, rig.count(ENDS));
        }
    }

    @Test public void backForTheHudLeavesWhenReleasedOnTheKeptScreen()
            throws Exception {
        videoOverMusic(true);
        rig.media.presenter.onViewer(ViewerCommand.SHOW_HUD);
        video.backKey(true, false);

        rig.media.takenBack();
        video.backKey(false, false);

        assertExited();
    }

    @Test public void backOnAClosingWindowClosesItsRemainingPanelBeforeLeaving()
            throws Exception {
        videoOverMusic(true);
        video.choicesOpen(true);
        rig.desk.onSessionUncovered(1);
        rig.desk.onSoundOpened();
        rig.media.pass(0);
        rig.media.presenter.onStop();
        rig.media.pass(0);
        assertFalse("an ordinary stop kept no screen", rig.media.presenter.keepsScreen());
        assertFalse(video.attached());
        assertEquals(1, rig.count("music asked"));

        video.backKey(true, false);
        assertEquals("the down event must not bypass the open panel", 0, rig.count(ENDS));
        video.backKey(false, false);
        assertEquals("the release closes the panel", 0, rig.count(ENDS));

        video.backKey(true, false);
        assertExited();
    }

    @Test public void backAtANaturalAdvertEndCancelsTheSongStillAwaited() throws Exception {
        for (boolean held : new boolean[] {false, true}) {
            rig = new SessionScreensRig();
            SessionScreensRig.Music music = rig.musicPlays("Sender");
            music.home();
            rig.desk.onSessionCovered(true, 1);
            rig.media.play("com.spotify.client", SessionMediaBridge.DEVICE);
            video = rig.new Media();
            rig.media.drawn();
            rig.desk.onSoundClosed();
            rig.media.pass(0);
            rig.media.ended();
            rig.desk.onSessionUncovered(1);
            rig.media.pass(1_499);
            rig.homeOpen = true;
            rig.happened.clear();
            rig.lifecycle.clear();
            if (held) video.backKey(true, false);

            rig.media.pass(1);
            assertEquals(1, rig.count("music asked"));
            assertTrue(video.finishing());
            if (!held) video.back();

            assertExited();
            if (held) {
                assertEquals(List.of("music start", "view post", "media pause", "view run"),
                        rig.lifecycle);
            }
        }
    }

    @Test public void homeOrAStoppedWindowCannotEndTheReturnedMusic() throws Exception {
        for (boolean home : new boolean[] {false, true}) {
            videoOverMusic(true);
            returnMusic();
            if (home) video.call("onUserLeaveHint");
            else video.stopped();

            video.back();

            assertTrue(rig.desk.inSession());
            assertEquals(0, rig.count(ENDS));
        }
    }

    @Test public void homeBeforeThePostedBackRevokesItsExit() throws Exception {
        videoOverMusic(true);
        video.backKey(true, false);
        rig.media.takenBack();
        rig.desk.onSessionUncovered(1);
        rig.desk.onSoundOpened();
        rig.media.main.post(() -> {
            try { video.call("onUserLeaveHint"); }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        rig.media.pass(0);

        assertTrue(rig.desk.inSession());
        assertEquals(0, rig.count(ENDS));
        video.back();
        assertEquals(0, rig.count(ENDS));
    }

    @Test public void aLateBackCannotEndTheSessionThatReplacedTheReturn() throws Exception {
        videoOverMusic(true);
        returnMusic();
        rig.coreEnds();
        rig.sessionOpens("Replacement");
        rig.happened.clear();

        video.back();

        assertTrue(rig.desk.inSession());
        assertTrue(rig.happened.isEmpty());
    }

    @Test public void backTwiceDuringTheReturnEndsOnlyOnce() throws Exception {
        videoOverMusic(true);
        returnMusic();
        video.back();
        video.back();

        assertExited();
    }

    @Test public void anEndedVideoWithoutAMusicReturnDoesNotAcquireBackAuthority()
            throws Exception {
        rig = new SessionScreensRig();
        rig.sessionOpens("Sender");
        video = rig.video(false);
        rig.media.hudGone();
        rig.media.takenBack();
        rig.media.presenter.giveKeptScreenBack("nothing followed");
        assertFalse(video.attached());
        rig.happened.clear();

        video.back();

        assertTrue(rig.desk.inSession());
        assertTrue(rig.happened.isEmpty());
    }

    @Test public void aNewMediaPresentationRevokesTheOldWindowsReturn() throws Exception {
        videoOverMusic(true);
        returnMusic();
        rig.video(true);
        rig.happened.clear();

        video.back();

        assertTrue(rig.desk.inSession());
        assertTrue(rig.media.playing());
        assertTrue(rig.happened.isEmpty());
    }
}
