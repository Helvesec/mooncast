package tv.mooncast.receiver;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class CardRemoteDistributionTest {
    @Test public void playCannotOfferOrCheckTheAccessibilityService() {
        boolean play = "play".equals(System.getProperty("mooncast.distribution"));
        assertEquals(!play, BuildConfig.CARD_REMOTE_AVAILABLE);
        if (play) {
            // Play must decline before querying the device or its enabled services.
            assertFalse(RemoteOffer.dueOn(null));
            assertFalse(RemoteOffer.serviceOn(null));
            assertNull(SettingScreens.of(null, null));
            RemoteSetting remote = new RemoteSetting(null, null, null, null);
            remote.restore(null);
            assertFalse(remote.saysOn());
        }
    }
}
