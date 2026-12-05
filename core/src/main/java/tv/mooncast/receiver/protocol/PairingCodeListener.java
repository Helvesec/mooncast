package tv.mooncast.receiver.protocol;

/**
 * Where the code of a pairing is shown. Called on a thread of the receiver, which waits for
 * the call to return: an implementation hands the work over and returns at once.
 */
public interface PairingCodeListener {
    /** A sender asked for a code: {@code code} is to be shown, in place of any shown before. */
    void onCodeShown(String code);

    /**
     * The code shown last is of no use any more: it was proved, given up, tried too often,
     * or it grew too old. Nothing is to be shown.
     */
    void onCodeHidden();
}
