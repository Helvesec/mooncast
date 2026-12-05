package tv.mooncast.receiver;

import tv.mooncast.receiver.airplay.ReceiverLog;

/**
 * What the app makes of a broadcast the system sends it while it is closed: it starts the
 * receiver, for each {@link StartSignal} and on the devices {@link Lifetime} names, and
 * keeps for the home screen a start the system refused. {@link BootReceiver} hands the
 * broadcast over and does nothing else.
 */
final class ClosedStart {
    /** What became of a broadcast. */
    enum Outcome {
        /** It starts nothing: the system said something the receiver does not start on. */
        NOTHING,
        /** It starts nothing on this device, which is held in hand. */
        NOT_ON_THIS_DEVICE,
        /** The system was asked to start the service, and took the request. */
        STARTED,
        /** The system refused to start the service; the home screen will say so. */
        REFUSED
    }

    /** The device the broadcast came to, and what is asked of its system. */
    interface Device {
        DeviceKind kind();

        /**
         * Asks the system to start the service in the foreground. It throws when the
         * system refuses, which it may to an app that is not in front.
         */
        void startService();

        /** Keeps the refusal of a start until a home screen has told it. */
        void keepRefusal();
    }

    private ClosedStart() {}

    /** @param action the action of the broadcast, or null when it has none */
    static Outcome on(String action, Device device, ReceiverLog log) {
        StartSignal signal = StartSignal.of(action);
        if (signal == null) return Outcome.NOTHING;
        if (!Lifetime.startsOn(device.kind(), signal)) {
            log.info("The receiver is not started (" + signal.event + "): on a device held"
                    + " in hand it starts when the app is opened");
            return Outcome.NOT_ON_THIS_DEVICE;
        }
        log.info("Starting the receiver: " + signal.event);
        try {
            device.startService();
        } catch (RuntimeException refused) {
            log.warn("The receiver could not be started (" + signal.event + "): the home"
                    + " screen says so when it is next opened", refused);
            device.keepRefusal();
            return Outcome.REFUSED;
        }
        return Outcome.STARTED;
    }
}
