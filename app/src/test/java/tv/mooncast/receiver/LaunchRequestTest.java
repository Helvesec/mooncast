package tv.mooncast.receiver;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.Bundle;
import org.junit.Test;

public class LaunchRequestTest {
    /** What "am start" and a launcher give: a new task, and nothing of the history. */
    private static final int LAUNCH = Intent.FLAG_ACTIVITY_NEW_TASK;

    @Test public void aRequestSomebodyJustMadeIsPassedOn() {
        assertTrue(LaunchRequest.isNew(false, LAUNCH));
        assertTrue(LaunchRequest.isNew(false, 0));
    }

    /**
     * The home screen was opened without the code required, then told by a second request
     * to require it. The language changed: the system built the screen again and handed it
     * the first request, which the screen passed on. The receiver stopped requiring the
     * code, and a device that had never paired opened its session.
     */
    @Test public void aScreenBuiltAgainByTheSystemRepeatsNoRequest() {
        assertFalse(LaunchRequest.isNew(true, LAUNCH));
        assertFalse(LaunchRequest.isNew(true, 0));
    }

    /** The viewer left the screen with Back and comes back to it through the recent apps. */
    @Test public void aRequestTakenOutOfTheHistoryIsNotANewOne() {
        assertFalse(LaunchRequest.isNew(false,
                LAUNCH | Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY));
        assertFalse(LaunchRequest.isNew(true,
                LAUNCH | Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY));
    }

    // ---- What the home screen starts the service with ----

    /** The options a bench gave in the request, as the home screen is handed them. */
    private final Bundle options = new Bundle();

    @Test public void aScreenThatIsOpenedPassesTheExtrasOfItsRequestOn() {
        assertSame(options, LaunchRequest.ofScreenBuilt(null, request(LAUNCH, options)).extras());
    }

    /**
     * The same defect, at the place it was made: the home screen passed the request it is
     * built with on as it was, without asking whether it was new. It can only start the
     * service with what is made here, out of the state the system hands it and the request.
     */
    @Test public void aScreenBuiltAgainFromWhatItSavedPassesNothingOn() {
        Bundle saved = new Bundle();
        assertNull(LaunchRequest.ofScreenBuilt(saved, request(LAUNCH, options)).extras());
        assertNull(LaunchRequest.ofScreenBuilt(saved, request(0, options)).extras());
    }

    @Test public void aScreenOpenedOutOfTheHistoryPassesNothingOn() {
        Intent again = request(LAUNCH | Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY, options);
        assertNull(LaunchRequest.ofScreenBuilt(null, again).extras());
        assertNull(LaunchRequest.ofScreenUp(again).extras());
    }

    /** install.sh --launch-only, while the home screen is in front. */
    @Test public void aRequestHandedToAScreenThatIsUpIsPassedOn() {
        assertSame(options, LaunchRequest.ofScreenUp(request(LAUNCH, options)).extras());
    }

    @Test public void aRequestWithoutExtrasAndNoRequestAtAllPassNothingOn() {
        assertNull(LaunchRequest.ofScreenBuilt(null, request(LAUNCH, null)).extras());
        assertNull(LaunchRequest.ofScreenBuilt(null, null).extras());
        assertNull(LaunchRequest.ofScreenUp(null).extras());
        assertNull(LaunchRequest.NONE.extras());
    }

    /** A request of the system, as far as it is read here. */
    private static Intent request(int flags, Bundle extras) {
        return new Intent() {
            @Override public int getFlags() { return flags; }

            @Override public Bundle getExtras() { return extras; }
        };
    }
}
