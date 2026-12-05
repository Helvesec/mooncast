package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static tv.mooncast.receiver.AndroidBoundaries.field;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * Back on a screen of a session leaves MoonCast for good and ends the session; Home leaves the
 * music in its bubble.
 */
public class BackLeavesTheAppTest {
    private static final String ENDS = "core ends Phone";
    private SessionScreensRig rig;

    @Before public void newRig() { rig = new SessionScreensRig(); }

    /** What Back does, whatever the screen: and nothing follows, before the core ended or after. */
    private void assertLeftForGood(String which, SessionScreensRig.Shown... screens)
            throws Exception {
        assertEquals(which, 1, rig.count(ENDS));
        assertEquals(which, 1, rig.count("home screen closed"));
        assertTrue(which + ": the home screen closes first, " + rig.happened,
                rig.happened.indexOf("home screen closed") < rig.happened.indexOf(ENDS));
        for (SessionScreensRig.Shown screen : screens) {
            assertTrue(which + ": its screen closes", screen.finishing());
            assertFalse(which, screen.attached());
        }
        assertEquals(which + ": the focus is given back", 0, rig.focusHeld);
        for (int end = 0; end < 2; end++) {
            for (SessionScreensRig.Shown screen : screens) screen.stopped();
            rig.media.pass(60_000);
            for (String never : List.of("bubble", "failure", "music asked", "mirror asked",
                    "media asked", "core stops the video", "core closes the session")) {
                assertFalse(which + ": " + rig.happened, rig.happened.contains(never));
            }
            assertFalse(which, rig.media.presenter.holdsScreen());
            assertFalse(which, rig.desk.inSession());
            if (end == 0) rig.coreEnds();
        }
        assertEquals(which + ": once", 1, rig.count(ENDS));
    }

    /** Back on {@code screen}, over the home screen of the app. */
    private void backOn(SessionScreensRig.Shown screen) throws Exception {
        rig.homeOpen = true;
        rig.happened.clear();
        screen.back();
    }

    @Test public void backOnTheMusicPlayingEndsItAndHomeLaysItsBubble() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        backOn(music);
        assertTrue("the sound is cut before the core closes it", rig.silenced);
        assertLeftForGood("music", music);

        newRig();
        music = rig.musicPlays("Phone");
        rig.happened.clear();
        music.home();
        assertEquals(List.of("bubble"), rig.happened);
        assertTrue(rig.desk.inSession());
        assertFalse("heard on", rig.silenced);
        assertEquals(1, rig.focusHeld);
    }

    /** In a pause held after the stream of the phone closed, which leaves only the session. */
    @Test public void backOnAHeldPauseEndsItAndHomeLaysItsBubble() throws Exception {
        for (boolean home : new boolean[] {false, true}) {
            newRig();
            SessionScreensRig.Music music = rig.musicPlays("Phone");
            rig.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            rig.desk.onSoundClosed();
            rig.media.pass(30_000);
            assertTrue(rig.desk.music().knownPaused());
            assertFalse("the screen stays in the pause", music.finishing());
            if (home) {
                rig.happened.clear();
                music.home();
                assertEquals(List.of("bubble"), rig.happened);
                assertTrue(rig.desk.inSession());
            } else {
                backOn(music);
                assertLeftForGood("held pause", music);
            }
        }
    }

    /** Over another app there is no home screen to close; the end is the same. */
    @Test public void backOverAnotherAppEndsTheMusicAsWell() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        rig.happened.clear();

        music.back();

        assertEquals(List.of("no home screen", ENDS), rig.happened);
        assertTrue(music.finishing());
        music.stopped();
        rig.media.pass(60_000);
        assertEquals(List.of("no home screen", ENDS), rig.happened);
    }

    /** The screen of the music in front of its clip, whose screen has not come: both end. */
    @Test public void backOnTheMusicOverItsClipEndsBoth() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        rig.desk.onSessionCovered(true, 1);
        rig.media.play(true);
        assertTrue(rig.desk.musicLeftOverItsClip());

        backOn(music);

        assertTrue("the clip ends", rig.media.released());
        assertLeftForGood("music over its clip", music);
    }

    @Test public void backOnTheClipOverItsMusicEndsBothAndHomeHearsItAlone() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        SessionScreensRig.Media clip = rig.clipOver(music);
        backOn(clip);
        assertTrue(rig.media.released());
        assertLeftForGood("clip over its music", clip, music);

        newRig();
        music = rig.musicPlays("Phone");
        clip = rig.clipOver(music);
        rig.happened.clear();
        clip.home();
        assertTrue("the clip plays on for its sound", rig.media.playing());
        assertTrue(rig.desk.inSession());
        assertEquals(1, rig.count("bubble"));
        assertEquals(0, rig.count(ENDS));
    }

    /** A clip handed over by its address, with no music under it. */
    @Test public void backOnADirectClipEndsItAndHomeLaysItsBubble() throws Exception {
        rig.sessionOpens("Phone");
        SessionScreensRig.Media clip = rig.video(true);
        rig.media.hudGone();
        backOn(clip);
        assertTrue(rig.media.released());
        assertLeftForGood("direct clip", clip);

        newRig();
        rig.sessionOpens("Phone");
        clip = rig.video(true);
        rig.happened.clear();
        clip.home();
        assertTrue(rig.media.playing());
        assertEquals(List.of("bubble"), rig.happened);
    }

    @Test public void backOnAVideoEndsItWithItsSessionOnceNoHudIsUp() throws Exception {
        rig.sessionOpens("Phone");
        SessionScreensRig.Media video = rig.video(false);
        rig.media.hudGone();
        rig.media.presenter.onViewer(tv.mooncast.receiver.media.ViewerCommand.SHOW_HUD);
        backOn(video);
        assertEquals("the HUD goes first", List.of(), rig.happened);
        assertTrue(rig.media.playing());
        assertFalse(video.finishing());

        video.back();

        assertTrue(rig.media.released());
        assertLeftForGood("video", video);
    }

    /** A video whose sender opened no session: the core stops it, which tells its sender. */
    @Test public void backOnAVideoWithoutASessionEndsIt() throws Exception {
        SessionScreensRig.Media video = rig.video(false);
        rig.media.hudGone();
        backOn(video);
        assertEquals(List.of("home screen closed", "core stops the video"), rig.happened);
        assertTrue(rig.media.released());
        assertTrue(video.finishing());
        video.stopped();
        assertEquals(1, rig.count("core stops the video"));
    }

    @Test public void backOnAPhotoOverTheMusicEndsBoth() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        rig.desk.onSessionCovered(false, 1);
        rig.media.photo();
        SessionScreensRig.Media photo = rig.new Media();
        assertTrue(photo.attached());
        music.call("onPause");
        music.call("onStop");
        backOn(photo);
        assertTrue(rig.silenced);
        assertLeftForGood("photo over the music", photo, music);
    }

    /** The screen kept between two videos, over the music of their sender and alone. */
    @Test public void backOnTheKeptScreenEndsTheSessionAndHomeKeepsIt() throws Exception {
        for (boolean overMusic : new boolean[] {false, true}) {
            for (boolean home : new boolean[] {false, true}) {
                newRig();
                String which = "kept, over music " + overMusic;
                SessionScreensRig.Music music = null;
                SessionScreensRig.Media kept;
                if (overMusic) {
                    music = rig.musicPlays("Phone");
                    kept = rig.clipOver(music);
                } else {
                    rig.sessionOpens("Phone");
                    kept = rig.video(false);
                    rig.media.hudGone();
                }
                rig.media.takenBack();
                assertTrue(which, rig.media.presenter.keepsScreen());
                if (home) {
                    rig.happened.clear();
                    kept.home();
                    assertFalse(which, rig.media.presenter.keepsScreen());
                    assertTrue(which, kept.finishing());
                    assertTrue(which, rig.desk.inSession());
                    assertEquals(which, 0, rig.count(ENDS));
                    assertEquals(which, overMusic ? 1 : 0, rig.count("bubble"));
                } else {
                    backOn(kept);
                    if (overMusic) assertLeftForGood(which, kept, music);
                    else assertLeftForGood(which, kept);
                }
            }
        }
    }

    /** The failure kept for a screen that closes is not said over what was in front before. */
    @Test public void backOnTheScreenKeptAfterAFailureSaysNoFailure() throws Exception {
        rig.sessionOpens("Phone");
        SessionScreensRig.Media kept = rig.video(false);
        rig.media.takenBack();
        rig.media.play(false);
        rig.media.fail();
        assertTrue(rig.media.presenter.keepsScreen());
        backOn(kept);
        assertLeftForGood("kept after a failure", kept);
    }

    @Test public void backOnTheMirroredScreenEndsItsSessionAtOnce() throws Exception {
        SessionScreensRig.Mirror mirror = mirrored();
        backOn(mirror);
        assertTrue("cut before Android stops the screen", rig.silenced);
        assertLeftForGood("mirror", mirror);

        // Home ends it too, as its screen stops; the home screen of the app is left alone.
        newRig();
        mirror = mirrored();
        rig.homeOpen = true;
        rig.happened.clear();
        mirror.stopped();
        assertEquals(List.of("core closes the session"), rig.happened);
        assertTrue(rig.homeOpen);
    }

    private SessionScreensRig.Mirror mirrored() throws Exception {
        rig.sessionOpens("Phone");
        rig.desk.onSoundOpened();
        rig.desk.onPictureSize(1920, 1080);
        rig.media.pass(0);
        SessionScreensRig.Mirror mirror = rig.new Mirror();
        assertTrue(mirror.attached());
        return mirror;
    }

    /** A video over the mirrored screen of its sender: the mirror ends under it. */
    @Test public void backOnAVideoOverTheMirroredScreenEndsBoth() throws Exception {
        SessionScreensRig.Mirror mirror = mirrored();
        rig.desk.onSessionCovered(true, 1);
        rig.media.pass(0);
        SessionScreensRig.Media video = rig.video(false);
        mirror.call("onStop");
        assertTrue("it waits under", mirror.attached());
        rig.media.hudGone();
        backOn(video);
        assertLeftForGood("video over the mirror", video, mirror);
    }

    /** Back as the screen opens, pressed before the service was bound: it leaves once it is. */
    @Test public void backBeforeTheScreenIsBoundLeavesOnceItIs() throws Exception {
        for (String which : List.of("music", "clip", "video", "photo", "mirror")) {
            for (int presses = 1; presses <= 2; presses++) {
                newRig();
                SessionScreensRig.Shown screen = unbound(which);
                rig.homeOpen = true;
                rig.happened.clear();
                for (int press = 0; press < presses; press++) screen.back();
                assertEquals(which, List.of(), rig.happened);

                screen.connect();

                assertLeftForGood(which + ", " + presses, screen);
            }
        }
    }

    /** What the screen was asked for is over before it is bound: it closes, and ends nothing. */
    @Test public void backBeforeTheScreenIsBoundEndsNothingOnceItsMusicIsOver()
            throws Exception {
        SessionScreensRig.Shown screen = unbound("music");
        screen.back();
        rig.coreEnds();
        rig.sessionOpens("Next");
        rig.happened.clear();
        screen.connect();
        screen.stopped();
        assertTrue(screen.finishing());
        assertEquals(List.of(), rig.happened);
        assertTrue(rig.desk.inSession());
    }

    /** The device gave its screen back with the paused video, and the service is bound anew. */
    @Test public void backAsTheScreenIsBoundAgainAfterASleepLeavesToo() throws Exception {
        rig.sessionOpens("Phone");
        SessionScreensRig.Media video = rig.video(false);
        rig.media.presenter.onRate(0);
        rig.media.hudGone();
        video.stopped();
        assertFalse("it waits for its return", video.finishing());
        // What onStart does, the window in front again.
        field(video.activity, "visible", true);
        field(video.activity, "takenByDevice", false);
        video.bind();
        backOn(video);
        assertFalse("not closed under a video that stays", video.finishing());
        video.connect();
        assertTrue(rig.media.released());
        assertLeftForGood("video", video);
    }

    /** A screen of {@code which}, asked for and open, its service not bound yet. */
    private SessionScreensRig.Shown unbound(String which) throws Exception {
        rig.sessionOpens("Phone");
        if (which.equals("music")) {
            rig.desk.onSoundOpened();
            rig.media.pass(NowPlaying.OPEN_DELAY_MS);
            return rig.new Music(false);
        }
        if (which.equals("mirror")) {
            rig.desk.onPictureSize(1920, 1080);
            rig.media.pass(0);
            return rig.new Mirror(false);
        }
        if (which.equals("photo")) rig.media.photo();
        else rig.media.play(which.equals("clip"));
        return rig.new Media(false);
    }

    /** A second Back, on the screen that closes, ends neither again nor the session come since. */
    @Test public void backTwiceEndsOnce() throws Exception {
        for (String which : List.of("music", "video", "kept", "mirror")) {
            newRig();
            SessionScreensRig.Shown screen;
            if (which.equals("music")) {
                screen = rig.musicPlays("Phone");
            } else if (which.equals("mirror")) {
                screen = mirrored();
            } else {
                rig.sessionOpens("Phone");
                screen = rig.video(false);
                rig.media.hudGone();
                if (which.equals("kept")) rig.media.takenBack();
            }
            backOn(screen);
            screen.back();
            assertEquals(which, 1, rig.count(ENDS));
            rig.coreEnds();
            rig.sessionOpens("Next");
            screen.back();
            screen.stopped();
            assertEquals(which, 1, rig.count(ENDS));
            assertEquals(which, 0, rig.count("core ends Next"));
            assertTrue(which, rig.desk.inSession());
        }
    }

    /** The sender that comes back has its music, its screen and its clip again. */
    @Test public void theSenderThatComesBackIsServedAgain() throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        SessionScreensRig.Media clip = rig.clipOver(music);
        backOn(clip);
        assertLeftForGood("clip over its music", clip, music);
        rig.happened.clear();

        SessionScreensRig.Music again = rig.musicPlays("Phone");

        assertEquals(List.of("music asked"), rig.happened);
        assertFalse("heard again", rig.silenced);
        assertEquals(1, rig.focusHeld);
        rig.clipOver(again);
        assertTrue(rig.media.playing());
        assertEquals(List.of("music asked"), rig.happened);

        // A failure of a video asked for since is said as any other.
        rig.media.fail();
        rig.media.pass(NowPlaying.CLOSE_DELAY_MS);
        assertEquals(1, rig.count("failure"));
    }
}
