package tv.mooncast.receiver;

/**
 * Where the card of a failure is between staying and closing. It goes over 180 ms, as the
 * cards of the design go, and its screen closes when it has gone; a card never shown, or
 * one the viewer left for elsewhere, closes its screen at once. While it goes, the screen is
 * still up, and a failure said then asks for that screen again: the card comes back for it.
 * It went on going, and the failure was said by no card for eight seconds. Used from the main thread only.
 */
final class FailureCardStage {
    private boolean going;
    private boolean closed;

    /** The card is to go. True when it starts going now: it stayed until now. */
    boolean go() {
        if (going || closed) return false;
        going = true;
        return true;
    }

    /** The card has gone. True when its screen is to close now. */
    boolean gone() {
        if (!going || closed) return false;
        closed = true;
        return true;
    }

    /** A failure is said while the card goes. True when it is to come back for it. */
    boolean comeBack() {
        if (!going || closed) return false;
        going = false;
        return true;
    }

    /** The screen is to close at once, without the card going. True when it does now. */
    boolean close() {
        if (going || closed) return false;
        closed = true;
        return true;
    }

    /** True from the moment the card goes, or its screen closes, on. */
    boolean leaving() {
        return going || closed;
    }
}
