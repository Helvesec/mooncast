package tv.mooncast.receiver.playback;

/** The audio stream is in a form this receiver has no decoder or output for. */
public final class UnsupportedAudioException extends Exception {
    public UnsupportedAudioException(String what) {
        super(what + " cannot be played");
    }
}
