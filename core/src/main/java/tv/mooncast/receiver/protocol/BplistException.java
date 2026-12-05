package tv.mooncast.receiver.protocol;

/** A binary property list cannot be safely represented by this control-plane codec. */
public final class BplistException extends Exception {
    public enum Reason {
        MALFORMED,
        LIMIT_EXCEEDED,
        UNSUPPORTED_TYPE
    }

    private final Reason reason;

    BplistException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
