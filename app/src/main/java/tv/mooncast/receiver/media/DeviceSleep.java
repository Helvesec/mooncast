package tv.mooncast.receiver.media;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What the sleep of the device ends of what the presenter shows ({@link MediaPresenter}).
 *
 * <p>A device that goes to sleep has its assistant pause the media session of the app, before
 * or after it stops the screen: seen on the bench on Google TV, 0.5 s after the device stopped
 * being awake. A video that played and was paused so played until the device slept, and does
 * not stay when the device takes its screen ({@link MediaPresenter#staysWhenTaken}),
 * whichever of the two came first. A sound in its card ends there:
 * {@link SoundInCard#endsAsleep}. So does a video heard alone, played or paused, and the
 * session of the music under it after it, its sender told first that the video stopped, as
 * when the device takes the screen of a clip that plays: the phone stayed joined to a
 * television asleep (the interaction rule, 19 November 2026). A video that becomes heard alone
 * after the display went off, as it finishes loading under a departure said or as Android
 * stops the screen of the music later, ends then: Android is asked whether the device is
 * awake, and nothing is kept of its sleep, which would go stale at its wake. It played on a
 * device asleep, its session open.
 *
 * <p>Used from the main thread only.
 */
final class DeviceSleep {
    /** What is shown, as the sleep of the device reads it: {@link VideoShow}. */
    interface Shown {
        /** Whether a video has a player, and is not paused: a question, with no effect. */
        boolean playsUnpaused();

        /**
         * Whether a video plays on for its sound, without a screen, or did until a moment
         * ago, brought back to a screen that has not come yet.
         */
        boolean heardAlone();

        /**
         * Takes in that the device paused the video as it goes to sleep. True when what plays
         * must end now. It writes what it marks: to be called once for each order.
         */
        boolean endsAsleep();
    }

    private final Shown shown;
    /** Carries out an order as one of the viewer. */
    private final Consumer<ViewerCommand> viewer;
    /** Ends what is shown and has the receiver core end it too, which tells the sender. */
    private final Runnable endForViewer;
    /** Ends the video and its covered session before returning the loaned screen. */
    private final Runnable endHeardAloneAsleep;
    /** Whether Android says the device is awake, asked as it is needed. */
    private final BooleanSupplier deviceAwake;

    DeviceSleep(Shown shown, Consumer<ViewerCommand> viewer, Runnable endForViewer,
            Runnable endHeardAloneAsleep, BooleanSupplier deviceAwake) {
        this.shown = shown;
        this.viewer = viewer;
        this.endForViewer = endForViewer;
        this.endHeardAloneAsleep = endHeardAloneAsleep;
        this.deviceAwake = deviceAwake;
    }

    /**
     * An order given through the media session of the device ({@link AndroidSession}),
     * carried out as one of the viewer while awake. Asleep, a clip heard alone or retained
     * between tracks ends with its sender session before any order is applied. For other
     * media the order runs first, then anything its sleep ends is released.
     *
     * @param deviceAwake Android says, as the order comes, that the device is awake
     */
    void onSessionOrder(ViewerCommand order, boolean deviceAwake) {
        onSessionOrder(order, deviceAwake, viewer);
    }

    void onSessionOrder(ViewerCommand order, boolean deviceAwake, Consumer<ViewerCommand> perform) {
        if (!deviceAwake && shown.heardAlone()) {
            endHeardAlone();
            return;
        }
        boolean played = shown.playsUnpaused();
        perform.accept(order);
        if (!deviceAwake && played && shown.endsAsleep()) endForViewer.run();
    }

    /**
     * The display of the device went off: it sleeps. A video heard alone ends, and the
     * session under it, as when the device pauses it through its media session
     * ({@link #onSessionOrder}). Paused already, it was told nothing as the device went to
     * sleep and could stay paused under the card with the session open. Anything else
     * ends with its screen, or stays for the device to give it back.
     */
    void onDeviceAsleep() {
        endHeardAlone();
    }

    /**
     * What plays became heard without a screen: on a device that Android says is not awake,
     * it ends as when the display went off ({@link #onDeviceAsleep}).
     */
    void onHeardAlone() {
        if (!deviceAwake.getAsBoolean()) endHeardAlone();
    }

    /** A video heard alone ends, then the session under it. */
    private void endHeardAlone() {
        if (!shown.heardAlone() || !shown.endsAsleep()) return;
        endHeardAloneAsleep.run();
    }
}
