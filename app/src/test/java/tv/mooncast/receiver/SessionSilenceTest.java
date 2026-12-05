package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SessionSilenceTest {
    @Test public void theSoundIsHeardWhenNoReasonIsLeft() {
        SessionSilence silence = new SessionSilence();

        assertTrue(silence.set(SessionSilence.Reason.COVER, true));
        assertTrue(silence.set(SessionSilence.Reason.VIEWER, true));
        // The video is over, and the viewer had turned the sound off before it came.
        assertTrue(silence.set(SessionSilence.Reason.COVER, false));
        assertFalse(silence.set(SessionSilence.Reason.VIEWER, false));
    }

    /** Whether the sound is silenced is read without setting anything, by the volume shown. */
    @Test public void itSaysWhetherAnyReasonIsLeft() {
        SessionSilence silence = new SessionSilence();
        assertFalse(silence.silenced());

        silence.set(SessionSilence.Reason.COVER, true);
        assertTrue(silence.silenced());
        silence.set(SessionSilence.Reason.FOCUS, true);
        silence.set(SessionSilence.Reason.COVER, false);
        assertTrue(silence.silenced());
        silence.set(SessionSilence.Reason.FOCUS, false);
        assertFalse(silence.silenced());
    }

    @Test public void aReasonLiftedTwiceOrNeverSetChangesNothing() {
        SessionSilence silence = new SessionSilence();

        assertFalse(silence.set(SessionSilence.Reason.FOCUS, false));
        assertTrue(silence.set(SessionSilence.Reason.FOCUS, true));
        assertTrue(silence.set(SessionSilence.Reason.FOCUS, true));
        assertFalse(silence.set(SessionSilence.Reason.FOCUS, false));
    }
}
