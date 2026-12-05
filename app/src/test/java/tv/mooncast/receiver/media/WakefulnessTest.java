package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.mooncast.receiver.airplay.PlaybackStatus;

/** When the screen of a video keeps its device awake: the rule, by its clock. */
public class WakefulnessTest {
    private final Wakefulness rule = new Wakefulness();

    @Test public void aVideoThatLoadsWaitsOrPlaysKeepsItsDeviceAwakeHoweverLong() {
        assertTrue(rule.at(0, PlaybackStatus.LOADING));
        assertTrue(rule.at(30_000, PlaybackStatus.LOADING));
        assertTrue(rule.at(31_000, PlaybackStatus.PLAYING));
        assertTrue(rule.at(3 * 3_600_000L, PlaybackStatus.PLAYING));
        assertTrue(rule.at(3 * 3_600_000L + 1, PlaybackStatus.LOADING));
        assertTrue(rule.at(4 * 3_600_000L, PlaybackStatus.LOADING));
    }

    @Test public void aPausedVideoKeepsItsDeviceAwakeForFiveMinutesAndNoLonger() {
        assertEquals(300_000, Wakefulness.PAUSED_MS);
        rule.at(0, PlaybackStatus.PLAYING);
        assertTrue(rule.at(10_000, PlaybackStatus.PAUSED));
        assertTrue(rule.at(10_000 + 299_999, PlaybackStatus.PAUSED));
        assertFalse(rule.at(10_000 + 300_000, PlaybackStatus.PAUSED));
        assertFalse(rule.at(10_000 + 8 * 3_600_000L, PlaybackStatus.PAUSED));
    }

    @Test public void theVideoThatGoesOnKeepsItsDeviceAwakeAgainAtOnce() {
        rule.at(0, PlaybackStatus.PAUSED);
        assertFalse(rule.at(400_000, PlaybackStatus.PAUSED));
        assertTrue(rule.at(400_250, PlaybackStatus.PLAYING));
        // The next pause has five minutes of its own.
        assertTrue(rule.at(500_000, PlaybackStatus.PAUSED));
        assertTrue(rule.at(799_999, PlaybackStatus.PAUSED));
        assertFalse(rule.at(800_000, PlaybackStatus.PAUSED));
    }

    /** Asked to go on, it loads or waits before it plays: awake from that moment. */
    @Test public void aVideoThatWaitsForDataAfterALongPauseKeepsItsDeviceAwake() {
        rule.at(0, PlaybackStatus.PAUSED);
        assertFalse(rule.at(600_000, PlaybackStatus.PAUSED));
        assertTrue(rule.at(600_100, PlaybackStatus.LOADING));
    }

    /** Whoever moves a paused video is there to look at it. */
    @Test public void aMoveDuringThePauseStartsTheFiveMinutesAnew() {
        rule.at(0, PlaybackStatus.PAUSED);
        assertTrue(rule.at(200_000, PlaybackStatus.PAUSED));
        rule.moved();
        assertTrue(rule.at(250_000, PlaybackStatus.PAUSED));
        assertTrue(rule.at(250_000 + 299_999, PlaybackStatus.PAUSED));
        assertFalse(rule.at(250_000 + 300_000, PlaybackStatus.PAUSED));
        // One that comes once the device was let go keeps it awake again.
        rule.moved();
        assertTrue(rule.at(900_000, PlaybackStatus.PAUSED));
        // A move of a video that plays changes nothing.
        rule.at(900_500, PlaybackStatus.PLAYING);
        rule.moved();
        assertTrue(rule.at(901_000, PlaybackStatus.PLAYING));
        assertTrue(rule.at(902_000, PlaybackStatus.PAUSED));
        assertFalse(rule.at(902_000 + 300_000, PlaybackStatus.PAUSED));
    }

    @Test public void aTrialMayAskForAShorterPause() {
        Wakefulness trial = new Wakefulness(20_000);
        assertTrue(trial.at(0, PlaybackStatus.PAUSED));
        assertTrue(trial.at(19_999, PlaybackStatus.PAUSED));
        assertFalse(trial.at(20_000, PlaybackStatus.PAUSED));
        // One that asks for nothing has the rule.
        Wakefulness unasked = new Wakefulness(Wakefulness.BY_RULE);
        unasked.at(0, PlaybackStatus.PAUSED);
        assertTrue(unasked.at(299_999, PlaybackStatus.PAUSED));
        assertFalse(unasked.at(300_000, PlaybackStatus.PAUSED));
    }
}
