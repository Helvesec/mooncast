package tv.mooncast.receiver;

/**
 * How a session can get its screen while another app is in front. The system lets a service
 * open an activity from the background only for an app allowed to display over other apps,
 * and that permission cannot be given at all on low-memory devices that are not televisions.
 */
enum MirrorScreenAccess {
    /** The permission is granted: a session opens the screen by itself. */
    GRANTED,
    /** The user can grant the permission in the system settings. */
    CAN_BE_GRANTED,
    /** The permission does not exist here: the app must be in front before a session starts. */
    UNAVAILABLE;

    /** What the home screen offers so that a session can open the screen by itself. */
    enum Offer {
        /** Nothing: the permission is granted. */
        NOTHING,
        /**
         * A button that opens the setting of the system, and the command beside it: the
         * screen a television opens may not be the one that holds the permission.
         */
        SETTING,
        /** The command alone: this device has no screen for the setting. */
        COMMAND,
        /** Neither: the app must be opened before a session starts. */
        OPEN_FIRST
    }

    /** @param settingScreen whether the system has a screen that answers for this setting */
    Offer offer(boolean settingScreen) {
        switch (this) {
            case GRANTED: return Offer.NOTHING;
            case UNAVAILABLE: return Offer.OPEN_FIRST;
            default: return settingScreen ? Offer.SETTING : Offer.COMMAND;
        }
    }

    /**
     * The command that grants the permission from a computer connected to the device by
     * adb, for a device whose settings do not offer it.
     */
    static String adbCommand(String packageName) {
        return "adb shell appops set " + packageName + " SYSTEM_ALERT_WINDOW allow";
    }

    /**
     * @param canDrawOverlays what {@code Settings.canDrawOverlays} answers
     * @param lowRamDevice what {@code ActivityManager.isLowRamDevice} answers
     * @param television whether the device has the leanback feature; the platform exempts
     *        televisions from the low-memory restriction, as they are always plugged in
     */
    static MirrorScreenAccess of(boolean canDrawOverlays, boolean lowRamDevice,
            boolean television) {
        if (canDrawOverlays) return GRANTED;
        return lowRamDevice && !television ? UNAVAILABLE : CAN_BE_GRANTED;
    }
}
