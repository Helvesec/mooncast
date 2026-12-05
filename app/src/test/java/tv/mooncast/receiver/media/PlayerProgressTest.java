package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackState;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.airplay.TimeRange;

public class PlayerProgressTest {
    private static PlayerProgress playing() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.prepared(false);
        progress.onScreen(true);
        return progress;
    }

    @Test public void theSenderHearsLoadingThenPlaying() {
        PlayerProgress progress = new PlayerProgress(1);
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        assertFalse(progress.shouldRun());
        progress.onScreen(true);
        assertNull(progress.changedStatus());
        progress.prepared(false);
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        assertNull(progress.changedStatus());
    }

    /**
     * What an iPhone hands over for the sound of a page of Safari: the address of the
     * sound file, as for a video. The player loads it and finds no picture; the screen
     * that opened for it was black for as long as the sound lasted.
     */
    @Test public void aSoundWithoutPicturesIsKnownOnceItIsLoaded() {
        PlayerProgress sound = new PlayerProgress(1);
        sound.onScreen(true);
        // Nobody knows before the player has loaded it.
        assertFalse(sound.soundOnly());
        sound.prepared(false);
        assertTrue(sound.soundOnly());
        // It plays as a video does.
        assertTrue(sound.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, sound.status());
        sound.ended();
        assertFalse(sound.soundOnly());
    }

    /**
     * A sound loads in 17 to 91 ms and is held for 1.5 s like any video: nothing is
     * heard meanwhile, and it is not yet a sound that plays.
     */
    @Test public void aHeldSoundIsNotSaidToPlayBeforeItDoes() {
        PlayerProgress sound = new PlayerProgress(1);
        sound.hold();
        sound.onScreen(true);
        sound.prepared(false);
        assertFalse(sound.shouldRun());
        assertFalse(sound.soundOnly());
        sound.release();
        assertTrue(sound.shouldRun());
        assertTrue(sound.soundOnly());
    }

    /**
     * A sound shown elsewhere than on a screen of the player, in its card over the other
     * apps, plays without a screen, and its sender hears of its pauses as before; the
     * screen it had may go meanwhile without the sender reading "loading" for it.
     */
    @Test public void aSoundShownElsewherePlaysWithoutAScreen() {
        PlayerProgress sound = playing();
        assertEquals(PlaybackStatus.PLAYING, sound.changedStatus());
        sound.shownElsewhere(true);
        sound.onScreen(false);

        assertTrue(sound.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, sound.status());
        assertNull(sound.changedStatus());
        sound.rate(0);
        assertFalse(sound.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, sound.changedStatus());
        sound.rate(1);
        assertEquals(PlaybackStatus.PLAYING, sound.changedStatus());
        sound.stalled(true);
        assertEquals(PlaybackStatus.LOADING, sound.changedStatus());
    }

    /** A sound loaded before any screen came plays at once in its card. */
    @Test public void aSoundShownElsewhereNeedsNoScreenToStart() {
        PlayerProgress sound = new PlayerProgress(1);
        sound.prepared(false);
        assertFalse("no screen yet", sound.shouldRun());
        assertEquals(PlaybackStatus.LOADING, sound.changedStatus());

        sound.shownElsewhere(true);

        assertTrue(sound.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, sound.changedStatus());
    }

    /**
     * What turns out to have pictures after all is no sound shown elsewhere: it needs a
     * screen again, and stands still until it has one, as for a screen that goes away.
     */
    @Test public void picturesAfterAllNeedAScreenAgain() {
        PlayerProgress late = new PlayerProgress(1);
        late.prepared(false);
        late.shownElsewhere(true);
        assertEquals(PlaybackStatus.PLAYING, late.changedStatus());

        late.pictureSized();

        assertFalse(late.shouldRun());
        assertEquals(PlaybackStatus.LOADING, late.status());
        assertNull("not told of the gap until its screen comes", late.changedStatus());
        late.onScreen(true);
        assertTrue(late.shouldRun());
    }

    /** Neither is a video, nor a sound nobody shows elsewhere. */
    @Test public void onlyASoundShownElsewhereGoesWithoutAScreen() {
        PlayerProgress video = new PlayerProgress(1);
        video.pictureSized();
        video.prepared(false);
        video.shownElsewhere(true);
        assertFalse(video.shouldRun());
        assertEquals(PlaybackStatus.LOADING, video.status());

        PlayerProgress sound = new PlayerProgress(1);
        sound.prepared(false);
        assertFalse(sound.shouldRun());
        sound.shownElsewhere(true);
        sound.shownElsewhere(false);
        assertFalse(sound.shouldRun());
    }

    /**
     * The clip of a track over the music of its sender, whose viewer went elsewhere: it
     * plays on for its sound, and its sender reads it playing, as it does (18 November 2026).
     */
    @Test public void aVideoHeardAloneRunsAndReadsAsPlayingWithoutAScreen() {
        PlayerProgress clip = playing();
        clip.pictureSized();
        assertEquals(PlaybackStatus.PLAYING, clip.changedStatus());

        clip.heardAlone(true);
        clip.onScreen(false);

        assertTrue(clip.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, clip.status());
        assertNull("nothing new for its sender", clip.changedStatus());
        clip.togglePause();
        assertFalse(clip.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, clip.changedStatus());
        clip.togglePause();
        assertEquals(PlaybackStatus.PLAYING, clip.changedStatus());
    }

    @Test public void aPausedVideoHeardAloneStaysPaused() {
        PlayerProgress clip = playing();
        clip.pictureSized();
        clip.rate(0);
        clip.heardAlone(true);
        clip.onScreen(false);

        assertFalse(clip.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, clip.status());
    }

    /** Heard alone no longer, and with no screen yet: it loads, as a video without one does. */
    @Test public void aVideoNoLongerHeardAloneWaitsForItsScreen() {
        PlayerProgress clip = new PlayerProgress(1);
        clip.pictureSized();
        clip.prepared(false);
        clip.heardAlone(true);
        assertTrue(clip.shouldRun());

        clip.heardAlone(false);

        assertFalse(clip.shouldRun());
        assertEquals(PlaybackStatus.LOADING, clip.status());
    }

    @Test public void aVideoWithPicturesIsNotASound() {
        PlayerProgress video = new PlayerProgress(1);
        video.pictureSized();
        video.prepared(false);
        assertFalse(video.soundOnly());

        // A player that tells the size of its pictures after it loaded.
        PlayerProgress late = new PlayerProgress(1);
        late.prepared(false);
        assertTrue(late.soundOnly());
        late.pictureSized();
        assertFalse(late.soundOnly());
    }

    /**
     * An iPhone only takes note of a "loading" that lasts: a video loaded in 136 ms was
     * "playing" 140 ms after it was asked for, and the clock of its page never ran. Every
     * video starts held, for as long as {@link StartHold} says.
     */
    @Test public void aHeldVideoIsLoadingAndStillUntilItIsReleased() {
        PlayerProgress held = new PlayerProgress(1);
        held.hold();
        assertEquals(PlaybackStatus.LOADING, held.changedStatus());
        held.onScreen(true);
        held.prepared(false);
        // Everything is there, and the sender is still told nothing new.
        assertFalse(held.shouldRun());
        assertEquals(PlaybackStatus.LOADING, held.status());
        assertNull(held.changedStatus());
        assertEquals(0.0, held.state(0, 45_000, 0).rate, 0);

        held.release();
        assertTrue(held.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, held.changedStatus());
        assertEquals(1.0, held.state(0, 45_000, 0).rate, 0);
    }

    /**
     * The sender reads the state as well as it hears the events. A held video said
     * "loading" and read as ready, with its length: nothing a video that loads slowly ever
     * reads as, so a trial of the hold would not have tried what it is there to try.
     */
    @Test public void aHeldVideoReadsAsOneThatStillLoads() {
        PlayerProgress held = new PlayerProgress(1);
        held.hold();
        held.onScreen(true);
        held.prepared(false);
        held.pictureSized();
        PlaybackState read = held.state(0, 45_000, 100);
        assertFalse(read.readyToPlay);
        assertEquals(0.0, read.durationSeconds, 0);
        assertEquals(0.0, read.rate, 0);
        assertTrue(read.bufferEmpty);
        assertFalse(read.likelyToKeepUp);
        assertTrue(read.loadedRanges.isEmpty());
        assertTrue(read.seekableRanges.isEmpty());
        // What a video that loads reads as, before its player knows anything: with no
        // length and not ready, the sender is answered a position and nothing else.
        PlaybackState loading = new PlayerProgress(1).state(0, -1, 0);
        assertEquals(loading.readyToPlay, read.readyToPlay);
        assertEquals(loading.durationSeconds, read.durationSeconds, 0);
        assertEquals(loading.rate, read.rate, 0);

        held.release();
        PlaybackState released = held.state(0, 45_000, 100);
        assertTrue(released.readyToPlay);
        assertEquals(45.0, released.durationSeconds, 0);
        assertEquals(1.0, released.rate, 0);
        assertEquals(1, released.seekableRanges.size());
    }

    @Test public void aHeldVideoThatFailsIsToldAtOnce() {
        PlayerProgress held = new PlayerProgress(1);
        held.hold();
        assertEquals(PlaybackStatus.LOADING, held.changedStatus());
        held.failed();
        assertEquals(PlaybackStatus.FAILED, held.changedStatus());
        held.release();
        assertFalse(held.shouldRun());
        assertNull(held.changedStatus());
    }

    @Test public void aLoadedVideoWaitsForItsScreen() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.prepared(false);
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.LOADING, progress.status());
        progress.onScreen(true);
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.status());
    }

    @Test public void aVideoStandsStillUntilItReachedItsStartPosition() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.onScreen(true);
        progress.prepared(true);
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.LOADING, progress.status());
        assertFalse(progress.state(0, 24_000, 0).readyToPlay);
        progress.startReached();
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.status());
        assertTrue(progress.state(14_470, 24_000, 0).readyToPlay);
    }

    @Test public void rateZeroPausesAndRateOneResumes() {
        PlayerProgress progress = playing();
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        progress.rate(0);
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, progress.changedStatus());
        progress.rate(1);
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
    }

    @Test public void theViewerPausesAndResumesWithOneKey() {
        PlayerProgress progress = playing();
        progress.changedStatus();
        progress.togglePause();
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, progress.changedStatus());
        progress.togglePause();
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        assertEquals(1.0, progress.wantedRate(), 0);
    }

    /** A remote with a key to pause and a key to play: each does its own thing only. */
    @Test public void aKeyToPauseNeverStartsAndAKeyToPlayNeverPauses() {
        PlayerProgress progress = playing();
        progress.rate(2);
        progress.viewer(ViewerCommand.PLAY);
        assertEquals(2.0, progress.wantedRate(), 0);
        progress.viewer(ViewerCommand.PAUSE);
        progress.viewer(ViewerCommand.PAUSE);
        assertFalse(progress.shouldRun());
        progress.viewer(ViewerCommand.PLAY);
        assertTrue(progress.shouldRun());
        // It goes on at the speed it had, also after the second press of the pause key.
        assertEquals(2.0, progress.wantedRate(), 0);
        progress.viewer(ViewerCommand.PLAY_PAUSE);
        assertFalse(progress.shouldRun());
        // A jump or a stop is not this rule's to carry out.
        progress.viewer(ViewerCommand.FORWARD);
        progress.viewer(ViewerCommand.STOP);
        assertFalse(progress.shouldRun());
        assertEquals(0.0, progress.wantedRate(), 0);
    }

    @Test public void aVideoPausedForAFocusThatComesBackGoesOnAtTheSpeedItHad() {
        PlayerProgress progress = playing();
        progress.rate(2);
        progress.changedStatus();
        progress.focusLost();
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, progress.changedStatus());
        progress.focusBack();
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        assertEquals(2.0, progress.wantedRate(), 0);
        // The focus that comes back twice starts nothing the second time.
        progress.rate(0);
        progress.focusBack();
        assertFalse(progress.shouldRun());
    }

    /** Twice for a moment, as two voices one after the other: still for a moment. */
    @Test public void aFocusTakenTwiceForAMomentStillComesBack() {
        PlayerProgress progress = playing();
        progress.focusLost();
        progress.focusLost();
        progress.focusBack();
        assertTrue(progress.shouldRun());
    }

    @Test public void aVideoThatWasPausedBeforeTheFocusWentIsNotStartedByItsReturn() {
        PlayerProgress progress = playing();
        progress.rate(0);
        progress.focusLost();
        progress.focusBack();
        assertFalse(progress.shouldRun());

        PlayerProgress byViewer = playing();
        byViewer.togglePause();
        byViewer.focusLost();
        byViewer.focusBack();
        assertFalse(byViewer.shouldRun());
    }

    @Test public void whoeverDecidesWhileTheFocusIsAwayDecidesForGood() {
        // The viewer has it go on over the other app, and pauses it again: it stays so.
        PlayerProgress progress = playing();
        progress.focusLost();
        progress.togglePause();
        assertTrue(progress.shouldRun());
        progress.togglePause();
        progress.focusBack();
        assertFalse(progress.shouldRun());

        // A key to pause, on a video that is paused already, says that it stays paused.
        PlayerProgress kept = playing();
        kept.focusLost();
        kept.viewer(ViewerCommand.PAUSE);
        kept.focusBack();
        assertFalse(kept.shouldRun());

        // The sender has it go on and pauses it: the same.
        PlayerProgress bySender = playing();
        bySender.focusLost();
        bySender.rate(1);
        assertTrue(bySender.shouldRun());
        bySender.rate(0);
        bySender.focusBack();
        assertFalse(bySender.shouldRun());
    }

    /**
     * The key to play has the video go on over the other app, and that is the viewer
     * deciding: when its sender pauses it after that, the focus that comes back starts
     * nothing. The speed of 0 is no longer the pause the sender was told of.
     */
    @Test public void aKeyToPlayWhileTheFocusIsAwayIsTheViewerDeciding() {
        PlayerProgress progress = playing();
        progress.focusLost();
        progress.viewer(ViewerCommand.PLAY);
        assertTrue(progress.shouldRun());
        progress.rate(0);
        progress.focusBack();
        assertFalse(progress.shouldRun());
        assertEquals(0.0, progress.wantedRate(), 0);
    }

    /**
     * A sender told "paused" may say so back with a speed of 0. That is no decision of
     * its user, whose controls show a paused video and offer only to play it.
     */
    @Test public void aSenderThatSaysBackThePauseItWasToldDoesNotKeepTheVideoPaused() {
        PlayerProgress progress = playing();
        progress.focusLost();
        progress.rate(0);
        progress.focusBack();
        assertTrue(progress.shouldRun());
        assertEquals(1.0, progress.wantedRate(), 0);
    }

    @Test public void theKeyStartsAVideoTheSenderLeftPaused() {
        PlayerProgress progress = new PlayerProgress(0);
        progress.prepared(false);
        progress.onScreen(true);
        progress.togglePause();
        assertTrue(progress.shouldRun());
        assertEquals(1.0, progress.wantedRate(), 0);
    }

    @Test public void aVideoStartedAtRateZeroLoadsThenWaitsPaused() {
        PlayerProgress progress = new PlayerProgress(0);
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        progress.prepared(false);
        progress.onScreen(true);
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.PAUSED, progress.changedStatus());
    }

    @Test public void aStallIsToldAsLoadingAndThePlayerKeepsRunning() {
        PlayerProgress progress = playing();
        progress.changedStatus();
        progress.stalled(true);
        // The player is left running: it resumes by itself when data comes.
        assertTrue(progress.shouldRun());
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        progress.stalled(false);
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
    }

    @Test public void aStallWhilePausedStaysPaused() {
        PlayerProgress progress = playing();
        progress.rate(0);
        progress.stalled(true);
        assertEquals(PlaybackStatus.PAUSED, progress.status());
    }

    @Test public void theEndIsFinal() {
        PlayerProgress progress = playing();
        progress.changedStatus();
        progress.ended();
        assertEquals(PlaybackStatus.ENDED, progress.changedStatus());
        assertFalse(progress.shouldRun());
        progress.failed();
        progress.rate(1);
        progress.stalled(true);
        assertNull(progress.changedStatus());
        assertEquals(PlaybackStatus.ENDED, progress.status());
        assertTrue(progress.isOver());
    }

    @Test public void aFailureBeforeAnythingLoadedIsTold() {
        PlayerProgress progress = new PlayerProgress(1);
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        progress.failed();
        assertEquals(PlaybackStatus.FAILED, progress.changedStatus());
        assertFalse(progress.state(0, 0, 0).readyToPlay);
    }

    @Test public void aVideoThatDoesNotLoadInTimeIsGivenUp() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.onScreen(true);
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        assertTrue(progress.loadTimedOut());
        assertTrue(progress.isOver());
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.FAILED, progress.changedStatus());
        assertFalse(progress.state(30_000, -1, 0).readyToPlay);
        // The player may still load it afterwards: it stays given up, and is told once.
        progress.prepared(false);
        assertFalse(progress.shouldRun());
        assertNull(progress.changedStatus());
        assertFalse(progress.loadTimedOut());
    }

    @Test public void aVideoWithoutAScreenIsGivenUpToo() {
        // Loading does not wait for the screen, so neither does its limit.
        PlayerProgress progress = new PlayerProgress(1);
        assertTrue(progress.loadTimedOut());
        assertEquals(PlaybackStatus.FAILED, progress.status());
    }

    @Test public void aVideoThatLoadedInTimeIsLeftAlone() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.onScreen(true);
        // Loaded, and still on its way to the start position: that has a limit of its own.
        progress.prepared(true);
        assertFalse(progress.loadTimedOut());
        assertEquals(PlaybackStatus.LOADING, progress.status());
        progress.startReached();
        assertFalse(progress.loadTimedOut());
        assertTrue(progress.shouldRun());
        // Nor is a stall, later, a video that did not load.
        progress.stalled(true);
        assertFalse(progress.loadTimedOut());
        assertEquals(PlaybackStatus.LOADING, progress.status());
        assertFalse(progress.isOver());
    }

    @Test public void theLoadLimitDoesNotTurnAnEndIntoAFailure() {
        PlayerProgress progress = new PlayerProgress(1);
        progress.failed();
        assertFalse(progress.loadTimedOut());
        PlayerProgress ended = playing();
        ended.ended();
        assertFalse(ended.loadTimedOut());
        assertEquals(PlaybackStatus.ENDED, ended.status());
    }

    @Test public void aScreenThatGoesAwayStopsThePlayer() {
        PlayerProgress progress = playing();
        progress.onScreen(false);
        assertFalse(progress.shouldRun());
        assertEquals(PlaybackStatus.LOADING, progress.status());
    }

    @Test public void aScreenThatGoesAwayIsNotToldToTheSender() {
        PlayerProgress progress = playing();
        assertEquals(PlaybackStatus.PLAYING, progress.changedStatus());
        // The viewer pressed Back: the surface goes first, the stop follows.
        progress.onScreen(false);
        assertNull(progress.changedStatus());
        // Had another screen come instead, the video would go on and nothing was missed.
        progress.onScreen(true);
        assertNull(progress.changedStatus());
        assertEquals(PlaybackStatus.PLAYING, progress.status());
    }

    @Test public void aFailureWithoutAScreenIsStillTold() {
        PlayerProgress progress = new PlayerProgress(1);
        assertEquals(PlaybackStatus.LOADING, progress.changedStatus());
        progress.prepared(false);
        assertNull(progress.changedStatus());
        // The screen never opened and the video is given up.
        progress.failed();
        assertEquals(PlaybackStatus.FAILED, progress.changedStatus());
    }

    @Test public void theStateTellsWhereThePlayingVideoIs() {
        PlaybackState state = playing().state(12_500, 60_000, 40);
        assertEquals(60.0, state.durationSeconds, 0);
        assertEquals(12.5, state.positionSeconds, 0);
        assertEquals(1.0, state.rate, 0);
        assertTrue(state.readyToPlay);
        assertFalse(state.bufferEmpty);
        assertFalse(state.bufferFull);
        assertTrue(state.likelyToKeepUp);
        assertEquals(1, state.loadedRanges.size());
        assertEquals(new TimeRange(0, 24), state.loadedRanges.get(0));
        assertEquals(new TimeRange(0, 60), state.seekableRanges.get(0));
    }

    /**
     * The player of the platform says how much it has loaded about a second after it
     * started, and 0 before. An iPhone reads the state one second after its play request:
     * of a file loaded in 0.1 s it read a video playing at 0.8 s, loaded to 0 s. That
     * reading is false in itself, and is corrected for that alone. It is not shown to be
     * what kept the clock of the phone's page at 0 s: the trials where that clock never
     * ran had it, and so had one where the phone followed to the end, the sound of
     * {@link #aSoundThePhoneFollowedReadReadyWithNothingLoadedToo}. Only the phone can
     * tell what it makes of it.
     */
    @Test public void whatWasPlayedIsLoadedBeforeThePlayerSaysHowMuch() {
        PlaybackState early = playing().state(848, 45_000, 0);
        assertEquals(new TimeRange(0, 0.848), early.loadedRanges.get(0));
        assertFalse(early.bufferFull);
        // Once the player has said more, that is what is read.
        assertEquals(new TimeRange(0, 31.5), playing().state(848, 45_000, 70).loadedRanges.get(0));
        assertEquals(new TimeRange(0, 45), playing().state(1_900, 45_000, 100).loadedRanges.get(0));
        // A player that lags behind its own position, and one a little past the end.
        assertEquals(new TimeRange(0, 40), playing().state(40_000, 45_000, 70).loadedRanges.get(0));
        assertEquals(new TimeRange(0, 45), playing().state(45_020, 45_000, 0).loadedRanges.get(0));
        // Nothing was played yet: nothing is known to be loaded.
        assertEquals(new TimeRange(0, 0), playing().state(0, 45_000, 0).loadedRanges.get(0));
    }

    /**
     * The trial of the iPhone's clock has three arms, and two of them must differ in one
     * thing only. Measured on the bench with a file of 45 s: without any option the first
     * reading that finds the video ready says "at 0.865 s, loaded to 0.865 s"; held on
     * loading for 1.5 s it says "at 0.461 s, loaded to 45.000 s", because the player has
     * said 100 % meanwhile. The hold alone therefore cannot tell whether the phone wanted
     * the wait or the loaded range. The third arm reads the range of the held video
     * without the hold.
     */
    @Test public void aTrialReadsTheVideoLoadedWholeWithoutHoldingIt() {
        PlayerProgress held = new PlayerProgress(1);
        held.hold();
        held.prepared(false);
        held.onScreen(true);
        held.release();
        PlaybackState afterTheHold = held.state(461, 45_000, 100);

        PlayerProgress whole = playing();
        whole.readAsLoaded();
        // Its player still says 0 %: it started a moment ago.
        PlaybackState atOnce = whole.state(461, 45_000, 0);

        assertEquals(new TimeRange(0, 45), atOnce.loadedRanges.get(0));
        assertEquals(afterTheHold.loadedRanges, atOnce.loadedRanges);
        assertEquals(afterTheHold.seekableRanges, atOnce.seekableRanges);
        assertEquals(afterTheHold.bufferFull, atOnce.bufferFull);
        assertEquals(afterTheHold.bufferEmpty, atOnce.bufferEmpty);
        assertEquals(afterTheHold.likelyToKeepUp, atOnce.likelyToKeepUp);
        assertEquals(afterTheHold.readyToPlay, atOnce.readyToPlay);
        assertEquals(afterTheHold.rate, atOnce.rate, 0);
        assertEquals(afterTheHold.positionSeconds, atOnce.positionSeconds, 0);
        assertEquals(afterTheHold.durationSeconds, atOnce.durationSeconds, 0);

        // The ordinary receiver, at the same reading: what was played, no more.
        assertEquals(new TimeRange(0, 0.461), playing().state(461, 45_000, 0).loadedRanges.get(0));
    }

    /** A video that is not ready has no loaded range to read, with the trial as without. */
    @Test public void aVideoReadAsLoadedWholeStillLoadsFirst() {
        PlayerProgress loading = new PlayerProgress(1);
        loading.readAsLoaded();
        PlaybackState before = loading.state(0, -1, 0);
        assertFalse(before.readyToPlay);
        assertFalse(before.bufferFull);
        assertTrue(before.loadedRanges.isEmpty());

        // Held as well, the third arm: not ready, of no length, nothing loaded to read.
        loading.hold();
        loading.prepared(false);
        loading.onScreen(true);
        PlaybackState held = loading.state(0, 45_000, 100);
        assertFalse(held.readyToPlay);
        assertEquals(0.0, held.durationSeconds, 0);
        assertTrue(held.loadedRanges.isEmpty());
    }

    /**
     * A sound an iPhone handed over at 37.656 s of 40.046 (09:53:30): loaded in 26 ms and
     * "playing" 47 ms after it was asked for, with a player that said 0 % then and 100 %
     * two seconds later. Ready with nothing loaded, as the files whose page clock never
     * ran; and this phone followed, its "rate 0" came 54 ms after the end. So that
     * reading alone does not stop the phone's clock. What is read now is that the sound
     * is loaded up to where it plays.
     */
    @Test public void aSoundThePhoneFollowedReadReadyWithNothingLoadedToo() {
        PlayerProgress sound = new PlayerProgress(1);
        sound.onScreen(true);
        sound.prepared(true);
        assertFalse(sound.state(37_656, 40_046, 0).readyToPlay);
        sound.startReached();
        PlaybackState read = sound.state(37_656, 40_046, 0);
        assertTrue(read.readyToPlay);
        assertEquals(1.0, read.rate, 0);
        assertFalse(read.bufferFull);
        assertEquals(new TimeRange(0, 37.656), read.loadedRanges.get(0));
        assertEquals(new TimeRange(0, 40.046), read.seekableRanges.get(0));
    }

    @Test public void thePausedVideoHasRateZeroAndKeepsItsPosition() {
        PlayerProgress progress = playing();
        progress.rate(0);
        PlaybackState state = progress.state(12_500, 60_000, 100);
        assertEquals(0.0, state.rate, 0);
        assertEquals(12.5, state.positionSeconds, 0);
        assertTrue(state.readyToPlay);
        assertTrue(state.bufferFull);
    }

    /**
     * A video goes on while it plays or loads to play, held or not; paused by its viewer, its
     * sender or the audio focus, or over, it does not.
     */
    @Test public void aVideoGoesOnWhileItLoadsOrPlaysUnpaused() {
        PlayerProgress video = new PlayerProgress(1);
        video.hold();
        assertEquals(PlaybackStatus.LOADING, video.status());
        assertTrue("loads to play", video.goesOn());
        video.viewer(ViewerCommand.PAUSE);
        assertEquals("still loading for its sender", PlaybackStatus.LOADING, video.status());
        assertFalse("paused by its viewer", video.goesOn());
        video.viewer(ViewerCommand.PLAY);
        assertTrue(video.goesOn());
        video.rate(0);
        assertFalse("paused by its sender", video.goesOn());
        video.rate(1);
        video.focusLost();
        assertFalse("paused for a moment", video.goesOn());
        video.focusBack();
        video.release();
        video.onScreen(true);
        video.prepared(false);
        assertEquals(PlaybackStatus.PLAYING, video.status());
        assertTrue(video.goesOn());
        video.stalled(true);
        assertEquals(PlaybackStatus.LOADING, video.status());
        assertTrue("waits for data", video.goesOn());
        video.ended();
        assertFalse("over", video.goesOn());
        assertFalse("never started", new PlayerProgress(0).goesOn());
    }

    @Test public void aVideoThatLoadsIsNotReadyAndHasNoRanges() {
        PlaybackState state = new PlayerProgress(1).state(0, -1, 0);
        assertFalse(state.readyToPlay);
        assertTrue(state.bufferEmpty);
        assertEquals(0.0, state.rate, 0);
        assertEquals(0.0, state.durationSeconds, 0);
        assertTrue(state.loadedRanges.isEmpty());
        assertTrue(state.seekableRanges.isEmpty());
    }

    @Test public void aLiveStreamPlaysWithoutDurationOrRanges() {
        PlaybackState state = playing().state(7_000, -1, 0);
        assertTrue(state.readyToPlay);
        assertEquals(1.0, state.rate, 0);
        assertEquals(0.0, state.durationSeconds, 0);
        assertTrue(state.seekableRanges.isEmpty());
    }
}
