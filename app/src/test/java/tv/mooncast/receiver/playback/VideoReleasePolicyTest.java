package tv.mooncast.receiver.playback;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import tv.mooncast.receiver.playback.VideoReleasePolicy.Action;
import tv.mooncast.receiver.playback.VideoReleasePolicy.Decision;

public class VideoReleasePolicyTest {
    private static final long MS = 1_000_000L;
    private static final long NOW = 5_000 * MS;
    /** Two refresh periods of lead, half a period of tolerance, at 60 Hz. */
    private final VideoReleasePolicy policy = new VideoReleasePolicy(33 * MS, 8 * MS);

    @Test public void anEarlyPictureWaitsUntilTheLeadBeforeItsDeadline() {
        Decision decision = policy.decide(NOW, NOW + 100 * MS, false);
        assertEquals(Action.WAIT, decision.action);
        assertEquals(NOW + 67 * MS, decision.timeNs);
    }

    @Test public void anEarlyPictureWaitsEvenWhenNewerOnesAreDecoded() {
        assertEquals(Action.WAIT, policy.decide(NOW, NOW + 34 * MS, true).action);
    }

    @Test public void aPictureWithinTheLeadIsRenderedAtItsDeadline() {
        Decision decision = policy.decide(NOW, NOW + 33 * MS, true);
        assertEquals(Action.RENDER, decision.action);
        assertEquals(NOW + 33 * MS, decision.timeNs);
    }

    @Test public void aPictureDueNowIsRenderedNow() {
        Decision decision = policy.decide(NOW, NOW, true);
        assertEquals(Action.RENDER, decision.action);
        assertEquals(NOW, decision.timeNs);
    }

    @Test public void aLatePictureIsShownAtOnceWhenNothingNewerIsDecoded() {
        Decision decision = policy.decide(NOW, NOW - 500 * MS, false);
        assertEquals(Action.RENDER, decision.action);
        assertEquals(NOW, decision.timeNs);
    }

    @Test public void aLatePictureIsSkippedWhenANewerOneIsDecoded() {
        assertEquals(Action.SKIP, policy.decide(NOW, NOW - 9 * MS, true).action);
    }

    @Test public void aPictureLateByLessThanTheToleranceIsStillShown() {
        Decision decision = policy.decide(NOW, NOW - 8 * MS, true);
        assertEquals(Action.RENDER, decision.action);
        assertEquals(NOW, decision.timeNs);
    }

    @Test public void theDeadlineIsReadAfreshOnEveryDecision() {
        // The same picture, first too early, then late because the clock was corrected.
        assertEquals(Action.WAIT, policy.decide(NOW, NOW + 60 * MS, true).action);
        assertEquals(Action.SKIP, policy.decide(NOW + 10 * MS, NOW - 20 * MS, true).action);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aNegativeLeadIsRefused() {
        new VideoReleasePolicy(-1, 0);
    }
}
