package tv.mooncast.receiver.protocol;

/**
 * A request of a pairing by code that is not served. The message says why for the log of the
 * receiver; it is never sent, and a sender is told the same of every refusal.
 */
public final class PinPairingException extends Exception {
    public enum Reason {
        /** The request cannot be read: it says nothing about any code. */
        MALFORMED,
        /** Wrong code, no code, a code too old or tried too often: one answer for all. */
        REFUSED
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    public PinPairingException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
