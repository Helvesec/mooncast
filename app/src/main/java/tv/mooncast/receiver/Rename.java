package tv.mooncast.receiver;

/**
 * When a new name of the device becomes the name of the receiver. The name is part of what
 * the receiver core is started with, so taking another one closes that core and starts one
 * under the new name: both records are withdrawn and announced again, and {@code /info}
 * says the same name as they do. Closing the core cuts every sender connected to it, so a
 * rename waits for them to leave: the receiver looks again every {@link #LOOK_AGAIN_MS},
 * and a sender that mirrors its screen never sees its session end for a name.
 *
 * <p>Used from the main thread only.
 */
final class Rename {
    enum Step {
        /** The receiver bears the name wanted. */
        NONE,
        /** The receiver is to start again under the name wanted. */
        NOW,
        /** A sender is served: the name is to be looked at again later. */
        LATER,
        /** As {@link #LATER}, for a name that was already found waiting. */
        STILL_LATER
    }

    /** How long after a rename that had to wait the receiver looks again. */
    static final long LOOK_AGAIN_MS = 5_000;

    /** The name that was last found waiting for a sender to leave; null when none is. */
    private String waiting;

    /**
     * @param inUse the name the receiver core was started under
     * @param wanted the name it is to bear now
     * @param servesASender whether closing the core now would cut a sender off
     */
    Step onWanted(String inUse, String wanted, boolean servesASender) {
        if (wanted.equals(inUse)) {
            // Also a device that was given its former name back while a sender was served.
            waiting = null;
            return Step.NONE;
        }
        if (!servesASender) {
            waiting = null;
            return Step.NOW;
        }
        boolean already = wanted.equals(waiting);
        waiting = wanted;
        return already ? Step.STILL_LATER : Step.LATER;
    }
}
