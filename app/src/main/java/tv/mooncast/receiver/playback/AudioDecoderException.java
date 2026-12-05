package tv.mooncast.receiver.playback;

/** An audio decoder could not be set up, or could not decode a frame. */
public final class AudioDecoderException extends Exception {
    public AudioDecoderException(String message, Throwable cause) {
        super(message, cause);
    }
}
