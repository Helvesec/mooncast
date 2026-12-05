package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Why a screen is seen no longer, from what Android says of a screen it stops. */
public class ScreenStopTest {
    @Test public void aScreenStoppedWithoutAWordWasTakenByTheDevice() {
        // Seen on the bench: the device sleeps, or its screen saver starts.
        assertEquals(ScreenStop.DEVICE_TOOK_IT, ScreenStop.of(false, false, false));
    }

    @Test public void backAndHomeAreTheViewerLeaving() {
        // The screen is closing.
        assertEquals(ScreenStop.VIEWER_LEFT, ScreenStop.of(false, true, false));
        // Home, or another screen opened over it: Android said so before the stop.
        assertEquals(ScreenStop.VIEWER_LEFT, ScreenStop.of(false, false, true));
        assertEquals(ScreenStop.VIEWER_LEFT, ScreenStop.of(false, true, true));
    }

    /** The journal distinguishes a closed screen from other departures. */
    @Test public void theJournalSaysHowTheScreenWasLeft() {
        assertEquals("closed", ScreenStop.VIEWER_LEFT.said(true));
        assertEquals("left with Home, or for another screen", ScreenStop.VIEWER_LEFT.said(false));
        assertEquals("taken by the device", ScreenStop.DEVICE_TOOK_IT.said(false));
        assertEquals("closed, what it showed being over", ScreenStop.MEDIA_OVER.said(true));
    }

    @Test public void aScreenThatClosesBecauseItsMediaIsOverWasLeftByNobody() {
        assertEquals(ScreenStop.MEDIA_OVER, ScreenStop.of(true, true, false));
        assertEquals(ScreenStop.MEDIA_OVER, ScreenStop.of(true, true, true));
        assertEquals(ScreenStop.MEDIA_OVER, ScreenStop.of(true, false, false));
    }

    /**
     * Seen on the bench: a paused video whose device slept was told to go on, asked for
     * its screen, played 0.3 s on it while the device was still asleep, and was ended
     * when Android stopped that screen again.
     */
    @Test public void aScreenTheDeviceTookIsNotUpAgainWhileTheDeviceSleeps() {
        assertTrue(ScreenStop.startedUnseen(true, false));
        // Awake, and under a screen saver, which Android also calls awake: it is seen.
        assertFalse(ScreenStop.startedUnseen(true, true));
    }

    /** As before: the screen of what a sender hands over is up as soon as it starts. */
    @Test public void aScreenTheDeviceDidNotTakeIsUpWheneverItStarts() {
        assertFalse(ScreenStop.startedUnseen(false, true));
        assertFalse(ScreenStop.startedUnseen(false, false));
    }

    /**
     * A session whose sender handed over a video waits under it. Home leaves both; a screen
     * that closes and the end of the video return to the session.
     */
    @Test public void homeLeavesTheSessionUnderAndAScreenThatClosesReturnsToIt() {
        assertTrue("Home", ScreenStop.of(false, false, true).leavesTheSessionUnder(false, false));
        assertTrue("Home over a paused video",
                ScreenStop.of(false, false, true).leavesTheSessionUnder(false, true));
        assertFalse("closing", ScreenStop.of(false, true, false).leavesTheSessionUnder(true, false));
        assertFalse("closing after a word of leaving",
                ScreenStop.of(false, true, true).leavesTheSessionUnder(true, false));
        assertFalse("the end of the video",
                ScreenStop.of(true, true, false).leavesTheSessionUnder(true, false));
        assertFalse(ScreenStop.of(true, false, false).leavesTheSessionUnder(false, false));
    }

    /**
     * The media screen opens as a move of nobody, and the music screen under it hears of
     * no viewer leaving: Home on a photo over the music left it waiting, and it came back
     * in front of where the viewer went with the next sound. Home leaves it; a screen that closes, the end of what was shown and a device that
     * sleeps do not.
     */
    @Test public void homeLeavesTheMusicUnderAndNothingElseDoes() {
        assertTrue("Home", ScreenStop.of(false, false, true).leavesTheMusicUnder(false));
        assertFalse("closing", ScreenStop.of(false, true, false).leavesTheMusicUnder(true));
        assertFalse("closing after a word of leaving",
                ScreenStop.of(false, true, true).leavesTheMusicUnder(true));
        assertFalse("the end of what was shown",
                ScreenStop.of(true, true, true).leavesTheMusicUnder(true));
        assertFalse(ScreenStop.of(true, false, false).leavesTheMusicUnder(false));
        assertFalse("a device that sleeps",
                ScreenStop.of(false, false, false).leavesTheMusicUnder(false));
    }

    /**
     * Where the screen kept for a paused video met the session kept under a video: the
     * device that sleeps under a paused video takes nothing from either, and both are
     * there when it is awake. Under a video that plays, or a photo, it leaves both.
     */
    @Test public void aDeviceThatSleepsLeavesTheSessionUnderOnlyWhatDoesNotStay() {
        ScreenStop taken = ScreenStop.of(false, false, false);
        assertFalse("a paused video stays", taken.leavesTheSessionUnder(false, true));
        assertTrue("anything else ends", taken.leavesTheSessionUnder(false, false));
    }
}
