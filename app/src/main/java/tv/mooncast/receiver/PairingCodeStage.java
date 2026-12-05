package tv.mooncast.receiver;

/**
 * Where the card of a code is between staying and closing. It goes over 180 ms, as the cards
 * of the design go, and its screen closes when it has gone: when the code has served or
 * was given up, or when the viewer sends it away. While it goes, the screen is still up: a
 * new code then calls it back, rather than a second screen being opened over one that is
 * closing. Used from the main thread only.
 */
final class PairingCodeStage {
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

    /** A code is to be shown while the card goes. True when it is to come back for it. */
    boolean comeBack() {
        if (!going || closed) return false;
        going = false;
        return true;
    }

    /** The screen closed otherwise, while it was out of sight say. */
    void close() {
        closed = true;
    }

    boolean going() {
        return going && !closed;
    }
}
