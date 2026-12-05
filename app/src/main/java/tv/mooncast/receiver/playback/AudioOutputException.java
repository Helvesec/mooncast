package tv.mooncast.receiver.playback;

/** The audio output of the device could not be opened, or stopped taking sound. */
public final class AudioOutputException extends Exception {
    public AudioOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
