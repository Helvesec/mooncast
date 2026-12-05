package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;
import tv.mooncast.receiver.media.Overlay.Hud;

/**
 * When the sign of a wait, the HUD and the sign of a pause show over a video, and go: the
 * times of the reference layout, 6.5 s for the full HUD and 2 s for the minimal one, and the orders
 * of the sender taken as the same orders given with the remote.
 */
public class OverlayRulesTest {
    private static final long LENGTH = 45_000;
    private final OverlayRules rules = new OverlayRules();

    private Overlay at(long nowMs, PlaybackStatus status, long positionMs) {
        return rules.at(nowMs, status, positionMs, LENGTH, null, false);
    }

    /** A video that plays from {@code 0}, past the minimal HUD it starts with. */
    private void playingSinceZero() {
        at(0, PlaybackStatus.PLAYING, 0);
        assertEquals(Hud.HIDDEN, at(OverlayRules.MINIMAL_MS, PlaybackStatus.PLAYING, 2_000).hud);
    }

    @Test public void theTimesAreThoseOfReferenceLayout() {
        assertEquals(6_500, OverlayRules.FULL_LINGERS_MS);
        assertEquals(2_000, OverlayRules.MINIMAL_MS);
    }

    @Test public void aVideoThatLoadsFastNeverShowsThatItWaits() {
        assertFalse(at(0, PlaybackStatus.LOADING, 0).waiting);
        assertFalse(at(250, PlaybackStatus.LOADING, 0).waiting);
        assertFalse(at(499, PlaybackStatus.LOADING, 0).waiting);
        assertFalse(at(500, PlaybackStatus.PLAYING, 0).waiting);
        Overlay playing = at(5_000, PlaybackStatus.PLAYING, 4_500);
        assertFalse(playing.waiting || playing.hud != Hud.HIDDEN || playing.paused);
    }

    @Test public void aVideoThatLoadsForHalfASecondShowsThatItWaitsUntilItPlays() {
        assertFalse(at(1_000, PlaybackStatus.LOADING, 0).waiting);
        assertTrue(at(1_500, PlaybackStatus.LOADING, 0).waiting);
        assertTrue(at(9_000, PlaybackStatus.LOADING, 0).waiting);
        assertFalse(at(9_250, PlaybackStatus.PLAYING, 0).waiting);
    }

    /** As in the reference layout: the round button and the line, for two seconds, from the first picture. */
    @Test public void aVideoThatStartsShowsTheMinimalHudForTwoSecondsOnceItPlays() {
        assertEquals(Hud.HIDDEN, at(0, PlaybackStatus.LOADING, 0).hud);
        assertEquals(Hud.HIDDEN, at(3_000, PlaybackStatus.LOADING, 0).hud);
        Overlay starts = at(3_250, PlaybackStatus.PLAYING, 0);
        assertEquals(Hud.MINIMAL, starts.hud);
        assertTrue("the HUD is up, minimal", starts.hud != Hud.HIDDEN);
        assertNotEquals("a video has the HUD of the reference layout", Hud.HIDDEN, starts.videoHudState());
        assertEquals("its button and its line alone", Hud.MINIMAL, starts.videoHudState());
        assertNotEquals(Hud.FULL, starts.videoHudState());
        assertFalse(starts.paused);
        assertEquals(Hud.MINIMAL, at(5_249, PlaybackStatus.PLAYING, 1_999).hud);
        Overlay gone = at(5_250, PlaybackStatus.PLAYING, 2_000);
        assertEquals(Hud.HIDDEN, gone.hud);
        assertFalse(gone.hud != Hud.HIDDEN);
        // Once only: a wait and a new start of the picture later bring no minimal HUD.
        at(9_000, PlaybackStatus.LOADING, 5_750);
        assertEquals(Hud.HIDDEN, at(12_000, PlaybackStatus.PLAYING, 5_750).hud);
    }

    /** Each wait is counted from its own beginning, not from the one before. */
    @Test public void aVideoThatRunsOutOfDataShowsItAfterHalfASecondEachTime() {
        at(0, PlaybackStatus.LOADING, 0);
        at(700, PlaybackStatus.PLAYING, 0);
        assertFalse(at(10_000, PlaybackStatus.LOADING, 9_300).waiting);
        assertFalse(at(10_250, PlaybackStatus.LOADING, 9_300).waiting);
        assertTrue(at(10_500, PlaybackStatus.LOADING, 9_300).waiting);
        assertFalse(at(10_750, PlaybackStatus.PLAYING, 9_300).waiting);
        assertFalse(at(20_000, PlaybackStatus.LOADING, 18_000).waiting);
    }

    /** Pause = full HUD, for as long as the pause lasts: here the viewer's, shown at once. */
    @Test public void aPausedVideoShowsTheFullHudForAsLongAsItIsPaused() {
        playingSinceZero();
        rules.asked(ViewerCommand.PAUSE, 7_300);
        Overlay paused = at(7_300, PlaybackStatus.PAUSED, 7_300);
        assertEquals(Hud.FULL, paused.hud);
        assertTrue(paused.hud != Hud.HIDDEN);
        assertTrue(paused.paused);
        assertFalse(paused.waiting);
        assertEquals("00:07", paused.played);
        assertEquals("00:45", paused.length);
        assertEquals(162, paused.thousandths);
        // Four minutes later its screen has heard of nothing new.
        assertEquals(paused, at(247_300, PlaybackStatus.PAUSED, 7_300));
        // An hour later it is still there: nothing takes it away but the video going on.
        Overlay still = at(3_607_300, PlaybackStatus.PAUSED, 7_300);
        assertEquals(Hud.FULL, still.hud);
        assertTrue(still.paused);
        assertEquals(paused.played, still.played);
        assertFalse("the one thing that changed: the device is left to sleep", still.awake);
    }

    /**
     * A pause the viewer did not ask for, its sender's: the full HUD once it lasted half a
     * second. An iPhone paused the video of X 8 to 20 ms before it took it back for the next,
     * and the full HUD rose each time, its button 43 px above that of the minimal HUD of the
     * next video (trial of 20 November 2026).
     */
    @Test public void aPauseOfTheSenderShowsTheFullHudOnceItLastedHalfASecond() {
        playingSinceZero();
        assertEquals(Hud.HIDDEN, at(7_000, PlaybackStatus.PAUSED, 7_000).hud);
        assertTrue("paused all the same", at(7_250, PlaybackStatus.PAUSED, 7_000).paused);
        assertEquals(Hud.HIDDEN, at(7_250, PlaybackStatus.PAUSED, 7_000).hud);
        assertEquals(Hud.HIDDEN, at(7_499, PlaybackStatus.PAUSED, 7_000).hud);
        assertEquals(Hud.FULL, at(7_500, PlaybackStatus.PAUSED, 7_000).hud);
        assertEquals("for as long as it lasts", Hud.FULL,
                at(600_000, PlaybackStatus.PAUSED, 7_000).hud);
    }

    /** The pauses of X before each video taken back, at the times of the journal. */
    @Test public void aPauseOfTheSenderJustBeforeItTakesTheVideoBackShowsNoHud() {
        for (long before : new long[] {8, 10, 20}) {
            OverlayRules fresh = new OverlayRules();
            fresh.at(0, PlaybackStatus.PLAYING, 0, LENGTH, null, false);
            fresh.at(5_000, PlaybackStatus.PLAYING, 5_000, LENGTH, null, false);
            assertEquals(before + " ms", Hud.HIDDEN,
                    fresh.at(5_001, PlaybackStatus.PAUSED, 5_000, LENGTH, null, false).hud);
            assertEquals(before + " ms", Hud.HIDDEN, fresh.at(5_001 + before,
                    PlaybackStatus.PAUSED, 5_000, LENGTH, null, false).hud);
        }
    }

    /** Over before half a second, the pause of the sender never shows the full HUD. */
    @Test public void aShortPauseOfTheSenderNeverShowsTheFullHud() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        at(7_250, PlaybackStatus.PAUSED, 7_000);
        assertEquals(Hud.HIDDEN, at(7_400, PlaybackStatus.PLAYING, 7_000).hud);
        assertEquals(Hud.HIDDEN, at(8_000, PlaybackStatus.PLAYING, 7_600).hud);
    }

    /** The pause of the viewer shows it at once, as it raised it when asked. */
    @Test public void aPauseOfTheViewerShowsTheFullHudAtOnce() {
        playingSinceZero();
        rules.asked(ViewerCommand.PLAY_PAUSE, 7_000);
        assertEquals(Hud.FULL, at(7_000, PlaybackStatus.PAUSED, 7_000).hud);
        assertEquals(Hud.FULL, at(600_000, PlaybackStatus.PAUSED, 7_000).hud);
    }

    /** Hidden by the viewer before half a second, the HUD of a pause of the sender stays so. */
    @Test public void theHudHiddenDuringAPauseOfTheSenderIsNotShownForIt() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        rules.asked(ViewerCommand.HIDE_HUD, 7_200);
        assertEquals(Hud.HIDDEN, at(7_500, PlaybackStatus.PAUSED, 7_000).hud);
        assertEquals(Hud.HIDDEN, at(60_000, PlaybackStatus.PAUSED, 7_000).hud);
    }

    /** A jump during a pause of the sender shows its minimal HUD, which goes after its time. */
    @Test public void aJumpDuringAPauseOfTheSenderKeepsTheRuleOfItsHud() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        rules.moved(7_100);
        assertEquals(Hud.MINIMAL, at(7_100, PlaybackStatus.PAUSED, 17_000).hud);
        assertEquals("the full HUD of the pause comes after half a second", Hud.FULL,
                at(7_500, PlaybackStatus.PAUSED, 17_000).hud);
    }

    /** Going on = full HUD, which goes 6.5 s later. */
    @Test public void theFullHudGoesSixAndAHalfSecondsAfterTheVideoPlaysAgain() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        Overlay resumed = at(60_000, PlaybackStatus.PLAYING, 7_000);
        assertEquals(Hud.FULL, resumed.hud);
        assertFalse("the sign of a pause goes at once", resumed.paused);
        assertEquals(Hud.FULL, at(66_499, PlaybackStatus.PLAYING, 13_499).hud);
        assertEquals(Hud.HIDDEN, at(66_500, PlaybackStatus.PLAYING, 13_500).hud);
        assertEquals(Hud.HIDDEN, at(90_000, PlaybackStatus.PLAYING, 37_000).hud);
    }

    /** A move with the HUD hidden, of the sender or of the viewer: the minimal HUD, 2 s. */
    @Test public void aMoveWithTheHudHiddenShowsTheMinimalHudWithThePlaceMovedTo() {
        playingSinceZero();
        assertFalse(at(5_000, PlaybackStatus.PLAYING, 5_000).hud != Hud.HIDDEN);
        rules.moved(5_000);
        Overlay moved = at(5_010, PlaybackStatus.PLAYING, 30_000);
        assertEquals(Hud.MINIMAL, moved.hud);
        assertFalse(moved.paused);
        assertEquals("00:30", moved.played);
        assertEquals(Hud.MINIMAL, at(6_999, PlaybackStatus.PLAYING, 31_999).hud);
        assertEquals(Hud.HIDDEN, at(7_000, PlaybackStatus.PLAYING, 32_000).hud);
    }

    /** One move after another: the minimal HUD counts from the last. */
    @Test public void eachMoveKeepsTheMinimalHudUpAnew() {
        playingSinceZero();
        rules.moved(3_000);
        at(3_000, PlaybackStatus.PLAYING, 10_000);
        rules.moved(4_500);
        at(4_500, PlaybackStatus.PLAYING, 20_000);
        assertEquals(Hud.MINIMAL, at(6_499, PlaybackStatus.PLAYING, 21_999).hud);
        assertEquals(Hud.HIDDEN, at(6_500, PlaybackStatus.PLAYING, 22_000).hud);
    }

    /** A move with the full HUD up keeps it full and counts its 6.5 s anew, as the reference layout. */
    @Test public void aMoveWithTheFullHudUpKeepsItFull() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        rules.moved(15_000);
        Overlay moved = at(15_000, PlaybackStatus.PLAYING, 25_000);
        assertEquals(Hud.FULL, moved.hud);
        assertEquals(Hud.FULL, at(21_499, PlaybackStatus.PLAYING, 31_499).hud);
        assertEquals(Hud.HIDDEN, at(21_500, PlaybackStatus.PLAYING, 31_500).hud);
    }

    /** The minimal HUD that has gone is gone, though nobody looked since: a move shows it anew. */
    @Test public void aMoveCountsTheHudAsItIsAtTheTimeOfTheMove() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        // Nobody looked between 16 s and 17 s; the full HUD went at 16.5 s.
        rules.moved(17_000);
        assertEquals(Hud.MINIMAL, at(17_000, PlaybackStatus.PLAYING, 27_000).hud);
    }

    /** Up or down with the HUD hidden, or a touch: the full HUD, 6.5 s after the last key. */
    @Test public void aKeyRaisesTheFullHudAndEachKeyKeepsItUpSixAndAHalfSecondsMore() {
        playingSinceZero();
        rules.raised(5_000);
        assertEquals(Hud.FULL, at(5_000, PlaybackStatus.PLAYING, 5_000).hud);
        rules.raised(9_000);
        assertEquals(Hud.FULL, at(15_499, PlaybackStatus.PLAYING, 15_499).hud);
        assertEquals(Hud.HIDDEN, at(15_500, PlaybackStatus.PLAYING, 15_500).hud);
    }

    /**
     * The orders of the viewer to play or to pause raise the full HUD by themselves; a
     * jump shows its HUD as a move, and stop leaves the video.
     */
    @Test public void theOrdersOfTheViewerToPlayOrToPauseRaiseTheFullHud() {
        for (ViewerCommand order : ViewerCommand.values()) {
            OverlayRules fresh = new OverlayRules();
            fresh.at(0, PlaybackStatus.PLAYING, 0, LENGTH, null, false);
            assertEquals(Hud.HIDDEN,
                    fresh.at(5_000, PlaybackStatus.PLAYING, 5_000, LENGTH, null, false).hud);
            fresh.asked(order, 5_000);
            boolean raises = order == ViewerCommand.SHOW_HUD || order == ViewerCommand.PLAY
                    || order == ViewerCommand.PAUSE || order == ViewerCommand.PLAY_PAUSE;
            assertEquals(order.name(), raises ? Hud.FULL : Hud.HIDDEN,
                    fresh.at(5_000, PlaybackStatus.PLAYING, 5_000, LENGTH, null, false).hud);
        }
    }

    /** The minimal HUD up: a key that raises the HUD makes it full. */
    @Test public void aKeyRaisesTheFullHudOverTheMinimalOne() {
        assertEquals(Hud.MINIMAL, at(0, PlaybackStatus.PLAYING, 0).hud);
        rules.raised(1_000);
        assertEquals(Hud.FULL, at(1_000, PlaybackStatus.PLAYING, 1_000).hud);
        assertEquals(Hud.FULL, at(7_499, PlaybackStatus.PLAYING, 7_499).hud);
        assertEquals(Hud.HIDDEN, at(7_500, PlaybackStatus.PLAYING, 7_500).hud);
    }

    /** Raised while the video still loads: no minimal HUD over it, and 6.5 s once it plays. */
    @Test public void aHudRaisedWhileTheVideoLoadsStaysUntilItPlaysAndThenSixAndAHalfSeconds() {
        at(0, PlaybackStatus.LOADING, 0);
        rules.raised(1_000);
        assertEquals(Hud.FULL, at(1_000, PlaybackStatus.LOADING, 0).hud);
        assertEquals(Hud.FULL, at(20_000, PlaybackStatus.LOADING, 0).hud);
        assertEquals(Hud.FULL, at(20_250, PlaybackStatus.PLAYING, 0).hud);
        assertEquals(Hud.FULL, at(26_749, PlaybackStatus.PLAYING, 6_499).hud);
        assertEquals(Hud.HIDDEN, at(26_750, PlaybackStatus.PLAYING, 6_500).hud);
    }

    /**
     * The arrow of the HUD hides it, paused or not; a pause it hides stays without it,
     * and the video that goes on shows it again.
     */
    @Test public void theViewerHidesTheHudEvenWhileTheVideoIsPaused() {
        playingSinceZero();
        rules.raised(5_000);
        rules.hidden();
        assertEquals(Hud.HIDDEN, at(5_100, PlaybackStatus.PLAYING, 5_100).hud);
        rules.asked(ViewerCommand.PAUSE, 8_000);
        assertEquals(Hud.FULL, at(8_000, PlaybackStatus.PAUSED, 8_000).hud);
        rules.hidden();
        Overlay hidden = at(8_100, PlaybackStatus.PAUSED, 8_000);
        assertEquals(Hud.HIDDEN, hidden.hud);
        assertTrue("the video is paused all the same", hidden.paused);
        assertEquals(Hud.HIDDEN, at(100_000, PlaybackStatus.PAUSED, 8_000).hud);
        assertEquals(Hud.FULL, at(100_250, PlaybackStatus.PLAYING, 8_000).hud);
    }

    /**
     * A move to what is not loaded: the HUD stays while the video waits, with the sign of
     * it, and has what was left of its 2 s once the video plays again: 1.5 s. The video
     * reads as playing when the move is asked and for half a second after, as it does with
     * the player of the app, and only then as waiting.
     */
    @Test public void aMoveThatWaitsForDataKeepsItsHudUntilTheVideoPlaysAgain() {
        playingSinceZero();
        rules.moved(3_000);
        assertEquals(Hud.MINIMAL, at(3_000, PlaybackStatus.PLAYING, 30_000).hud);
        assertEquals(Hud.MINIMAL, at(3_250, PlaybackStatus.PLAYING, 30_000).hud);
        assertEquals(Hud.MINIMAL, at(3_500, PlaybackStatus.LOADING, 30_000).hud);
        assertEquals("the HUD outlasts its time while the video waits",
                Hud.MINIMAL, at(9_000, PlaybackStatus.LOADING, 30_000).hud);
        Overlay waits = at(20_000, PlaybackStatus.LOADING, 30_000);
        assertEquals(Hud.MINIMAL, waits.hud);
        assertTrue(waits.waiting);
        assertEquals(Hud.MINIMAL, at(20_100, PlaybackStatus.PLAYING, 30_000).hud);
        assertEquals(Hud.MINIMAL, at(21_599, PlaybackStatus.PLAYING, 31_499).hud);
        assertEquals(Hud.HIDDEN, at(21_600, PlaybackStatus.PLAYING, 31_500).hud);
    }

    /**
     * The same for a video that runs out of data 3 s after it was paused and went on: the
     * full HUD has the 3.5 s it had left once the video plays again.
     */
    @Test public void aWaitThatBeginsWhileTheHudIsUpHoldsItUntilTheVideoPlaysAgain() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        at(10_000, PlaybackStatus.PLAYING, 7_000);
        assertEquals(Hud.FULL, at(13_000, PlaybackStatus.LOADING, 10_000).hud);
        assertEquals(Hud.FULL, at(30_000, PlaybackStatus.LOADING, 10_000).hud);
        assertEquals(Hud.FULL, at(30_500, PlaybackStatus.PLAYING, 10_000).hud);
        assertEquals(Hud.FULL, at(33_999, PlaybackStatus.PLAYING, 13_499).hud);
        assertEquals(Hud.HIDDEN, at(34_000, PlaybackStatus.PLAYING, 13_500).hud);
    }

    /**
     * A key pressed during a wait that already holds the full HUD gives it all its time
     * again: 6.5 s once the video plays, not what it had left when the wait began plus the
     * wait until the key.
     */
    @Test public void aKeyDuringAWaitThatHoldsTheFullHudGivesItAllItsTimeOnceTheVideoPlays() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        assertEquals(Hud.FULL, at(13_000, PlaybackStatus.LOADING, 13_000).hud);
        rules.asked(ViewerCommand.SHOW_HUD, 20_000);
        assertEquals(Hud.FULL, at(20_000, PlaybackStatus.LOADING, 13_000).hud);
        assertEquals(Hud.FULL, at(30_000, PlaybackStatus.PLAYING, 13_000).hud);
        assertEquals(Hud.FULL, at(36_499, PlaybackStatus.PLAYING, 19_499).hud);
        assertEquals(Hud.HIDDEN, at(36_500, PlaybackStatus.PLAYING, 19_500).hud);
    }

    /** The same for a move during a wait that holds the minimal HUD: its 2 s once it plays. */
    @Test public void aMoveDuringAWaitThatHoldsTheMinimalHudGivesItAllItsTimeOnceTheVideoPlays() {
        playingSinceZero();
        rules.moved(10_000);
        assertEquals(Hud.MINIMAL, at(10_000, PlaybackStatus.PLAYING, 20_000).hud);
        assertEquals(Hud.MINIMAL, at(11_000, PlaybackStatus.LOADING, 20_000).hud);
        rules.moved(20_000);
        assertEquals(Hud.MINIMAL, at(20_000, PlaybackStatus.LOADING, 30_000).hud);
        assertEquals(Hud.MINIMAL, at(30_000, PlaybackStatus.PLAYING, 30_000).hud);
        assertEquals(Hud.MINIMAL, at(31_999, PlaybackStatus.PLAYING, 31_999).hud);
        assertEquals(Hud.HIDDEN, at(32_000, PlaybackStatus.PLAYING, 32_000).hud);
    }

    /**
     * A wait takes none of the HUD's time and gives none more: the HUD has after it what it
     * had before, counted while the video plays. A player that waits a moment every few
     * seconds never keeps the HUD up.
     */
    @Test public void aShortWaitKeepsTheTimeOfTheFullHud() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        assertEquals(Hud.FULL, at(13_000, PlaybackStatus.LOADING, 13_000).hud);
        assertEquals(Hud.FULL, at(13_010, PlaybackStatus.PLAYING, 13_000).hud);
        assertEquals(Hud.FULL, at(16_509, PlaybackStatus.PLAYING, 16_499).hud);
        assertEquals(Hud.HIDDEN, at(16_510, PlaybackStatus.PLAYING, 16_500).hud);
    }

    @Test public void aShortWaitKeepsTheTimeOfTheMinimalHudAVideoStartsWith() {
        assertEquals(Hud.MINIMAL, at(0, PlaybackStatus.PLAYING, 0).hud);
        assertEquals(Hud.MINIMAL, at(500, PlaybackStatus.LOADING, 500).hud);
        assertEquals(Hud.MINIMAL, at(510, PlaybackStatus.PLAYING, 500).hud);
        assertEquals(Hud.MINIMAL, at(2_009, PlaybackStatus.PLAYING, 1_999).hud);
        assertEquals(Hud.HIDDEN, at(2_010, PlaybackStatus.PLAYING, 2_000).hud);
    }

    /**
     * A network slower than the video: 3.7 s of play, then 3.4 s of wait, again and
     * again. Each wait gave the HUD its 6.5 s anew, and it never went; it has 6.5 s of
     * play, and goes in the second stretch of play.
     */
    @Test public void aPlayerSlowerThanItsVideoLetsTheHudGo() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        assertEquals(Hud.FULL, at(13_500, PlaybackStatus.LOADING, 13_500).hud);
        assertEquals(Hud.FULL, at(16_900, PlaybackStatus.PLAYING, 13_500).hud);
        assertEquals(Hud.FULL, at(19_899, PlaybackStatus.PLAYING, 16_499).hud);
        assertEquals(Hud.HIDDEN, at(19_900, PlaybackStatus.PLAYING, 16_500).hud);
        long position = 17_200;
        for (long waits = 20_600; waits < 300_000; waits += 7_100) {
            at(waits, PlaybackStatus.LOADING, position);
            at(waits + 3_400, PlaybackStatus.PLAYING, position);
            position += 3_700;
        }
        assertEquals(Hud.HIDDEN, at(300_000, PlaybackStatus.PLAYING, position).hud);
    }

    @Test public void aWaitOfAMomentEveryFewSecondsLetsTheHudGo() {
        playingSinceZero();
        rules.raised(10_000);
        at(10_000, PlaybackStatus.PLAYING, 10_000);
        for (long waits = 12_000; waits < 120_000; waits += 5_000) {
            at(waits, PlaybackStatus.LOADING, waits);
            at(waits + 250, PlaybackStatus.PLAYING, waits);
        }
        assertEquals(Hud.HIDDEN, at(120_000, PlaybackStatus.PLAYING, 120_000).hud);
    }

    /** A video that goes on into what is not loaded: the full HUD from when it plays. */
    @Test public void aVideoThatGoesOnIntoAWaitShowsTheFullHudOnceItPlays() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        assertEquals(Hud.FULL, at(10_000, PlaybackStatus.LOADING, 7_000).hud);
        assertEquals(Hud.FULL, at(40_000, PlaybackStatus.PLAYING, 7_000).hud);
        assertEquals(Hud.FULL, at(46_499, PlaybackStatus.PLAYING, 13_499).hud);
        assertEquals(Hud.HIDDEN, at(46_500, PlaybackStatus.PLAYING, 13_500).hud);
    }

    /** A wait brings no HUD by itself: only the sign of a wait says it. */
    @Test public void aWaitThatBeginsOnceTheHudIsGoneShowsNoHud() {
        playingSinceZero();
        rules.moved(3_000);
        at(3_000, PlaybackStatus.PLAYING, 30_000);
        assertFalse(at(5_000, PlaybackStatus.PLAYING, 32_000).hud != Hud.HIDDEN);
        assertFalse(at(5_250, PlaybackStatus.LOADING, 32_250).hud != Hud.HIDDEN);
        Overlay waits = at(9_000, PlaybackStatus.LOADING, 32_250);
        assertTrue(waits.waiting);
        assertEquals(Hud.HIDDEN, waits.hud);
        assertFalse(at(9_250, PlaybackStatus.PLAYING, 32_250).hud != Hud.HIDDEN);
    }

    @Test public void aMoveWhilePausedKeepsThePauseAndTheFullHud() {
        playingSinceZero();
        at(7_000, PlaybackStatus.PAUSED, 7_000);
        rules.moved(8_000);
        Overlay moved = at(8_000, PlaybackStatus.PAUSED, 40_000);
        assertEquals(Hud.FULL, moved.hud);
        assertTrue(moved.paused);
        assertEquals("00:40", moved.played);
        assertEquals(Hud.FULL, at(60_000, PlaybackStatus.PAUSED, 40_000).hud);
    }

    /**
     * A pause whose HUD the viewer hid: a move shows the minimal HUD for its 2 s and no
     * more, as in the reference layout; only the full HUD stays for as long as the pause.
     */
    @Test public void aMoveInAPauseWithoutItsHudShowsTheMinimalHudForTwoSeconds() {
        playingSinceZero();
        rules.asked(ViewerCommand.PAUSE, 6_000);
        assertEquals(Hud.FULL, at(6_000, PlaybackStatus.PAUSED, 6_000).hud);
        rules.hidden();
        assertEquals(Hud.HIDDEN, at(6_100, PlaybackStatus.PAUSED, 6_000).hud);
        rules.moved(7_000);
        Overlay moved = at(7_000, PlaybackStatus.PAUSED, 30_000);
        assertEquals(Hud.MINIMAL, moved.hud);
        assertTrue(moved.paused);
        assertEquals(Hud.MINIMAL, at(8_999, PlaybackStatus.PAUSED, 30_000).hud);
        Overlay gone = at(9_000, PlaybackStatus.PAUSED, 30_000);
        assertEquals(Hud.HIDDEN, gone.hud);
        assertTrue("the video is paused all the same", gone.paused);
        assertEquals(Hud.HIDDEN, at(600_000, PlaybackStatus.PAUSED, 30_000).hud);
    }

    /** A video asked for at speed 0 is paused from its first moment: it says so. */
    @Test public void aVideoThatStartsPausedShowsTheFullHudOnceItIsLoaded() {
        assertFalse(at(0, PlaybackStatus.LOADING, 0).hud != Hud.HIDDEN);
        // Asked for paused by its sender: the full HUD once the pause lasted half a second.
        assertEquals(Hud.HIDDEN, at(300, PlaybackStatus.PAUSED, 0).hud);
        Overlay loaded = at(800, PlaybackStatus.PAUSED, 0);
        assertEquals(Hud.FULL, loaded.hud);
        assertTrue(loaded.paused);
        // It goes on: the full HUD for 6.5 s, and no minimal HUD after it.
        assertEquals(Hud.FULL, at(5_000, PlaybackStatus.PLAYING, 0).hud);
        assertEquals(Hud.HIDDEN, at(11_500, PlaybackStatus.PLAYING, 6_500).hud);
    }

    @Test public void aStreamWithoutEndHasNoLengthAndNoProgress() {
        Overlay live = rules.at(0, PlaybackStatus.PAUSED, 125_000, 0, null, false);
        assertTrue(live.live());
        assertNull(live.length);
        assertEquals("02:05", live.played);
        assertEquals(0, live.thousandths);
        assertFalse(at(0, PlaybackStatus.PAUSED, 0).live());
    }

    /**
     * A stream without end has the HUD of any video, minimal at its start and after a
     * move, full over a pause, and nothing of its line is ever played, wherever it is.
     */
    @Test public void aStreamWithoutEndHasTheHudOfAVideoWithNothingOfItsLinePlayed() {
        assertEquals(Hud.HIDDEN, live(0, PlaybackStatus.LOADING, 0).hud);
        Overlay starts = live(800, PlaybackStatus.PLAYING, 0);
        assertTrue(starts.live());
        assertEquals(Hud.MINIMAL, starts.videoHudState());
        assertEquals(0, starts.thousandths);
        assertEquals(Hud.HIDDEN, live(2_800, PlaybackStatus.PLAYING, 2_000).hud);
        rules.asked(ViewerCommand.PAUSE, 10_000);
        Overlay paused = live(10_000, PlaybackStatus.PAUSED, 3_661_000);
        assertEquals(Hud.FULL, paused.videoHudState());
        assertTrue(paused.live());
        assertEquals("1:01:01", paused.played);
        assertEquals(0, paused.thousandths);
        Overlay goesOn = live(20_000, PlaybackStatus.PLAYING, 3_661_000);
        assertEquals(Hud.FULL, goesOn.videoHudState());
        assertEquals(Hud.HIDDEN, live(26_500, PlaybackStatus.PLAYING, 3_667_500).hud);
        rules.moved(30_000);
        Overlay moved = live(30_000, PlaybackStatus.PLAYING, 3_681_000);
        assertEquals(Hud.MINIMAL, moved.videoHudState());
        assertEquals(0, moved.thousandths);
        assertTrue(moved.live());
        assertEquals(Hud.HIDDEN, live(32_000, PlaybackStatus.PLAYING, 3_683_000).hud);
    }

    private Overlay live(long nowMs, PlaybackStatus status, long positionMs) {
        return rules.at(nowMs, status, positionMs, 0, null, false);
    }

    /**
     * The sign of a wait and the words of the network stand in the middle of the screen,
     * where a long title of the full HUD reaches on a television: the title gives way to
     * them while they show, and the rest of the HUD stays.
     */
    @Test public void theTitleOfTheHudGivesWayToTheSignOfAWaitAndToTheWordsOfTheNetwork() {
        String title = "Big Buck Bunny";
        assertEquals(title, rules.at(0, PlaybackStatus.PAUSED, 0, LENGTH, title, false)
                .hudTitle());
        assertEquals("not yet said to wait", title,
                rules.at(1_000, PlaybackStatus.LOADING, 0, LENGTH, title, false).hudTitle());
        Overlay waits = rules.at(1_500, PlaybackStatus.LOADING, 0, LENGTH, title, false);
        assertTrue(waits.waiting);
        assertEquals(Hud.FULL, waits.videoHudState());
        assertNull(waits.hudTitle());
        assertEquals(title, waits.title);
        Overlay network = rules.awaiting(true)
                .at(2_000, PlaybackStatus.PAUSED, 0, LENGTH, title, false);
        assertTrue(network.network);
        assertFalse(network.waiting);
        assertEquals(Hud.FULL, network.videoHudState());
        assertNull(network.hudTitle());
        assertEquals(title, rules.awaiting(false)
                .at(2_500, PlaybackStatus.PAUSED, 0, LENGTH, title, false).hudTitle());
    }

    @Test public void theTitleIsTheOneTheMediaCarriesOrNone() {
        assertEquals("Big Buck Bunny",
                rules.at(0, PlaybackStatus.PAUSED, 0, LENGTH, "  Big Buck Bunny ", false).title);
        assertNull(rules.at(0, PlaybackStatus.PAUSED, 0, LENGTH, null, false).title);
        assertNull(rules.at(0, PlaybackStatus.PAUSED, 0, LENGTH, "   ", false).title);
    }

    /** The screen is told of a change only: two looks that read the same are equal. */
    @Test public void whatReadsTheSameIsEqual() {
        at(0, PlaybackStatus.PLAYING, 0);
        rules.asked(ViewerCommand.PAUSE, 1_000);
        at(1_000, PlaybackStatus.PAUSED, 7_000);
        assertEquals(at(1_250, PlaybackStatus.PAUSED, 7_000),
                at(1_500, PlaybackStatus.PAUSED, 7_000));
        assertFalse(at(1_750, PlaybackStatus.PAUSED, 7_000)
                .equals(at(2_000, PlaybackStatus.PAUSED, 8_000)));
        Overlay full = at(2_000, PlaybackStatus.PAUSED, 8_000);
        rules.hidden();
        Overlay hidden = at(2_000, PlaybackStatus.PAUSED, 8_000);
        assertFalse("a screen is told when the HUD goes", full.equals(hidden));
        assertTrue(full.toString(), full.toString().contains("full HUD"));
        assertFalse(hidden.toString(), hidden.toString().contains("HUD"));
    }

    /** The words stand for as long as the network is waited for, whatever the video does. */
    @Test public void aVideoThatWaitsForItsNetworkSaysSoUntilItNoLongerDoes() {
        assertFalse(at(0, PlaybackStatus.PLAYING, 0).network);
        Overlay lost = rules.awaiting(true).at(12_000, PlaybackStatus.LOADING, 12_000, LENGTH,
                null, false);
        assertTrue("said at once, before the sign of a wait", lost.network);
        assertFalse(lost.waiting);
        assertTrue(rules.awaiting(true).at(12_500, PlaybackStatus.LOADING, 12_000, LENGTH,
                null, false).waiting);
        // Paused meanwhile: the sign of a wait goes, the words stay.
        Overlay paused = rules.awaiting(true).at(20_000, PlaybackStatus.PAUSED, 12_000,
                LENGTH, null, false);
        assertTrue(paused.network);
        assertTrue(paused.paused);
        assertFalse(paused.waiting);
        Overlay back = rules.awaiting(false).at(21_000, PlaybackStatus.PAUSED, 12_000,
                LENGTH, null, false);
        assertFalse(back.network);
        assertFalse("a screen is told when the words go", paused.equals(back));
        assertTrue(lost.toString(), lost.toString().contains("without its network"));
    }

    /** When is the rule of {@link WakefulnessTest}; here, that the screen is told. */
    @Test public void theScreenIsToldWhenAPausedVideoNoLongerKeepsTheDeviceAwake() {
        assertTrue(at(0, PlaybackStatus.PLAYING, 0).awake);
        Overlay paused = at(7_000, PlaybackStatus.PAUSED, 7_000);
        assertTrue(paused.awake);
        Overlay left = at(7_000 + Wakefulness.PAUSED_MS, PlaybackStatus.PAUSED, 7_000);
        assertFalse(left.awake);
        assertFalse("a change the screen hears of", paused.equals(left));
        assertTrue(left.hud != Hud.HIDDEN);
        assertTrue(left.toString(), left.toString().endsWith("the device left to sleep"));
        assertTrue(at(7_250 + Wakefulness.PAUSED_MS, PlaybackStatus.PLAYING, 7_000).awake);

        // A move during the pause, of its sender or of its viewer, starts the time anew.
        at(1_000_000, PlaybackStatus.PAUSED, 7_000);
        rules.moved(1_200_000);
        at(1_200_000, PlaybackStatus.PAUSED, 20_000);
        assertTrue(at(1_200_000 + Wakefulness.PAUSED_MS - 1, PlaybackStatus.PAUSED, 20_000).awake);
        assertFalse(at(1_200_000 + Wakefulness.PAUSED_MS, PlaybackStatus.PAUSED, 20_000).awake);

        OverlayRules trial = new OverlayRules(20_000);
        assertTrue(trial.at(0, PlaybackStatus.PAUSED, 0, LENGTH, null, false).awake);
        assertFalse(trial.at(20_000, PlaybackStatus.PAUSED, 0, LENGTH, null, false).awake);
    }

    /**
     * A sound has no picture for its HUD to hide: the HUD of a sound is full for as long
     * as it plays, and its card says its times.
     */
    @Test public void aSoundWithoutPicturesKeepsItsFullHudUpWhileItPlays() {
        Overlay playing = song(0, PlaybackStatus.PLAYING, 0, true);
        assertTrue(playing.sound);
        assertEquals(Hud.FULL, playing.hud);
        assertTrue(playing.hud != Hud.HIDDEN);
        assertEquals("a sound has no HUD of a video", Hud.HIDDEN, playing.videoHudState());
        assertNotEquals(Hud.FULL, playing.videoHudState());
        assertNotEquals(Hud.MINIMAL, playing.videoHudState());
        assertFalse(playing.paused);
        Overlay later = song(90_000, PlaybackStatus.PLAYING, 90_000, true);
        assertEquals(Hud.FULL, later.hud);
        assertEquals("the times of a sound", "1:30", later.played);
        assertEquals("3:20", later.length);
        assertEquals(450, later.thousandths);
        assertTrue(song(91_000, PlaybackStatus.PAUSED, 91_000, true).paused);
        // Pictures after all: it is a video like any other from then on.
        Overlay pictured = song(200_000, PlaybackStatus.PLAYING, 95_000, false);
        assertFalse(pictured.sound);
        assertEquals("it was paused a moment ago", Hud.FULL, pictured.hud);
        assertNotEquals(Hud.HIDDEN, pictured.videoHudState());
        assertEquals(Hud.FULL, pictured.videoHudState());
        assertNotEquals(Hud.MINIMAL, pictured.videoHudState());
        Overlay bare = song(206_500, PlaybackStatus.PLAYING, 101_500, false);
        assertEquals(Hud.HIDDEN, bare.hud);
        assertEquals(Hud.HIDDEN, bare.videoHudState());
    }

    /**
     * A video that loads shows the ring in the middle (state 21); once it played, a wait for
     * data shows the small ring in the corner, and leaves the middle of the picture alone
     * (state 26). Paused and played again, it is a video that started all the same.
     */
    @Test public void aWaitInTheCourseOfAVideoStandsInTheCorner() {
        at(0, PlaybackStatus.LOADING, 0);
        assertTrue(at(600, PlaybackStatus.LOADING, 0).waitInTheMiddle());
        assertFalse(at(700, PlaybackStatus.LOADING, 0).waitInTheCorner());
        at(1_000, PlaybackStatus.PLAYING, 0);
        at(5_000, PlaybackStatus.LOADING, 4_000);
        Overlay stalled = at(5_600, PlaybackStatus.LOADING, 4_000);
        assertTrue(stalled.waitInTheCorner());
        assertFalse(stalled.waitInTheMiddle());
        at(6_000, PlaybackStatus.PAUSED, 4_000);
        at(7_000, PlaybackStatus.LOADING, 4_000);
        assertTrue(at(7_600, PlaybackStatus.LOADING, 4_000).waitInTheCorner());
    }

    /**
     * The message of a lost network takes the place of either ring; a sound without
     * pictures shows neither, nor the message: its card says both.
     */
    @Test public void theMessageAndTheSoundTakeThePlaceOfTheRings() {
        rules.awaiting(true);
        at(0, PlaybackStatus.LOADING, 0);
        Overlay lost = at(600, PlaybackStatus.LOADING, 0);
        assertTrue(lost.waiting);
        assertTrue(lost.networkMessage());
        assertFalse(lost.waitInTheMiddle());
        rules.awaiting(false);
        at(1_000, PlaybackStatus.PLAYING, 0);
        rules.awaiting(true);
        at(2_000, PlaybackStatus.LOADING, 1_000);
        lost = at(2_600, PlaybackStatus.LOADING, 1_000);
        assertTrue(lost.networkMessage());
        assertFalse(lost.waitInTheCorner());

        OverlayRules sound = new OverlayRules().awaiting(true);
        sound.at(0, PlaybackStatus.LOADING, 0, 200_000, null, true);
        Overlay silent = sound.at(600, PlaybackStatus.LOADING, 0, 200_000, null, true);
        assertTrue(silent.waiting);
        assertFalse(silent.networkMessage());
        assertFalse(silent.waitInTheMiddle());
        assertFalse(silent.waitInTheCorner());
    }

    /**
     * What the captions keep clear of and what the HUD of a video draws: its minimal HUD or
     * its full one, and none over a sound, whose HUD is full and yet is its card.
     */
    @Test public void theHudOfAVideoIsMinimalOrFullAndNoneOverASound() {
        assertEquals(Hud.MINIMAL, at(0, PlaybackStatus.PLAYING, 0).videoHudState());
        assertEquals(Hud.HIDDEN, at(OverlayRules.MINIMAL_MS, PlaybackStatus.PLAYING, 2_000)
                .videoHudState());
        rules.asked(ViewerCommand.PAUSE, 3_000);
        assertEquals(Hud.FULL, at(3_000, PlaybackStatus.PAUSED, 3_000).videoHudState());
        Overlay sound = song(0, PlaybackStatus.PLAYING, 0, true);
        assertEquals(Hud.FULL, sound.hud);
        assertEquals("a sound has no HUD of a video", Hud.HIDDEN, sound.videoHudState());
        rules.asked(ViewerCommand.PAUSE, 200_000);
        assertEquals("pictures after all, paused", Hud.FULL,
                song(200_000, PlaybackStatus.PAUSED, 95_000, false).videoHudState());
    }

    private Overlay song(long nowMs, PlaybackStatus status, long positionMs, boolean sound) {
        return rules.at(nowMs, status, positionMs, 200_000, "Sinnerman", sound);
    }

    /**
     * The HUD says which tracks play as the player last told them, and nothing before; a
     * change of them is a change of what is over the video, which its screen is told of.
     */
    @Test public void theTracksThatPlayAreSaidAsThePlayerLastToldThem() {
        Overlay before = at(0, PlaybackStatus.PAUSED, 0);
        assertEquals(HudTracks.UNKNOWN, before.tracks);
        HudTracks played = HudTracks.UNKNOWN.withSound(new SoundTrack("en", "English", true))
                .withoutCaptions();
        Overlay told = rules.playing(played).at(250, PlaybackStatus.PAUSED, 0, LENGTH, null,
                false);
        assertEquals(played, told.tracks);
        assertFalse("the screen is told of the change", before.equals(told));
        assertEquals("kept until the player tells others", played,
                at(500, PlaybackStatus.PAUSED, 0).tracks);
    }
}
