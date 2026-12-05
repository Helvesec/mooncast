package tv.mooncast.receiver.media;

/**
 * The video cannot be read: what the player is answered, and what the host is told. Thrown
 * on the threads of a {@link SenderRelay} by what reads and looks for it, and caught there.
 */
final class RelayFailure extends Exception {
    private static final long serialVersionUID = 1L;
    final int status;
    /** Why, as far as the viewer is told. */
    final FailureCause cause;
    /** The web answered that what was asked for is not there. */
    final boolean notOnTheWeb;

    RelayFailure(int status, String why) {
        this(status, why, FailureCause.OTHER, false);
    }

    RelayFailure(int status, String why, FailureCause cause, boolean notOnTheWeb) {
        super(why);
        this.status = status;
        this.cause = cause;
        this.notOnTheWeb = notOnTheWeb;
    }
}
