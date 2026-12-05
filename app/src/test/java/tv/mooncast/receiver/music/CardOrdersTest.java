package tv.mooncast.receiver.music;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The orders of the media session of the card that turn the sound. On the bench of the review
 * (c1-course2, 20 November 2026), the assistant of Google TV sent orders of pause 2 to 23 ms
 * after Android said the device woke up, the end of a burst begun in the sleep; each turned the
 * sound, and the viewer found the music silent at the wake.
 */
public final class CardOrdersTest {
    private static final long T = 50_000;

    @Test public void anOrderWhileTheDeviceSleepsIsNotTheViewers() {
        CardOrders orders = new CardOrders();
        assertFalse(orders.fromViewer(false, false, T));
        assertFalse(orders.fromViewer(false, true, T + 5));
    }

    /** The end of a burst, handed over once the device woke up, turns nothing. */
    @Test public void anOrderWithNoKeyJustAfterAnOrderInTheSleepIsNotTheViewers() {
        CardOrders orders = new CardOrders();
        orders.fromViewer(false, false, T);
        assertFalse(orders.fromViewer(true, false, T + 23));
        assertFalse(orders.fromViewer(true, false, T + 1_060));
        assertFalse(orders.fromViewer(true, false, T + CardOrders.AFTER_SLEEP_MS));
    }

    /** Only an order in the sleep holds the next ones: those after the wake do not stretch it. */
    @Test public void anOrderWithNoKeyLongAfterTheSleepIsTheViewers() {
        CardOrders orders = new CardOrders();
        orders.fromViewer(false, false, T);
        assertFalse(orders.fromViewer(true, false, T + 1_000));
        assertTrue(orders.fromViewer(true, false, T + CardOrders.AFTER_SLEEP_MS + 1));
    }

    @Test public void anOrderOnAnAwakeDeviceWithNoSleepBeforeIsTheViewers() {
        CardOrders orders = new CardOrders();
        assertTrue(orders.fromViewer(true, false, T));
        assertTrue(orders.fromViewer(true, false, T + 23));
    }

    /** A press of the remote just after the wake is the viewer's: it is not swallowed. */
    @Test public void aKeyOnAnAwakeDeviceJustAfterTheSleepIsTheViewers() {
        CardOrders orders = new CardOrders();
        orders.fromViewer(false, false, T);
        assertTrue(orders.fromViewer(true, true, T + 23));
    }

    /** A second sleep holds its own burst. */
    @Test public void eachSleepHoldsTheEndOfItsBurst() {
        CardOrders orders = new CardOrders();
        orders.fromViewer(false, false, T);
        assertTrue(orders.fromViewer(true, false, T + 10_000));
        orders.fromViewer(false, false, T + 20_000);
        assertFalse(orders.fromViewer(true, false, T + 20_002));
    }
}
