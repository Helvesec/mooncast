package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/**
 * What the lock of {@link LifetimeWatch} is called and says: it is held through a last
 * minute, and from look to look for a sender only connected, while no minute runs.
 */
public class LifetimeAwakeTest {
    @Test public void theSystemListsTheLockUnderTheLifetimeOfTheReceiver() {
        assertEquals("MoonCast:lifetime", LifetimeAwake.TAG);
    }

    @Test public void aRefusalDoesNotSpeakOfALastMinuteThatMayNotRun() {
        assertFalse(LifetimeAwake.REFUSED, LifetimeAwake.REFUSED.contains("minute"));
    }
}
