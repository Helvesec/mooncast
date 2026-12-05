package tv.mooncast.receiver;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import tv.mooncast.receiver.airplay.TrackInfo;
import tv.mooncast.receiver.airplay.TrackPlaybackState;
import tv.mooncast.receiver.media.SessionMediaBridge;

/** A seen music advert hands the screen straight to the song, within a bounded wait. */
public class PostAdvertScreenTest {
    private SessionScreensRig rig;
    private SessionScreensRig.Media video;
    private SessionScreensRig.Music previous;

    private void ended(String app, boolean home, boolean paused) throws Exception {
        rig = new SessionScreensRig();
        SessionScreensRig.Music music = previous = rig.musicPlays("Sender");
        if (home) music.home();
        rig.desk.onSessionCovered(true, 1);
        rig.media.play(app, SessionMediaBridge.DEVICE);
        video = rig.new Media();
        assertTrue(video.attached());
        rig.media.drawn();
        if (!home) { music.call("onPause"); music.call("onStop"); }
        if (paused) rig.desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
        rig.desk.onSoundClosed();
        rig.media.pass(0);
        rig.media.ended();
        rig.desk.onSessionUncovered(1);
        rig.media.pass(0);
        rig.happened.clear();
    }

    @Test public void musicAppsReturnTheirScreenBeforeTheSongWithoutExtendingTheBlackWait()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            for (boolean home : new boolean[] {false, true}) {
                for (boolean paused : new boolean[] {false, true}) {
                    ended(app, home, paused);
                    rig.media.pass(1_499);
                    assertFalse(video.finishing());
                    assertEquals(0, rig.count("music asked"));
                    rig.media.pass(1);
                    assertEquals(app, List.of("music asked"), rig.happened);
                    assertTrue(video.finishing());
                    SessionScreensRig.Music song = home ? rig.new Music() : previous;
                    assertTrue(app + ": home=" + home + ", paused=" + paused, song.attached());
                    video.stopped();
                    // The run's song opened 2.3 s after the natural end.
                    rig.media.pass(800);
                    rig.desk.onSoundOpened();
                    rig.media.pass(20_000);
                    assertFalse(song.finishing());
                    assertEquals(List.of("music asked"), rig.happened);
                }
            }
        }
    }

    @Test public void aMissingUnpausedSongClosesAfterThreeSecondsEvenWithoutAttachment()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            for (boolean home : new boolean[] {false, true}) {
                for (boolean attach : new boolean[] {false, true}) {
                    ended(app, home, false);
                    rig.media.pass(1_500);
                    assertEquals(1, rig.count("music asked"));
                    SessionScreensRig.Music song = !home ? previous
                            : attach ? rig.new Music() : null;
                    rig.media.pass(2_999);
                    if (song != null) assertFalse(song.finishing());
                    rig.media.pass(1);
                    if (song != null) assertTrue(song.finishing());
                    assertFalse(rig.new Music().attached());
                    assertFalse(rig.desk.music().knownPaused());

                    // Closing a missing song does not spend its separate return window.
                    rig.happened.clear();
                    rig.desk.onSoundOpened();
                    rig.media.pass(2_000);
                    assertEquals(List.of("music asked"), rig.happened);
                }
            }
        }
    }

    @Test public void theFirstSongCanCloseIntoItsOrdinaryHeldPause() throws Exception {
        ended("com.spotify.client", true, false);
        rig.media.pass(1_500);
        SessionScreensRig.Music song = rig.new Music();
        assertTrue(song.attached());
        video.stopped();

        rig.media.pass(800);
        rig.desk.onSoundOpened();
        rig.media.pass(100);
        rig.desk.onSoundClosed();
        rig.media.pass(2_999);
        assertFalse(rig.desk.music().knownPaused());
        assertFalse(song.finishing());

        rig.media.pass(1);
        assertTrue(rig.desk.music().knownPaused());
        assertFalse(song.finishing());
        rig.media.pass(60_000);
        assertFalse(song.finishing());
        assertEquals(1, rig.count("music asked"));
    }

    @Test public void aKnownPauseOutlivesTheMissingSongAndReturnWindows()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            for (boolean home : new boolean[] {false, true}) {
                for (boolean attach : new boolean[] {false, true}) {
                    ended(app, home, true);
                    rig.media.pass(1_500);
                    SessionScreensRig.Music song = !home ? previous
                            : attach ? rig.new Music() : null;
                    rig.media.pass(3_000);
                    if (song != null) assertFalse(song.finishing());
                    rig.media.pass(7_001);
                    if (song == null) song = rig.new Music();
                    assertTrue(song.attached());
                    assertFalse(song.finishing());
                    assertTrue(rig.desk.music().knownPaused());
                    assertFalse(rig.desk.music().soundOpen());
                    assertEquals(List.of("music asked"), rig.happened);
                }
            }
        }
    }

    @Test public void anotherVideoAppDoesNotKeepAnInactiveMusicScreen() throws Exception {
        for (String app : List.of("com.google.ios.youtube", "com.apple.WebKit.GPU")) {
            ended(app, true, true);
            rig.media.pass(1_500);
            assertTrue(video.finishing());
            assertEquals(0, rig.count("music asked"));
            rig.media.pass(10_000);
            assertEquals(0, rig.count("music asked"));
        }
    }

    @Test public void aLongKnownPauseKeepsItsAttachedScreenThroughSleep() throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            ended(app, false, true);
            rig.media.pass(1_500);
            video.stopped();
            previous.call("onStart");
            previous.call("onResume");
            rig.media.pass(60_000);
            rig.happened.clear();

            rig.desk.music().onDeviceAsleep();
            previous.call("onPause");
            previous.stopped();
            assertTrue(previous.attached());
            assertFalse(previous.finishing());
            assertTrue(rig.desk.music().knownPaused());

            rig.media.pass(1_000);
            previous.call("onStart");
            previous.call("onResume");
            rig.desk.onSoundOpened();
            rig.media.pass(2_000);
            assertTrue(previous.attached());
            assertFalse(previous.finishing());
            assertEquals(0, rig.count("music asked"));
            assertEquals(0, rig.count("bubble"));
        }
    }

    @Test public void playingAfterTheKnownPauseWaitsForItsStreamInsteadOfClosing()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            ended(app, false, true);
            rig.media.pass(1_500);
            video.stopped();
            rig.media.pass(60_000);

            rig.desk.onTrackPlaybackState(TrackPlaybackState.PLAYING);
            rig.media.pass(2_999);
            assertFalse(rig.desk.music().knownPaused());
            assertFalse(previous.finishing());
            rig.media.pass(1);
            assertTrue(rig.desk.music().knownPaused());
            assertFalse(previous.finishing());
        }
    }

    @Test public void homeAndSleepCancelTheWaitingScreenWithoutReopeningIt() throws Exception {
        for (boolean home : new boolean[] {false, true}) {
            ended("com.spotify.client", true, false);
            rig.media.pass(1_500);
            SessionScreensRig.Music song = rig.new Music();
            assertTrue(song.attached());
            video.stopped();
            if (home) song.home(); else rig.desk.music().onDeviceAsleep();
            assertTrue(song.finishing());
            assertEquals(1, rig.count("music asked"));
            rig.desk.onSoundOpened();
            rig.media.pass(20_000);
            assertEquals(1, rig.count("music asked"));
            assertEquals(1, rig.count("bubble"));
        }
    }

    @Test public void homeKeepsItsBubblePastBothDeadlinesWithoutANewSound()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            for (boolean home : new boolean[] {false, true}) {
                for (boolean attach : new boolean[] {false, true}) {
                    ended(app, home, false);
                    rig.media.pass(1_500);
                    SessionScreensRig.Music song = !home ? previous
                            : attach ? rig.new Music() : null;
                    video.stopped();
                    if (song != null) {
                        song.home();
                        assertTrue(song.finishing());
                    } else {
                        SessionScreensRig.Music pending = rig.new Music(false);
                        pending.home();
                        assertFalse("Home still needs its connection", pending.finishing());
                        pending.connect();
                        assertTrue(pending.finishing());
                        pending.destroyIfFinishing();
                        assertFalse(pending.attached());
                    }
                    assertEquals(1, rig.count("bubble"));
                    for (long delay : new long[] {3_000, 7_001}) {
                        rig.media.pass(delay);
                        assertEquals(1, rig.count("bubble"));
                        assertEquals(0, rig.count("bubble gone"));
                        assertEquals(1, rig.count("music asked"));
                        assertFalse(rig.desk.music().soundOpen());
                        assertTrue(rig.desk.music().knownPaused());
                        assertTrue(rig.desk.inSession());
                    }
                }
            }
        }
    }

    @Test public void homeBeforeTheServiceConnectsRevokesTheLateSongsScreen() throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            for (long arrival : new long[] {4_000, 9_900}) {
                ended("com.spotify.client", true, paused);
                rig.media.pass(1_500);
                video.stopped();
                SessionScreensRig.Music pending = rig.new Music(false);
                pending.home();
                assertFalse("Home still needs its connection", pending.finishing());
                rig.media.pass(100);
                pending.connect();
                assertTrue(pending.finishing());
                pending.destroyIfFinishing();
                assertFalse(pending.attached());
                assertEquals(1, rig.count("bubble"));

                rig.media.pass(arrival - 100);
                rig.desk.onSoundOpened();
                rig.media.pass(2_000);
                assertEquals(1, rig.count("music asked"));
                assertEquals(1, rig.count("bubble"));
                assertEquals(0, rig.count("bubble gone"));
                assertTrue(rig.desk.inSession());
                assertFalse(rig.new Music().attached());
            }
        }
    }

    @Test public void openingTheAppAgainRestoresTheOrdinaryClosedStreamRules() throws Exception {
        for (boolean paused : new boolean[] {false, true}) {
            ended("com.spotify.client", true, paused);
            rig.media.pass(1_500);
            SessionScreensRig.Music song = rig.new Music();
            assertTrue(song.attached());
            video.stopped();
            rig.media.pass(1_000);
            rig.desk.music().onAppOpened();
            rig.media.pass(2_000);
            assertFalse("the original deadline no longer closes the screen", song.finishing());
            rig.media.pass(999);
            assertFalse(song.finishing());
            rig.media.pass(1);
            assertEquals(!paused, song.finishing());
            rig.media.pass(20_000);
            assertEquals(!paused, song.finishing());
        }
    }

    @Test public void songChangesDoNotPostponeTheOriginalThreeSecondDeadline() throws Exception {
        ended("com.spotify.client", true, true);
        rig.media.pass(1_500);
        SessionScreensRig.Music song = rig.new Music();
        video.stopped();
        rig.media.pass(1_000);
        rig.desk.onTrackInfo(new TrackInfo("", "", ""));
        rig.desk.onTrackPlaybackState(TrackPlaybackState.PLAYING);
        rig.desk.onSoundClosed();
        rig.media.pass(1_999);
        assertFalse(song.finishing());
        assertFalse(rig.desk.music().knownPaused());
        rig.media.pass(1);
        assertTrue(song.finishing());
        assertFalse(rig.desk.music().knownPaused());
    }

    @Test public void losingThePausedIdentityAfterItsDeadlineClosesThreeSecondsLater()
            throws Exception {
        ended("com.spotify.client", true, true);
        rig.media.pass(1_500);
        SessionScreensRig.Music song = rig.new Music();
        video.stopped();
        rig.media.pass(3_000);
        assertFalse(song.finishing());
        assertTrue(rig.desk.music().knownPaused());

        rig.desk.onTrackInfo(new TrackInfo("", "", ""));
        rig.media.pass(2_999);
        assertFalse(song.finishing());
        assertFalse(rig.desk.music().knownPaused());
        rig.media.pass(1);
        assertTrue(song.finishing());
    }

    @Test public void aPauseFirstSaidDuringTheWaitStillClosesAfterItsIdentityIsLost()
            throws Exception {
        for (String app : List.of("com.spotify.client", "com.google.ios.youtubemusic")) {
            ended(app, true, false);
            rig.media.pass(1_500);
            SessionScreensRig.Music song = rig.new Music();
            assertTrue(song.attached());
            video.stopped();
            assertFalse(rig.desk.music().knownPaused());

            rig.media.pass(1_000);
            rig.desk.onTrackPlaybackState(TrackPlaybackState.PAUSED);
            rig.media.pass(2_000);
            assertTrue(rig.desk.music().knownPaused());
            assertFalse(song.finishing());

            rig.desk.onTrackInfo(new TrackInfo("", "", ""));
            rig.media.pass(2_999);
            assertFalse(rig.desk.music().knownPaused());
            assertFalse(song.finishing());
            rig.media.pass(1);
            assertTrue(song.finishing());
        }
    }

    @Test public void aSecondAdvertReplacesTheFirstSongsDeadline() throws Exception {
        ended("com.spotify.client", true, false);
        rig.media.pass(1_500);
        SessionScreensRig.Music song = rig.new Music();
        video.stopped();
        rig.media.pass(500);
        rig.desk.onSessionCovered(true, 2);
        rig.media.play("com.spotify.client", SessionMediaBridge.DEVICE);
        SessionScreensRig.Media second = rig.new Media();
        rig.media.drawn();
        song.call("onPause");
        song.call("onStop");
        rig.media.ended();
        rig.desk.onSessionUncovered(2);
        rig.media.pass(1_500);
        assertTrue(second.finishing());
        // The first wait's deadline passes during the new wait; its callback must be stale.
        rig.media.pass(1_500);
        rig.desk.onSoundClosed();
        rig.media.pass(1_499);
        assertFalse(song.finishing());
        rig.media.pass(1);
        assertTrue(song.finishing());
    }

    @Test public void sleepingWhileTheOriginalScreenWaitsCannotWakeItForTheSong()
            throws Exception {
        ended("com.google.ios.youtubemusic", false, false);
        rig.media.pass(1_500);
        rig.desk.music().onDeviceAsleep();
        assertTrue(previous.finishing());
        rig.happened.clear();
        rig.desk.onSoundOpened();
        rig.media.pass(20_000);
        assertEquals(List.of("bubble"), rig.happened);
    }

    @Test public void sleepingBeforeAttachmentCancelsTheRequestedScreen() throws Exception {
        ended("com.spotify.client", true, false);
        rig.media.pass(1_500);
        rig.desk.music().onDeviceAsleep();
        assertFalse(rig.new Music().attached());
        rig.happened.clear();
        rig.desk.onSoundOpened();
        rig.media.pass(20_000);
        assertEquals(List.of("bubble"), rig.happened);
    }

    @Test public void aPlayingStateWhileWaitingDoesNotInventAClosedStreamPause()
            throws Exception {
        ended("com.spotify.client", true, true);
        rig.media.pass(1_500);
        SessionScreensRig.Music song = rig.new Music();
        video.stopped();

        rig.media.pass(1_000);
        rig.desk.onTrackPlaybackState(TrackPlaybackState.PLAYING);
        rig.media.pass(0);
        assertFalse(rig.desk.music().knownPaused());

        rig.media.pass(1_999);
        assertFalse(rig.desk.music().knownPaused());
        assertFalse(song.finishing());

        rig.media.pass(1);
        assertFalse(rig.desk.music().knownPaused());
        assertTrue(song.finishing());
    }
}
