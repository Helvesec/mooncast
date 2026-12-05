package tv.mooncast.receiver.protocol;

/** A malformed or unsupported AVC configuration or access unit. */
public final class AvcParseException extends Exception {
    public enum Reason {
        INVALID_SIZE,
        TRUNCATED,
        INVALID_VERSION,
        INVALID_FLAGS,
        UNSUPPORTED_NAL_LENGTH,
        MISSING_PARAMETER_SETS,
        TOO_MANY_NALS,
        INVALID_NAL
    }

    public final Reason reason;

    AvcParseException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }
}
