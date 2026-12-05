package tv.mooncast.receiver;

import android.content.Intent;

/**
 * What the system tells the app that starts the receiver without the app being opened.
 * The manifest asks for each of them, and for nothing else.
 */
enum StartSignal {
    /**
     * The device has started. From Android 15 the system says the same to an app that
     * leaves the stopped state a "Force stop" put it in, which happens when the app is
     * next opened: the log says what the system said, not which of the two it was.
     */
    BOOT(Intent.ACTION_BOOT_COMPLETED, "the system says that the device has started"),
    /**
     * A new version of the app took the place of the one installed. The system stops the
     * app to replace it, service included, and starts nothing of it again by itself: the
     * receiver was gone until the app was opened or the device started again.
     */
    UPDATE(Intent.ACTION_MY_PACKAGE_REPLACED, "the app was updated");

    /** The action of the broadcast, as the manifest names it. */
    final String action;
    /** What happened, for the log. */
    final String event;

    StartSignal(String action, String event) {
        this.action = action;
        this.event = event;
    }

    /** The signal a broadcast of {@code action} is, or null when it starts nothing. */
    static StartSignal of(String action) {
        for (StartSignal signal : values()) {
            if (signal.action.equals(action)) return signal;
        }
        return null;
    }
}
