package tv.mooncast.receiver.harness;

import java.io.IOException;

/** The receiver did not behave as the test sender expects; {@link #reason()} says how. */
public final class SenderException extends IOException {
    public enum Reason {
        /** The receiver closed the control connection instead of answering. */
        CONNECTION_CLOSED,
        /** A reply that cannot be read: bad status line, missing field, wrong size. */
        MALFORMED_REPLY,
        /** A reply with a status other than 200. */
        REFUSED,
        /** The receiver's pair-verify signature does not match its public key. */
        RECEIVER_NOT_AUTHENTIC,
        /** A step was asked for before the step it depends on. */
        WRONG_STATE,
    }

    private static final long serialVersionUID = 1L;

    private final Reason reason;

    public SenderException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() { return reason; }

    /**
     * The refusal of {@code method target} with {@code status}, said as "METHOD target
     * answered STATUS", followed by {@link #codeHint} when the receiver turned the sender
     * away for the code.
     */
    static SenderException refused(String method, String target, int status) {
        return new SenderException(Reason.REFUSED,
                method + " " + target + " answered " + status + codeHint(target, status));
    }

    /**
     * What a sender refused with {@code status} for {@code target} can do about it: nothing
     * unless the receiver answered 470, which says it requires the code of a device it does
     * not know. On the two requests that carry the code itself, 470 says something else
     * (a wrong code, or pairing held back for a while) and nothing is added.
     */
    static String codeHint(String target, int status) {
        if (status != 470 || "/pair-pin-start".equals(target)
                || "/pair-setup-pin".equals(target)) {
            return "";
        }
        return ": the receiver requires the code of every device it does not know. Pair once"
                + " by the code (FakeSenderMain --pair-code-file FILE --identity KEY) and come"
                + " back as that device, or start the receiver with no code required"
                + " (bench/emulator/install.sh --no-require-code)";
    }
}
