package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.SessionMediaBridge;
import tv.mooncast.receiver.music.NowPlaying;

/**
 * The music whose viewer had left its screen for the bubble, after a video or a photo of its
 * sender: an app that plays an advert before the song asked for. Seen on its screen and not
 * left, it brings the app in front, and the music comes on its screen; anything else leaves
 * the music in its bubble.
 */
public class MusicAfterAVideoTest {
    private static final String APP = "com.spotify.client";
    private static final String OWN = SessionMediaBridge.DEVICE;
    private static final String OTHER = SessionMediaBridge.OTHER_DEVICE;
    private static final List<String> ON_ITS_SCREEN = List.of("music asked");

    private SessionScreensRig rig;
    private int cover;

    @Before public void newRig() { rig = new SessionScreensRig(); }

    @Test public void homeWhileAnAddressLoadsReturnsTheMusicBubbleWhenTheSoundStops()
            throws Exception {
        SessionScreensRig.Music music = rig.musicPlays("Sender");
        music.call("onPause");
        music.stopped();
        asked();
        SessionScreensRig.Media loading = rig.new Media();
        assertTrue(loading.attached());
        loading.home();
        rig.media.pass(0);
        assertTrue("Home leaves the music in its bubble while the address loads",
                rig.musicBubble != null && rig.musicBubble.shown);

        rig.media.loadedSound();
        assertTrue("the URL sound takes over the visible bubble",
                rig.soundBubble != null && rig.soundBubble.shown);
        assertFalse(rig.musicBubble.shown);

        rig.media.presenter.onStop();
        rig.media.pass(0);
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(0);
        assertFalse(rig.soundBubble.shown);
        assertTrue("the original music bubble returns after the URL sound stops",
                rig.musicBubble.shown);
        assertEquals("both card owners released their original windows", 2,
                rig.count("bubble gone"));
    }

    /** Music left with Home, in its bubble over the launcher: playing, or in a held pause. */
    private void inItsBubble(boolean paused) throws Exception {
        newRig();
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        if (paused) {
            rig.desk.onTrackPlaybackState(TrackPlaybackState.STOPPED);
            rig.desk.onSoundClosed();
            rig.media.pass(5_000);
            assertTrue(rig.desk.music().knownPaused());
        }
        music.home();
        assertTrue("the bubble", rig.happened.contains("bubble"));
        rig.happened.clear();
    }

    private void soundCloses() {
        rig.desk.onSoundClosed();
        rig.media.pass(0);
    }

    private void asked() {
        rig.desk.onSessionCovered(true, ++cover);
        rig.media.play(APP, OWN);
    }

    /** The advert of the sender, its screen up and its first picture drawn. */
    private SessionScreensRig.Media advert() throws Exception {
        asked();
        SessionScreensRig.Media screen = rig.new Media();
        assertTrue(screen.attached());
        rig.media.drawn();
        return screen;
    }

    private void takenBack() {
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(0);
        rig.happened.clear();
    }

    private void song() {
        rig.desk.onSoundOpened();
        rig.media.pass(0);
        rig.media.pass(2 * NowPlaying.OPEN_DELAY_MS);
    }

    private void assertInItsBubble(String which) {
        assertEquals(which + ": " + rig.happened, 0, rig.count("music asked"));
        assertTrue(which + ": " + rig.happened, rig.happened.lastIndexOf("bubble")
                > rig.happened.lastIndexOf("bubble gone"));
    }

    @Test public void theSongAfterAnAdvertComesOnItsScreenThoughTheBubbleWasUpBefore()
            throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            // The kept screen is still up 0.1 s after the advert, and gone 5 s after.
            for (int later : new int[] {100, 5_000}) {
                String which = "paused " + paused + ", " + later + " ms";
                inItsBubble(paused);
                SessionScreensRig.Media advert = advert();
                if (!paused) soundCloses();
                takenBack();
                rig.media.pass(later);
                song();
                assertEquals(which, ON_ITS_SCREEN, rig.happened);
                assertTrue(which, advert.finishing());
                SessionScreensRig.Music music = rig.new Music();
                assertTrue(which, music.attached());
                advert.stopped();
                rig.media.pass(60_000);
                assertEquals(which, ON_ITS_SCREEN, rig.happened);

                // Home lays the bubble as ever.
                music.home();
                assertEquals(which, List.of("music asked", "bubble"), rig.happened);
            }
        }
    }

    /** The advert that ends by itself, the sound of the session open all along. */
    @Test public void theSoundThatPlaysOnComesOnItsScreenAfterTheAdvert() throws Exception {
        inItsBubble(false);
        advert();
        rig.media.ended();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(60_000);
        assertEquals(1, rig.count("music asked"));
        assertEquals(0, rig.count("bubble"));
    }

    /** A song that never comes: nothing is laid over where the advert left its viewer. */
    @Test public void nothingComesAfterAnAdvertThatNothingFollows() throws Exception {
        inItsBubble(true);
        advert();
        takenBack();
        rig.media.pass(60_000);
        assertEquals(List.of(), rig.happened);
    }

    /**
     * Brought back for what follows, not for the rest of the session: a song that comes long
     * after the advert, over whatever the viewer went to meanwhile, is in its bubble again.
     */
    @Test public void aSongLongAfterTheAdvertIsInItsBubbleAgain() throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            // The kept screen's wait belongs to the ten seconds after the video.
            for (long later : new long[] {10_000, 20 * 60_000}) {
                String which = "paused " + paused + ", " + later + " ms";
                inItsBubble(paused);
                advert();
                if (!paused) soundCloses();
                takenBack();
                rig.media.pass(later);
                song();
                assertInItsBubble(which);
            }
        }
    }

    /**
     * The device asleep after the advert, before anything followed it: no screen is asked for,
     * which would turn the display on. Asleep on the screen kept after the advert, the session
     * ends; asleep once that screen is gone, the song of the session is in its bubble.
     */
    @Test public void noSongTurnsOnTheDeviceAsleepAfterTheAdvert() throws Exception {
        for (String when : List.of("kept, told first", "kept, told last", "after", "song")) {
            inItsBubble(true);
            SessionScreensRig.Media advert = advert();
            takenBack();
            if (when.startsWith("kept")) {
                rig.media.pass(100);
                if (when.endsWith("first")) rig.desk.music().onDeviceAsleep();
                advert.stopped();
                if (when.endsWith("last")) rig.desk.music().onDeviceAsleep();
            } else {
                rig.media.pass(2_000);
                if (when.equals("song")) rig.desk.onSoundOpened();
                rig.desk.music().onDeviceAsleep();
            }
            song();
            rig.media.pass(60_000);
            for (String never : List.of("music asked", "media asked")) {
                assertFalse(when + ": " + rig.happened, rig.happened.contains(never));
            }
            if (when.startsWith("kept")) {
                assertTrue(when, rig.happened.contains("core closes the session"));
            } else {
                assertInItsBubble(when);
            }
        }
    }

    @Test public void aSecondAdvertAfterTheFirstChangesNothing() throws Exception {
        // It follows on the kept screen, or opens its own once that screen is gone.
        for (int later : new int[] {300, 5_000}) {
            inItsBubble(true);
            advert();
            rig.media.takenBack();
            rig.desk.onSessionUncovered(cover);
            rig.media.pass(later);
            asked();
            if (later > 1_500) assertTrue(rig.new Media().attached());
            rig.media.drawn();
            takenBack();
            song();
            assertEquals(ON_ITS_SCREEN, rig.happened);
        }
    }

    /**
     * A second advert or a photo of the sender, its screen opened once the kept one was gone
     * and over within the time the first brought the music back for: it brings the music back
     * for what follows it, and that lapses as after one. A song long after, or after the sleep
     * of the device, is in its bubble again: no screen is asked for over another app, nor one
     * that would turn the display on.
     */
    @Test public void whatIsSeenAgainWithinThatTimeLapsesAsAfterOne() throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            for (String second : List.of("advert", "photo")) {
                for (String then : List.of("20 minutes later", "asleep")) {
                    String which = "paused " + paused + ", " + second + ", " + then;
                    inItsBubble(paused);
                    advert();
                    if (!paused) soundCloses();
                    takenBack();
                    rig.media.pass(3_000);
                    if (second.equals("advert")) {
                        advert();
                        takenBack();
                    } else {
                        rig.media.photo(OWN);
                        assertTrue(which, rig.new Media().attached());
                        rig.media.presenter.onPhotoCleared();
                        rig.media.pass(0);
                        rig.happened.clear();
                    }
                    // The screen kept after it is gone; the 10 s of the first are not.
                    rig.media.pass(2_000);
                    if (then.equals("asleep")) rig.desk.music().onDeviceAsleep();
                    else rig.media.pass(20 * 60_000);
                    song();
                    rig.media.pass(60_000);
                    assertFalse(which + ": " + rig.happened, rig.happened.contains("media asked"));
                    assertInItsBubble(which);
                }
            }
        }
    }

    /** A screen brought back temporarily does not become a fresh opening of the app. */
    @Test public void aReturnedScreenThatClosesItselfLeavesLaterSongsInTheBubble()
            throws Exception {
        for (String closes : List.of("sound", "detach", "second advert")) {
            for (String then : List.of("11 seconds", "20 minutes", "asleep")) {
                String which = closes + ", " + then;
                inItsBubble(false);
                SessionScreensRig.Media advert = advert();
                soundCloses();
                takenBack();
                song();
                assertEquals(which, ON_ITS_SCREEN, rig.happened);
                SessionScreensRig.Music music = rig.new Music();
                assertTrue(which, music.attached());
                advert.stopped();
                rig.media.pass(15_000);
                assertFalse(which, music.finishing());
                if (closes.equals("detach")) {
                    rig.desk.music().detach((NowPlaying.Screen) music.activity, false);
                    soundCloses();
                } else if (closes.equals("sound")) {
                    rig.desk.onTrackInfo(new TrackInfo("", "", ""));
                    soundCloses();
                    rig.media.pass(NowPlaying.CLOSE_DELAY_MS);
                    assertTrue(which, music.finishing());
                } else {
                    SessionScreensRig.Media second = advert();
                    music.call("onPause");
                    music.call("onStop");
                    soundCloses();
                    takenBack();
                    rig.media.pass(5_000);
                    second.stopped();
                    assertTrue(which, music.finishing());
                }
                rig.happened.clear();
                if (then.equals("asleep")) rig.desk.music().onDeviceAsleep();
                else rig.media.pass(then.equals("11 seconds") ? 11_000 : 20 * 60_000);
                song();
                assertInItsBubble(which);
                assertFalse(which, rig.happened.contains("media asked"));
            }
        }
    }

    @Test public void anAppOpenedOrNeverLeftStillKeepsItsMusicScreen() throws Exception {
        for (boolean openedAgain : new boolean[] {false, true}) {
            SessionScreensRig.Music music;
            if (openedAgain) {
                inItsBubble(false);
                advert();
                takenBack();
                music = rig.new Music();
            } else {
                newRig();
                music = rig.musicPlays("Phone");
                advert();
                takenBack();
            }
            rig.media.pass(15_000);
            if (openedAgain) rig.desk.music().onAppOpened();
            rig.desk.onTrackInfo(new TrackInfo("", "", ""));
            soundCloses();
            rig.media.pass(NowPlaying.CLOSE_DELAY_MS);
            assertTrue(music.finishing());
            rig.happened.clear();
            rig.media.pass(20 * 60_000);
            song();
            assertEquals(ON_ITS_SCREEN, rig.happened);
        }
    }

    /** One seen is enough: the next, which fails at once, was not what brought the app back. */
    @Test public void anAdvertThatFailsAfterOneSeenChangesNothing() throws Exception {
        inItsBubble(true);
        advert();
        rig.media.takenBack();
        rig.media.pass(300);
        asked();
        rig.media.fail();
        rig.desk.onSessionUncovered(cover);
        rig.happened.clear();
        song();
        assertEquals(1, rig.count("music asked"));
        assertEquals(0, rig.count("bubble"));
    }

    @Test public void homeDuringTheAdvertLeavesTheSongInItsBubble() throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            inItsBubble(paused);
            SessionScreensRig.Media advert = advert();
            if (!paused) soundCloses();
            advert.home();
            assertTrue("heard alone", rig.media.playing());
            rig.media.pass(5_000);
            rig.media.takenBack();
            rig.desk.onSessionUncovered(cover);
            rig.media.pass(100);
            song();
            assertInItsBubble("paused " + paused);
        }
    }

    /** The next one, seen to its end, brings the app back though the first was left. */
    @Test public void anAdvertSeenAfterOneLeftBringsTheAppBack() throws Exception {
        inItsBubble(true);
        advert().home();
        rig.media.pass(1_000);
        advert();
        takenBack();
        song();
        assertEquals(ON_ITS_SCREEN, rig.happened);
    }

    /** Home, then the advert over before Android stopped its screen, 0.5 s after the key. */
    @Test public void homeAsTheAdvertEndsLeavesTheSongInItsBubble() throws Exception {
        for (boolean kept : new boolean[] {false, true}) {
            inItsBubble(true);
            SessionScreensRig.Media advert = advert();
            advert.call("onUserLeaveHint");
            takenBack();
            if (kept) {
                advert.stopped();
                song();
            } else {
                rig.media.pass(100);
                song();
                advert.stopped();
            }
            assertInItsBubble("stopped while kept " + kept);
        }
    }

    /** Home pressed as the screen of the advert opened, before its service was bound. */
    @Test public void homeBeforeTheScreenIsBoundLeavesTheSongInItsBubble() throws Exception {
        for (boolean kept : new boolean[] {false, true}) {
            inItsBubble(true);
            asked();
            SessionScreensRig.Media advert = rig.new Media(false);
            advert.call("onUserLeaveHint");
            advert.connect();
            assertTrue(advert.attached());
            rig.media.drawn();
            takenBack();
            if (kept) {
                advert.stopped();
                song();
            } else {
                rig.media.pass(100);
                song();
                advert.stopped();
            }
            assertInItsBubble("stopped while kept " + kept);
        }
    }

    /** The same for one its sender stops outright, whose screen closes at once. */
    @Test public void anAdvertStoppedOutrightIsJudgedTheSame() throws Exception {
        for (boolean home : new boolean[] {false, true}) {
            inItsBubble(true);
            SessionScreensRig.Media advert = advert();
            if (home) advert.call("onUserLeaveHint");
            rig.media.presenter.onStop();
            rig.media.pass(0);
            rig.desk.onSessionUncovered(cover);
            rig.media.pass(0);
            assertTrue(advert.finishing());
            song();
            if (home) assertInItsBubble("home");
            else assertEquals(1, rig.count("music asked"));
        }
    }

    /** Home as a music clip ends leaves it to its bubble, not the advert seen after it. */
    @Test public void theAdvertSeenAfterAClipLeftAsItEndedBringsTheAppBack() throws Exception {
        newRig();
        SessionScreensRig.Media clip = rig.clipOver(rig.musicPlays("Phone"));
        cover = 1;
        clip.call("onUserLeaveHint");
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(0);
        clip.stopped();
        assertTrue("its bubble waits for the next", rig.happened.contains("bubble"));
        advert();
        takenBack();
        song();
        assertEquals(ON_ITS_SCREEN, rig.happened);
    }

    /** Home while it loads: a picture that still comes then is on no screen. */
    @Test public void theAdvertLeftBeforeItsFirstPictureIsNotSeen() throws Exception {
        inItsBubble(true);
        asked();
        SessionScreensRig.Media advert = rig.new Media();
        rig.media.loaded();
        rig.media.pass(0);
        advert.home();
        rig.media.pictureDrawn();
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(100);
        song();
        assertInItsBubble("left while it loaded");
    }

    /** A panel of the device laid over the advert and gone again is not a departure. */
    @Test public void whatIsLaidOverTheAdvertAndGoesLeavesNothing() throws Exception {
        inItsBubble(true);
        SessionScreensRig.Media advert = advert();
        advert.call("onUserLeaveHint");
        rig.media.pass(1_000);
        advert.call("onResume");
        takenBack();
        song();
        assertEquals(ON_ITS_SCREEN, rig.happened);
    }

    @Test public void homeOnTheScreenKeptAfterTheAdvertLeavesTheSongInItsBubble()
            throws Exception {
        inItsBubble(true);
        SessionScreensRig.Media advert = advert();
        takenBack();
        assertTrue(rig.media.presenter.keepsScreen());
        advert.home();
        song();
        assertInItsBubble("kept");
    }

    @Test public void backDuringTheAdvertEndsAll() throws Exception {
        inItsBubble(false);
        SessionScreensRig.Media advert = advert();
        rig.media.hudGone();
        rig.happened.clear();
        advert.back();
        advert.stopped();
        rig.media.pass(60_000);
        assertEquals(List.of("no home screen", "core ends Phone"), rig.happened);
        assertTrue(rig.media.released());
        rig.coreEnds();
        rig.media.pass(60_000);
        assertEquals(List.of("no home screen", "core ends Phone"), rig.happened);
    }

    /** Asleep under the advert that plays, the session ends with it, and nothing wakes. */
    @Test public void theSleepDuringTheAdvertEndsTheSession() throws Exception {
        inItsBubble(false);
        SessionScreensRig.Media advert = advert();
        rig.happened.clear();
        advert.stopped();
        assertTrue(rig.happened.contains("core closes the session"));
        rig.desk.onSoundClosed();
        rig.desk.onSoundOpened();
        rig.media.pass(60_000);
        rig.coreEnds();
        rig.media.pass(60_000);
        for (String never : List.of("music asked", "media asked")) {
            assertFalse(never + ": " + rig.happened, rig.happened.contains(never));
        }
    }

    /** Paused, it waits for the device to wake, and is seen again before the song. */
    @Test public void theSleepDuringThePausedAdvertWaitsAndItIsSeenAgain() throws Exception {
        for (boolean wakes : new boolean[] {false, true}) {
            inItsBubble(false);
            SessionScreensRig.Media advert = advert();
            soundCloses();
            rig.media.presenter.onRate(0);
            rig.media.pass(0);
            rig.happened.clear();
            advert.stopped();
            assertFalse("it waits", advert.finishing());
            rig.media.pass(60_000);
            if (wakes) assertTrue(rig.new Media().attached());
            rig.media.pass(1_000);
            takenBackOf(wakes);
            rig.media.pass(100);
            song();
            assertEquals(wakes ? ON_ITS_SCREEN : List.of("core closes the session"),
                    rig.happened);
        }
    }

    private void takenBackOf(boolean awake) {
        if (awake) {
            takenBack();
            return;
        }
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(0);
    }

    @Test public void theVideoOfAnotherDeviceChangesNothing() throws Exception {
        inItsBubble(true);
        rig.media.play(APP, OTHER);
        assertTrue(rig.new Media().attached());
        rig.media.drawn();
        rig.media.takenBack();
        rig.media.pass(5_000);
        song();
        assertEquals(List.of("bubble gone", "media asked", "bubble"), rig.happened);
    }

    @Test public void theAdvertThatFailsBeforeItsFirstPictureChangesNothing() throws Exception {
        inItsBubble(true);
        asked();
        assertTrue(rig.new Media().attached());
        rig.media.fail();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(5_000);
        assertEquals(1, rig.count("failure"));
        rig.happened.clear();
        song();
        assertEquals(List.of("bubble"), rig.happened);
    }

    /** Its screen never came: refused, it was asked for and drew nothing. */
    @Test public void theAdvertTakenBackBeforeItsFirstPictureChangesNothing() throws Exception {
        inItsBubble(true);
        asked();
        takenBack();
        song();
        assertEquals(List.of("bubble"), rig.happened);
    }

    /** Over the music screen left with Home before the screen of its clip came. */
    @Test public void aClipHeardAloneAndNeverShownChangesNothing() throws Exception {
        newRig();
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        rig.desk.onSessionCovered(true, ++cover);
        rig.media.play(true);
        music.home();
        soundCloses();
        rig.media.loaded();
        rig.media.pass(0);
        assertTrue("heard alone", rig.media.playing());
        rig.media.pass(5_000);
        // The next one follows in the bubble.
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(300);
        rig.desk.onSessionCovered(true, ++cover);
        rig.media.play(true);
        rig.media.loaded();
        rig.media.pass(5_000);
        rig.media.takenBack();
        rig.desk.onSessionUncovered(cover);
        rig.media.pass(100);
        rig.happened.clear();
        song();
        assertEquals(0, rig.count("music asked"));
        assertEquals("the bubble stays up", 0, rig.count("bubble gone"));
    }

    /** A photo leaves the sound alone, and covers no session that only plays sound. */
    @Test public void theMusicComesOnItsScreenAfterThePhotoOfItsSender() throws Exception {
        inItsBubble(false);
        rig.media.photo(OWN);
        assertTrue(rig.new Media().attached());
        // The next photo takes the same screen.
        rig.media.photo(OWN);
        rig.media.pass(5_000);
        assertEquals(List.of("bubble gone", "media asked"), rig.happened);
        rig.happened.clear();
        rig.media.presenter.onPhotoCleared();
        rig.media.pass(0);
        assertEquals(ON_ITS_SCREEN, rig.happened);
        assertTrue(rig.new Music().attached());
        rig.media.pass(60_000);
        assertEquals(ON_ITS_SCREEN, rig.happened);
    }

    /** What another device shows after the photo of the sender is what the viewer last saw. */
    @Test public void whatAnotherDeviceShowsAfterThePhotoOfTheSenderChangesNothing()
            throws Exception {
        for (String then : List.of("photo", "video")) {
            inItsBubble(false);
            rig.media.photo(OWN);
            assertTrue(rig.new Media().attached());
            if (then.equals("photo")) {
                rig.media.photo(OTHER);
                rig.media.presenter.onPhotoCleared();
            } else {
                rig.media.play(APP, OTHER);
                rig.media.drawn();
                rig.media.takenBack();
            }
            rig.media.pass(5_000);
            song();
            assertInItsBubble(then);
        }
    }

    @Test public void thePhotoLeftOrTakenOrOfAnotherLeavesTheMusicInItsBubble()
            throws Exception {
        for (String how : List.of("home", "sleep", "other", "unseen")) {
            inItsBubble(false);
            rig.media.photo(how.equals("other") ? OTHER : OWN);
            SessionScreensRig.Media photo = how.equals("unseen") ? null : rig.new Media();
            if (how.equals("home")) photo.home();
            else if (how.equals("sleep")) photo.stopped();
            rig.media.presenter.onPhotoCleared();
            rig.media.pass(5_000);
            assertInItsBubble(how);
        }
    }

    /** The music screen was in front: it comes back once, as it did. */
    @Test public void theAdvertOverTheMusicScreenChangesNothing() throws Exception {
        newRig();
        SessionScreensRig.Music music = rig.musicPlays("Phone");
        rig.happened.clear();
        SessionScreensRig.Media advert = advert();
        music.call("onPause");
        music.call("onStop");
        soundCloses();
        takenBack();
        rig.media.pass(100);
        song();
        assertEquals(ON_ITS_SCREEN, rig.happened);
        assertTrue(music.attached());
        assertTrue(advert.finishing());
        assertFalse(music.finishing());
    }
}
