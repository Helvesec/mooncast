package tv.mooncast.receiver.media;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BottomPlaceTest {
    /** Over a picture alone, 9 % of the height above the bottom: 97 px of 1080. */
    @Test public void overAPictureAloneItStandsWhereTheDesignLaysIt() {
        assertEquals(97, BottomPlace.above(1080, 0.09f, 0));
    }

    /**
     * With the full HUD up, its band takes 270 px of 1080 (135 dp at twice the density):
     * the message stands above it, off the line of progress and the times.
     */
    @Test public void theHudThatIsUpPushesItAboveItsBand() {
        assertEquals(270, BottomPlace.above(1080, 0.09f, 270));
        assertEquals(240, BottomPlace.above(1080, 0.09f, 240));
    }

    /** A band lower than the share leaves it where it was. */
    @Test public void aLowBandLeavesItWhereItWas() {
        assertEquals(97, BottomPlace.above(1080, 0.09f, 60));
    }

    /** Captions stand above the message while it shows, and above the HUD otherwise. */
    @Test public void captionsStandAboveTheMessage() {
        assertEquals(217, BottomPlace.captions(0, true, 217));
        assertEquals(390, BottomPlace.captions(390, true, 217));
        assertEquals(0, BottomPlace.captions(0, false, 217));
    }
}
