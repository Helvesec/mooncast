package tv.mooncast.receiver.media;

/** An Apple Lossless configuration or packet that cannot be decoded. */
public final class AlacException extends Exception {
    public enum Reason {
        /** The magic cookie or the fmtp line is not a readable configuration. */
        INVALID_CONFIG,
        /** A valid stream this decoder does not handle: bit depth, version, element type. */
        UNSUPPORTED,
        /** The packet ends before the data its own headers announce. */
        TRUNCATED,
        /** The packet contradicts itself or the configuration it is decoded with. */
        CORRUPT
    }

    public final Reason reason;

    AlacException(Reason reason, String detail) {
        super(reason.name() + ": " + detail);
        this.reason = reason;
    }
}
