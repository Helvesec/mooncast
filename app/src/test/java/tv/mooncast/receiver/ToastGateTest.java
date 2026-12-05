package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ToastGateTest {
    private static final Unshown FROM_ANNA =
            Unshown.of(false, "Anna's iPhone", MirrorScreenAccess.CAN_BE_GRANTED);
    private static final Unshown FROM_BEN =
            Unshown.of(false, "Ben's iPad", MirrorScreenAccess.CAN_BE_GRANTED);

    private final ToastGate television = new ToastGate(true);

    /**
     * The launcher of a television neither brings the notification up nor lists it: without
     * a toast the viewer of the device this app is first made for sees nothing.
     */
    @Test public void onATelevisionAToastSaysItToo() {
        assertTrue(television.onTold(FROM_ANNA, true));
    }

    /** The notification comes up by itself there. */
    @Test public void elsewhereNoToastIsAddedToTheNotification() {
        ToastGate phone = new ToastGate(false);
        assertFalse(phone.onTold(FROM_ANNA, true));
        assertFalse(phone.onTold(FROM_ANNA, false));
        assertNull(phone.onDisplayOn());
    }

    // ---- A display that is off ----

    /**
     * A sender started on a sleeping television that may not display over other apps: the
     * toast went by on a dark display, and the viewer who turned it on later saw a launcher
     * and nothing else.
     */
    @Test public void aToastNobodyCouldReadIsSaidWhenTheDisplayComesOn() {
        assertFalse("shown to a display that is off", television.onTold(FROM_ANNA, false));
        assertSame(FROM_ANNA, television.onDisplayOn());
    }

    @Test public void itIsSaidOnce() {
        television.onTold(FROM_ANNA, false);
        television.onDisplayOn();
        assertNull(television.onDisplayOn());
    }

    @Test public void aToastThatWasShownIsNotSaidAgainAtTheNextWake() {
        television.onTold(FROM_ANNA, true);
        assertNull(television.onDisplayOn());
    }

    /** The home screen was opened, or a screen came after all: nothing is left to say. */
    @Test public void whatWasTakenBackMeanwhileIsNotSaidAtTheWake() {
        television.onTold(FROM_ANNA, false);
        television.onTakenBack();
        assertNull(television.onDisplayOn());
    }

    @Test public void ofTwoMissedInTheDarkTheLastIsSaid() {
        television.onTold(FROM_ANNA, false);
        television.onTold(FROM_BEN, false);
        assertSame(FROM_BEN, television.onDisplayOn());
        assertNull(television.onDisplayOn());
    }

    /** The later one was read: the earlier is not brought back at the next wake. */
    @Test public void oneShownAfterOneKeptLeavesNothingForTheWake() {
        television.onTold(FROM_ANNA, false);
        assertTrue(television.onTold(FROM_BEN, true));
        assertNull(television.onDisplayOn());
    }
}
