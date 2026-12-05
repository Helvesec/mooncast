package tv.mooncast.receiver;

import android.content.Intent;
import android.os.Bundle;

/**
 * Which of the requests the home screen is handed are passed on to the service. A bench
 * gives its options in the request that opens the home screen, and the service starts
 * its receiver core again under the options it is passed.
 *
 * <p>A request is passed on once, when it is made. The system hands the screen the
 * request it was first opened by each time it builds the screen again by itself: when
 * the language, the size of the text or the display mode changed, when it had taken the
 * screen down for its memory, when the viewer comes back to it through the recent apps.
 * Passed on again, that request put the options of the first launch back over those a
 * later one had given: a receiver told since to require the code of every device it
 * does not know stopped requiring it, and let in a device that had never paired.
 *
 * <p>The home screen starts the service with one of these and with nothing else, so that
 * no request reaches the service that was not asked here whether it is new.
 */
final class LaunchRequest {
    /** Nothing to pass on: the service is started, and keeps the options it runs under. */
    static final LaunchRequest NONE = new LaunchRequest(null);

    private final Bundle extras;

    private LaunchRequest(Bundle extras) {
        this.extras = extras;
    }

    /**
     * What the request a home screen is built with asks of the service.
     *
     * @param savedState what the screen had saved of itself, as the system hands it to a
     *     screen it builds again; null for a screen that is opened
     * @param handed the request the screen is built with, or null
     */
    static LaunchRequest ofScreenBuilt(Bundle savedState, Intent handed) {
        return of(savedState != null, handed);
    }

    /** What a request handed to a home screen that is already up asks of the service. */
    static LaunchRequest ofScreenUp(Intent handed) {
        return of(false, handed);
    }

    private static LaunchRequest of(boolean restored, Intent handed) {
        if (handed == null || !isNew(restored, handed.getFlags())) return NONE;
        Bundle asked = handed.getExtras();
        return asked == null ? NONE : new LaunchRequest(asked);
    }

    /** The extras to pass on to the service, or null when there is nothing to pass on. */
    Bundle extras() {
        return extras;
    }

    /**
     * Whether the home screen is handed a request somebody just made.
     *
     * @param restored whether the screen is built again from what it had saved of itself
     * @param flags the flags of the request
     */
    static boolean isNew(boolean restored, int flags) {
        return !restored && (flags & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
    }
}
