package tv.mooncast.receiver.protocol;

/** A rejected legacy no-PIN pairing exchange. No secret or peer bytes are included. */
public final class LegacyPairingException extends Exception {
    public enum Reason {
        WRONG_STATE,
        INVALID_MESSAGE,
        INVALID_PUBLIC_KEY,
        PEER_MISMATCH,
        KEY_AGREEMENT_FAILED,
        INVALID_SIGNATURE,
        CRYPTO_UNAVAILABLE
    }

    private final Reason reason;

    public LegacyPairingException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
