package tv.mooncast.receiver;

/**
 * Whether the viewer is told by a toast as well of a screen that did not come, and when. A
 * television shows the notifications of its own apps and of no other: on Android TV 16 the
 * one of this app was neither brought up over the launcher nor listed in its panel, and a
 * toast is what the system shows there over whatever is in front. Elsewhere the
 * notification comes up by itself, and a toast would say it twice.
 *
 * <p>A toast lasts a few seconds and nothing keeps it: shown while the display is off, it
 * is shown to nobody. A sender that starts on a sleeping television that may not display
 * over other apps does not wake it, so that is the display its toast would meet. It is
 * kept instead, and said when the display comes back on, unless what was told has been
 * taken back by then; the last one kept is the one said, once.
 *
 * <p>Used from the main thread only.
 */
final class ToastGate {
    private final boolean television;
    /** What a toast has yet to say, when the display comes on; null when nothing. */
    private Unshown kept;

    /** @param television whether the device has the leanback feature */
    ToastGate(boolean television) {
        this.television = television;
    }

    /**
     * The viewer is told, by a notification, of a screen that did not come.
     *
     * @param displayOn whether the display is on, for somebody to read a toast on
     * @return whether a toast says it too, now
     */
    boolean onTold(Unshown unshown, boolean displayOn) {
        if (!television) return false;
        kept = displayOn ? null : unshown;
        return displayOn;
    }

    /** What the viewer was told is taken back: no toast says it later. */
    void onTakenBack() {
        kept = null;
    }

    /**
     * The display came on.
     *
     * @return what a toast is to say now, or null
     */
    Unshown onDisplayOn() {
        Unshown now = kept;
        kept = null;
        return now;
    }
}
