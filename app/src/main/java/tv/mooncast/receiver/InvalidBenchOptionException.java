package tv.mooncast.receiver;

/** A bench setting carried by a start request cannot be used. */
public final class InvalidBenchOptionException extends Exception {
    public InvalidBenchOptionException(String message) {
        super(message);
    }
}
