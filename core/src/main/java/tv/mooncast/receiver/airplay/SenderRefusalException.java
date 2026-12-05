package tv.mooncast.receiver.airplay;

/** A resource asked from a sender did not come: see {@link SenderResources#fetch}. */
public final class SenderRefusalException extends Exception {
    private static final long serialVersionUID = 1L;

    /** Why nothing came. */
    public enum Reason {
        /** The sender has no channel open on which to be asked. */
        NO_CHANNEL,
        /** The channel is closed or full: the request never left. */
        NOT_SENT,
        /** The sender answered the request itself with a refusal. */
        REFUSED,
        /** The channel closed before the resource came. */
        CHANNEL_CLOSED,
        /** The sender gave nothing within the time allowed. */
        TIMED_OUT,
        /** The video the resource was for is over: stopped, replaced, ended or failed. */
        VIDEO_OVER,
        /** The address is not one a sender can be asked for. */
        BAD_ADDRESS
    }

    private final Reason reason;

    public SenderRefusalException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
