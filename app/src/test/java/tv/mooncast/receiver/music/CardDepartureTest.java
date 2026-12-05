package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CardDepartureTest {
    /** The screen of the music under the card the viewer left: it was left with it. */
    @Test public void theScreenUnderTheCardIsLeftWithIt() {
        assertTrue(CardDeparture.leftTheScreen(true, false));
    }

    /** A screen of the music that came in front of the card was not left. */
    @Test public void theScreenInFrontOfTheCardIsNotLeft() {
        assertFalse(CardDeparture.leftTheScreen(true, true));
    }

    /** No screen of the music up: nothing to leave. */
    @Test public void noScreenNothingIsLeft() {
        assertFalse(CardDeparture.leftTheScreen(false, false));
        assertFalse(CardDeparture.leftTheScreen(false, true));
    }
}
