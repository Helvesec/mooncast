package tv.mooncast.receiver.airplay;

import static org.junit.Assert.assertTrue;

import java.lang.reflect.Modifier;
import org.junit.Test;

public class SessionInfoTest {
    @Test public void theEndFlagIsPublishedToReadersWithoutTheSessionLock() throws Exception {
        // Readers on the UI thread take no session lock. A timing test could accidentally
        // publish the flag through its own synchronization even if this guarantee went away.
        assertTrue("the session end must be published to independent readers",
                Modifier.isVolatile(SessionInfo.class.getDeclaredField("over").getModifiers()));
    }
}
