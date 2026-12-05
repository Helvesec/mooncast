package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.SurfaceHolder;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.Before;
import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackRequest;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * A device that sleeps, or shows its screen saver, under a video played from its
 * address: the code of the app from the screen that is taken to the player and to what
 * the sender is told and reads, run on a thread the test drives.
 *
 * <p>Seen on the bench before this was written: a video left paused, its screen
 * keeping the device awake no longer, was ended the moment the screen saver started.
 * Its sender read "stopped", the home screen was up at the next key, and the key to
 * play found nothing to go on with.
 */
public class ScreenTakenTest {
    private final HandRunThread thread = new HandRunThread();
    private final List<NotingPlayer> players = new ArrayList<>();
    private final List<PlaybackStatus> told = new ArrayList<>();
    private int screensAsked;
    private final List<Boolean> videoStarts = new ArrayList<>();
    private int viewerLeft;
    /** What becomes of the session under the screen and of what it showed, in order. */
    private final List<String> happened = new ArrayList<>();
    /** Whether the session under the video stays, the video playing on for its music. */
    private boolean musicGoesOn;
    private final BooleanSupplier leaveTheSessionUnder = () -> {
        happened.add(musicGoesOn ? "session stays" : "session left");
        return musicGoesOn;
    };
    /** What the host was told of a video heard alone, in order. */
    private final List<String> heardAlone = new ArrayList<>();
    /** What the host was told of the screen the device took, in order. */
    private final List<Boolean> deviceHas = new ArrayList<>();
    /** The lines of the journal, in order. */
    private final List<String> journal = new ArrayList<>();
    /** Android says the device is not awake: its display went off. */
    private boolean displayOff;
    private final MediaPresenter presenter = new MediaPresenter(thread, reports -> {
        NotingPlayer made = new NotingPlayer(reports);
        players.add(made);
        return made;
    }, new MediaPresenter.Host() {
        @Override public void openMediaScreen() { screensAsked++; }
        @Override public void onVideoStarted(boolean follows) { videoStarts.add(follows); }

        @Override public void onViewerLeft() {
            viewerLeft++;
            happened.add("video ends");
        }

        @Override public void onScreenTakenByDevice(boolean taken) { deviceHas.add(taken); }

        @Override public void sayFailure(FailureCause cause) { failure = cause; }

        @Override public void onClipUnseen(boolean unseen) {
            heardAlone.add(unseen ? "unseen" : "seen");
        }

        @Override public void onUnseenProgress(long positionMs, long durationMs) {
            heardAlone.add(positionMs + " of " + durationMs);
        }

        @Override public void onClipEndedAsleep() { happened.add("session ended"); }

        @Override public boolean deviceAwake() { return !displayOff; }
    }, new ReceiverLog() {
        @Override public void info(String message) { journal.add(message); }

        @Override public void warn(String message, Throwable cause) { journal.add(message); }
    }, 1920, 1080);
    /** Why the card was told the video failed; null when it was not. */
    private FailureCause failure;
    private final SurfaceHolder surface = (SurfaceHolder) Proxy.newProxyInstance(
            SurfaceHolder.class.getClassLoader(), new Class<?>[] {SurfaceHolder.class},
            (proxy, method, arguments) -> null);

    private static final class NotingScreen implements MediaPresenter.Screen {
        int videos;
        Overlay overlay;
        boolean ended;

        @Override public void onVideo() { videos++; }

        @Override public void onVideoSize(int width, int height) {}

        @Override public void onSoundOnly(boolean sound) {}

        @Override public void onOverlay(Overlay shown) { overlay = shown; }

        @Override public void onPhoto(Bitmap photo) {}

        @Override public void onMediaEnded() { ended = true; }
    }

    private final NotingScreen screen = new NotingScreen();

    @Before public void holdNoVideo() {
        presenter.trial().holdStarts(0);
    }

    /** A video of 45 s that plays on its screen, 20 s in. */
    private NotingPlayer playing() {
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer player = players.get(players.size() - 1);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        player.reports.onLoaded(45_000, 1280, 720);
        assertTrue(player.running);
        player.positionMs = 20_000;
        thread.pass(20_000);
        screensAsked = 0;
        return player;
    }

    @Test public void keptScreenSuccessorIsIdentifiedBeforeItsFirstPlayerReport() {
        NotingPlayer first = playing();
        assertEquals(List.of(false), videoStarts);
        first.reports.onEnd();
        thread.pass(200);
        presenter.onPlay(new PlaybackRequest("https://example.test/next.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        assertEquals(List.of(false, true), videoStarts);
        assertFalse("the successor has not been prepared", players.get(1).running);
        presenter.shutdown();
    }

    /** The same, paused by its sender. */
    private NotingPlayer paused() {
        NotingPlayer player = playing();
        presenter.onRate(0);
        thread.pass(0);
        assertFalse(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.LOADING, PlaybackStatus.PLAYING,
                PlaybackStatus.PAUSED), told);
        told.clear();
        return player;
    }

    /** What Android does to the screen of a device that sleeps or starts its saver. */
    private boolean deviceTakesTheScreen() {
        presenter.clearDisplay(surface);
        return presenter.onScreenTaken(screen);
    }

    /** The device is awake again: Android starts the screen it had stopped. */
    private void deviceGivesTheScreenBack() {
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
    }

    private void readsPaused(double atSeconds) {
        PlaybackState read = presenter.playbackState();
        assertTrue(read.readyToPlay);
        assertFalse("not loading: paused", read.bufferEmpty);
        assertEquals(0, read.rate, 0);
        assertEquals(atSeconds, read.positionSeconds, 0.001);
        assertEquals(45, read.durationSeconds, 0.001);
    }

    /**
     * What the media screen asks before the device takes it, to know whether the session
     * under it is left too: only a paused video stays.
     */
    @Test public void itIsKnownBeforehandWhetherWhatIsShownStays() {
        assertFalse("nothing shown", presenter.staysWhenTaken());
        NotingPlayer player = playing();
        assertFalse("a video that plays ends", presenter.staysWhenTaken());
        presenter.onRate(0);
        thread.pass(0);
        assertFalse(player.running);
        assertTrue("a paused video stays", presenter.staysWhenTaken());
        assertEquals(presenter.staysWhenTaken(), deviceTakesTheScreen());
    }

    @Test public void aPausedVideoStaysWhenTheDeviceTakesItsScreen() {
        NotingPlayer player = paused();
        assertTrue("the screen must not close", deviceTakesTheScreen());
        assertTrue("a paused screen kept by the device is still a video", player.picturesNeeded);
        assertFalse(player.released);
        assertFalse(screen.ended);
        assertEquals("the core is not asked to end it", 0, viewerLeft);
        assertTrue(presenter.showing());
        readsPaused(20);

        // A night of it: its sender reads a paused video every second, and is told nothing.
        thread.pass(8 * 3_600_000L);
        assertFalse(player.released);
        readsPaused(20);
        assertEquals(Collections.emptyList(), told);
        assertEquals("no screen is asked for while it is paused", 0, screensAsked);

        // The viewer wakes the device: the video is on its screen, paused where it was.
        deviceGivesTheScreenBack();
        assertEquals(2, screen.videos);
        assertTrue(screen.overlay.paused);
        assertTrue(player.onScreen);
        assertFalse(player.running);
        // And the key to play has it go on.
        presenter.onViewer(ViewerCommand.PLAY);
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PLAYING), told);
        assertEquals(1, presenter.playbackState().rate, 0);
    }

    /**
     * The host knows while the device has the screen of a paused video, which the
     * session under it waits for (ScreenLoan); and nothing for a video that ends.
     */
    @Test public void theHostIsToldWhileTheDeviceHasTheScreen() {
        paused();
        assertTrue(deviceTakesTheScreen());
        assertEquals(Arrays.asList(true), deviceHas);
        deviceGivesTheScreenBack();
        assertEquals(Arrays.asList(true, false), deviceHas);
        presenter.onViewer(ViewerCommand.PLAY);
        assertFalse(deviceTakesTheScreen());
        assertEquals(Arrays.asList(true, false), deviceHas);
    }

    /** Android stops a screen and takes its surface in an order it does not promise. */
    @Test public void itStaysWhicheverOfTheScreenAndItsSurfaceGoesFirst() {
        NotingPlayer player = paused();
        assertTrue(presenter.onScreenTaken(screen));
        presenter.clearDisplay(surface);
        thread.pass(60_000);
        assertFalse(player.released);
        readsPaused(20);
        assertEquals(Collections.emptyList(), told);
        assertEquals(0, viewerLeft);
    }

    /**
     * The surface went a moment before the screen was stopped, and a video without a
     * screen read as one that loads: the screen was told to keep the device awake again
     * as the device went to sleep, and the five minutes of the pause began anew.
     */
    @Test public void aPauseGoesOnBeingCountedWhileTheDeviceHasTheScreen() {
        paused();
        thread.pass(Wakefulness.PAUSED_MS);
        assertFalse("left paused: the device may sleep", screen.overlay.awake);
        presenter.clearDisplay(surface);
        thread.pass(250);
        assertFalse("the surface that goes wakes nothing", screen.overlay.awake);
        assertTrue(presenter.onScreenTaken(screen));
        thread.pass(3_600_000);
        deviceGivesTheScreenBack();
        assertTrue(screen.overlay.paused);
        assertFalse("still left paused", screen.overlay.awake);
        presenter.onViewer(ViewerCommand.PLAY);
        assertTrue(screen.overlay.awake);
    }

    @Test public void aVideoToldToGoOnWhileTheDeviceHasItsScreenAsksForOne() {
        NotingPlayer player = paused();
        assertTrue(deviceTakesTheScreen());
        presenter.onRate(1);
        thread.pass(0);
        assertEquals("its screen is in front when the device is awake", 1, screensAsked);
        assertFalse("never played unseen", player.running);
        PlaybackState read = presenter.playbackState();
        assertTrue("it loads until it is seen", read.bufferEmpty);
        assertEquals(0, read.rate, 0);
        // Its sender reads it every second meanwhile: the screen is asked for once.
        thread.pass(10_000);
        assertEquals(1, screensAsked);
        assertFalse(player.running);
        assertEquals(Collections.emptyList(), told);

        deviceGivesTheScreenBack();
        assertTrue(player.running);
        assertEquals(Arrays.asList(PlaybackStatus.PLAYING), told);
        assertFalse(screen.ended);
    }

    @Test public void aVideoStoppedWhileTheDeviceHasItsScreenClosesThatScreen() {
        NotingPlayer player = paused();
        assertTrue(deviceTakesTheScreen());
        presenter.onStop();
        thread.pass(0);
        assertTrue(player.released);
        assertTrue("it would come back to nothing", screen.ended);
        assertFalse(presenter.showing());
        assertFalse(presenter.attach(screen));
    }

    @Test public void theNextVideoAsksForAScreenWhileTheDeviceHasTheOneBefore() {
        NotingPlayer first = paused();
        assertTrue(deviceTakesTheScreen());
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        assertTrue(first.released);
        assertEquals(1, screensAsked);
        assertFalse("the screen the device took is the one that comes back", screen.ended);
        deviceGivesTheScreenBack();
        NotingPlayer next = players.get(players.size() - 1);
        next.reports.onLoaded(30_000, 1280, 720);
        assertTrue(next.running);
    }

    /** As before: a video must not play on under a device that sleeps. */
    @Test public void aVideoThatPlaysEndsWhenTheDeviceTakesItsScreen() {
        NotingPlayer player = playing();
        assertFalse("the screen closes", deviceTakesTheScreen());
        assertTrue(player.released);
        assertEquals(1, viewerLeft);
        assertFalse(presenter.showing());
    }

    @Test public void aVideoThatWaitsForItsNetworkEndsWhenTheDeviceTakesItsScreen() {
        NotingPlayer player = playing();
        player.reports.onError(FailureCause.UNREACHABLE, "connection lost");
        assertFalse(deviceTakesTheScreen());
        assertTrue(player.released);
        assertEquals(1, viewerLeft);
    }

    /**
     * A failure closes its screen at once and is said on a card of its own: a device that
     * takes the screen as it closes ends nothing more, and tells no sender a viewer left.
     */
    @Test public void aFailureLeavesTheDeviceNoScreenToTake() {
        NotingPlayer player = playing();
        player.reports.onError(FailureCause.REFUSED, "its link has expired");
        assertEquals(FailureCause.REFUSED, failure);
        assertTrue(screen.ended);
        assertFalse(deviceTakesTheScreen());
        assertEquals(0, viewerLeft);
        assertFalse(presenter.showing());
    }

    /** A viewer who leaves ends a video, paused or not. */
    @Test public void aViewerWhoLeavesAPausedVideoStillEndsIt() {
        NotingPlayer player = paused();
        presenter.clearDisplay(surface);
        presenter.detach(screen, true);
        assertTrue(player.released);
        assertEquals(1, viewerLeft);
        assertFalse(presenter.showing());
    }

    // ---- What the media screen does when it is stopped, the session under it first ----

    /** Home: the session under the video is left, before the video ends. */
    @Test public void homeLeavesTheSessionUnderBeforeTheVideoEnds() {
        NotingPlayer player = playing();
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));
        assertEquals(Arrays.asList("session left", "video ends"), happened);
        assertTrue(player.released);
    }

    /** A screen that closes returns to the session: only the video ends. */
    @Test public void aScreenThatClosesEndsTheVideoAndKeepsTheSessionUnder() {
        NotingPlayer player = paused();
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, true,
                leaveTheSessionUnder));
        assertEquals(Arrays.asList("video ends"), happened);
        assertTrue(player.released);
    }

    /** What was shown is over: the session has the screen back, and nothing is ended. */
    @Test public void theEndOfTheVideoKeepsTheSessionUnder() {
        playing();
        presenter.onStop();
        thread.pass(0);
        assertTrue(screen.ended);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.MEDIA_OVER, true,
                leaveTheSessionUnder));
        assertEquals(Collections.emptyList(), happened);
    }

    /** The journal says how the screen went: closing, Home and the device are told apart. */
    @Test public void theJournalSaysHowTheScreenWasLeft() {
        playing();
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, true, leaveTheSessionUnder);
        playing();
        presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false, leaveTheSessionUnder);
        playing();
        presenter.clearDisplay(surface);
        presenter.onScreenStopped(screen, ScreenStop.DEVICE_TOOK_IT, false, leaveTheSessionUnder);

        List<String> said = new ArrayList<>();
        for (String line : journal) if (line.startsWith("The media screen was")) said.add(line);
        assertEquals(Arrays.asList(
                "The media screen was closed: the video ends",
                "The media screen was left with Home, or for another screen: the video ends",
                "The media screen was taken by the device: the video ends"), said);
    }

    // ---- The clip of a track over the music of its sender, left for elsewhere ----

    /** Home over a video over the music of its sender: the session stays, and so does the video. */
    private NotingPlayer leftForElsewhereOverMusic() {
        NotingPlayer player = playing();
        musicGoesOn = true;
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));
        return player;
    }

    /** Seen on 18 November 2026: Home during the clip of a track stopped the music. */
    @Test public void leftForElsewhereOverMusicTheVideoPlaysOnWithoutItsScreen() {
        NotingPlayer player = leftForElsewhereOverMusic();

        assertEquals(Arrays.asList("session stays"), happened);
        assertFalse(player.released);
        assertTrue("it plays on", player.running);
        assertTrue("its screen goes", screen.ended);
        assertEquals(0, viewerLeft);
        assertTrue("it is still played", presenter.showing());
        assertTrue(presenter.unseenUnpaused());
        assertEquals("where it is, before the card", Arrays.asList("20000 of 45000", "unseen"),
                heardAlone);
        assertTrue(journal.contains("The media screen was left with Home, or for another"
                + " screen: the video plays on for its sound, without its screen"));
        thread.pass(5_000);
        assertTrue(player.running);
        assertFalse(presenter.attach(new NotingScreen()));
        assertEquals("its sender reads it playing", 1, presenter.playbackState().rate, 0);
    }

    /** The clip of a track handed over while the screen of the music is in front, and held. */
    private NotingPlayer clipHeldOverTheMusic() {
        presenter.onMusicScreenInFront(true);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        assertEquals("held for its pictures", 0, screensAsked);
        return players.get(players.size() - 1);
    }

    /**
     * The viewer leaves the screen of the music, with Home, while the clip of its
     * track waits for its pictures: the clip plays on for its sound, as when its viewer leaves
     * its screen, and asks for no screen from behind. It opened over where the viewer went
     * 1.5 s later; without the permission to display over other apps it waited 15 s for a
     * screen unheard, and its sender was told of a failure. The app brought in front asks for its screen once.
     */
    @Test public void theMusicLeftWhileItsClipIsHeldTheClipPlaysOnForItsSound() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicScreenInFront(false);

        presenter.onMusicLeftOverItsClip();
        clip.reports.onLoaded(45_000, 1280, 720);

        assertEquals("no screen from behind", 0, screensAsked);
        assertTrue("it plays", clip.running);
        assertTrue(heardAlone.contains("unseen"));
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
        assertFalse(clip.released);
        assertTrue(clip.running);
        assertEquals(0, viewerLeft);
        assertFalse(told.contains(PlaybackStatus.FAILED));
        assertEquals("its sender reads it playing", 1, presenter.playbackState().rate, 0);
        assertEquals(0, screensAsked);

        presenter.onAppHome(true, false);

        assertEquals(1, screensAsked);
        assertEquals("seen", heardAlone.get(heardAlone.size() - 1));
    }

    /**
     * The clip held over the screen of the music, its pictures come and its screen asked for,
     * which does not come within the limit: it is given up as any video, and is not left to
     * its sound under the screen of the music still in front. No test held that half of the
     * end of the wait.
     */
    @Test public void theClipAskedForOverTheMusicWithoutAScreenWithinTheLimitIsGivenUp() {
        NotingPlayer clip = clipHeldOverTheMusic();
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals("its screen asked for", 1, screensAsked);

        thread.pass(MediaPresenter.SCREEN_LIMIT_MS);

        assertTrue(clip.released);
        assertFalse("not heard alone", heardAlone.contains("unseen"));
    }

    /**
     * A clip whose screen came, nobody leaving, is left on it: the screen of the music it
     * covers stops behind it, and a departure said after that changes nothing.
     */
    @Test public void theScreenOfTheClipThatCameWithoutADepartureIsLeftAsItIs() {
        NotingPlayer clip = clipHeldOverTheMusic();
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, screensAsked);
        assertTrue(presenter.attach(screen));
        presenter.onMusicScreenInFront(false);

        presenter.onMusicLeftOverItsClip();

        assertTrue(heardAlone.isEmpty());
        assertFalse(screen.ended);
        assertEquals(1, screensAsked);
        assertFalse(clip.released);
    }

    /** What a clip left to its sound is, whatever the departure: as when its screen is left. */
    private void heardAloneAndUntold(NotingPlayer clip, int screens) {
        assertEquals("the host heard it once", Arrays.asList("unseen"), unseenOrSeen());
        assertTrue("it plays", clip.running);
        assertTrue(presenter.unseenUnpaused());
        assertFalse("no screen comes for it", presenter.attach(new NotingScreen()));
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
        assertFalse(clip.released);
        assertTrue(clip.running);
        assertEquals(0, viewerLeft);
        assertFalse(told.contains(PlaybackStatus.FAILED));
        assertEquals("its sender reads it playing", 1, presenter.playbackState().rate, 0);
        assertEquals(screens, screensAsked);
    }

    /**
     * The screen of the clip asked for, its pictures found, and the viewer gone from the
     * screen of the music before it came: the clip plays on for its sound, as when the screen
     * was still held. The screen asked for no longer comes: it is one rule with the clip seen again
     * whose scene went before its screen came.
     */
    @Test public void theMusicLeftBeforeTheScreenAskedForItsClipCameLeavesItToItsSound() {
        NotingPlayer clip = clipHeldOverTheMusic();
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, screensAsked);

        presenter.onMusicLeftOverItsClip();
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();

        heardAloneAndUntold(clip, 1);
    }

    /**
     * Home on the screen of the music as the pictures of its clip come: Android says the
     * viewer is leaving at once, and stops that screen 0.45 to 0.5 s later. The screen of
     * the clip stays held in between, and is never asked for: it opened over where the
     * viewer went, or without the permission to display over other apps the clip waited 15 s
     * unheard and failed.
     */
    @Test public void theMusicBeingLeftAsItsClipFindsItsPicturesAsksForNoScreen() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);

        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals("held while the viewer leaves", 0, screensAsked);
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);

        heardAloneAndUntold(clip, 0);
        presenter.onAppHome(true, false);
        assertEquals(1, screensAsked);
    }

    /**
     * The display goes off while the clip held over the screen of the music loads, the viewer
     * said to be leaving that screen: the clip, heard alone only once it knows what it shows,
     * ends then with the session under it, as the display that goes off ends it. It played on
     * a device asleep, its session open. Android
     * stopped the screen of the music before it said the display off on the bench, six times
     * out of six; nothing of Android promises that order.
     */
    @Test public void theClipHeardAloneOnceTheDisplayIsOffEndsWithItsSession() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        displayOff = true;
        presenter.onDeviceAsleep();

        clip.reports.onLoaded(45_000, 1280, 720);
        assertFalse("its player serves on to the end of its report", clip.released);
        assertTrue(happened.isEmpty());
        thread.pass(0);
        assertTrue("a turn of the main thread later", clip.released);
        thread.pass(2_000);

        assertTrue(clip.released);
        assertEquals(1, viewerLeft);
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);
        thread.pass(20_000);
        assertEquals("once", Arrays.asList("video ends", "session ended"), happened);
    }

    /** The same when the screen of the music stops after the display went off, the clip loading. */
    @Test public void theClipLeftToItsSoundAfterTheDisplayWentOffEndsWithItsSession() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        displayOff = true;
        presenter.onDeviceAsleep();
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);

        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(20_000);

        assertTrue(clip.released);
        assertEquals(1, viewerLeft);
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
    }

    /**
     * The screen of a clip over the music of its sender left on a device that is no longer
     * awake: the clip plays on for its sound, and ends with its session a turn of the main
     * thread later, once the screen is done with its player and the journal said so. Ended
     * at once, it would end in the middle of the stop of its screen, the journal saying after
     * that it plays on.
     */
    @Test public void theScreenOfAClipLeftOnADeviceAsleepEndsItATurnLater() {
        NotingPlayer player = playing();
        musicGoesOn = true;
        displayOff = true;
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));

        assertFalse("not in the middle of the stop of its screen", player.released);
        assertEquals(Arrays.asList("session stays"), happened);
        String playsOn = "The media screen was left with Home, or for another screen: the video"
                + " plays on for its sound, without its screen";
        assertTrue(journal.contains(playsOn));
        int saidPlaysOn = journal.indexOf(playsOn);
        thread.pass(0);

        assertTrue(player.released);
        assertEquals(Arrays.asList("session stays", "video ends", "session ended"), happened);
        assertTrue("the end is said after", journal.indexOf(
                "Player: the device goes to sleep under the video heard alone: it ends")
                > saidPlaysOn);
    }

    /** The device awake, the same clip plays for its sound, and nothing ends. */
    @Test public void theClipHeardAloneOnAnAwakeDeviceEndsNothing() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(2_000);
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);
        thread.pass(20_000);

        assertTrue(clip.running);
        assertFalse(clip.released);
        assertEquals(0, viewerLeft);
        assertTrue(happened.isEmpty());
    }

    /**
     * Android said the viewer was leaving, and the screen of the music is in front again
     * without having stopped, as under a panel of the television that went: the screen of
     * the clip, whose pictures came meanwhile, is asked for then, once.
     */
    @Test public void theMusicInFrontAgainAfterAHintAsksForTheScreenOfItsClip() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals(0, screensAsked);

        presenter.onMusicLeaving(false);

        assertEquals(1, screensAsked);
        assertTrue(presenter.attach(screen));
        assertTrue(heardAlone.isEmpty());
        presenter.onMusicScreenInFront(false);
        assertTrue("its screen stays", heardAlone.isEmpty());
        assertFalse(screen.ended);
    }

    /** Still held as it ends being left, a clip without its pictures yet asks for nothing. */
    @Test public void theMusicInFrontAgainBeforeThePicturesOfItsClipKeepsItHeld() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        presenter.onMusicLeaving(false);
        assertEquals(0, screensAsked);

        clip.reports.onLoaded(45_000, 1280, 720);

        assertEquals("asked once its pictures come", 1, screensAsked);
    }

    /**
     * Android said the viewer is leaving the screen of the music, and neither stops it nor
     * brings it in front again for a while, as under the panel of the settings of the
     * television: the clip of its track, which knows what it shows, plays for its sound
     * meanwhile, its sender reading it playing, no screen asked for, no card laid. It stayed
     * on "loading", silent, as long as the panel was open: 12 to 30 s on the bench. The
     * screen of the music in front again asks for the screen of the clip, once, which finds it
     * where it is, playing. The same for a sound without pictures.
     */
    @Test public void theClipOfTheMusicBeingLeftPlaysForItsSoundUntilTheMusicIsBack() {
        for (boolean pictures : new boolean[] {true, false}) {
            ScreenTakenTest one = new ScreenTakenTest();
            one.holdNoVideo();
            String which = pictures ? "pictures" : "a sound alone";
            NotingPlayer clip = one.clipHeldOverTheMusic();
            one.presenter.onMusicLeaving(true);

            clip.reports.onLoaded(45_000, pictures ? 1280 : 0, pictures ? 720 : 0);
            for (int i = 0; i < 8; i++) {
                one.thread.pass(250);
                assertTrue(which + ": it plays for its sound", clip.running);
            }

            assertEquals(which, PlaybackStatus.PLAYING, one.told.get(one.told.size() - 1));
            assertEquals(which, 1, one.presenter.playbackState().rate, 0);
            assertEquals(which + ": no screen asked for", 0, one.screensAsked);
            assertTrue(which + ": not heard alone, no card", one.heardAlone.isEmpty());
            assertFalse(which, clip.onScreen);

            clip.positionMs = 2_000;
            one.presenter.onMusicLeaving(false);

            assertEquals(which, 1, one.screensAsked);
            assertTrue(which, clip.running);
            assertTrue(which, one.presenter.attach(one.screen));
            one.presenter.setDisplay(one.surface);
            assertTrue(which, clip.onScreen);
            assertTrue(which, clip.running);
            assertEquals(which, 2, one.presenter.playbackState().positionSeconds, 0.001);
            assertTrue(which, one.heardAlone.isEmpty());
            assertFalse(which, one.told.contains(PlaybackStatus.PAUSED));
        }
    }

    /**
     * A panel covers the music after its clip has already requested a screen, before that
     * screen arrived. Preparation still lets the clip be heard, even if Android does not
     * stop the music for longer than the screen arrival limit. Returning asks for a screen
     * again; a screen that arrives first needs no further request. Neither order leaves
     * the clip marked as heard without its screen once that screen shows it.
     */
    @Test public void aPanelBeforeTheRequestedScreenArrivesLetsTheClipBeHeardUntilItComes() {
        for (boolean pictures : new boolean[] {true, false}) {
            for (boolean returnsFirst : new boolean[] {true, false}) {
                for (boolean loadedFirst : new boolean[] {true, false}) {
                    if (!loadedFirst && !returnsFirst) continue;
                    ScreenTakenTest one = new ScreenTakenTest();
                    one.holdNoVideo();
                    String which = (pictures ? "pictures" : "a sound alone")
                            + (returnsFirst ? ", return before screen" : ", screen before return")
                            + (loadedFirst ? ", loaded before departure" : ", loaded after departure");
                    NotingPlayer clip = one.clipHeldOverTheMusic();
                    if (loadedFirst) {
                        clip.reports.onLoaded(45_000, pictures ? 1280 : 0, pictures ? 720 : 0);
                    }
                    one.presenter.onMusicLeaving(true);

                    if (!loadedFirst) {
                        clip.reports.onLoaded(45_000, pictures ? 1280 : 0, pictures ? 720 : 0);
                    }
                    one.thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);

                    assertTrue(which + ": heard under the panel", clip.running);
                    assertFalse(which, clip.released);
                    assertFalse(which, clip.onScreen);
                    assertEquals(which, PlaybackStatus.PLAYING,
                            one.told.get(one.told.size() - 1));
                    assertEquals(which, loadedFirst ? 1 : 0, one.screensAsked);
                    assertTrue(which + ": no departure or card yet", one.heardAlone.isEmpty());
                    assertEquals(which, 0, one.viewerLeft);
                    assertNull(which, one.failure);

                    if (returnsFirst) {
                        one.presenter.onMusicLeaving(false);
                        assertEquals(which + ": the screen is requested on return", loadedFirst ? 2 : 1,
                                one.screensAsked);
                    }
                    assertTrue(which, one.presenter.attach(one.screen));
                    one.presenter.setDisplay(one.surface);
                    assertTrue(which, clip.running);
                    assertTrue(which, clip.onScreen);
                    one.presenter.onMusicScreenInFront(false);
                    one.presenter.onMusicLeftOverItsClip();
                    one.presenter.onMusicLeaving(false);
                    one.presenter.onSessionEnded();

                    assertTrue(which + ": now left to its screen", clip.running);
                    assertFalse(which, clip.released);
                    assertFalse(which, one.screen.ended);
                    assertTrue(which, one.heardAlone.isEmpty());
                    assertEquals(which, (loadedFirst ? 1 : 0) + (returnsFirst ? 1 : 0),
                            one.screensAsked);
                    assertFalse(which, one.told.contains(PlaybackStatus.FAILED));
                }
            }
        }
    }

    @Test public void aReplacementDuringDepartureRetriesTheWindowOfThePreviousClip() {
        for (boolean returnsBeforeLoading : new boolean[] {false, true}) {
            ScreenTakenTest one = new ScreenTakenTest();
            one.holdNoVideo();
            one.presenter.onMusicScreenInFront(true);
            one.presenter.onPlay(new PlaybackRequest("http://192.0.2.1/first.mp4", 0, 0, 1,
                    Collections.emptyMap()), one.told::add);
            one.thread.pass(0);
            NotingPlayer first = one.players.get(0);
            first.reports.onLoaded(45_000, 1280, 720);
            assertEquals(1, one.screensAsked);
            // The service can announce departure only after a clip covers the session.
            one.presenter.onMusicLeaving(true);
            one.presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0, 1,
                    Collections.emptyMap()), one.told::add);
            one.thread.pass(0);
            NotingPlayer next = one.players.get(1);
            assertTrue(first.released);
            if (returnsBeforeLoading) one.presenter.onMusicLeaving(false);
            next.reports.onLoaded(45_000, 1280, 720);
            if (!returnsBeforeLoading) one.presenter.onMusicLeaving(false);
            assertEquals("the replacement retries the interrupted request", 2, one.screensAsked);
            assertTrue(one.presenter.attach(one.screen));
            one.presenter.setDisplay(one.surface);
            one.thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
            assertTrue(next.running);
            assertFalse(next.released);
            assertFalse(one.told.contains(PlaybackStatus.FAILED));
            one.presenter.shutdown();
        }
    }

    /**
     * The same departure, and the next clip of the music handed over before the screen of the
     * music stopped or came in front again, as under the panel of the settings: the next clip
     * plays for its sound as well, its sender reading it playing, no screen asked for, nothing
     * told the host; the screen of the music in front again asks for its screen, once. The
     * mark of the clip that played meanwhile goes with it: kept, it left the next clip silent
     * on "loading", and every test stayed green.
     */
    @Test public void theNextClipWhileTheMusicIsStillBeingLeftPlaysForItsSoundAsWell() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(2_000);
        assertTrue(clip.running);

        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer next = players.get(players.size() - 1);
        assertTrue(clip.released);
        next.reports.onLoaded(45_000, 1280, 720);
        for (int i = 0; i < 4; i++) {
            thread.pass(250);
            assertTrue("the next clip plays for its sound", next.running);
        }

        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertEquals(1, presenter.playbackState().rate, 0);
        assertEquals("no screen asked for", 0, screensAsked);
        assertTrue("not heard alone, no card", heardAlone.isEmpty());
        presenter.onMusicLeaving(false);
        assertEquals(1, screensAsked);
        assertTrue(next.running);
    }

    /**
     * The same, then the screen of the music stopped, its viewer gone: the clip that played
     * for its sound meanwhile is the clip heard alone, told once, its card laid, and nothing is
     * told its sender: no failure for a screen it no longer waits for (scene
     * echelle10-tard-accueil: Android stopped that screen 4 s after Home).
     */
    @Test public void theClipOfTheMusicHeardMeanwhileIsHeardAloneOnceTheMusicStops() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(4_000);
        assertTrue(clip.running);
        assertTrue(heardAlone.isEmpty());

        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);

        assertTrue(clip.running);
        heardAloneAndUntold(clip, 0);
    }

    /** The clip held over the music, heard meanwhile: 2 s in, playing; see above. */
    private NotingPlayer heardMeanwhile() {
        holdNoVideo();
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicLeaving(true);
        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(2_000);
        assertTrue(clip.running);
        assertTrue(heardAlone.isEmpty());
        return clip;
    }

    /** The screen of the music stopped, its viewer gone, as MusicActivity.onStop says it. */
    private void musicStops() {
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        presenter.onMusicLeaving(false);
    }

    /**
     * The clip that plays for its sound while the screen of the music is being left is heard
     * without a screen nor a card, as the clip heard alone: the end of its session ends it, and
     * the device that goes to sleep ends it and the session under it, whether its display goes
     * off before Android stops the screen of the music or after, its media session paused or
     * not. Android tells the two on two queues, in no order it promises. The clip played on
     * after its session, and, the display off first, on a device asleep, the session open.
     * The departure said twice is one departure.
     */
    @Test public void theClipHeardMeanwhileEndsWithItsSessionAndAsleepInEitherOrder() {
        String[] ends = {"session ended", "display off, then the music stops",
                "the music stops, then display off", "paused asleep, then the music stops",
                "display off and paused asleep, then the music stops"};
        for (int end = 0; end < ends.length; end++) {
            for (boolean saidTwice : new boolean[] {false, true}) {
                ScreenTakenTest one = new ScreenTakenTest();
                NotingPlayer clip = one.heardMeanwhile();
                if (saidTwice) one.presenter.onMusicLeaving(true);
                one.happened.clear();
                String which = ends[end] + (saidTwice ? ", the departure said twice" : "");

                if (end == 0) {
                    one.presenter.onSessionEnded();
                } else if (end == 2) {
                    one.musicStops();
                    one.presenter.onDeviceAsleep();
                } else {
                    if (end != 3) one.presenter.onDeviceAsleep();
                    if (end != 1) one.presenter.onSessionOrder(ViewerCommand.PAUSE, false);
                    one.musicStops();
                }
                one.thread.pass(20_000);

                assertTrue(which, clip.released);
                assertEquals(which, 1, one.viewerLeft);
                assertEquals(which, end == 0 ? Arrays.asList("video ends")
                        : Arrays.asList("video ends", "session ended"), one.happened);
                assertFalse(which, one.presenter.showing());
                assertFalse(which + ": its screen comes to nothing",
                        one.presenter.attach(new NotingScreen()));
            }
        }
    }

    /**
     * The same clip on its screen at last, the screen of the music in front again or the home
     * screen of the app come in front meanwhile: a video like any other. The end of its session
     * leaves it to its screen; paused there, the device that goes to sleep keeps it.
     */
    @Test public void theClipHeardMeanwhileOnItsScreenAtLastIsAVideoLikeAnyOther() {
        for (boolean appHome : new boolean[] {false, true}) {
            for (boolean asleep : new boolean[] {false, true}) {
                ScreenTakenTest one = new ScreenTakenTest();
                NotingPlayer clip = one.heardMeanwhile();
                String which = (appHome ? "the home screen of the app" : "the music in front")
                        + (asleep ? ", paused, display off" : ", session ended");
                if (appHome) {
                    one.presenter.onAppHome(true, false);
                } else {
                    one.presenter.onMusicLeaving(false);
                }
                assertEquals(which, 1, one.screensAsked);
                assertTrue(which, one.presenter.attach(one.screen));
                one.presenter.setDisplay(one.surface);
                if (asleep) {
                    one.presenter.onRate(0);
                    one.thread.pass(0);
                }
                one.happened.clear();

                if (asleep) {
                    one.presenter.onDeviceAsleep();
                } else {
                    one.presenter.onSessionEnded();
                }

                assertFalse(which, clip.released);
                assertEquals(which, 0, one.viewerLeft);
                assertTrue(which + " " + one.happened, one.happened.isEmpty());
                assertTrue(which, one.presenter.showing());
                assertTrue(which, one.heardAlone.isEmpty());
            }
        }
    }

    @Test public void whatTheHostHearsOfItsProgress() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();

        player.positionMs = 21_000;
        thread.pass(250);

        assertEquals(Arrays.asList("21000 of 45000"), heardAlone);
    }

    @Test public void theSameOnAScreenThatClosesEndsTheVideo() {
        NotingPlayer player = playing();
        musicGoesOn = true;
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, true,
                leaveTheSessionUnder));

        assertEquals("the session under is not asked", Arrays.asList("video ends"), happened);
        assertTrue(player.released);
        assertTrue(heardAlone.isEmpty());
    }

    @Test public void theSameWhenTheDeviceTookTheScreenEndsTheVideo() {
        NotingPlayer player = playing();
        musicGoesOn = true;
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.DEVICE_TOOK_IT, false,
                leaveTheSessionUnder));

        assertTrue(player.released);
        assertEquals(1, viewerLeft);
        assertTrue(heardAlone.isEmpty());
    }

    /** The session under it ends after all: the video ends as before. */
    @Test public void leftForElsewhereOverASessionThatEndsTheVideoEnds() {
        NotingPlayer player = playing();
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));

        assertTrue(player.released);
        assertTrue(heardAlone.isEmpty());
        assertFalse(presenter.unseenUnpaused());
    }

    /** The app opened again: the video is on its screen, where it is, and never stood still. */
    @Test public void theAppBroughtInFrontAsksForTheScreenAgainAndTheVideoNeverStops() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();

        presenter.onAppHome(true, false);

        assertEquals(1, screensAsked);
        assertEquals(Arrays.asList("seen"), heardAlone);
        assertTrue(player.running);
        NotingScreen again = new NotingScreen();
        assertTrue(presenter.attach(again));
        assertTrue(player.running);
        presenter.setDisplay(surface);
        assertTrue(player.running);
        assertTrue(player.onScreen);
        assertFalse(presenter.unseenUnpaused());
        // Seen again, it needs its screen as any video does.
        presenter.clearDisplay(surface);
        assertFalse(player.running);
    }

    /**
     * Seen again, the video waits for its screen as any video does: none within the limit,
     * as when the system drops the request of a screen, and it is given up.
     */
    @Test public void seenAgainWithoutAScreenWithinTheLimitTheVideoIsGivenUp() {
        NotingPlayer player = leftForElsewhereOverMusic();

        presenter.onAppHome(true, false);
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS - 1);
        assertFalse(player.released);
        thread.pass(1);

        assertTrue(player.released);
        assertTrue(journal.toString(), journal.stream().anyMatch(line -> line.contains(
                "no screen opened within " + MediaPresenter.SCREEN_LIMIT_MS / 1000 + " s")));
    }

    /**
     * Home again before the screen asked for it shows the video: it plays on for its sound,
     * and is not given up for the screen it waited for.
     */
    @Test public void homeAgainBeforeItsScreenShowsItTheVideoPlaysOnUnseen() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onAppHome(true, false);
        NotingScreen again = new NotingScreen();
        assertTrue(presenter.attach(again));

        assertFalse(presenter.onScreenStopped(again, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS);

        assertTrue(presenter.unseenUnpaused());
        assertFalse(player.released);
        assertTrue(player.running);
    }

    /**
     * MoonCast opened, then Home before the screen it asked for came, which Android then
     * keeps from coming: the video plays on for its sound, under the card of the music, and
     * is not given up for that screen. It played with neither, and was given up 15 s later.
     */
    @Test public void homeAgainBeforeItsScreenCameTheVideoPlaysOnUnseen() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();
        presenter.onAppHome(true, false);

        presenter.onAppHome(false, false);

        assertEquals(Arrays.asList("seen", "20000 of 45000", "unseen"), heardAlone);
        assertTrue(presenter.unseenUnpaused());
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS);
        assertFalse(player.released);
        assertTrue(player.running);
        assertNull(failure);
        assertFalse("the screen that comes late has nothing to show",
                presenter.attach(new NotingScreen()));
        assertEquals(1, screensAsked);
    }

    /** The same from the screen of the music, left before the screen of the video came. */
    @Test public void theMusicScreenLeftBeforeItsScreenCameTheVideoPlaysOnUnseen() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();
        presenter.onMusicScreenInFront(true);

        presenter.onMusicScreenInFront(false);

        assertEquals(Arrays.asList("seen", "20000 of 45000", "unseen"), heardAlone);
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS);
        assertFalse(player.released);
        assertTrue(presenter.unseenUnpaused());
    }

    /** The screen that came is up before the home screen under it stops: the video stays on it. */
    @Test public void theHomeScreenThatGoesUnderTheScreenThatCameLeavesTheVideoOnIt() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();
        presenter.onAppHome(true, false);
        NotingScreen again = new NotingScreen();
        assertTrue(presenter.attach(again));

        presenter.onAppHome(false, false);

        assertEquals(Arrays.asList("seen"), heardAlone);
        assertFalse(again.ended);
        assertFalse(presenter.unseenUnpaused());
        presenter.setDisplay(surface);
        assertTrue(player.running);
        assertTrue(player.onScreen);
    }

    /**
     * MoonCast opened over a video heard alone: the screen of the video comes in front, and
     * Android closes the home screen under it before that screen attached. The video waits
     * for it, and the screen shows it. On a Philips television the clip was left to
     * its sound 0.26 s later, its card laid again, and its screen came empty.
     */
    @Test public void theHomeClosedForTheScreenOfTheVideoBeforeItAttachedLeavesTheVideoOnIt() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();
        presenter.onAppHome(true, false);

        presenter.onAppHome(false, true);

        assertEquals(Arrays.asList("seen"), heardAlone);
        assertFalse(presenter.unseenUnpaused());
        NotingScreen again = new NotingScreen();
        assertTrue("the screen that came shows it", presenter.attach(again));
        presenter.setDisplay(surface);
        assertTrue(player.running);
        assertTrue(player.onScreen);
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS);
        assertFalse(player.released);
        assertEquals(Arrays.asList("seen"), heardAlone);
        assertEquals(1, screensAsked);
        assertTrue(journal.toString(), journal.stream().noneMatch(line -> line.contains(
                "went before the screen of the video came")));
    }

    /**
     * The same, the screen in front of the home screen not that of the video, which never
     * comes: at the end of its wait the video plays on for its sound, under the card of the
     * music, and is not given up.
     */
    @Test public void theHomeScreenClosedForAnotherScreenLeavesTheVideoToItsSoundAfterTheWait() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();
        presenter.onAppHome(true, false);
        presenter.onAppHome(false, true);

        thread.pass(MediaPresenter.SCREEN_LIMIT_MS - 1);
        assertEquals(Arrays.asList("seen"), heardAlone);
        thread.pass(1);

        assertEquals(Arrays.asList("seen", "unseen"), unseenOrSeen());
        assertTrue(presenter.unseenUnpaused());
        assertFalse(player.released);
        assertTrue(player.running);
        assertNull(failure);
        assertFalse(told.contains(PlaybackStatus.FAILED));
        assertEquals(0, viewerLeft);
        assertFalse("the screen that comes late has nothing to show",
                presenter.attach(new NotingScreen()));
    }

    /**
     * The same, MoonCast opened again while the video waits for its screen: it asks for that
     * screen again, and waits for it from then on. It asked for nothing, and was given up at
     * the end of the first wait, its sender told of a failure.
     */
    @Test public void theAppOpenedAgainWhileTheVideoWaitsForItsScreenAsksForItAgain() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onAppHome(true, false);
        presenter.onAppHome(false, true);
        thread.pass(5_000);

        presenter.onAppHome(true, false);

        assertEquals("asked again", 2, screensAsked);
        thread.pass(MediaPresenter.SCREEN_LIMIT_MS - 1);
        assertFalse("not given up at the end of the first wait", player.released);
        assertFalse(told.contains(PlaybackStatus.FAILED));
        assertTrue("the screen that comes shows it", presenter.attach(new NotingScreen()));
        presenter.setDisplay(surface);
        assertTrue(player.running);
        assertTrue(player.onScreen);
    }

    /** A video handed over while the home screen is in front, which goes before its screen came. */
    @Test public void aVideoAskedForOverTheHomeScreenIsNotHeardAloneWhenItGoes() {
        presenter.onAppHome(true, false);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);

        presenter.onAppHome(false, false);

        assertTrue(heardAlone.isEmpty());
        assertFalse(presenter.unseenUnpaused());
        assertTrue("it waits for its screen", presenter.attach(screen));
    }

    /** Nor is one that replaced the video seen again before its screen came. */
    @Test public void aVideoThatReplacesTheOneSeenAgainIsNotHeardAloneWhenTheHomeScreenGoes() {
        leftForElsewhereOverMusic();
        presenter.onAppHome(true, false);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        heardAlone.clear();

        presenter.onAppHome(false, false);

        assertTrue(heardAlone.isEmpty());
        assertTrue("it waits for its screen", presenter.attach(new NotingScreen()));
    }

    @Test public void aVideoThatReplacesItTellsTheHostItIsSeenAgain() {
        leftForElsewhereOverMusic();
        heardAlone.clear();

        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);

        assertEquals(Arrays.asList("seen"), heardAlone);
    }

    /** Its sender takes it back: the card of the music stays for what follows, untold. */
    @Test public void aVideoStoppedByItsSenderTellsTheHostNothing() {
        NotingPlayer player = leftForElsewhereOverMusic();
        heardAlone.clear();

        presenter.onStop();
        thread.pass(0);

        assertTrue(player.released);
        assertTrue(heardAlone.isEmpty());
        assertFalse(presenter.showing());
        assertEquals(0, viewerLeft);
    }

    /**
     * No screen to end with: paused by a device that goes to sleep, it ends at once, its
     * sender told, then the session of the music under it, once. The session stayed open,
     * empty, under a television asleep (the interaction rule, 19 November 2026).
     */
    @Test public void asleepAVideoHeardAloneEndsThenTheSessionUnderIt() {
        NotingPlayer player = leftForElsewhereOverMusic();
        happened.clear();

        presenter.onSessionOrder(ViewerCommand.PAUSE, false);

        assertTrue(player.released);
        assertEquals(1, viewerLeft);
        assertFalse(presenter.showing());
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
    }

    /** The same for one its viewer paused before: it would stay paused for ever. */
    @Test public void asleepAVideoHeardAlonePausedBeforeEndsThenTheSessionUnderIt() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onSessionOrder(ViewerCommand.PAUSE, true);
        happened.clear();

        presenter.onSessionOrder(ViewerCommand.PAUSE, false);

        assertTrue(player.released);
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
    }

    /**
     * Paused before, it hears no order as the device goes to sleep: the display that goes off
     * ends it, then the session under it, so a paused card cannot outlive that session.
     */
    @Test public void theDisplayOffEndsAVideoHeardAlonePausedThenTheSessionUnderIt() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onSessionOrder(ViewerCommand.PAUSE, true);
        happened.clear();

        presenter.onDeviceAsleep();

        assertTrue(player.released);
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
        presenter.onSessionOrder(ViewerCommand.PAUSE, false);
        assertEquals("once", 2, happened.size());
    }

    /** A video on its screen ends with it, or stays: the display that goes off ends nothing. */
    @Test public void theDisplayOffEndsNoVideoOnItsScreen() {
        NotingPlayer player = playing();
        presenter.onDeviceAsleep();
        assertFalse(player.released);
        presenter.onRate(0);
        thread.pass(0);
        presenter.onDeviceAsleep();

        assertFalse(player.released);
        assertTrue(happened.isEmpty());
        assertEquals(0, viewerLeft);
        assertTrue("paused, it stays for the device to give its screen back",
                presenter.staysWhenTaken());
    }

    /** And for the key of the remote that would play it again as the device sleeps. */
    @Test public void asleepAVideoHeardAlonePausedBeforeAndToggledEndsAsWell() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onSessionOrder(ViewerCommand.PAUSE, true);
        happened.clear();

        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);

        assertTrue(player.released);
        assertEquals(Arrays.asList("video ends", "session ended"), happened);
    }

    @Test public void pausedByItsKeysItStaysPausedForItsSender() {
        NotingPlayer player = leftForElsewhereOverMusic();

        presenter.onSessionOrder(ViewerCommand.PAUSE, true);

        assertFalse(player.released);
        assertFalse(player.running);
        assertFalse(presenter.unseenUnpaused());
        assertEquals(PlaybackStatus.PAUSED, told.get(told.size() - 1));
    }

    @Test public void theSessionThatEndsEndsAVideoHeardAlone() {
        NotingPlayer player = leftForElsewhereOverMusic();

        presenter.onSessionEnded();

        assertTrue(player.released);
        assertEquals(1, viewerLeft);
        assertFalse(presenter.showing());
    }

    @Test public void theSessionThatEndsLeavesAVideoOnItsScreen() {
        NotingPlayer player = playing();

        presenter.onSessionEnded();

        assertFalse(player.released);
        assertEquals(0, viewerLeft);
    }

    /** A device that sleeps under a paused video: both wait for its return. */
    @Test public void aDeviceThatSleepsUnderAPausedVideoKeepsItAndTheSessionUnder() {
        NotingPlayer player = paused();
        presenter.clearDisplay(surface);
        assertTrue(presenter.onScreenStopped(screen, ScreenStop.DEVICE_TOOK_IT, false,
                leaveTheSessionUnder));
        assertEquals(Collections.emptyList(), happened);
        assertFalse(player.released);
    }

    /** A device that sleeps under a video that plays: the session goes, then the video. */
    @Test public void aDeviceThatSleepsUnderAVideoThatPlaysLeavesBoth() {
        NotingPlayer player = playing();
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.DEVICE_TOOK_IT, false,
                leaveTheSessionUnder));
        assertEquals(Arrays.asList("session left", "video ends"), happened);
        assertTrue(player.released);
    }

    // ---- A device whose assistant pauses the media session as it goes to sleep ----

    /**
     * Seen on the bench on Google TV: the assistant pauses the media session of the app
     * as the device goes to sleep, before or after the media screen is stopped. A video
     * that played was ended when the screen went first, and kept with the mirror session
     * under it, and their locks, when the pause did.
     */
    @Test public void aVideoTheDevicePausesAsItGoesToSleepEndsWithItsScreen() {
        NotingPlayer player = playing();
        presenter.onSessionOrder(ViewerCommand.PAUSE, false);
        assertFalse(player.running);
        assertFalse("it played until the device slept", presenter.staysWhenTaken());
        presenter.clearDisplay(surface);
        assertFalse("the screen closes", presenter.onScreenStopped(screen,
                ScreenStop.DEVICE_TOOK_IT, false, leaveTheSessionUnder));
        assertEquals(Arrays.asList("session left", "video ends"), happened);
        assertTrue(player.released);
        assertFalse(presenter.showing());
    }

    /** The key of the remote that reaches the session as the device sleeps: the same. */
    @Test public void aVideoTheDeviceTogglesToPausedAsItGoesToSleepEndsAsWell() {
        NotingPlayer player = playing();
        presenter.onSessionOrder(ViewerCommand.PLAY_PAUSE, false);
        assertFalse(player.running);
        assertFalse(deviceTakesTheScreen());
        assertTrue(player.released);
    }

    /** A pause through the session of a device that is awake is the viewer's: it stays. */
    @Test public void aVideoPausedThroughTheSessionOfAnAwakeDeviceStays() {
        NotingPlayer player = playing();
        presenter.onSessionOrder(ViewerCommand.PAUSE, true);
        assertTrue(presenter.staysWhenTaken());
        assertTrue(deviceTakesTheScreen());
        assertFalse(player.released);
        assertEquals(0, viewerLeft);
    }

    /** A video paused before the device sleeps stays, the pause of the device or not. */
    @Test public void aVideoPausedBeforeTheDeviceSleepsStays() {
        NotingPlayer player = paused();
        presenter.onSessionOrder(ViewerCommand.PAUSE, false);
        assertTrue(presenter.staysWhenTaken());
        assertTrue(deviceTakesTheScreen());
        assertFalse(player.released);
    }

    /** Played again and paused by the viewer: the pause of the device is forgotten. */
    @Test public void aVideoPlayedAgainAndPausedByItsViewerStays() {
        NotingPlayer player = playing();
        presenter.onSessionOrder(ViewerCommand.PAUSE, false);
        assertFalse(presenter.staysWhenTaken());
        presenter.onSessionOrder(ViewerCommand.PLAY, true);
        assertTrue(player.running);
        presenter.onViewer(ViewerCommand.PAUSE);
        assertTrue(presenter.staysWhenTaken());
        assertTrue(deviceTakesTheScreen());
        assertFalse(player.released);
    }

    // ---- The rule of the status, without a presenter ----

    private static PlayerProgress seenPaused() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.prepared(false);
        progress.onScreen(true);
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        progress.rate(0);
        assertEquals(PlaybackStatus.PAUSED, progress.changedStatus());
        return progress;
    }

    @Test public void aPausedVideoThatWasSeenReadsAsPausedWithoutItsScreen() {
        PlayerProgress progress = seenPaused();
        progress.onScreen(false);
        assertEquals(PlaybackStatus.PAUSED, progress.status());
        assertFalse(progress.shouldRun());
        assertNull(progress.changedStatus());
        PlaybackState read = progress.state(20_000, 45_000, 100);
        assertTrue(read.readyToPlay);
        assertFalse(read.bufferEmpty);
    }

    @Test public void toldToMoveWithoutAScreenItLoadsUntilItHasOne() {
        PlayerProgress progress = seenPaused();
        progress.onScreen(false);
        progress.rate(1);
        assertEquals(PlaybackStatus.LOADING, progress.status());
        assertFalse("never played unseen", progress.shouldRun());
        assertNull("the sender is told when it plays", progress.changedStatus());
        progress.onScreen(true);
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
    }

    /** As before: a video loads for its sender until a screen shows it, paused or not. */
    @Test public void aVideoNoScreenHasShownStillLoadsWhateverItsSpeed() {
        PlayerProgress waits = new PlayerProgress(0);
        waits.prepared(false);
        assertEquals(PlaybackStatus.LOADING, waits.status());
        waits.onScreen(true);
        assertEquals(PlaybackStatus.PAUSED, waits.status());
        // And one that plays loads again when its screen goes.
        PlayerProgress plays = new PlayerProgress(1);
        plays.prepared(false);
        plays.onScreen(true);
        plays.onScreen(false);
        assertEquals(PlaybackStatus.LOADING, plays.status());
    }

    // ---- Where background-video and screen lifecycles meet ----

    /** The ways the clip over the music comes to be heard alone, its viewer gone elsewhere. */
    private enum Elsewhere {
        /** Home, or another screen opened over the clip. */
        HOME,
        /**
         * The same, said by what Android says of the screen it stops.
         */
        AS_ANDROID_SAYS_IT,
        /** The screen of the music left while the clip is held for its pictures. */
        MUSIC_LEFT_WHILE_HELD,
        /** MoonCast opened again, then Home before the screen of the clip came. */
        HOME_AGAIN_BEFORE_ITS_SCREEN,
        /**
         * The screen of the music in front again, then left before the screen of the clip
         * came: it says it is in front no longer, then that its viewer left it, as
         * MusicActivity.onStop does.
         */
        MUSIC_LEFT_BEFORE_ITS_SCREEN,
        /**
         * Home on the screen of the music as the pictures of the clip come: the departure
         * said at the key, then the screen stopped.
         */
        HOME_ON_THE_MUSIC_AS_ITS_PICTURES_COME,
        /**
         * The screen of the music left once the screen of the clip is asked for, before it
         * came, its departure said twice.
         */
        MUSIC_LEFT_ONCE_ITS_SCREEN_IS_ASKED
    }

    /** A presenter of its own whose clip is heard alone by {@code way}; returns its player. */
    private NotingPlayer heardAloneBy(Elsewhere way) {
        holdNoVideo();
        switch (way) {
            case HOME:
                return leftForElsewhereOverMusic();
            case AS_ANDROID_SAYS_IT: {
                NotingPlayer player = playing();
                musicGoesOn = true;
                presenter.clearDisplay(surface);
                assertFalse(presenter.onScreenStopped(screen, ScreenStop.of(false, false, true),
                        false, leaveTheSessionUnder));
                return player;
            }
            case MUSIC_LEFT_WHILE_HELD: {
                NotingPlayer clip = clipHeldOverTheMusic();
                presenter.onMusicScreenInFront(false);
                presenter.onMusicLeftOverItsClip();
                clip.reports.onLoaded(45_000, 1280, 720);
                clip.positionMs = 20_000;
                thread.pass(20_000);
                return clip;
            }
            case HOME_AGAIN_BEFORE_ITS_SCREEN: {
                NotingPlayer player = leftForElsewhereOverMusic();
                presenter.onAppHome(true, false);
                presenter.onAppHome(false, false);
                return player;
            }
            case HOME_ON_THE_MUSIC_AS_ITS_PICTURES_COME: {
                NotingPlayer clip = clipHeldOverTheMusic();
                presenter.onMusicLeaving(true);
                clip.reports.onLoaded(45_000, 1280, 720);
                presenter.onMusicScreenInFront(false);
                presenter.onMusicLeftOverItsClip();
                presenter.onMusicLeaving(false);
                clip.positionMs = 20_000;
                thread.pass(20_000);
                return clip;
            }
            case MUSIC_LEFT_ONCE_ITS_SCREEN_IS_ASKED: {
                NotingPlayer clip = clipHeldOverTheMusic();
                clip.reports.onLoaded(45_000, 1280, 720);
                presenter.onMusicLeftOverItsClip();
                presenter.onMusicScreenInFront(false);
                presenter.onMusicLeftOverItsClip();
                presenter.onMusicLeaving(false);
                clip.positionMs = 20_000;
                thread.pass(20_000);
                return clip;
            }
            default: {
                NotingPlayer player = leftForElsewhereOverMusic();
                presenter.onMusicScreenInFront(true);
                presenter.onMusicScreenInFront(false);
                presenter.onMusicLeftOverItsClip();
                return player;
            }
        }
    }

    /** What the host heard of the clip being heard alone or seen, without its progress. */
    private List<String> unseenOrSeen() {
        List<String> said = new ArrayList<>();
        for (String one : heardAlone) {
            if (one.equals("unseen") || one.equals("seen")) said.add(one);
        }
        return said;
    }

    /**
     * Whichever way the clip over the music came to be heard alone: one state, heard alone
     * once, the card of the music told once; nothing told its sender, which reads it playing;
     * the player never stood still, nor was given up for a screen it no longer waits for; and
     * MoonCast brought in front finds the clip on its screen, playing.
     */
    @Test public void eachWayToTheClipHeardAloneIsOneStateUntoldAndFoundAgainByTheApp() {
        for (Elsewhere way : Elsewhere.values()) {
            ScreenTakenTest one = new ScreenTakenTest();
            NotingPlayer player = one.heardAloneBy(way);

            List<String> said = one.unseenOrSeen();
            assertEquals(way + " " + said, "unseen", said.get(said.size() - 1));
            for (int i = 1; i < said.size(); i++) {
                assertFalse(way + " said twice " + said,
                        said.get(i).equals("unseen") && said.get(i - 1).equals("unseen"));
            }
            assertTrue(way.toString(), one.presenter.unseenUnpaused());
            assertTrue(way.toString(), player.running);
            assertFalse(way + ": its pictures are not decoded", player.picturesNeeded);
            one.thread.pass(MediaPresenter.SCREEN_LIMIT_MS + 1_000);
            assertTrue(way.toString(), player.running);
            assertFalse(way.toString(), player.released);
            assertEquals(way.toString(), 0, one.viewerLeft);
            assertNull(way.toString(), one.failure);
            assertFalse(way + " " + one.told, one.told.contains(PlaybackStatus.PAUSED)
                    || one.told.contains(PlaybackStatus.ENDED)
                    || one.told.contains(PlaybackStatus.FAILED));
            assertEquals(way.toString(), 1, one.presenter.playbackState().rate, 0);
            assertEquals(way.toString(), said, one.unseenOrSeen());

            int asked = one.screensAsked;
            one.presenter.onAppHome(true, false);

            assertEquals(way.toString(), asked + 1, one.screensAsked);
            assertFalse(way + ": asking for the window is not its surface", player.picturesNeeded);
            assertEquals(way.toString(), "seen",
                    one.unseenOrSeen().get(one.unseenOrSeen().size() - 1));
            NotingScreen again = new NotingScreen();
            assertTrue(way.toString(), one.presenter.attach(again));
            assertFalse(way + ": the window still has no surface", player.picturesNeeded);
            one.presenter.setDisplay(one.surface);
            assertTrue(way + ": its surface needs pictures again", player.picturesNeeded);
            assertTrue(way.toString(), player.onScreen);
            assertTrue(way.toString(), player.running);
            assertFalse(way.toString(), one.presenter.unseenUnpaused());
        }
    }

    @Test public void aClipKeepsItsSoundAndPositionWhileItsPicturesLeaveAndReturn() {
        NotingPlayer player = playing();
        int starts = player.starts;
        int pauses = player.pauses;
        int loads = player.loads;
        List<Long> moves = new ArrayList<>(player.moves);
        List<PlaybackStatus> statuses = new ArrayList<>(told);
        musicGoesOn = true;

        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));
        presenter.clearDisplay(surface);
        assertFalse(player.picturesNeeded);
        assertTrue(player.running);
        assertEquals(20, presenter.playbackState().positionSeconds, 0);
        presenter.onAppHome(true, false);
        assertTrue(presenter.attach(new NotingScreen()));
        assertFalse("the requested screen has no surface yet", player.picturesNeeded);
        presenter.setDisplay(surface);

        assertTrue(player.picturesNeeded);
        assertTrue(player.running);
        assertFalse(player.released);
        assertEquals(starts, player.starts);
        assertEquals(pauses, player.pauses);
        assertEquals(loads, player.loads);
        assertEquals(moves, player.moves);
        assertEquals(statuses, told);
        assertEquals(20, presenter.playbackState().positionSeconds, 0);
    }

    /**
     * Whichever way the clip came to be heard alone, played or paused, the device that goes
     * to sleep ends it, its sender told once, then the session under it, once: by the order of
     * its media session or by its display going off, whichever comes first.
     */
    @Test public void eachWayToTheClipHeardAloneEndsItAndItsSessionAsTheDeviceSleeps() {
        for (Elsewhere way : Elsewhere.values()) {
            for (boolean pausedBefore : new boolean[] {false, true}) {
                for (boolean displayFirst : new boolean[] {false, true}) {
                    ScreenTakenTest one = new ScreenTakenTest();
                    NotingPlayer player = one.heardAloneBy(way);
                    if (pausedBefore) one.presenter.onSessionOrder(ViewerCommand.PAUSE, true);
                    one.happened.clear();
                    String which = way + (pausedBefore ? " paused" : " played")
                            + (displayFirst ? ", display off first" : ", order first");

                    if (displayFirst) one.presenter.onDeviceAsleep();
                    one.presenter.onSessionOrder(ViewerCommand.PAUSE, false);
                    one.presenter.onDeviceAsleep();

                    assertTrue(which, player.released);
                    assertEquals(which, 1, one.viewerLeft);
                    assertEquals(which, Arrays.asList("video ends", "session ended"),
                            one.happened);
                    assertFalse(which, one.presenter.showing());
                }
            }
        }
    }

    /**
     * MoonCast opened again on the clip heard alone, its home screen under the screen of the
     * clip that came: the mark of the clip seen again goes with that screen, and the home
     * screen that stops under it leaves the clip on it. Home on it then
     * hears it alone again, untold; and MoonCast opened once more
     * finds it on its screen again.
     */
    @Test public void homeOnTheClipSeenAgainHearsItAloneAndTheAppFindsItOnceMore() {
        NotingPlayer player = leftForElsewhereOverMusic();
        presenter.onAppHome(true, false);
        NotingScreen again = new NotingScreen();
        assertTrue(presenter.attach(again));
        presenter.setDisplay(surface);
        presenter.onAppHome(false, false);
        assertFalse(presenter.unseenUnpaused());
        heardAlone.clear();

        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(again, ScreenStop.of(false, false, true), false,
                leaveTheSessionUnder));

        assertEquals(Arrays.asList("20000 of 45000", "unseen"), heardAlone);
        assertTrue(player.running);
        assertEquals(0, viewerLeft);
        int asked = screensAsked;
        presenter.onAppHome(true, false);
        assertEquals(asked + 1, screensAsked);
        NotingScreen third = new NotingScreen();
        assertTrue(presenter.attach(third));
        presenter.setDisplay(surface);
        presenter.onAppHome(false, false);
        assertTrue(player.onScreen);
        assertTrue(player.running);
        assertFalse(presenter.unseenUnpaused());
        assertFalse(third.ended);
    }

    /**
     * Whichever way the clip came to be heard alone, the key Stop of the media session of a
     * device that sleeps ends it, its sender told once, then the session under it, as the
     * order to pause and the display off do; the display that goes off after finds nothing
     * more to end. It ended the clip alone, its session left open under nothing.
     */
    @Test public void eachWayToTheClipHeardAloneStoppedAsTheDeviceSleepsEndsItsSessionToo() {
        for (Elsewhere way : Elsewhere.values()) {
            ScreenTakenTest one = new ScreenTakenTest();
            NotingPlayer player = one.heardAloneBy(way);
            one.happened.clear();

            one.presenter.onSessionOrder(ViewerCommand.STOP, false);
            one.presenter.onDeviceAsleep();

            assertTrue(way.toString(), player.released);
            assertEquals(way.toString(), 1, one.viewerLeft);
            assertEquals(way.toString(), Arrays.asList("video ends", "session ended"),
                    one.happened);
            assertFalse(way.toString(), one.presenter.showing());
        }
    }

    /**
     * Whichever way the clip came to be heard alone, MoonCast opened again brings it back to
     * its screen; before that screen came, it is still the clip heard alone: the end of its
     * session ends it, and so does the device that goes to sleep, by its display off or by
     * the order of its media session, the session under it after it. It played on with no
     * session, or on a device asleep.
     */
    @Test public void theClipBroughtBackBeforeItsScreenCameEndsWithItsSessionOrAsleep() {
        for (Elsewhere way : Elsewhere.values()) {
            for (int end = 0; end < 3; end++) {
                ScreenTakenTest one = new ScreenTakenTest();
                NotingPlayer player = one.heardAloneBy(way);
                int asked = one.screensAsked;
                one.presenter.onAppHome(true, false);
                assertEquals(way.toString(), asked + 1, one.screensAsked);
                one.happened.clear();
                String which = way + (end == 0 ? ", session ended"
                        : end == 1 ? ", display off" : ", order asleep");

                if (end == 0) {
                    one.presenter.onSessionEnded();
                } else if (end == 1) {
                    one.presenter.onDeviceAsleep();
                } else {
                    one.presenter.onSessionOrder(ViewerCommand.PAUSE, false);
                }

                assertTrue(which, player.released);
                assertEquals(which, 1, one.viewerLeft);
                assertEquals(which, end == 0 ? Arrays.asList("video ends")
                        : Arrays.asList("video ends", "session ended"), one.happened);
                assertFalse(which, one.presenter.showing());
                assertFalse(which + ": its screen comes to nothing",
                        one.presenter.attach(new NotingScreen()));
            }
        }
    }

    /**
     * Whichever way the clip came to be heard alone, MoonCast opened again brings it back to
     * its screen, and that screen came: it is a video like any other from then on. The end of
     * its session leaves it to its screen; paused there, the device that goes to sleep keeps
     * it. And a clip that ended while it was brought back leaves no mark on the video asked
     * for after it, which waits for its screen whatever becomes of its session. Nothing held
     * these: the mark of the clip brought back could stay with its screen, or with the next
     * video, and every test stayed green.
     */
    @Test public void theClipBroughtBackToItsScreenIsAVideoLikeAnyOtherAndMarksNoNextOne() {
        for (Elsewhere way : Elsewhere.values()) {
            for (int end = 0; end < 3; end++) {
                ScreenTakenTest one = new ScreenTakenTest();
                NotingPlayer player = one.heardAloneBy(way);
                one.presenter.onAppHome(true, false);
                String which = way + (end == 0 ? ", on its screen, session ended"
                        : end == 1 ? ", paused on its screen, display off"
                        : ", ended, the next video's session ended");
                NotingPlayer kept = player;
                if (end < 2) {
                    assertTrue(which, one.presenter.attach(new NotingScreen()));
                    one.presenter.setDisplay(one.surface);
                } else {
                    one.presenter.onStop();
                    one.thread.pass(0);
                    assertTrue(which, player.released);
                    one.presenter.onPlay(new PlaybackRequest("http://192.0.2.1/next.mp4", 0, 0,
                            1, Collections.emptyMap()), one.told::add);
                    one.thread.pass(0);
                    kept = one.players.get(one.players.size() - 1);
                }
                if (end == 1) {
                    one.presenter.onRate(0);
                    one.thread.pass(0);
                }
                int left = one.viewerLeft;
                one.happened.clear();

                if (end == 1) {
                    one.presenter.onDeviceAsleep();
                } else {
                    one.presenter.onSessionEnded();
                }

                assertFalse(which, kept.released);
                assertEquals(which, left, one.viewerLeft);
                assertTrue(which + " " + one.happened, one.happened.isEmpty());
                assertTrue(which, one.presenter.showing());
                if (end == 2) assertTrue(which, one.presenter.attach(new NotingScreen()));
            }
        }
    }

    /**
     * The clip of a track whose screen was asked for from the screen of the music, never
     * heard alone, is left to that screen by the end of the session, as a video on its own.
     */
    @Test public void aClipNeverHeardAloneIsLeftToItsScreenByTheEndOfItsSession() {
        NotingPlayer clip = clipHeldOverTheMusic();
        clip.reports.onLoaded(45_000, 1280, 720);
        assertEquals(1, screensAsked);

        presenter.onSessionEnded();

        assertFalse(clip.released);
        assertEquals(0, viewerLeft);
        assertTrue(presenter.attach(screen));
    }

    // ---- The clip heard alone that loads: a sound on its way ----

    /**
     * Whichever way the clip over the music came to be heard alone, while it loads again it
     * is a sound on its way, not a pause: the card of the music says it plays. Paused by its
     * viewer meanwhile, it is said paused; played again, it plays once more. The card said
     * "En pause", with the triangle, as long as a clip heard alone loaded, then lost a line
     * as it played.
     */
    @Test public void eachWayToTheClipHeardAloneThatLoadsIsASoundOnItsWay() {
        for (Elsewhere way : Elsewhere.values()) {
            ScreenTakenTest one = new ScreenTakenTest();
            NotingPlayer player = one.heardAloneBy(way);

            player.reports.onNews(PlayerNews.STALLED, "media3 buffers");
            one.thread.pass(1_000);

            assertTrue(way.toString(), one.presenter.playbackState().bufferEmpty);
            assertTrue(way + ": on its way", one.presenter.unseenUnpaused());
            one.presenter.onSessionOrder(ViewerCommand.PAUSE, true);
            assertFalse(way + ": paused by its viewer", one.presenter.unseenUnpaused());
            one.presenter.onSessionOrder(ViewerCommand.PLAY, true);
            assertTrue(way + ": on its way again", one.presenter.unseenUnpaused());
            player.reports.onNews(PlayerNews.RESUMED, "media3 plays");
            one.thread.pass(1_000);
            assertEquals(way.toString(), 1, one.presenter.playbackState().rate, 0);
            assertTrue(way + ": plays", one.presenter.unseenUnpaused());
        }
    }

    /**
     * The screen of the music left while the clip of its track is held for its pictures:
     * the clip has not loaded yet, by construction, and plays on for its sound. It is a sound
     * on its way until it plays, paused only by its viewer or its sender.
     */
    @Test public void theClipLeftToItsSoundBeforeItLoadedIsOnItsWayUnlessPaused() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        assertEquals(Arrays.asList("unseen"), unseenOrSeen());
        assertEquals(PlaybackStatus.LOADING, told.get(told.size() - 1));
        assertTrue("on its way, not paused", presenter.unseenUnpaused());
        assertFalse("even before preparation, its pictures are not needed", clip.picturesNeeded);

        presenter.onSessionOrder(ViewerCommand.PAUSE, true);
        assertFalse("paused by its viewer", presenter.unseenUnpaused());
        assertFalse(clip.picturesNeeded);
        presenter.onSessionOrder(ViewerCommand.PLAY, true);
        assertTrue(presenter.unseenUnpaused());
        presenter.onRate(0);
        thread.pass(0);
        assertFalse("paused by its sender", presenter.unseenUnpaused());
        presenter.onRate(1);
        thread.pass(0);
        assertTrue(presenter.unseenUnpaused());

        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(2_000);
        assertTrue(clip.running);
        assertFalse("neither preparation nor resume needs its pictures", clip.picturesNeeded);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertTrue(presenter.unseenUnpaused());
    }

    /**
     * The screen of the music left while the clip of its track is held, before it loaded: the
     * host hears that it is heard alone, and nothing of its progress until it knows its
     * length; then where it is, of 45 s. The card of the music lost the line of the track as
     * the clip was heard alone, and grew by it as the clip loaded.
     */
    @Test public void theClipHeardAloneBeforeItLoadedTellsNoProgressUntilItKnowsItsLength() {
        NotingPlayer clip = clipHeldOverTheMusic();
        presenter.onMusicScreenInFront(false);
        presenter.onMusicLeftOverItsClip();
        thread.pass(2_000);

        assertEquals("no progress without a length", Arrays.asList("unseen"), heardAlone);

        clip.reports.onLoaded(45_000, 1280, 720);
        clip.positionMs = 1_000;
        thread.pass(250);

        assertEquals("unseen", heardAlone.get(0));
        assertTrue(heardAlone.size() > 1);
        assertEquals("1000 of 45000", heardAlone.get(heardAlone.size() - 1));
        for (String one : heardAlone.subList(1, heardAlone.size())) {
            assertTrue(one, one.endsWith(" of 45000"));
        }
    }

    /**
     * Home within the held start of the clip (1.5 s from its request, by the rule): the clip
     * loaded already, but is held on "loading", and plays on for its sound. It is a sound on
     * its way through the rest of the hold, and plays after it.
     */
    @Test public void homeWithinTheHeldStartOfTheClipLeavesASoundOnItsWay() {
        presenter.trial().holdStarts(StartHold.RULE_MS);
        presenter.onPlay(new PlaybackRequest("http://192.0.2.1/clip.mp4", 0, 0, 1,
                Collections.emptyMap()), told::add);
        thread.pass(0);
        NotingPlayer clip = players.get(players.size() - 1);
        assertTrue(presenter.attach(screen));
        presenter.setDisplay(surface);
        clip.reports.onLoaded(45_000, 1280, 720);
        thread.pass(1_100);
        assertFalse("held", clip.running);

        musicGoesOn = true;
        presenter.clearDisplay(surface);
        assertFalse(presenter.onScreenStopped(screen, ScreenStop.VIEWER_LEFT, false,
                leaveTheSessionUnder));

        assertEquals(Arrays.asList("unseen"), unseenOrSeen());
        assertEquals(PlaybackStatus.LOADING, told.get(told.size() - 1));
        assertTrue("on its way, not paused", presenter.unseenUnpaused());
        assertFalse("the start hold does not keep its pictures", clip.picturesNeeded);
        thread.pass(1_000);
        assertTrue(clip.running);
        assertFalse(clip.picturesNeeded);
        assertEquals(PlaybackStatus.PLAYING, told.get(told.size() - 1));
        assertTrue(presenter.unseenUnpaused());
    }

    /** The key Stop of the media session still stops the clip heard alone, its sender told. */
    @Test public void theStopKeyStillStopsTheClipHeardAloneAndItsSenderIsTold() {
        for (Elsewhere way : Elsewhere.values()) {
            ScreenTakenTest one = new ScreenTakenTest();
            NotingPlayer player = one.heardAloneBy(way);
            one.happened.clear();

            one.presenter.onSessionOrder(ViewerCommand.STOP, true);

            assertTrue(way.toString(), player.released);
            assertEquals(way.toString(), 1, one.viewerLeft);
            assertEquals(way.toString(), Arrays.asList("video ends"), one.happened);
        }
    }
}
