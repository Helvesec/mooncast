package tv.mooncast.receiver;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import tv.mooncast.receiver.playback.VideoReleasePolicy;

/**
 * Reads the default display of the device: the size the receiver announces to its senders,
 * and how far ahead of its refresh a picture is handed to it. Used from the main thread.
 */
final class ThisDisplay {
    private ThisDisplay() {}

    /** The size of the display, as the receiver announces it. */
    static DisplaySize announced(Context context) {
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) return DisplaySize.announcedFor(0, 0);
        Display.Mode mode = display.getMode();
        return DisplaySize.announcedFor(mode.getPhysicalWidth(), mode.getPhysicalHeight());
    }

    /** When a decoded picture is handed to the display, from the rate it refreshes at. */
    static VideoReleasePolicy releasePolicy(Context context) {
        Display display = context.getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY);
        float refreshRate = display == null ? 60f : Math.max(24f, display.getRefreshRate());
        long refreshPeriodNs = (long) (1e9 / refreshRate);
        // The display needs about two refresh periods to schedule a picture; a picture late by
        // less than half a period still makes the refresh it was meant for.
        return new VideoReleasePolicy(2 * refreshPeriodNs, refreshPeriodNs / 2);
    }
}
